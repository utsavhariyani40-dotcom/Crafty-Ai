package com.example.data.local

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

object ChatImageStore {
    private const val DIR_NAME = "chat_images"
    private const val MAX_STORED_DIMENSION_PX = 1024
    private const val MAX_PREVIEW_DIMENSION_PX = 480
    private const val JPEG_QUALITY = 76

    private fun imageDir(context: Context): File {
        return File(context.applicationContext.filesDir, DIR_NAME).apply {
            if (!exists()) mkdirs()
        }
    }

    suspend fun saveCompressedImage(context: Context, sourceUri: Uri): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val appContext = context.applicationContext
                val decoded = decodeSampledBitmapFromUri(
                    context = appContext,
                    uri = sourceUri,
                    maxDimensionPx = MAX_STORED_DIMENSION_PX
                ) ?: error("Could not read the selected photo.")

                val rotated = applyExifRotationIfNeeded(appContext, sourceUri, decoded)
                val scaled = scaleDownIfNeeded(rotated, MAX_STORED_DIMENSION_PX)

                val outFile = File(imageDir(appContext), "${UUID.randomUUID()}.jpg")
                FileOutputStream(outFile).use { stream ->
                    if (!scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, stream)) {
                        error("Failed to compress the selected photo.")
                    }
                }
                if (!scaled.isRecycled) {
                    scaled.recycle()
                }
                outFile.absolutePath
            }
        }

    suspend fun loadPreviewBitmap(context: Context, sourceUri: Uri): Bitmap? =
        withContext(Dispatchers.IO) {
            runCatching {
                val appContext = context.applicationContext
                val decoded = decodeSampledBitmapFromUri(
                    context = appContext,
                    uri = sourceUri,
                    maxDimensionPx = MAX_PREVIEW_DIMENSION_PX
                ) ?: return@runCatching null
                val rotated = applyExifRotationIfNeeded(appContext, sourceUri, decoded)
                scaleDownIfNeeded(rotated, MAX_PREVIEW_DIMENSION_PX)
            }.getOrNull()
        }

    suspend fun loadBitmapFromPath(path: String, maxDimensionPx: Int = MAX_STORED_DIMENSION_PX): Bitmap? =
        withContext(Dispatchers.IO) {
            runCatching {
                val file = File(path)
                if (!file.exists()) return@runCatching null

                val bounds = BitmapFactory.Options().apply {
                    inJustDecodeBounds = true
                }
                BitmapFactory.decodeFile(file.absolutePath, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null

                val options = BitmapFactory.Options().apply {
                    inSampleSize = calculateInSampleSize(
                        width = bounds.outWidth,
                        height = bounds.outHeight,
                        maxDimensionPx = maxDimensionPx
                    )
                }
                BitmapFactory.decodeFile(file.absolutePath, options)
            }.getOrNull()
        }

    suspend fun deleteAllImages(context: Context) = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(context.applicationContext.filesDir, DIR_NAME)
            if (dir.exists()) {
                dir.listFiles()?.forEach { it.delete() }
            }
        }
        Unit
    }

    private fun decodeSampledBitmapFromUri(
        context: Context,
        uri: Uri,
        maxDimensionPx: Int
    ): Bitmap? {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }
        resolver.openInputStream(uri)?.use { input ->
            BitmapFactory.decodeStream(input, null, bounds)
        } ?: return null

        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = calculateInSampleSize(
                width = bounds.outWidth,
                height = bounds.outHeight,
                maxDimensionPx = maxDimensionPx
            )
        }
        return resolver.openInputStream(uri)?.use { input ->
            BitmapFactory.decodeStream(input, null, decodeOptions)
        }
    }

    private fun applyExifRotationIfNeeded(
        context: Context,
        uri: Uri,
        bitmap: Bitmap
    ): Bitmap {
        val orientation = runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val rotationDegrees = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        if (rotationDegrees == 0f) return bitmap

        val matrix = Matrix().apply { postRotate(rotationDegrees) }
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (rotated !== bitmap) {
            bitmap.recycle()
        }
        return rotated
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxDimensionPx: Int): Bitmap {
        val largestSide = max(bitmap.width, bitmap.height)
        if (largestSide <= maxDimensionPx) return bitmap

        val ratio = maxDimensionPx.toFloat() / largestSide.toFloat()
        val targetWidth = (bitmap.width * ratio).roundToInt().coerceAtLeast(1)
        val targetHeight = (bitmap.height * ratio).roundToInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(bitmap, targetWidth, targetHeight, true)
        if (scaled !== bitmap) {
            bitmap.recycle()
        }
        return scaled
    }

    private fun calculateInSampleSize(
        width: Int,
        height: Int,
        maxDimensionPx: Int
    ): Int {
        var inSampleSize = 1
        var halfW = width
        var halfH = height
        while (max(halfW, halfH) > maxDimensionPx * 2) {
            halfW /= 2
            halfH /= 2
            inSampleSize *= 2
        }
        return inSampleSize
    }
}
