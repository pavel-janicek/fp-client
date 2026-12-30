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
import androidx.work.workDataOf
import com.fpclient.android.FitPubApplication
import com.fpclient.android.garmin.GarminConnectSync
import com.fpclient.android.garmin.GarminNotifications
import com.fpclient.android.garmin.RelayBrand
import java.util.concurrent.TimeUnit

/**
 * Moves Suunto workouts from the relay to FitPub (FP Client 4.6.0), like
 * [com.fpclient.android.garmin.GarminConnectWorker]: every 15 minutes while a Suunto mailbox
 * exists, and right away after linking, "Sync now" or the relay's ntfy wake-up (instant delivery).
 *
 * Without instant delivery, a periodic check that finds nothing looks once more two minutes later
 * (4.6.1): the phone waking up lets the Suunto app upload a workout and this check run at the same
 * moment, so the check can miss the workout by a fraction of a second (seen 2026-12-30).
 */
class SuuntoWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val container = FitPubApplication.container(applicationContext)
        val outcome = container.suuntoSync.sync { text, activityId ->
            GarminNotifications.postImported(applicationContext, text, activityId, RelayBrand.SUUNTO)
            container.activitiesVersion.value += 1
        }
        val instant = container.pushSubscriptionStore.subscription.value?.instantEnabled == true
        if (needsFollowUp(outcome, oneTime = inputData.getBoolean(KEY_ONE_TIME, false), instant)) {
            enqueueFollowUp(applicationContext)
        }
        return if (outcome == GarminConnectSync.Outcome.RETRY) Result.retry() else Result.success()
    }

    companion object {
        private const val ONE_TIME_WORK = "fitpub_suunto_now"
        private const val PERIODIC_WORK = "fitpub_suunto_periodic"
        private const val FOLLOW_UP_WORK = "fitpub_suunto_follow_up"
        private const val FOLLOW_UP_DELAY_MINUTES = 2L

        /**
         * Marks every one-time run. The periodic request carries no mark, so the ones scheduled
         * before 4.6.1 (kept by KEEP) get the follow-up as well.
         */
        private const val KEY_ONE_TIME = "one_time"
        private val connected = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        /** Only an empty periodic check is repeated, never a one-time run, so follow-ups cannot chain. */
        internal fun needsFollowUp(
            outcome: GarminConnectSync.Outcome,
            oneTime: Boolean,
            instantDelivery: Boolean,
        ): Boolean = outcome == GarminConnectSync.Outcome.EMPTY && !oneTime && !instantDelivery

        private fun enqueueFollowUp(context: Context) {
            val request = OneTimeWorkRequestBuilder<SuuntoWorker>()
                .setInputData(workDataOf(KEY_ONE_TIME to true))
                .setInitialDelay(FOLLOW_UP_DELAY_MINUTES, TimeUnit.MINUTES)
                .setConstraints(connected)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(FOLLOW_UP_WORK, ExistingWorkPolicy.REPLACE, request)
        }

        fun enqueue(context: Context) {
            val request = OneTimeWorkRequestBuilder<SuuntoWorker>()
                .setInputData(workDataOf(KEY_ONE_TIME to true))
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
