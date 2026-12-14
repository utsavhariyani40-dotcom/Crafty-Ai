package com.example.data.local

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

private const val TAG = "ChatImageStore"

object ChatImageStore {
    private const val DIR_NAME = "chat_images"
    private const val MAX_STORED_DIMENSION_PX = 1024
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
                val decodedBitmap = decodeUriToScaledBitmap(appContext, sourceUri, MAX_STORED_DIMENSION_PX)
                    ?: error("Could not read the selected photo.")

                val finalBitmap = scaleDownIfNeeded(decodedBitmap, MAX_STORED_DIMENSION_PX)
                val outFile = File(imageDir(appContext), "${UUID.randomUUID()}.jpg")
                FileOutputStream(outFile).use { stream ->
                    if (!finalBitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, stream)) {
                        error("Failed to compress the selected photo.")
                    }
                }
                if (!finalBitmap.isRecycled) {
                    finalBitmap.recycle()
                }
                outFile.absolutePath
            }
        }

    suspend fun loadBitmapFromPath(
        path: String,
        maxDimensionPx: Int = MAX_STORED_DIMENSION_PX
    ): Bitmap? = withContext(Dispatchers.IO) {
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

    suspend fun readImageBytes(path: String): ByteArray? = withContext(Dispatchers.IO) {
        runCatching {
            val file = File(path)
            if (file.exists() && file.length() > 0L) file.readBytes() else null
        }.getOrNull()
    }

    suspend fun deleteImageFile(path: String?) = withContext(Dispatchers.IO) {
        if (path.isNullOrBlank()) return@withContext
        runCatching {
            val file = File(path)
            if (file.exists()) {
                file.delete()
            }
        }
        Unit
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

    private fun decodeUriToScaledBitmap(
        context: Context,
        uri: Uri,
        maxDimensionPx: Int
    ): Bitmap? {
        // 1. Prefer ImageDecoder on Android 9+ (handles Photo Picker, HEIC, WEBP, and EXIF rotation)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val imageDecoderResult = runCatching {
                val source = ImageDecoder.createSource(context.contentResolver, uri)
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val w = info.size.width
                    val h = info.size.height
                    val largest = max(w, h)
                    if (largest > maxDimensionPx && w > 0 && h > 0) {
                        val ratio = maxDimensionPx.toFloat() / largest.toFloat()
                        decoder.setTargetSize(
                            (w * ratio).roundToInt().coerceAtLeast(1),
                            (h * ratio).roundToInt().coerceAtLeast(1)
                        )
                    }
                }
            }.onFailure { err ->
                Log.w(TAG, "ImageDecoder direct URI decode failed for $uri, trying temp file fallback", err)
            }.getOrNull()

            if (imageDecoderResult != null) {
                return imageDecoderResult
            }
        }

        // 2. Fallback: copy content URI to a temporary cache file first, then decode from disk
        val tempFile = File.createTempFile("pick_", ".tmp", context.cacheDir)
        return try {
            val copied = copyUriToFile(context, uri, tempFile)
            if (!copied || tempFile.length() <= 0L) {
                Log.w(TAG, "Could not copy URI stream to temp file: $uri")
                return null
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val fileDecoded = runCatching {
                    val source = ImageDecoder.createSource(tempFile)
                    ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                        val w = info.size.width
                        val h = info.size.height
                        val largest = max(w, h)
                        if (largest > maxDimensionPx && w > 0 && h > 0) {
                            val ratio = maxDimensionPx.toFloat() / largest.toFloat()
                            decoder.setTargetSize(
                                (w * ratio).roundToInt().coerceAtLeast(1),
                                (h * ratio).roundToInt().coerceAtLeast(1)
                            )
                        }
                    }
                }.getOrNull()
                if (fileDecoded != null) {
                    return fileDecoded
                }
            }

            decodeSampledFileWithExif(tempFile, maxDimensionPx)
        } finally {
            runCatching { tempFile.delete() }
        }
    }

    private fun copyUriToFile(context: Context, uri: Uri, destFile: File): Boolean {
        val resolver = context.contentResolver

        val streamCopied = runCatching {
            resolver.openInputStream(uri)?.use { input ->
                FileOutputStream(destFile).use { output ->
                    input.copyTo(output)
                }
                true
            } ?: false
        }.getOrDefault(false)
        if (streamCopied && destFile.length() > 0L) return true

        val afdCopied = runCatching {
            resolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                afd.createInputStream().use { input ->
                    FileOutputStream(destFile).use { output ->
                        input.copyTo(output)
                    }
                }
                true
            } ?: false
        }.getOrDefault(false)
        if (afdCopied && destFile.length() > 0L) return true

        return runCatching {
            resolver.openFileDescriptor(uri, "r")?.use { pfd ->
                ParcelFileDescriptor.AutoCloseInputStream(pfd).use { input ->
                    FileOutputStream(destFile).use { output ->
                        input.copyTo(output)
                    }
                }
                true
            } ?: false
        }.getOrDefault(false)
    }

    private fun decodeSampledFileWithExif(file: File, maxDimensionPx: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = calculateInSampleSize(
                width = bounds.outWidth,
                height = bounds.outHeight,
                maxDimensionPx = maxDimensionPx
            )
        }
        val decoded = BitmapFactory.decodeFile(file.absolutePath, decodeOptions) ?: return null
        return applyExifRotationFromFile(file, decoded)
    }

    private fun applyExifRotationFromFile(file: File, bitmap: Bitmap): Bitmap {
        val orientation = runCatching {
            ExifInterface(file.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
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
