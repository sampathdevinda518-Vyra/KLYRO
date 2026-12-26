package com.example.notifications

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.R
import com.example.call.VoiceCallDoc
import com.example.model.Conversation
import com.example.model.GroupChat
import com.example.model.MessageType
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentChange
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import java.util.concurrent.ConcurrentHashMap

/**
 * Persistent foreground sync service (quiet minimal channel) that keeps KLYRO connected
 * after closing the app so incoming 1-on-1 messages, group messages, and incoming voice
 * call full-screen popups arrive reliably.
 */
class WyzeBackgroundService : Service() {

    private var dmListener: ListenerRegistration? = null
    private var groupListener: ListenerRegistration? = null
    private var callListener: ListenerRegistration? = null

    private var seededDm = false
    private var seededGroups = false
    private var currentRingingCallId: String? = null

    private val lastDmTimeByConv = ConcurrentHashMap<String, Long>()
    private val lastGroupTimeById = ConcurrentHashMap<String, Long>()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        WyzeNotificationHelper.ensureChannelsAndCleanLegacy(this)

        when (intent?.action) {
            ACTION_STOP -> {
                stopListeners()
                stopForegroundCompat()
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_DECLINE_CALL -> {
                val callId = intent.getStringExtra(WyzeNotificationHelper.EXTRA_CALL_ID).orEmpty()
                WyzeNotificationHelper.cancelCallNotification(this)
                if (callId.isNotBlank()) {
                    declineCallInFirestore(callId)
                }
                return START_STICKY
            }
        }

        val uid = Firebase.auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            stopForegroundCompat()
            stopSelf()
            return START_NOT_STICKY
        }

