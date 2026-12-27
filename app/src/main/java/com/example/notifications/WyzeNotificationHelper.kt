package com.example.notifications

import android.app.Notification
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
import android.media.RingtoneManager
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
 * Tracks whether the KLYRO UI is in the foreground and which conversation/group is currently open,
 * so message and call alerts only fire when needed.
 */
object ActiveChatTracker {
    private val isAppForeground = AtomicBoolean(false)
    private val openConversationId = AtomicReference<String?>(null)
    private val messageSoundEnabled = AtomicBoolean(true)
    private val callRingtoneEnabled = AtomicBoolean(true)

    fun setAppForeground(foreground: Boolean) {
        isAppForeground.set(foreground)
    }

    fun isAppForeground(): Boolean = isAppForeground.get()

    fun setOpenConversation(conversationId: String?) {
        openConversationId.set(conversationId)
    }

    fun setMessageSoundEnabled(enabled: Boolean) {
        messageSoundEnabled.set(enabled)
    }

    fun setCallRingtoneEnabled(enabled: Boolean) {
        callRingtoneEnabled.set(enabled)
    }

    fun isMessageSoundEnabled(): Boolean = messageSoundEnabled.get()

    fun isCallRingtoneEnabled(): Boolean = callRingtoneEnabled.get()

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
    const val CHANNEL_CALLS = "wyze_incoming_calls_v1"
    const val CHANNEL_SYNC = "wyze_background_sync_v1"

    const val LEGACY_FOREGROUND_NOTIFICATION_ID = 4101
    const val FOREGROUND_SYNC_NOTIFICATION_ID = 4102
    const val INCOMING_CALL_NOTIFICATION_ID = 6100

    const val EXTRA_CONVERSATION_ID = "extra_conversation_id"
    const val EXTRA_IS_GROUP = "extra_is_group"
    const val EXTRA_CALL_ID = "extra_call_id"
    const val EXTRA_CALL_ACTION = "extra_call_action"
    const val CALL_ACTION_ACCEPT = "ACCEPT"
    const val CALL_ACTION_DECLINE = "DECLINE"
    const val CALL_ACTION_OPEN = "OPEN"

    private val avatarExecutor = Executors.newSingleThreadExecutor()
    private val lastNotifiedTimestampByConv = ConcurrentHashMap<String, Long>()

