package com.example.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.util.Base64
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.max

data class CompressedImage(
    val base64: String,
    val mime: String = "image/jpeg",
    val byteSize: Int
)

/**
 * Opens picked photos once (preventing "open error" on single-use content URIs),
 * supports HEIC/HEIF/WebP/PNG/JPEG via ImageDecoder on API 28+, and compresses
 * images cleanly for free-tier cloud / Firestore storage.
 */
object MediaCompression {
    private const val MAX_INPUT_BYTES = 25 * 1024 * 1024 // 25 MB safety cap
    private const val MAX_BASE64_CHARS = 420_000
    private val decodeBudgetBytes = (Runtime.getRuntime().maxMemory() / 16L)
        .coerceIn(12L * 1024L * 1024L, 24L * 1024L * 1024L)
        .toInt()
    private val decodeCache = object : LruCache<String, ImageBitmap>(decodeBudgetBytes) {
        override fun sizeOf(key: String, value: ImageBitmap): Int =
            (value.width.toLong() * value.height.toLong() * 4L)
                .coerceAtLeast(1024L)
                .coerceAtMost(Int.MAX_VALUE.toLong())
                .toInt()
    }

    /**
     * Reads the URI content exactly once into memory. Works reliably with Android Photo Picker,
     * Google Photos cloud URIs, Downloads, and third-party galleries that reject stream re-opening.
     */
    fun readUriBytes(context: Context, uri: Uri): ByteArray {
        val resolver = context.contentResolver
        val stream = try {
            resolver.openInputStream(uri)
        } catch (e: SecurityException) {
            throw IllegalStateException("Permission denied while opening photo. Please pick the photo again.", e)
        } catch (e: Exception) {
            throw IllegalStateException("Unable to open the selected photo.", e)
        } ?: throw IllegalStateException("Unable to open the selected photo.")

        return stream.use { input ->
            val baos = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                total += read
                if (total > MAX_INPUT_BYTES) {
                    throw IllegalStateException("Photo file is too large (max 25 MB).")
                }
                baos.write(buf, 0, read)
            }
            val data = baos.toByteArray()
            if (data.isEmpty()) throw IllegalStateException("Selected photo file is empty.")
            data
        }
    }

    /**
     * Decodes a Bitmap from raw bytes with EXIF orientation automatically applied and bounded size.
     * Supports JPEG, PNG, WebP, GIF, and HEIC/HEIF on API 28+ via ImageDecoder.
     */
    fun decodeOrientedBitmap(context: Context, bytes: ByteArray, maxDim: Int): Bitmap {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val decoded = runCatching {
                decodeWithImageDecoder(context, bytes, maxDim)
            }.getOrNull()
            if (decoded != null) return decoded
        }
        return decodeWithBitmapFactory(bytes, maxDim)
    }

    private fun decodeWithImageDecoder(context: Context, bytes: ByteArray, maxDim: Int): Bitmap {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            return decodeWithBitmapFactory(bytes, maxDim)
        }
        val tempFile: File? = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            File.createTempFile("wyze_dec_", ".img", context.cacheDir).apply { writeBytes(bytes) }
        } else {
            null
        }
        return try {
            val source = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                ImageDecoder.createSource(ByteBuffer.wrap(bytes))
            } else {
                ImageDecoder.createSource(tempFile!!)
            }
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.isMutableRequired = false
                val w = info.size.width.coerceAtLeast(1)
                val h = info.size.height.coerceAtLeast(1)
                val largest = max(w, h)
                if (largest > maxDim) {
                    val ratio = maxDim.toFloat() / largest.toFloat()
                    decoder.setTargetSize(
                        (w * ratio).toInt().coerceAtLeast(1),
                        (h * ratio).toInt().coerceAtLeast(1)
                    )
                }
            }
        } finally {
            tempFile?.delete()
        }
    }

    private fun decodeWithBitmapFactory(bytes: ByteArray, maxDim: Int): Bitmap {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, boundsOpts)
        if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) {
            error("Unsupported or corrupted image format.")
        }

        val maxSide = max(boundsOpts.outWidth, boundsOpts.outHeight).coerceAtLeast(1)
        var sampleSize = 1
        while (maxSide / sampleSize > maxDim * 2) sampleSize *= 2

        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val rawBitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
            ?: error("Unable to decode image.")

        val rotation = try {
            when (ExifInterface(ByteArrayInputStream(bytes)).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        } catch (_: Exception) {
            0f
        }

        val rotated = if (rotation != 0f) {
            val m = Matrix().apply { postRotate(rotation) }
            Bitmap.createBitmap(rawBitmap, 0, 0, rawBitmap.width, rawBitmap.height, m, true).also {
                if (it !== rawBitmap) rawBitmap.recycle()
            }
        } else {
            rawBitmap
        }

        return scaleDownIfNeeded(rotated, maxDim).also { scaled ->
            if (scaled !== rotated) rotated.recycle()
        }
    }

    suspend fun compressUriToBase64(context: Context, uri: Uri): Result<CompressedImage> =
        withContext(Dispatchers.IO) {
            runCatching {
                val bytes = readUriBytes(context, uri)
                compressBytesToBase64Internal(context, bytes)
            }
        }

    suspend fun compressBytesToBase64(context: Context, bytes: ByteArray): Result<CompressedImage> =
        withContext(Dispatchers.IO) {
            runCatching { compressBytesToBase64Internal(context, bytes) }
        }

    private fun compressBytesToBase64Internal(context: Context, bytes: ByteArray): CompressedImage {
        var bitmap = decodeOrientedBitmap(context, bytes, 1024)
        var targetDim = 1024
        var quality = 78
        var encoded = ""
        var outBytes = ByteArray(0)

        for (attempt in 0..7) {
            val scaled = scaleDownIfNeeded(bitmap, targetDim)
            if (scaled !== bitmap) {
                bitmap.recycle()
                bitmap = scaled
            }
            val baos = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, baos)
            outBytes = baos.toByteArray()
            encoded = Base64.encodeToString(outBytes, Base64.NO_WRAP)
            if (encoded.length <= MAX_BASE64_CHARS) break
            quality = (quality - 10).coerceAtLeast(35)
            targetDim = (targetDim * 0.78f).toInt().coerceAtLeast(360)
        }
        bitmap.recycle()

        if (encoded.length > MAX_BASE64_CHARS) {
            error("Image is too large even after compression. Please pick a smaller photo.")
        }
        return CompressedImage(base64 = encoded, mime = "image/jpeg", byteSize = outBytes.size)
    }

    suspend fun compressAvatarToDataUrl(context: Context, uri: Uri): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val bytes = readUriBytes(context, uri)
                var currentDim = 380
                var quality = 82
                var dataUrl = ""
                var bmp = decodeOrientedBitmap(context, bytes, currentDim)
                for (attempt in 0..6) {
                    val scaled = scaleDownIfNeeded(bmp, currentDim)
                    if (scaled !== bmp) {
                        bmp.recycle()
                        bmp = scaled
                    }
                    val baos = ByteArrayOutputStream()
                    bmp.compress(Bitmap.CompressFormat.JPEG, quality, baos)
                    dataUrl = "data:image/jpeg;base64," + Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
                    if (dataUrl.length <= 78_000) break
                    quality = (quality - 10).coerceAtLeast(42)
                    currentDim = (currentDim * 0.85f).toInt().coerceAtLeast(220)
                }
                bmp.recycle()

                if (dataUrl.length > 78_000) {
                    error("Profile photo is too large. Please pick a simpler image.")
                }
                dataUrl
            }
        }

    fun scaleDownIfNeeded(src: Bitmap, maxDim: Int): Bitmap {
        val largest = max(src.width, src.height)
        if (largest <= maxDim) return src
        val ratio = maxDim.toFloat() / largest.toFloat()
        val w = (src.width * ratio).toInt().coerceAtLeast(1)
        val h = (src.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(src, w, h, true)
    }

    fun decodeBytesBounded(bytes: ByteArray, maxDim: Int = 2048): Bitmap? {
        if (bytes.isEmpty()) return null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val largest = max(bounds.outWidth, bounds.outHeight)
            var sample = 1
            while (largest / sample > maxDim * 2) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
            scaleDownIfNeeded(raw, maxDim).also { scaled ->
                if (scaled !== raw) raw.recycle()
            }
        } catch (_: OutOfMemoryError) {
            null
        } catch (_: Exception) {
            null
        }
    }

    fun decodeImageBitmap(cacheKey: String, base64OrDataUrl: String): ImageBitmap? {
        decodeCache.get(cacheKey)?.let { return it }
        return try {
            val cleanBase64 = (if (base64OrDataUrl.contains(",")) {
                base64OrDataUrl.substringAfter(",")
            } else {
                base64OrDataUrl
            }).trim()
            if (cleanBase64.isEmpty()) return null
            val bytes = Base64.decode(cleanBase64, Base64.DEFAULT)
            val bmp = decodeBytesBounded(bytes, 1600) ?: return null
            val imageBitmap = bmp.asImageBitmap()
            decodeCache.put(cacheKey, imageBitmap)
            imageBitmap
        } catch (_: Exception) {
            null
        }
    }
}
