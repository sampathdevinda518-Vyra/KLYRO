package com.example.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.AudioAttributes
import android.os.Build
import android.util.Base64
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.graphics.drawable.IconCompat
import com.example.MainActivity
import com.example.R
import com.example.media.MediaCompression
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Tracks whether the WYZE UI is in the foreground and which conversation/group is currently open,
 * so message alerts only fire when the user isn't actively viewing that thread.
 */
object ActiveChatTracker {
    private val isAppForeground = AtomicBoolean(false)
    private val openConversationId = AtomicReference<String?>(null)
    private val messageSoundEnabled = AtomicBoolean(true)

    fun setAppForeground(foreground: Boolean) {
        isAppForeground.set(foreground)
    }

    fun setOpenConversation(conversationId: String?) {
        openConversationId.set(conversationId)
    }

    fun setMessageSoundEnabled(enabled: Boolean) {
        messageSoundEnabled.set(enabled)
    }

    fun isMessageSoundEnabled(): Boolean = messageSoundEnabled.get()

    fun shouldNotifyFor(conversationId: String): Boolean {
        if (!isAppForeground.get()) return true
        return openConversationId.get() != conversationId
    }
}

object WyzeNotificationHelper {
    private const val LEGACY_CHANNEL_BACKGROUND = "wyze_bg_sync"
    private const val LEGACY_CHANNEL_MESSAGES = "wyze_messages"
    const val CHANNEL_MESSAGES = "wyze_messages_v2"
    const val CHANNEL_MESSAGES_SILENT = "wyze_messages_silent"
    const val LEGACY_FOREGROUND_NOTIFICATION_ID = 4101
    const val EXTRA_CONVERSATION_ID = "extra_conversation_id"
    const val EXTRA_IS_GROUP = "extra_is_group"

    private val avatarExecutor = Executors.newSingleThreadExecutor()
    private val lastNotifiedTimestampByConv = ConcurrentHashMap<String, Long>()

    fun ensureChannelsAndCleanLegacy(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.cancel(LEGACY_FOREGROUND_NOTIFICATION_ID)

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        runCatching { nm.deleteNotificationChannel(LEGACY_CHANNEL_BACKGROUND) }
        runCatching { nm.deleteNotificationChannel(LEGACY_CHANNEL_MESSAGES) }

        val soundUri = WyzeSoundEngine.messageToneUri(context)
        val audioAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        val msgChannel = NotificationChannel(
            CHANNEL_MESSAGES,
            "New Messages (KLYRO Tone)",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Shows sender name, photo, and message using the unique KLYRO message tone."
            enableVibration(true)
            setShowBadge(true)
            setSound(soundUri, audioAttrs)
        }
        nm.createNotificationChannel(msgChannel)

        val silentChannel = NotificationChannel(
            CHANNEL_MESSAGES_SILENT,
            "New Messages (Silent)",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Shows sender name, photo, and message without sound."
            enableVibration(true)
            setShowBadge(true)
            setSound(null, null)
        }
        nm.createNotificationChannel(silentChannel)
    }

    /**
     * Shows a rich notification for a newly arrived incoming message (1-on-1 or group),
     * using WYZE's unique synthesized message tone when enabled.
     */
    fun showIncomingMessageNotification(
        context: Context,
        conversationId: String,
        senderName: String,
        senderInitials: String,
        senderPhotoUrl: String?,
        preview: String,
        messageTimestampMs: Long,
        isGroup: Boolean = false
    ) {
        val appContext = context.applicationContext
        ensureChannelsAndCleanLegacy(appContext)
        val nm = NotificationManagerCompat.from(appContext)
        if (!nm.areNotificationsEnabled()) return

        if (messageTimestampMs > 0L) {
            val prev = lastNotifiedTimestampByConv[conversationId] ?: 0L
            if (messageTimestampMs <= prev) return
            lastNotifiedTimestampByConv[conversationId] = messageTimestampMs
        }

        avatarExecutor.execute {
            val avatarBitmap = loadCircularAvatarBitmap(senderPhotoUrl, senderInitials)
            val intent = Intent(appContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_CONVERSATION_ID, conversationId)
                putExtra(EXTRA_IS_GROUP, isGroup)
            }
            val notifId = 5000 + (conversationId.hashCode() and 0x0FFF)
            val pi = PendingIntent.getActivity(
                appContext,
                notifId,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val personIcon = IconCompat.createWithBitmap(avatarBitmap)
            val senderPerson = Person.Builder()
                .setName(senderName)
                .setIcon(personIcon)
                .setKey(conversationId)
                .build()

            val messagingStyle = NotificationCompat.MessagingStyle(senderPerson)
                .addMessage(
                    preview,
                    if (messageTimestampMs > 0L) messageTimestampMs else System.currentTimeMillis(),
                    senderPerson
                )

            val useSound = ActiveChatTracker.isMessageSoundEnabled()
            val channelId = if (useSound) CHANNEL_MESSAGES else CHANNEL_MESSAGES_SILENT

            val builder = NotificationCompat.Builder(appContext, channelId)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setLargeIcon(avatarBitmap)
                .setContentTitle(senderName)
                .setContentText(preview)
                .setStyle(messagingStyle)
                .setColor(Color.parseColor("#EF4444"))
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setContentIntent(pi)

            if (useSound) {
                builder.setSound(WyzeSoundEngine.messageToneUri(appContext))
            } else {
                builder.setSilent(true)
            }

            runCatching { nm.notify(notifId, builder.build()) }
        }
    }