    fun ensureChannelsAndCleanLegacy(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.cancel(LEGACY_FOREGROUND_NOTIFICATION_ID)

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        runCatching { nm.deleteNotificationChannel(LEGACY_CHANNEL_BACKGROUND) }
        runCatching { nm.deleteNotificationChannel(LEGACY_CHANNEL_MESSAGES) }

        val syncChannel = NotificationChannel(
            CHANNEL_SYNC,
            "Background Connection",
            NotificationManager.IMPORTANCE_MIN
        ).apply {
            description = "Keeps incoming calls and messages arriving when KLYRO is closed."
            enableVibration(false)
            enableLights(false)
            setShowBadge(false)
            setSound(null, null)
            lockscreenVisibility = Notification.VISIBILITY_SECRET
        }
        nm.createNotificationChannel(syncChannel)

        val msgSoundUri = WyzeSoundEngine.messageToneUri(context)
        val msgAudioAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        val msgChannel = NotificationChannel(
            CHANNEL_MESSAGES,
            "New Messages (KLYRO Tone)",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Heads-up message alerts with sender name and photo."
            enableVibration(true)
            setShowBadge(true)
            setSound(msgSoundUri, msgAudioAttrs)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        nm.createNotificationChannel(msgChannel)

        val silentChannel = NotificationChannel(
            CHANNEL_MESSAGES_SILENT,
            "New Messages (Silent)",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Heads-up message alerts without sound."
            enableVibration(true)
            setShowBadge(true)
            setSound(null, null)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        nm.createNotificationChannel(silentChannel)

        val ringtoneUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        val callAudioAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        val callsChannel = NotificationChannel(
            CHANNEL_CALLS,
            "Incoming Voice Calls",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Full-screen popup alerts for incoming KLYRO voice calls."
            enableVibration(true)
            vibrationPattern = longArrayOf(0L, 800L, 400L, 800L, 400L)
            setShowBadge(true)
            setSound(ringtoneUri, callAudioAttrs)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        nm.createNotificationChannel(callsChannel)
    }

    /**
     * Builds the minimal silent foreground notification required by Android so
     * incoming calls and messages continue arriving after KLYRO is swiped closed.
     */
    fun buildSilentSyncNotification(context: Context): Notification {
        val appContext = context.applicationContext
        ensureChannelsAndCleanLegacy(appContext)
        val openIntent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            appContext,
            FOREGROUND_SYNC_NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(appContext, CHANNEL_SYNC)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("KLYRO")
            .setContentText("Active")
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setSilent(true)
            .setOngoing(true)
            .setShowWhen(false)
            .setContentIntent(pi)
            .build()
    }

    /**
     * Posts a high-importance incoming call popup notification with full-screen intent
     * and Accept / Decline action buttons.
     */
    fun showIncomingCallNotification(
        context: Context,
        callId: String,
        callerName: String,
        callerUsername: String,
        callerInitials: String,
        callerPhotoUrl: String?
    ) {
        val appContext = context.applicationContext
        ensureChannelsAndCleanLegacy(appContext)
        val nm = NotificationManagerCompat.from(appContext)
        if (!nm.areNotificationsEnabled()) return

        avatarExecutor.execute {
            val avatarBitmap = loadCircularAvatarBitmap(callerPhotoUrl, callerInitials)

            val openIntent = Intent(appContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_CALL_ID, callId)
                putExtra(EXTRA_CALL_ACTION, CALL_ACTION_OPEN)
            }
            val openPi = PendingIntent.getActivity(
                appContext,
                INCOMING_CALL_NOTIFICATION_ID,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val acceptIntent = Intent(appContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_CALL_ID, callId)
                putExtra(EXTRA_CALL_ACTION, CALL_ACTION_ACCEPT)
            }
            val acceptPi = PendingIntent.getActivity(
                appContext,
                INCOMING_CALL_NOTIFICATION_ID + 1,
                acceptIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val declineIntent = Intent(appContext, WyzeBackgroundService::class.java).apply {
                action = WyzeBackgroundService.ACTION_DECLINE_CALL
                putExtra(EXTRA_CALL_ID, callId)
            }
            val declinePi = PendingIntent.getService(
                appContext,
                INCOMING_CALL_NOTIFICATION_ID + 2,
                declineIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val callerTitle = callerName.ifBlank { "@$callerUsername" }
            val subtitle = when {
                callId.startsWith("gcall_") -> "Incoming group voice call"
                callerUsername.isNotBlank() -> "Incoming voice call · @$callerUsername"
                else -> "Incoming voice call"
            }

            val builder = NotificationCompat.Builder(appContext, CHANNEL_CALLS)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setLargeIcon(avatarBitmap)
                .setContentTitle(callerTitle)
                .setContentText(subtitle)
                .setColor(Color.parseColor("#EF4444"))
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setOngoing(true)
                .setAutoCancel(false)
                .setTimeoutAfter(50_000L)
                .setContentIntent(openPi)
                .setFullScreenIntent(openPi, true)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Decline", declinePi)
                .addAction(android.R.drawable.ic_menu_call, "Accept", acceptPi)

            if (!ActiveChatTracker.isCallRingtoneEnabled()) {
                builder.setSilent(true)
            }

            val notif = builder.build().apply {
                flags = flags or Notification.FLAG_INSISTENT
            }
            runCatching { nm.notify(INCOMING_CALL_NOTIFICATION_ID, notif) }
        }
    }

    fun cancelCallNotification(context: Context) {
        runCatching {
            NotificationManagerCompat.from(context.applicationContext).cancel(INCOMING_CALL_NOTIFICATION_ID)
        }
    }

    /**
     * Shows a rich notification for a newly arrived incoming message (1-on-1 or group),
     * using KLYRO's unique synthesized message tone when enabled.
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
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setContentIntent(pi)

            if (useSound) {
                builder.setSound(WyzeSoundEngine.messageToneUri(appContext))
            } else {
                builder.setSilent(true)
            }

            runCatching { nm.notify(notifId, builder.build()) }
        }
    }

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
                Color.parseColor("#F20F16"),
                Color.parseColor("#5C070A"),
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
