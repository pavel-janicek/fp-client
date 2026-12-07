package com.fpclient.android.una

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The UNA Watch chosen in Settings → Watches (a device already bonded in Android's Bluetooth settings). */
data class UnaWatchDevice(val address: String, val name: String)

/** What the card shows about the last sync. */
data class UnaWatchStatus(
    val running: Boolean = false,
    /** "2 of 5" style progress while [running]. */
    val progress: String? = null,
    val lastSyncEpochMs: Long = 0,
    val lastImported: Int = 0,
    val lastError: String? = null,
)

/**
 * The chosen watch and the workouts already imported from it. A workout is remembered by its
 * path and size on the watch ([key]), so a sync only reads files it has not handled yet; files on
 * the watch are never deleted.
 */
class UnaWatchStore internal constructor(private val prefs: SharedPreferences) {

    constructor(context: Context) : this(context.getSharedPreferences("fitpub_una_watch", Context.MODE_PRIVATE))

    private object Keys {
        const val ADDRESS = "address"
        const val NAME = "name"
        const val IMPORTED = "imported"
        const val LAST_SYNC = "last_sync"
        const val LAST_IMPORTED = "last_imported"
        const val LAST_ERROR = "last_error"
    }

    private val mutableDevice = MutableStateFlow(readDevice())
    val device: StateFlow<UnaWatchDevice?> = mutableDevice.asStateFlow()

    private val mutableStatus = MutableStateFlow(
        UnaWatchStatus(
            lastSyncEpochMs = prefs.getLong(Keys.LAST_SYNC, 0),
            lastImported = prefs.getInt(Keys.LAST_IMPORTED, 0),
            lastError = prefs.getString(Keys.LAST_ERROR, null),
        ),
    )
    val status: StateFlow<UnaWatchStatus> = mutableStatus.asStateFlow()

    private fun readDevice(): UnaWatchDevice? {
        val address = prefs.getString(Keys.ADDRESS, null) ?: return null
        return UnaWatchDevice(address, prefs.getString(Keys.NAME, null) ?: address)
    }

    fun choose(device: UnaWatchDevice) {
        if (device.address != mutableDevice.value?.address) {
            // Another watch: its files are not the ones remembered.
            prefs.edit().remove(Keys.IMPORTED).remove(Keys.LAST_ERROR).apply()
            mutableStatus.value = mutableStatus.value.copy(lastError = null)
        }
        prefs.edit().putString(Keys.ADDRESS, device.address).putString(Keys.NAME, device.name).apply()
        mutableDevice.value = device
    }

    fun forget() {
        prefs.edit().clear().apply()
        mutableDevice.value = null
        mutableStatus.value = UnaWatchStatus()
    }

    fun isImported(key: String): Boolean = key in (prefs.getStringSet(Keys.IMPORTED, emptySet()) ?: emptySet())

    fun markImported(key: String) {
        val set = (prefs.getStringSet(Keys.IMPORTED, emptySet()) ?: emptySet()).toMutableSet()
        set += key
        prefs.edit().putStringSet(Keys.IMPORTED, set).apply()
    }

    fun progress(text: String?) {
        mutableStatus.value = mutableStatus.value.copy(running = text != null, progress = text)
    }

    fun finished(imported: Int, error: String?, nowMs: Long = System.currentTimeMillis()) {
        prefs.edit()
            .putLong(Keys.LAST_SYNC, nowMs)
            .putInt(Keys.LAST_IMPORTED, imported)
            .apply { if (error == null) remove(Keys.LAST_ERROR) else putString(Keys.LAST_ERROR, error) }
            .apply()
        mutableStatus.value = UnaWatchStatus(lastSyncEpochMs = nowMs, lastImported = imported, lastError = error)
    }

    companion object {
        fun key(path: String, size: Long): String = "$path|$size"
    }
}
