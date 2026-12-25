package com.example.media

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

sealed interface UploadedPhoto {
    data class CloudUrl(val url: String, val mime: String = "image/jpeg") : UploadedPhoto
    data class FirestoreFallback(val base64: String, val mime: String = "image/jpeg") : UploadedPhoto
}

sealed interface PhotoLoadState {
    data object Loading : PhotoLoadState
    data class Loaded(val bitmap: ImageBitmap) : PhotoLoadState
    data class Failed(val reason: String) : PhotoLoadState
}

/**
 * 100% free, zero-fee, zero-API-key cloud image uploader using Catbox anonymous HTTPS hosting,
 * with automatic seamless fallback to compressed Firestore base64 (reusing the already-read
 * bytes so single-use content URIs never throw open errors).
 */
object FreeCloudImageService {
    private const val TAG = "FreeCloudImage"
    private const val CATBOX_ENDPOINT = "https://catbox.moe/user/api.php"
    private const val MAX_CLOUD_DIM = 1600
    private const val CLOUD_JPEG_QUALITY = 82
    private const val MAX_DOWNLOAD_BYTES = 12 * 1024 * 1024
    private const val USER_AGENT = "Mozilla/5.0 (Android) WYZE-Chat/1.0"
    private val memoryCache = ConcurrentHashMap<String, ImageBitmap>()

    suspend fun uploadImage(context: Context, uri: Uri): Result<UploadedPhoto> =
        withContext(Dispatchers.IO) {
            // Read the picked URI exactly once to prevent open errors on Photo Picker / cloud URIs
            val rawBytes = runCatching { MediaCompression.readUriBytes(context, uri) }
                .getOrElse { err ->
                    Log.w(TAG, "Failed to read selected photo URI: ${err.message}")
                    return@withContext Result.failure(err)
                }

            val cloudJpeg = runCatching { compressBytesForCloud(context, rawBytes) }
                .onFailure { Log.w(TAG, "Cloud JPEG compression failed: ${it.message}") }
                .getOrNull()

            if (cloudJpeg != null && cloudJpeg.isNotEmpty()) {
                val uploadedUrl = runCatching { uploadToCatbox(cloudJpeg) }
                    .onFailure { Log.w(TAG, "Catbox upload failed, falling back to Firestore: ${it.message}") }
                    .getOrNull()
                if (!uploadedUrl.isNullOrBlank()) {
                    // Cache uploaded bytes locally right away so sender sees the photo instantaneously
                    precacheBytes(context, uploadedUrl, cloudJpeg)
                    return@withContext Result.success(UploadedPhoto.CloudUrl(uploadedUrl))
                }
            }

            // Seamless zero-fee fallback: reuse already-read bytes directly (never re-open URI!)
            MediaCompression.compressBytesToBase64(context, cloudJpeg ?: rawBytes)
                .map { UploadedPhoto.FirestoreFallback(it.base64, it.mime) }
        }

    private fun compressBytesForCloud(context: Context, rawBytes: ByteArray): ByteArray {
        val decoded = MediaCompression.decodeOrientedBitmap(context, rawBytes, MAX_CLOUD_DIM)
        val finalBmp = MediaCompression.scaleDownIfNeeded(decoded, MAX_CLOUD_DIM)
        if (finalBmp !== decoded) decoded.recycle()

        val baos = ByteArrayOutputStream()
        val ok = finalBmp.compress(Bitmap.CompressFormat.JPEG, CLOUD_JPEG_QUALITY, baos)
        finalBmp.recycle()
        if (!ok || baos.size() == 0) error("Failed to encode JPEG.")
        return baos.toByteArray()
    }

    private fun precacheBytes(context: Context, url: String, bytes: ByteArray) {
        runCatching {
            val diskDir = File(context.cacheDir, "wyze_imgs").apply { mkdirs() }
            val diskFile = File(diskDir, sha256(url) + ".img")
            diskFile.writeBytes(bytes)
            MediaCompression.decodeBytesBounded(bytes, 1600)?.let { bmp ->
                if (memoryCache.size > 40) memoryCache.clear()
                memoryCache[url] = bmp.asImageBitmap()
            }
        }
    }

