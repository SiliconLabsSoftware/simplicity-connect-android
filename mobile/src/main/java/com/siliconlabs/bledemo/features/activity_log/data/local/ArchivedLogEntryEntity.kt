package com.siliconlabs.bledemo.features.activity_log.data.local



import androidx.room.Entity

import androidx.room.ForeignKey

import androidx.room.Index

import androidx.room.PrimaryKey



@Entity(

    tableName = "archived_log_entries",

    foreignKeys = [

        ForeignKey(

            entity = ArchivedSessionEntity::class,

            parentColumns = ["id"],

            childColumns = ["sessionId"],

            onDelete = ForeignKey.CASCADE,

        ),

    ],

    indices = [Index("sessionId")],

)

data class ArchivedLogEntryEntity(

    @PrimaryKey(autoGenerate = true) val rowId: Long = 0,

    val sessionId: String,

    val position: Int,

    val time: String,

    val info: String,

    val summary: String? = null,

    val isContextNote: Boolean = false,

)

