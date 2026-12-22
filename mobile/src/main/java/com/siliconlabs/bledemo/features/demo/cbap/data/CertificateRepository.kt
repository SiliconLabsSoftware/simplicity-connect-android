package com.siliconlabs.bledemo.features.demo.cbap.data

import android.content.ContentResolver
import android.net.Uri
import timber.log.Timber

// Repository for managing certificate entities in the database
class CertificateRepository(
    private val dao: CertificateDao,
    private val contentResolver: ContentResolver,
) {
    // Load all certificates from the database
    suspend fun loadAll(): List<CertificateEntity> {
        val items = dao.getAll()
        Timber.d("[Repo] loadAll: count=%d", items.size)
        items.forEach { e ->
            Timber.d("[Repo] row: type=%s uri=%s name=%s isDefault=%s ts=%d", e.type, e.uri, e.name, e.isDefault, e.timestamp)
        }
        return items
    }

    // Add a new certificate to the database
    suspend fun add(
        type: String,
        uri: Uri,
        name: String,
        sizeBytes: Long?,
        isDefault: Boolean,
        fromAssets: Boolean = false,
    ) {
        // Skip if already exists
        if (dao.countByUri(uri.toString()) > 0) {
            Timber.d("[Repo] add skipped: duplicate uri=%s", uri)
            return
        }
        // Persist URI permission so it's readable after restart
        runCatching {
            contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }.getOrElse { /* ignore if already granted */ }
        val entity =
            CertificateEntity(
                type = type,
                uri = uri.toString(),
                name = name,
                sizeBytes = sizeBytes,
                isDefault = isDefault,
                fromAssets = fromAssets,
                timestamp = System.currentTimeMillis(),
            )
        val id = dao.insert(entity)
        Timber.d(
            "[Repo] add inserted id=%d type=%s uri=%s name=%s default=%s fromAssets=%s",
            id,
            type,
            entity.uri,
            name,
            isDefault,
            fromAssets,
        )
        if (isDefault) {
            dao.clearDefaultForType(type)
            dao.setDefaultByUri(entity.uri)
            Timber.d("[Repo] setDefault after insert type=%s uri=%s", type, entity.uri)
        }
    }

    // Remove a certificate by its URI
    suspend fun removeByUri(uri: Uri) {
        runCatching {
            contentResolver.releasePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }.getOrElse { /* ignore */ }
        dao.deleteByUri(uri.toString())
    }

    // Set a certificate as default for a given type
    suspend fun setDefault(
        type: String,
        uri: Uri,
    ) {
        dao.clearDefaultForType(type)
        dao.setDefaultByUri(uri.toString())
        Timber.d("[Repo] setDefault type=%s uri=%s", type, uri)
    }

    // Get the default certificate for a given type
    suspend fun getDefault(type: String): CertificateEntity? = dao.getDefault(type)

    // Remove all certificates from the database
    suspend fun clearAll() {
        dao.deleteAll()
        Timber.d("[Repo] clearAll: deleted all rows")
    }
}
