package com.siliconlabs.bledemo.features.activity_log.data

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import timber.log.Timber
import java.util.concurrent.TimeUnit

object ActivityLogRetentionScheduler {
    /**
     * Schedules a unique daily prune of archived Activity Log sessions.
     * Safe to call on every app start ([ExistingPeriodicWorkPolicy.UPDATE] replaces any
     * prior debug short-interval schedule from QA builds).
     */
    fun schedule(context: Context) {
        val workManager = WorkManager.getInstance(context.applicationContext)

        // Cancel one-shot debug work if a previous QA build enqueued it.
        workManager.cancelUniqueWork("activity_log_retention_prune_debug_oneshot")

        val constraints =
            Constraints
                .Builder()
                .setRequiresBatteryNotLow(true)
                .build()

        val request =
            PeriodicWorkRequestBuilder<ActivityLogRetentionWorker>(
                1,
                TimeUnit.DAYS,
            ).setConstraints(constraints)
                .addTag(ActivityLogRetention.WORK_NAME)
                .build()

        workManager.enqueueUniquePeriodicWork(
            ActivityLogRetention.WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request,
        )
        Timber.d(
            "ActivityLog retention: scheduled daily work '%s' (%s)",
            ActivityLogRetention.WORK_NAME,
            ActivityLogRetention.retentionLabel(),
        )
    }
}