        startForegroundSafely()
        ensureListeners(uid)
        return START_STICKY
    }

    private fun startForegroundSafely() {
        runCatching {
            val notification = WyzeNotificationHelper.buildForegroundSyncNotification(this)
            val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0
            }
            ServiceCompat.startForeground(this, WyzeNotificationHelper.FOREGROUND_SYNC_NOTIFICATION_ID, notification, fgsType)
        }.onFailure { err ->
            Log.w(TAG, "startForeground fallback: ${err.message}")
        }
    }

    private fun stopForegroundCompat() {
        runCatching {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
    }

    private fun declineCallInFirestore(callId: String) {
        runCatching {
            val db = FirebaseFirestore.getInstance(getString(R.string.firestore_database_id))
            db.collection("calls").document(callId)
                .update(
                    mapOf(
                        "status" to "DECLINED",
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
        }
    }

    private fun wakeScreenBriefly() {
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            @Suppress("DEPRECATION")
            val wl = pm.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP or PowerManager.ON_AFTER_RELEASE,
                "klyro:incoming_call_wake"
            )
            wl.acquire(5_000L)
        }
    }

    private fun ensureListeners(uid: String) {
        val db = try {
            FirebaseFirestore.getInstance(getString(R.string.firestore_database_id))
        } catch (e: Exception) {
            Log.w(TAG, "Firestore init failed in service: ${e.message}")
            return
        }

        if (dmListener == null) {
            seededDm = false
            lastDmTimeByConv.clear()
            dmListener = db.collection("conversations")
                .whereArrayContains("participantUids", uid)
                .addSnapshotListener { snapshots, error ->
                    if (error != null || snapshots == null) return@addSnapshotListener
                    if (!seededDm) {
                        snapshots.documents.forEach { doc ->
                            val conv = doc.toObject(
                                Conversation::class.java,
                                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                            )
                            lastDmTimeByConv[doc.id] = conv?.lastMessageAt?.toDate()?.time ?: 0L
                        }
                        seededDm = true
                        return@addSnapshotListener
                    }

                    for (change in snapshots.documentChanges) {
                        if (change.type != DocumentChange.Type.ADDED && change.type != DocumentChange.Type.MODIFIED) continue
                        val conv = change.document.toObject(
                            Conversation::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        ) ?: continue
                        val msgTime = conv.lastMessageAt?.toDate()?.time ?: 0L
                        val prevTime = lastDmTimeByConv[conv.id] ?: 0L
                        lastDmTimeByConv[conv.id] = maxOf(prevTime, msgTime)

                        val msgType = MessageType.fromRaw(conv.lastMessageType)
                        val isNewIncoming = msgTime > prevTime &&
                            conv.lastMessageSenderId.isNotBlank() &&
                            conv.lastMessageSenderId != uid &&
                            msgType != MessageType.NONE

                        if (isNewIncoming && ActiveChatTracker.shouldNotifyFor(conv.id)) {
                            val senderName = conv.peerDisplayName(uid).ifBlank { "@${conv.peerUsername(uid)}" }
                            val senderInitials = conv.peerInitials(uid).ifBlank { senderName.take(2) }
                            val preview = conv.lastMessagePreview.ifBlank {
                                when (msgType) {
                                    MessageType.IMAGE -> "Sent a photo"
                                    MessageType.VIDEO -> "Sent a video"
                                    MessageType.VOICE -> "Sent a voice note"
                                    else -> "New message"
                                }
                            }
                            WyzeNotificationHelper.showIncomingMessageNotification(
                                context = this,
                                conversationId = conv.id,
                                senderName = senderName,
                                senderInitials = senderInitials,
                                senderPhotoUrl = conv.peerPhotoUrl(uid),
                                preview = preview,
                                messageTimestampMs = msgTime,
                                isGroup = false
                            )
                        }
                    }
                }
        }

        if (groupListener == null) {
            seededGroups = false
            lastGroupTimeById.clear()
            groupListener = db.collection("groups")
                .whereArrayContains("memberUids", uid)
                .addSnapshotListener { snapshots, error ->
                    if (error != null || snapshots == null) return@addSnapshotListener
                    if (!seededGroups) {
                        snapshots.documents.forEach { doc ->
                            val grp = doc.toObject(
                                GroupChat::class.java,
                                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                            )
                            lastGroupTimeById[doc.id] = grp?.lastMessageAt?.toDate()?.time ?: 0L
                        }
                        seededGroups = true
                        return@addSnapshotListener
                    }

                    for (change in snapshots.documentChanges) {
                        if (change.type != DocumentChange.Type.ADDED && change.type != DocumentChange.Type.MODIFIED) continue
                        val grp = change.document.toObject(
                            GroupChat::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        ) ?: continue
                        val msgTime = grp.lastMessageAt?.toDate()?.time ?: 0L
                        val prevTime = lastGroupTimeById[grp.id] ?: 0L
                        lastGroupTimeById[grp.id] = maxOf(prevTime, msgTime)

                        val msgType = MessageType.fromRaw(grp.lastMessageType)
                        val isNewIncoming = msgTime > prevTime &&
                            grp.lastMessageSenderId.isNotBlank() &&
                            grp.lastMessageSenderId != uid &&
                            msgType != MessageType.NONE

                        if (isNewIncoming && ActiveChatTracker.shouldNotifyFor(grp.id)) {
                            val senderPrefix = grp.lastMessageSenderName.substringBefore(" ").takeIf { it.isNotBlank() }
                            val rawPreview = grp.lastMessagePreview.ifBlank {
                                when (msgType) {
                                    MessageType.IMAGE -> "Sent a photo"
                                    MessageType.VIDEO -> "Sent a video"
                                    MessageType.VOICE -> "Sent a voice note"
                                    else -> "New message"
                                }
                            }
                            val preview = if (senderPrefix != null) "$senderPrefix: $rawPreview" else rawPreview
                            WyzeNotificationHelper.showIncomingMessageNotification(
                                context = this,
                                conversationId = grp.id,
                                senderName = grp.name.ifBlank { "Group Chat" },
                                senderInitials = grp.initials.ifBlank { grp.name.take(2) },
                                senderPhotoUrl = grp.photoUrl,
                                preview = preview,
                                messageTimestampMs = msgTime,
                                isGroup = true
                            )
                        }
                    }
                }
        }

        if (callListener == null) {
            callListener = db.collection("calls")
                .whereArrayContains("participantUids", uid)
                .addSnapshotListener { snapshots, error ->
                    if (error != null || snapshots == null) return@addSnapshotListener
                    val now = System.currentTimeMillis()
                    var activeIncoming: VoiceCallDoc? = null

                    for (doc in snapshots.documents) {
                        val call = doc.toObject(VoiceCallDoc::class.java) ?: continue
                        val createdMs = call.createdAt?.toDate()?.time ?: 0L
                        val isFresh = createdMs == 0L || (now - createdMs) <= STALE_CALL_MS
                        if (call.status == "RINGING" && call.calleeId == uid && isFresh) {
                            val bestMs = activeIncoming?.createdAt?.toDate()?.time ?: 0L
                            if (activeIncoming == null || createdMs > bestMs) {
                                activeIncoming = call
                            }
                        }
                    }

                    if (activeIncoming != null) {
                        if (activeIncoming.id != currentRingingCallId) {
                            currentRingingCallId = activeIncoming.id
                            if (!ActiveChatTracker.isAppForeground()) {
                                wakeScreenBriefly()
                                WyzeNotificationHelper.showIncomingCallNotification(
                                    context = this,
                                    callId = activeIncoming.id,
                                    callerName = activeIncoming.callerDisplayName,
                                    callerUsername = activeIncoming.callerUsername,
                                    callerInitials = activeIncoming.callerInitials,
                                    callerPhotoUrl = activeIncoming.callerPhotoUrl
                                )
                            }
                        }
                    } else if (currentRingingCallId != null) {
                        currentRingingCallId = null
                        WyzeNotificationHelper.cancelCallNotification(this)
                    }
                }
        }
    }

    private fun stopListeners() {
        dmListener?.remove()
        dmListener = null
        groupListener?.remove()
        groupListener = null
        callListener?.remove()
        callListener = null
        seededDm = false
        seededGroups = false
        currentRingingCallId = null
        lastDmTimeByConv.clear()
        lastGroupTimeById.clear()
    }

    override fun onDestroy() {
        stopListeners()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "WyzeBgService"
        private const val STALE_CALL_MS = 120_000L
        const val ACTION_START = "com.example.wyze.ACTION_START_SYNC"
        const val ACTION_STOP = "com.example.wyze.ACTION_STOP_SYNC"
        const val ACTION_DECLINE_CALL = "com.example.wyze.ACTION_DECLINE_CALL"

        fun start(context: Context) {
            WyzeNotificationHelper.ensureChannelsAndCleanLegacy(context)
            val intent = Intent(context, WyzeBackgroundService::class.java).apply {
                action = ACTION_START
            }
            runCatching {
                ContextCompat.startForegroundService(context, intent)
            }.onFailure {
                runCatching { context.startService(intent) }
                    .onFailure { e2 -> Log.w(TAG, "Could not start background service: ${e2.message}") }
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, WyzeBackgroundService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.stopService(intent) }
        }
    }
}
