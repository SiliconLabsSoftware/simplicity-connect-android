package com.siliconlabs.bledemo.features.activity_log.data

import android.content.ContentValues
import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import java.io.IOException

object ActivityLogFileExporter {
    fun exportTextToDownloads(
        context: Context,
        fileName: String,
        content: String,
    ): Result<String> {
        if (content.isBlank()) {
            return Result.failure(IllegalArgumentException("empty content"))
        }
        val sanitizedName = sanitizeFileName(fileName)
        return try {
            val resolver = context.contentResolver
            val contentValues =
                ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, sanitizedName)
                    put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
            val uri =
                resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, contentValues)
                    ?: return Result.failure(IOException("Failed to create file in Downloads"))
            resolver.openOutputStream(uri)?.bufferedWriter()?.use { writer ->
                writer.write(content)
            } ?: return Result.failure(IOException("Failed to open output stream"))
            Result.success(sanitizedName)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun sanitizeFileName(raw: String): String {
        val base = raw.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifBlank { "activity_log" }
        return if (base.endsWith(".txt", ignoreCase = true)) base else "${base}_activity_log.txt"
    }
}
