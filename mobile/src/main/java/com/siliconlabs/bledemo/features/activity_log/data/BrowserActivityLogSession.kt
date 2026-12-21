package com.siliconlabs.bledemo.features.activity_log.data

data class BrowserActivityLogSession(
    val sessionId: String,
    val deviceAddress: String,
    val deviceName: String,
    val demoName: String,
    val startedAt: Long,
    var customName: String? = null,
)
