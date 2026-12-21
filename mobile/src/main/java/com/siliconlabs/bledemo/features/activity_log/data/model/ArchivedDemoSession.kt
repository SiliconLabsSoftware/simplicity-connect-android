package com.siliconlabs.bledemo.features.activity_log.data.model

data class ArchivedDemoSession(
    val id: String,
    val demoType: String,
    val demoName: String,
    val deviceName: String,
    val deviceAddress: String,
    val startedAt: Long,
    val endedAt: Long,
    val endReason: String,
    val entries: List<ActivityLogEntry>,
    val customName: String? = null,
)
