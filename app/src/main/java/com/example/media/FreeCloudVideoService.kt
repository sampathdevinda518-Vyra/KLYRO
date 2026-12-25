package com.example.media

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

data class UploadedVideo(
    val url: String,
    val mime: String,
    val durationMs: Long
)

/**
 * 100% free, zero-fee, zero-API-key video uploader via Catbox anonymous HTTPS hosting.
 * Copies the picked URI once to a temp file so single-use Photo Picker URIs never fail,
 * enforces a 30 MB cap for fast mobile uploads, and extracts duration via MediaMetadataRetriever.
 */
object FreeCloudVideoService {
    private const val TAG = "FreeCloudVideo"
    private const val CATBOX_ENDPOINT = "https://catbox.moe/user/api.php"
    private const val MAX_VIDEO_BYTES = 30L * 1024L * 1024L
    private const val USER_AGENT = "Mozilla/5.0 (Android) WYZE-Chat/1.0"

    suspend fun uploadVideo(context: Context, uri: Uri): Result<UploadedVideo> =
        withContext(Dispatchers.IO) {
            val mime = context.contentResolver.getType(uri)
                ?.takeIf { it.startsWith("video/") }
                ?.take(40)
                ?: "video/mp4"
            val ext = when {
                mime.contains("webm") -> "webm"
                mime.contains("quicktime") || mime.contains("mov") -> "mov"
                mime.contains("3gpp") -> "3gp"
                else -> "mp4"
            }

            // Quick metadata size check if available
            runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                        if (sizeIdx >= 0 && !c.isNull(sizeIdx)) {
                            val size = c.getLong(sizeIdx)
                            if (size > MAX_VIDEO_BYTES) {
                                return@withContext Result.failure(
                                    IllegalArgumentException("Video must be 30 MB or smaller for free cloud sharing.")
                                )
                            }
                        }
                    }
                }
            }

            val tempFile = File(context.cacheDir, "wyze_upload_${UUID.randomUUID()}.$ext")
            try {
                var totalBytes = 0L
                val input = context.contentResolver.openInputStream(uri)
                    ?: return@withContext Result.failure(IllegalStateException("Could not open selected video."))
                input.use { src ->
                    FileOutputStream(tempFile).use { dst ->
                        val buf = ByteArray(32 * 1024)
                        while (true) {
                            val read = src.read(buf)
                            if (read <= 0) break
                            totalBytes += read
                            if (totalBytes > MAX_VIDEO_BYTES) {
                                return@withContext Result.failure(
                                    IllegalArgumentException("Video must be 30 MB or smaller for free cloud sharing.")
                                )
                            }
                            dst.write(buf, 0, read)
                        }
                    }
                }
                if (totalBytes == 0L) {
                    return@withContext Result.failure(IllegalStateException("Selected video file is empty."))
                }

                val durationMs = extractDurationMs(tempFile)
                val uploadedUrl = uploadFileToCatbox(tempFile, "wyze_video.$ext", mime)
                    ?: return@withContext Result.failure(
                        IllegalStateException("Free cloud video upload failed. Please try a smaller clip or check your connection.")
                    )

                Result.success(
                    UploadedVideo(
                        url = uploadedUrl,
                        mime = mime,
                        durationMs = durationMs.coerceIn(0L, 600_000L)
                    )
                )
            } catch (e: Exception) {
                Log.w(TAG, "Video upload failed: ${e.message}")
                Result.failure(e)
            } finally {
                runCatching { tempFile.delete() }
            }
        }

    private fun extractDurationMs(file: File): Long = runCatching {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(file.absolutePath)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } finally {
            retriever.release()
        }
    }.getOrDefault(0L)

    private fun uploadFileToCatbox(file: File, fileName: String, mime: String): String? {
        val boundary = "----WyzeVidBoundary${UUID.randomUUID().toString().replace("-", "")}"
        val lineEnd = "\r\n"
        val head = buildString {
            append("--$boundary$lineEnd")
            append("Content-Disposition: form-data; name=\"reqtype\"$lineEnd$lineEnd")
            append("fileupload$lineEnd")
            append("--$boundary$lineEnd")
            append("Content-Disposition: form-data; name=\"fileToUpload\"; filename=\"$fileName\"$lineEnd")
            append("Content-Type: $mime$lineEnd$lineEnd")
        }.toByteArray(Charsets.UTF_8)
        val tail = "$lineEnd--$boundary--$lineEnd".toByteArray(Charsets.UTF_8)

        val conn = (URL(CATBOX_ENDPOINT).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            doInput = true
            useCaches = false
            instanceFollowRedirects = true
            connectTimeout = 20_000
            readTimeout = 90_000
            setFixedLengthStreamingMode(head.size + file.length() + tail.size)
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "text/plain,*/*")
        }

        return try {
            DataOutputStream(conn.outputStream).use { out ->
                out.write(head)
                FileInputStream(file).use { input ->
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        out.write(buf, 0, read)
                    }
                }
                out.write(tail)
                out.flush()
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                Log.w(TAG, "Catbox video HTTP $code")
                return null
            }
            val body = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText().trim() }
            if (body.startsWith("https://") && body.length <= 500 && !body.contains(' ')) body else null
        } finally {
            conn.disconnect()
        }
    }
}
