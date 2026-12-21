package com.siliconlabs.bledemo.features.demo.cbap.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update

@Dao
interface CertificateDao {
    @Query("SELECT * FROM certificates ORDER BY timestamp DESC")
    suspend fun getAll(): List<CertificateEntity>

    @Query("SELECT COUNT(1) FROM certificates WHERE uri = :uri")
    suspend fun countByUri(uri: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: CertificateEntity): Long

    @Update
    suspend fun update(entity: CertificateEntity)

    @Query("DELETE FROM certificates WHERE uri = :uri")
    suspend fun deleteByUri(uri: String)

    @Query("DELETE FROM certificates")
    suspend fun deleteAll()

    @Query("UPDATE certificates SET isDefault = 0 WHERE type = :type")
    suspend fun clearDefaultForType(type: String)

    @Query("UPDATE certificates SET isDefault = 1 WHERE uri = :uri")
    suspend fun setDefaultByUri(uri: String)

    @Query("SELECT * FROM certificates WHERE isDefault = 1 AND type = :type LIMIT 1")
    suspend fun getDefault(type: String): CertificateEntity?
}

