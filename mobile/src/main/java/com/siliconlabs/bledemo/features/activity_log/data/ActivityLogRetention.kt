package com.siliconlabs.bledemo.features.activity_log.data

/**
 * Retention policy for **archived** Activity Log sessions only.
 * Live / in-memory demo logs are never pruned by this policy.
 */
object ActivityLogRetention {
    const val RETENTION_DAYS: Int = 10
    const val DAY_IN_MS: Long = 24L * 60L * 60L * 1000L

    const val WORK_NAME: String = "activity_log_retention_prune"

    fun retentionDurationMs(): Long = RETENTION_DAYS * DAY_IN_MS

    fun retentionLabel(): String = "$RETENTION_DAYS days"
}
