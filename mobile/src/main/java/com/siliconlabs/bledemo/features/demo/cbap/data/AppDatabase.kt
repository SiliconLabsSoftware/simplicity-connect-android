package com.siliconlabs.bledemo.features.demo.cbap.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

// Room database for storing certificate entities
@Database(entities = [CertificateEntity::class], version = 3, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    // DAO for certificate operations
    abstract fun certificateDao(): CertificateDao

    companion object {
        @Volatile private var INSTANCE: AppDatabase? = null

        // Get singleton instance of AppDatabase
        fun get(context: Context): AppDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room
                    .databaseBuilder(
                        context.applicationContext,
                        AppDatabase::class.java,
                        "cbapdemo.db",
                    )
                    // ROOT/APP schema is not mappable 1:1 to FACTORY/BATCH/DEVICE
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { INSTANCE = it }
            }
    }
}
