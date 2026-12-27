package com.example.media

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

object MediaDownloadHelper {

    suspend fun saveMediaToDownloads(
        context: Context,
        source: String,
        fileName: String,
        mimeType: String,
        isEncrypted: Boolean,
        chatId: String?,
        myUid: String,
        encKeys: Map<String, Map<String, String>>
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val safeName = fileName.ifBlank { "klyro_media_${System.currentTimeMillis()}" }
                .replace(Regex("[/\\\\:*?\"<>|]"), "_")
            val safeMime = mimeType.ifBlank { "application/octet-stream" }

            val rawBytes: ByteArray = when {
                isEncrypted && !chatId.isNullOrBlank() -> {
                    FreeCloudImageService.downloadAndDecryptBytes(
                        context = context,
                        source = source,
                        chatId = chatId,
                        myUid = myUid,
                        encKeys = encKeys
                    ) ?: throw IllegalStateException("Could not decrypt media on this device.")
                }
                source.startsWith("data:") -> {
                    val b64 = source.substringAfter("base64,", "")
                    if (b64.isBlank()) throw IllegalStateException("Invalid media data.")
                    Base64.decode(b64, Base64.DEFAULT)
                }
                source.startsWith("https://") || source.startsWith("http://") -> {
                    val conn = (URL(source).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 15_000
                        readTimeout = 30_000
                    }
                    try {
                        if (conn.responseCode !in 200..299) {
                            throw IllegalStateException("Download failed (${conn.responseCode})")
                        }
                        conn.inputStream.use { it.readBytes() }
                    } finally {
                        conn.disconnect()
                    }
                }
                else -> Base64.decode(source, Base64.DEFAULT)
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, safeName)
                    put(MediaStore.MediaColumns.MIME_TYPE, safeMime)
                    put(
                        MediaStore.MediaColumns.RELATIVE_PATH,
                        when {
                            safeMime.startsWith("image/") -> "${Environment.DIRECTORY_PICTURES}/KLYRO"
                            safeMime.startsWith("video/") -> "${Environment.DIRECTORY_MOVIES}/KLYRO"
                            else -> "${Environment.DIRECTORY_DOWNLOADS}/KLYRO"
                        }
                    )
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val collection = when {
                    safeMime.startsWith("image/") -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                    safeMime.startsWith("video/") -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                    else -> MediaStore.Downloads.EXTERNAL_CONTENT_URI
                }
                val uri = context.contentResolver.insert(collection, values)
                    ?: throw IllegalStateException("Could not create output file.")
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(rawBytes)
                } ?: throw IllegalStateException("Could not write file.")
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                context.contentResolver.update(uri, values, null, null)
            } else {
                val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                    .resolve("KLYRO")
                if (!dir.exists()) dir.mkdirs()
                val target = File(dir, safeName)
                FileOutputStream(target).use { it.write(rawBytes) }
            }
            "Saved $safeName"
        }
    }
}
