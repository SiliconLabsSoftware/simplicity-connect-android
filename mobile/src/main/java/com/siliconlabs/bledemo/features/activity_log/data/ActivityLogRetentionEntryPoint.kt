package com.siliconlabs.bledemo.features.activity_log.data

import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@EntryPoint
@InstallIn(SingletonComponent::class)
interface ActivityLogRetentionEntryPoint {
    fun activityLogRepository(): ActivityLogRepository
}
