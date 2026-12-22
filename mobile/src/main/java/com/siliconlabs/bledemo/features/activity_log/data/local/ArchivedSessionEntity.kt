package com.siliconlabs.bledemo.features.activity_log.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "archived_sessions")
data class ArchivedSessionEntity(
    @PrimaryKey val id: String,
    val demoType: String,
    val demoName: String,
    val deviceName: String,
    val deviceAddress: String,
    val startedAt: Long,
    val endedAt: Long,
    val endReason: String,
    val customName: String? = null,
)
