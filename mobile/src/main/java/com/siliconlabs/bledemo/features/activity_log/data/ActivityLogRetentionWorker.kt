package com.siliconlabs.bledemo.features.activity_log.data

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.hilt.android.EntryPointAccessors
import timber.log.Timber

/**
 * Deletes archived Activity Log sessions older than [ActivityLogRetention.RETENTION_DAYS].
 * Does not touch live demo logs.
 */
class ActivityLogRetentionWorker(
    appContext: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {
    override suspend fun doWork(): Result =
        try {
            val repository =
                EntryPointAccessors
                    .fromApplication(
                        applicationContext,
                        ActivityLogRetentionEntryPoint::class.java,
                    ).activityLogRepository()

            val deleted = repository.pruneArchivedSessionsOlderThan()
            Timber.d(
                "ActivityLog retention: pruned %d archived session(s); window = %s",
                deleted,
                ActivityLogRetention.retentionLabel(),
            )
            Result.success()
        } catch (e: Exception) {
            Timber.e(e, "ActivityLog retention prune failed")
            Result.retry()
        }
}
