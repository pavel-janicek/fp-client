package com.fpclient.android.una

import com.fpclient.android.data.network.ApiResult
import com.fpclient.android.data.network.isPermanentUploadRejection
import com.fpclient.android.data.repository.ActivityRepository
import com.fpclient.android.data.session.SessionStore
import com.fpclient.android.data.settings.DefaultVisibilityStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.CRC32

/**
 * "Sync now" for a UNA Watch (PLAN "UNA Watch import over Bluetooth", steps 1-3): reads the FIT
 * files of every activity app on the watch over the File Transfer Service and uploads the new
 * ones to FitPub with the default visibility. Only workouts recorded since the watch was linked
 * ([UnaWatchDevice.linkedAtEpochMs]) are imported, as for Garmin Connect: no backfill.
 *
 * Every sync walks all activity folders, not only the newest, so workouts recorded while the
 * phone was away are caught up the next time. Imported files are remembered by path and size
 * ([UnaWatchStore]); FitPub's start-time duplicate check covers a reinstall or a lost answer.
 * Nothing is ever deleted on the watch.
 */
class UnaWatchSync(
    private val store: UnaWatchStore,
    private val activities: ActivityRepository,
    private val sessionStore: SessionStore,
    private val defaultVisibility: DefaultVisibilityStore,
    private val cacheDir: File,
    /** Opens the File Transfer link to the watch with this Bluetooth address. */
    private val open: suspend (address: String) -> Result<UnaFtsTransport>,
) {
    /** Imports new workouts; [onImported] gets the new FitPub activity id of each. Returns the number imported. */
    suspend fun sync(onImported: (activityId: String) -> Unit = {}): Int {
        val device = store.device.value ?: return 0
        val session = sessionStore.currentSession()
        if (!session.isLoggedIn) {
            store.finished(0, "Sign in to import UNA Watch workouts")
            return 0
        }
        store.progress("Connecting to ${device.name}…")
        val transport = open(device.address).getOrElse {
            store.finished(0, it.message ?: "Could not connect to the watch")
            return 0
        }
        var imported = 0
        var error: String? = null
        try {
            val fts = UnaFtsClient(transport)
            store.progress("Looking for workouts…")
            val files = findUnaWorkouts(fts)
                .filter { it.savedSince(device.linkedAtEpochMs) }
                .filterNot { store.isImported(UnaWatchStore.key(it.path, it.size)) }
            for ((index, file) in files.withIndex()) {
                store.progress("Importing ${index + 1} of ${files.size}…")
                when (val outcome = importOne(fts, file, session.username, device.linkedAtEpochMs)) {
                    is Outcome.Imported -> { imported++; onImported(outcome.activityId) }
                    Outcome.Skipped -> Unit
                    is Outcome.Rejected -> error = outcome.message
                    is Outcome.Stop -> { error = outcome.message; break }
                }
            }
        } catch (e: UnaFtsException) {
            error = e.message
        } finally {
            transport.close()
        }
        store.finished(imported, error)
        return imported
    }

    private sealed interface Outcome {
        data class Imported(val activityId: String) : Outcome
        data object Skipped : Outcome
        data class Rejected(val message: String) : Outcome
        data class Stop(val message: String) : Outcome
    }

    private suspend fun importOne(fts: UnaFtsClient, file: UnaWatchFile, username: String, linkedAtMs: Long): Outcome {
        val key = UnaWatchStore.key(file.path, file.size)
        val data = fts.read(file.path)
        if (data.size.toLong() != file.size) return Outcome.Stop("${file.path} changed while it was read. Try again")
        fts.digest(file.path)?.let { digest ->
            val crc = CRC32().apply { update(data) }.value
            if (digest.size != file.size || digest.crc32 != crc) return Outcome.Stop("${file.path} arrived damaged. Try again")
        }
        val startMs = withContext(Dispatchers.Default) { UnaFitStart.epochMs(data) }
        // The file time decides first; the FIT start catches a file the watch left undated, or
        // an older workout saved after linking. Remembered, so it is not read again.
        if (startMs != null && startMs < linkedAtMs - LINK_GRACE_MS) {
            store.markImported(key)
            return Outcome.Skipped
        }
        // A workout already on FitPub (a reinstall, or an upload whose answer was lost).
        val already = startMs?.let { (activities.findUploaded(username, it) as? ApiResult.Success)?.data }
        if (already != null) {
            store.markImported(key)
            return Outcome.Skipped
        }
        val name = file.path.substringAfterLast('/').replace(Regex("[^A-Za-z0-9._-]"), "_")
        val upload = File(cacheDir, "una-$name")
        withContext(Dispatchers.IO) { upload.writeBytes(data) }
        val result = try {
            activities.uploadFile(file = upload, title = null, description = ATTRIBUTION, visibility = defaultVisibility.visibility.value)
        } finally {
            withContext(Dispatchers.IO) { upload.delete() }
        }
        return when (result) {
            is ApiResult.Success -> { store.markImported(key); Outcome.Imported(result.data.id) }
            is ApiResult.Error -> when {
                result.statusCode == 401 -> Outcome.Stop("FP Client session expired — sign in to FP Client again")
                isPermanentUploadRejection(result.statusCode) -> {
                    // FitPub will never take it: don't try again on every sync.
                    store.markImported(key)
                    Outcome.Rejected("A workout was rejected by FitPub: ${result.message ?: "HTTP ${result.statusCode}"}")
                }
                else -> Outcome.Stop(result.message ?: "FitPub could not be reached. Try again later")
            }
        }
    }

    companion object {
        const val APPS = "/Apps"
        const val ATTRIBUTION = "UNA Watch"

        /**
         * A workout that started shortly before linking still counts: someone may link the watch
         * right after a run. Its file is saved after linking, so the file time already lets it in.
         */
        const val LINK_GRACE_MS = 6 * 60 * 60 * 1000L
    }
}

/** A workout file on the watch. */
data class UnaWatchFile(val path: String, val size: Long, val modifiedEpochMs: Long)

/**
 * Saved on the watch since the link. A file without a time (0) is read anyway; its FIT start
 * then decides.
 */
internal fun UnaWatchFile.savedSince(linkedAtMs: Long): Boolean = modifiedEpochMs == 0L || modifiedEpochMs >= linkedAtMs

/** Every `.fit` under `/Apps/<app>/Activity/` (and one level of month folders below it). */
internal suspend fun findUnaWorkouts(fts: UnaFtsClient): List<UnaWatchFile> {
    val apps = fts.listDir(UnaWatchSync.APPS) ?: return emptyList()
    val found = mutableListOf<UnaWatchFile>()
    for (app in apps.filter { it.isDirectory && !it.name.startsWith(".") }) {
        val root = "${UnaWatchSync.APPS}/${app.name}/Activity"
        val entries = fts.listDir(root) ?: continue
        for (entry in entries) {
            if (entry.isDirectory) {
                val folder = "$root/${entry.name}"
                fts.listDir(folder)?.filter { it.isFitFile() }?.forEach {
                    found += UnaWatchFile("$folder/${it.name}", it.size, it.modifiedEpochMs)
                }
            } else if (entry.isFitFile()) {
                found += UnaWatchFile("$root/${entry.name}", entry.size, entry.modifiedEpochMs)
            }
        }
    }
    // Oldest first, so FitPub's timeline gets them in the order they were recorded.
    return found.sortedBy { it.modifiedEpochMs }
}

private fun UnaFts.Entry.isFitFile() = !isDirectory && name.endsWith(".fit", ignoreCase = true)
