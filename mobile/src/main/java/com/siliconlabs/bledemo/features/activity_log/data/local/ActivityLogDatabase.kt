package com.siliconlabs.bledemo.features.activity_log.data.local

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [ArchivedSessionEntity::class, ArchivedLogEntryEntity::class],
    version = 4,
    exportSchema = true,
)
abstract class ActivityLogDatabase : RoomDatabase() {
    abstract fun activityLogArchiveDao(): ActivityLogArchiveDao
}
