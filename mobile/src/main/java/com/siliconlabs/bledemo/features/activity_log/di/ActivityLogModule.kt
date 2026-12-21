package com.siliconlabs.bledemo.features.activity_log.di

import android.content.Context
import androidx.room.Room
import com.siliconlabs.bledemo.features.activity_log.data.local.ActivityLogArchiveDao
import com.siliconlabs.bledemo.features.activity_log.data.local.ActivityLogDatabase
import com.siliconlabs.bledemo.features.activity_log.data.local.ActivityLogDatabaseMigrations
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@InstallIn(SingletonComponent::class)
@Module
object ActivityLogModule {
    @Provides
    @Singleton
    fun provideActivityLogDatabase(
        @ApplicationContext context: Context,
    ): ActivityLogDatabase =
        Room
            .databaseBuilder(
                context,
                ActivityLogDatabase::class.java,
                "activity_log.db",
            ).addMigrations(
                ActivityLogDatabaseMigrations.MIGRATION_1_2,
                ActivityLogDatabaseMigrations.MIGRATION_2_3,
                ActivityLogDatabaseMigrations.MIGRATION_3_4,
            ).build()

    @Provides
    fun provideActivityLogArchiveDao(database: ActivityLogDatabase): ActivityLogArchiveDao = database.activityLogArchiveDao()
}
