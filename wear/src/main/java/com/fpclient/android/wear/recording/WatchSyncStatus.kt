package com.fpclient.android.wear.recording

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Where the last sync of the pending workouts got to; shown in Settings. */
enum class WatchSyncOutcome { SYNCING, SENT, HANDED_TO_PHONE, NO_CONNECTION, PHONE_HANDOVER_FAILED }

/**
 * In-memory result of the last sync, published by [WatchWorkoutSyncWorker] (same process as the
 * UI). Null until something syncs, and again after "Discard pending".
 */
object WatchSyncStatus {
    private val mutableOutcome = MutableStateFlow<WatchSyncOutcome?>(null)
    val outcome: StateFlow<WatchSyncOutcome?> = mutableOutcome

    fun publish(outcome: WatchSyncOutcome?) {
        mutableOutcome.value = outcome
    }
}

/**
 * The line under the sync buttons, or null when there is nothing to say. An empty queue after any
 * sync means everything arrived: the phone's confirmation empties it without a new outcome.
 * [lastError] is the stored reason the watch could not upload by itself.
 */
internal fun syncStatusText(outcome: WatchSyncOutcome?, pendingCount: Int, lastError: String?): String? {
    if (pendingCount == 0) return if (outcome != null) "All workouts sent" else null
    val status = when (outcome) {
        WatchSyncOutcome.SYNCING -> return "Syncing…"
        WatchSyncOutcome.HANDED_TO_PHONE -> "Handed to the phone. If it stays here, open FP Client on the phone."
        // With a stored reason the watch did have internet; only the phone was missing.
        WatchSyncOutcome.NO_CONNECTION ->
            if (lastError == null) "No internet and no phone nearby. Will try again." else "No phone nearby. Will try again."
        WatchSyncOutcome.PHONE_HANDOVER_FAILED -> "Could not hand it to the phone. Will try again."
        WatchSyncOutcome.SENT, null -> null
    }
    return listOfNotNull(lastError, status).joinToString("\n").ifBlank { null }
}