    private fun uploadToCatbox(jpegBytes: ByteArray): String? {
        val boundary = "----WyzeBoundary${UUID.randomUUID().toString().replace("-", "")}"
        val lineEnd = "\r\n"
        val conn = (URL(CATBOX_ENDPOINT).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            doInput = true
            useCaches = false
            instanceFollowRedirects = true
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "text/plain,*/*")
        }
        return try {
            DataOutputStream(conn.outputStream).use { out ->
                out.writeBytes("--$boundary$lineEnd")
                out.writeBytes("Content-Disposition: form-data; name=\"reqtype\"$lineEnd$lineEnd")
                out.writeBytes("fileupload$lineEnd")

                out.writeBytes("--$boundary$lineEnd")
                out.writeBytes("Content-Disposition: form-data; name=\"fileToUpload\"; filename=\"wyze_photo.jpg\"$lineEnd")
                out.writeBytes("Content-Type: image/jpeg$lineEnd$lineEnd")
                out.write(jpegBytes)
                out.writeBytes(lineEnd)
                out.writeBytes("--$boundary--$lineEnd")
                out.flush()
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                val errBody = runCatching {
                    conn.errorStream?.bufferedReader()?.use { it.readText() }
                }.getOrNull()
                Log.w(TAG, "Catbox HTTP $code: ${errBody?.take(120)}")
                return null
            }
            val body = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText().trim() }
            if (body.startsWith("https://") && body.length <= 500 && !body.contains(' ')) body else null
        } finally {
            conn.disconnect()
        }
    }

    suspend fun loadImageState(
        context: Context,
        cacheKey: String,
        source: String,
        forceRefresh: Boolean = false
    ): PhotoLoadState {
        if (!source.startsWith("https://")) {
            val bmp = withContext(Dispatchers.IO) {
                MediaCompression.decodeImageBitmap(cacheKey, source)
            }
            return if (bmp != null) PhotoLoadState.Loaded(bmp)
            else PhotoLoadState.Failed("Could not open photo.")
        }
        if (!forceRefresh) {
            memoryCache[source]?.let { return PhotoLoadState.Loaded(it) }
        }

        return withContext(Dispatchers.IO) {
            try {
                val diskDir = File(context.cacheDir, "wyze_imgs").apply { mkdirs() }
                val diskFile = File(diskDir, sha256(source) + ".img")
                val cachedBytes = if (!forceRefresh && diskFile.exists() && diskFile.length() > 0L) {
                    runCatching { diskFile.readBytes() }.getOrNull()
                } else null

                if (cachedBytes != null) {
                    val bmp = MediaCompression.decodeBytesBounded(cachedBytes, 1800)
                    if (bmp != null) {
                        val imageBmp = bmp.asImageBitmap()
                        if (memoryCache.size > 40) memoryCache.clear()
                        memoryCache[source] = imageBmp
                        return@withContext PhotoLoadState.Loaded(imageBmp)
                    } else {
                        // Corrupt cache entry: delete and re-download
                        runCatching { diskFile.delete() }
                    }
                }

                val data = downloadWithRedirects(source)
                    ?: return@withContext PhotoLoadState.Failed("Photo could not be downloaded.")

                val bmp = MediaCompression.decodeBytesBounded(data, 1800)
                    ?: return@withContext PhotoLoadState.Failed("Photo format could not be displayed.")

                // Only cache to disk after decoding succeeds
                runCatching { diskFile.writeBytes(data) }
                val imageBmp = bmp.asImageBitmap()
                if (memoryCache.size > 40) memoryCache.clear()
                memoryCache[source] = imageBmp
                PhotoLoadState.Loaded(imageBmp)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to load cloud photo: ${e.message}")
                PhotoLoadState.Failed("Could not load photo. Tap to retry.")
            }
        }
    }

    private fun downloadWithRedirects(initialUrl: String): ByteArray? {
        var currentUrl = initialUrl
        repeat(4) {
            val parsed = URL(currentUrl)
            if (parsed.protocol != "https") return null
            val conn = (parsed.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 12_000
                readTimeout = 25_000
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "image/*,*/*")
            }
            try {
                val code = conn.responseCode
                if (code in 300..399) {
                    val next = conn.getHeaderField("Location") ?: return null
                    currentUrl = if (next.startsWith("http")) next else URL(parsed, next).toString()
                    return@repeat
                }
                if (code !in 200..299) {
                    Log.w(TAG, "Download HTTP $code for $currentUrl")
                    return null
                }
                return conn.inputStream.use { input ->
                    val baos = ByteArrayOutputStream()
                    val buf = ByteArray(16 * 1024)
                    var total = 0
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        total += read
                        if (total > MAX_DOWNLOAD_BYTES) return null
                        baos.write(buf, 0, read)
                    }
                    baos.toByteArray()
                }
            } finally {
                conn.disconnect()
            }
        }
        return null
    }

    private fun sha256(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }.take(32)
    }
}
