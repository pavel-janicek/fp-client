package com.fpclient.android.suunto

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.fpclient.android.FitPubApplication
import com.fpclient.android.garmin.GarminConnectSync
import com.fpclient.android.garmin.GarminNotifications
import com.fpclient.android.garmin.RelayBrand
import java.util.concurrent.TimeUnit

/**
 * Moves Suunto workouts from the relay to FitPub (FP Client 4.6.0), like
 * [com.fpclient.android.garmin.GarminConnectWorker]: every 15 minutes while a Suunto mailbox
 * exists, and right away after linking or "Sync now". The relay has no ntfy wake-up for Suunto
 * yet, so the periodic check is the only trigger besides those.
 */
class SuuntoWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val container = FitPubApplication.container(applicationContext)
        val outcome = container.suuntoSync.sync { text, activityId ->
            GarminNotifications.postImported(applicationContext, text, activityId, RelayBrand.SUUNTO)
            container.activitiesVersion.value += 1
        }
        return if (outcome == GarminConnectSync.Outcome.RETRY) Result.retry() else Result.success()
    }

    companion object {
        private const val ONE_TIME_WORK = "fitpub_suunto_now"
        private const val PERIODIC_WORK = "fitpub_suunto_periodic"
        private val connected = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        fun enqueue(context: Context) {
            val request = OneTimeWorkRequestBuilder<SuuntoWorker>()
                .setConstraints(connected)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(ONE_TIME_WORK, ExistingWorkPolicy.REPLACE, request)
        }

        /** Runs every 15 minutes while this phone has a Suunto mailbox; cancelled otherwise. */
        fun schedulePeriodic(context: Context) {
            val manager = WorkManager.getInstance(context)
            if (FitPubApplication.container(context).suuntoStore.mailbox.value == null) {
                manager.cancelUniqueWork(PERIODIC_WORK)
                return
            }
            val request = PeriodicWorkRequestBuilder<SuuntoWorker>(15, TimeUnit.MINUTES)
                .setConstraints(connected)
                .build()
            manager.enqueueUniquePeriodicWork(PERIODIC_WORK, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
