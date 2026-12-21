package com.siliconlabs.bledemo.features.activity_log.data.model

data class SessionIndexEntry(
    val id: String,
    val demoType: String,
    val demoName: String,
    val deviceName: String,
    val startedAt: Long,
    val endedAt: Long,
    val endReason: String,
    val eventCount: Int,
    val customName: String? = null,
    val isActive: Boolean = false,
)
