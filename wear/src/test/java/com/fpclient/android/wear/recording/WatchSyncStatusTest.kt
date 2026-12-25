package com.fpclient.android.wear.recording

import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchSyncStatusTest {
    @Test
    fun emptyQueueAfterASyncMeansEverythingWasSent() {
        // The phone's confirmation empties the queue without publishing a new outcome.
        assertEquals("All workouts sent", syncStatusText(WatchSyncOutcome.HANDED_TO_PHONE, 0, null))
        assertNull(syncStatusText(null, 0, null))
    }

    @Test
    fun waitingWorkoutShowsWhyItIsStillHere() {
        assertEquals("Syncing…", syncStatusText(WatchSyncOutcome.SYNCING, 1, "Server not reachable"))
        val handedOver = syncStatusText(WatchSyncOutcome.HANDED_TO_PHONE, 1, "Server refused the upload (400)")!!
        assertTrue(handedOver.startsWith("Server refused the upload (400)\nHanded to the phone"))
        assertEquals(
            "No internet and no phone nearby. Will try again.",
            syncStatusText(WatchSyncOutcome.NO_CONNECTION, 1, null),
        )
        assertEquals(
            "Server not reachable\nNo phone nearby. Will try again.",
            syncStatusText(WatchSyncOutcome.NO_CONNECTION, 1, "Server not reachable"),
        )
        // Settings opened after a restart: no outcome yet, but the stored reason is known.
        assertEquals("Server not reachable", syncStatusText(null, 1, "Server not reachable"))
        assertNull(syncStatusText(null, 1, null))
    }

    @Test
    fun liveWorkoutUpdatesKeepThePendingCount() {
        WorkoutRecordingBus.publishPendingCount(2)
        WorkoutRecordingBus.publish(WorkoutRecordingSnapshot(steps = 5))
        assertEquals(2, WorkoutRecordingBus.state.value.pendingSyncCount)
        assertEquals(5, WorkoutRecordingBus.state.value.steps)
        WorkoutRecordingBus.publishPendingCount(0)
        assertEquals(0, WorkoutRecordingBus.state.value.pendingSyncCount)
    }

    @Test
    fun onlyAWorkoutUnderTenSecondsIsDropped() {
        val session = WorkoutSessionTransitions.start(1_000_000L, nowElapsedRealtimeMs = 50_000L)
        assertTrue(session.isTooShortToKeep(nowElapsedRealtimeMs = 51_800L, nowEpochMs = 1_001_800L))
        assertFalse(session.isTooShortToKeep(nowElapsedRealtimeMs = 60_000L, nowEpochMs = 1_010_000L))
        // The wall clock stepped back during a one-minute workout: still kept.
        assertFalse(session.isTooShortToKeep(nowElapsedRealtimeMs = 110_000L, nowEpochMs = 990_000L))
    }

    @Test
    fun deletedTrackIsGone() {
        val store = WorkoutTrackStore(Files.createTempDirectory("track").toFile())
        store.append(7L, WorkoutTrackEvent(1L, boundary = "START"))
        store.delete(7L)
        assertTrue(store.readEvents(7L).isEmpty())
    }
}
