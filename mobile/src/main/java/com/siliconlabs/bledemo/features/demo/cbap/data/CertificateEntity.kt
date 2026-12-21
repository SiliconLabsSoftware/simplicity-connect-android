package com.siliconlabs.bledemo.features.demo.cbap.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

// Entity representing a certificate stored in the database
@Entity(
    tableName = "certificates",
    indices = [Index(value = ["uri"], unique = true)],
)
data class CertificateEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, // Unique ID (auto-generated)
    val type: String, // Certificate type: "ROOT" or "APP"
    val uri: String, // URI to certificate file
    val name: String, // Display name
    val sizeBytes: Long?, // File size in bytes
    val isDefault: Boolean, // Is this the default certificate?
    val fromAssets: Boolean = false, // Seeded from app assets — never deletable
    val timestamp: Long, // Last update timestamp
)
