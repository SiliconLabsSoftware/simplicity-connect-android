package com.siliconlabs.bledemo.features.demo.esl_demo.model

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.math.floor
import kotlin.math.max

/**
 * Mirrors iOS [SILESLImageOptimizer]: downscale by max long edge and JPEG-compress for ESL upload.
 */
object EslImageOptimizer {
    const val MAX_LONG_EDGE = 640
    private const val JPEG_QUALITY = 75

    data class OptimizationInfo(
        val originalWidth: Int,
        val originalHeight: Int,
        val originalSizeKb: Double,
        val optimizedWidth: Int,
        val optimizedHeight: Int,
        val approximateOptimizedSizeKb: Double,
        val needsOptimization: Boolean,
    )

    fun info(
        context: Context,
        uri: Uri,
    ): OptimizationInfo? {
        val originalBytes = readBytes(context, uri) ?: return null
        val bounds = decodeBounds(originalBytes) ?: return null
        val originalWidth = bounds.first
        val originalHeight = bounds.second
        val originalSizeKb = originalBytes.size / 1024.0
        val longEdge = max(originalWidth, originalHeight)
        val needsOptimization = longEdge > MAX_LONG_EDGE
        val target = targetPixelSize(originalWidth, originalHeight)
        val approximateOptimizedSizeKb =
            if (needsOptimization) {
                createOptimizedJpegBytes(originalBytes)?.size?.div(1024.0) ?: originalSizeKb
            } else {
                originalSizeKb
            }
        return OptimizationInfo(
            originalWidth = originalWidth,
            originalHeight = originalHeight,
            originalSizeKb = originalSizeKb,
            optimizedWidth = target.first,
            optimizedHeight = target.second,
            approximateOptimizedSizeKb = approximateOptimizedSizeKb,
            needsOptimization = needsOptimization,
        )
    }

    /**
     * Writes an optimized JPEG into cache and returns its [Uri], or null if optimization failed.
     */
    fun writeOptimizedVariant(
        context: Context,
        sourceUri: Uri,
    ): Uri? {
        val originalBytes = readBytes(context, sourceUri) ?: return null
        val optimizedBytes = createOptimizedJpegBytes(originalBytes) ?: return null
        val outFile = File(context.cacheDir, "esl_opt_${System.currentTimeMillis()}.jpg")
        FileOutputStream(outFile).use { it.write(optimizedBytes) }
        return Uri.fromFile(outFile)
    }

    fun createOptimizedJpegBytes(originalBytes: ByteArray): ByteArray? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(originalBytes, 0, originalBytes.size, options)
        val originalWidth = options.outWidth
        val originalHeight = options.outHeight
        if (originalWidth <= 0 || originalHeight <= 0) return null

        val (targetWidth, targetHeight) = targetPixelSize(originalWidth, originalHeight)
        val sampleSize = calculateInSampleSize(originalWidth, originalHeight, targetWidth, targetHeight)
        val decodeOptions = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val decoded =
            BitmapFactory.decodeByteArray(
                originalBytes,
                0,
                originalBytes.size,
                decodeOptions,
            ) ?: return null

        val scaled =
            if (decoded.width != targetWidth || decoded.height != targetHeight) {
                Bitmap.createScaledBitmap(decoded, targetWidth, targetHeight, true).also {
                    if (it !== decoded) decoded.recycle()
                }
            } else {
                decoded
            }

        return try {
            ByteArrayOutputStream().use { stream ->
                scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, stream)
                stream.toByteArray()
            }
        } finally {
            scaled.recycle()
        }
    }

    fun targetPixelSize(
        pixelWidth: Int,
        pixelHeight: Int,
    ): Pair<Int, Int> {
        val longEdge = max(pixelWidth, pixelHeight).toFloat()
        if (longEdge <= MAX_LONG_EDGE) {
            return pixelWidth to pixelHeight
        }
        val scale = MAX_LONG_EDGE / longEdge
        return floor(pixelWidth * scale).toInt().coerceAtLeast(1) to
            floor(pixelHeight * scale).toInt().coerceAtLeast(1)
    }

    private fun calculateInSampleSize(
        width: Int,
        height: Int,
        reqWidth: Int,
        reqHeight: Int,
    ): Int {
        var inSampleSize = 1
        if (height > reqHeight || width > reqWidth) {
            var halfHeight = height / 2
            var halfWidth = width / 2
            while ((halfHeight / inSampleSize) >= reqHeight && (halfWidth / inSampleSize) >= reqWidth) {
                inSampleSize *= 2
            }
        }
        return inSampleSize.coerceAtLeast(1)
    }

    private fun decodeBounds(bytes: ByteArray): Pair<Int, Int>? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        if (options.outWidth <= 0 || options.outHeight <= 0) return null
        return options.outWidth to options.outHeight
    }

    private fun readBytes(
        context: Context,
        uri: Uri,
    ): ByteArray? =
        try {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        } catch (_: Exception) {
            null
        }
}