    /**
     * Dismisses any active message notification for a conversation/group once the user opens or views it.
     */
    fun cancelConversationNotification(context: Context, conversationId: String) {
        if (conversationId.isBlank()) return
        val notifId = 5000 + (conversationId.hashCode() and 0x0FFF)
        runCatching { NotificationManagerCompat.from(context.applicationContext).cancel(notifId) }
        lastNotifiedTimestampByConv.remove(conversationId)
    }

    private fun loadCircularAvatarBitmap(photoUrl: String?, initials: String): Bitmap {
        val rawBitmap = decodeSenderBitmap(photoUrl)
        return if (rawBitmap != null) {
            toCircularBitmap(rawBitmap, 192).also {
                if (rawBitmap !== it) rawBitmap.recycle()
            }
        } else {
            createInitialsAvatarBitmap(initials, 192)
        }
    }

    private fun decodeSenderBitmap(photoUrl: String?): Bitmap? {
        val trimmed = photoUrl?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        return runCatching {
            if (trimmed.startsWith("https://")) {
                val conn = (URL(trimmed).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 3000
                    readTimeout = 3000
                    instanceFollowRedirects = true
                }
                try {
                    if (conn.responseCode !in 200..299) return@runCatching null
                    val bytes = conn.inputStream.use { it.readBytes() }
                    MediaCompression.decodeBytesBounded(bytes, 192)
                } finally {
                    conn.disconnect()
                }
            } else {
                val clean = if (trimmed.contains(",")) trimmed.substringAfter(",") else trimmed
                val bytes = Base64.decode(clean, Base64.DEFAULT)
                MediaCompression.decodeBytesBounded(bytes, 192)
            }
        }.getOrNull()
    }

    private fun toCircularBitmap(source: Bitmap, sizePx: Int): Bitmap {
        val out = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val minDim = minOf(source.width, source.height).coerceAtLeast(1)
        val cropX = (source.width - minDim) / 2
        val cropY = (source.height - minDim) / 2
        val square = Bitmap.createBitmap(source, cropX, cropY, minDim, minDim)
        val scaled = Bitmap.createScaledBitmap(square, sizePx, sizePx, true)
        if (square !== source && square !== scaled) square.recycle()

        paint.shader = BitmapShader(scaled, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        val r = sizePx / 2f
        canvas.drawCircle(r, r, r, paint)
        scaled.recycle()
        return out
    }

    private fun createInitialsAvatarBitmap(rawInitials: String, sizePx: Int): Bitmap {
        val label = rawInitials.trim().take(2).uppercase().ifBlank { "K" }
        val out = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, sizePx.toFloat(), sizePx.toFloat(),
                Color.parseColor("#EF4444"),
                Color.parseColor("#3F1214"),
                Shader.TileMode.CLAMP
            )
        }
        val rect = RectF(0f, 0f, sizePx.toFloat(), sizePx.toFloat())
        canvas.drawOval(rect, bgPaint)

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = sizePx * 0.38f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val yPos = sizePx / 2f - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(label, sizePx / 2f, yPos, textPaint)
        return out
    }
}
