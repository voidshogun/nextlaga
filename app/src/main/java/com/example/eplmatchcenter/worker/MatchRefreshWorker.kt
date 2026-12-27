package com.example.eplmatchcenter.worker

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
import com.example.eplmatchcenter.di.ServiceLocator
import com.example.eplmatchcenter.widget.EplWidgetUpdater
import java.util.concurrent.TimeUnit

/**
 * Background data refresh.
 *
 *  - Periodic work every 15 minutes (the minimum Android allows) with a
 *    network constraint and exponential backoff. Android may defer the exact
 *    execution time to save battery — the widget always shows the true
 *    "last updated" timestamp in WIB rather than promising a schedule.
 *  - A one-time request is used for manual refreshes (widget button, app
 *    launch) and replaces any queued duplicate.
 *
 * After every refresh attempt the widget is re-rendered with the freshest
 * cached data (success or failure), so the home screen never lies.
 */
class MatchRefreshWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        ServiceLocator.init(applicationContext)
        return try {
            val outcome = ServiceLocator.useCases.refresh(force = false)
            EplWidgetUpdater.updateAll(applicationContext)
            if (outcome.success) Result.success() else Result.retry()
        } catch (e: Exception) {
            EplWidgetUpdater.updateAll(applicationContext)
            Result.retry()
        }
    }

    companion object {
        private const val PERIODIC_WORK_NAME = "epl_periodic_refresh"
        private const val ONE_TIME_WORK_NAME = "epl_one_time_refresh"
        private const val REFRESH_INTERVAL_MINUTES = 15L

        /** Enqueue the periodic refresh (idempotent — KEEP policy). */
        fun ensureScheduled(context: Context) {
            val request = PeriodicWorkRequestBuilder<MatchRefreshWorker>(
                REFRESH_INTERVAL_MINUTES, TimeUnit.MINUTES,
            )
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build(),
                )
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }

        /** One-off refresh, e.g. manual refresh from the app or widget. */
        fun enqueueOneTime(context: Context) {
            val request = OneTimeWorkRequestBuilder<MatchRefreshWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build(),
                )
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                ONE_TIME_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request,
            )
        }
    }
}
