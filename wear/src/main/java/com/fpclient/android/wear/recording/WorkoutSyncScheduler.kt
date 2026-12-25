package com.fpclient.android.wear.recording

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.withContext

object WorkoutSyncScheduler {
    private const val ONE_TIME_WORK = "fitpub_watch_workout_sync_now"
    private const val PERIODIC_WORK = "fitpub_watch_workout_sync_retry"

    fun enqueue(context: Context) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            ONE_TIME_WORK,
            ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<WatchWorkoutSyncWorker>().build(),
        )
    }

    /**
     * "Sync pending now": retries every queued workout at once. [enqueue] keeps an existing run,
     * and one waiting out its retry backoff (up to hours) would swallow the tap, so a waiting run
     * is replaced. A run already uploading is left alone: cancelling it mid-upload could send the
     * workout twice.
     */
    suspend fun syncNow(context: Context) = withContext(Dispatchers.IO) {
        WatchSyncStatus.publish(WatchSyncOutcome.SYNCING)
        val workManager = WorkManager.getInstance(context)
        val running = workManager.getWorkInfosForUniqueWork(ONE_TIME_WORK).await()
            .any { it.state == WorkInfo.State.RUNNING }
        if (running) return@withContext
        WatchWorkoutSyncStore(context).resetRelayFlags()
        workManager.enqueueUniqueWork(
            ONE_TIME_WORK,
            ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<WatchWorkoutSyncWorker>().build(),
        )
    }

    fun schedulePeriodic(context: Context) {
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            PERIODIC_WORK,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<WatchWorkoutSyncWorker>(15, TimeUnit.MINUTES).build(),
        )
    }
}