package com.example.notifications

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.util.Log
import com.example.R
import com.example.model.Conversation
import com.example.model.MessageType
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentChange
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import java.util.concurrent.ConcurrentHashMap

/**
 * Lightweight message notification listener service that never posts a persistent
 * "Listening for new messages" notification. It only alerts the user with sender name,
 * profile photo, and message text when a new incoming message arrives.
 */
class WyzeBackgroundService : Service() {

    private var listenerRegistration: ListenerRegistration? = null
    private var seededInitialSnapshot = false
    private val lastMessageTimeByConv = ConcurrentHashMap<String, Long>()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        WyzeNotificationHelper.ensureChannelsAndCleanLegacy(this)
        if (intent?.action == ACTION_STOP) {
            stopListener()
            stopSelf()
            return START_NOT_STICKY
        }

        val uid = Firebase.auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            stopSelf()
            return START_NOT_STICKY
        }

        ensureListener(uid)
        return START_STICKY
    }

    private fun ensureListener(uid: String) {
        if (listenerRegistration != null) return
        seededInitialSnapshot = false
        lastMessageTimeByConv.clear()

        val db = try {
            FirebaseFirestore.getInstance(getString(R.string.firestore_database_id))
        } catch (e: Exception) {
            Log.w(TAG, "Firestore init failed in service: ${e.message}")
            return
        }

        listenerRegistration = db.collection("conversations")
            .whereArrayContains("participantUids", uid)
            .addSnapshotListener { snapshots, error ->
                if (error != null) {
                    Log.w(TAG, "Background listener error: ${error.message}")
                    return@addSnapshotListener
                }
                if (snapshots == null) return@addSnapshotListener

                if (!seededInitialSnapshot) {
                    snapshots.documents.forEach { doc ->
                        val conv = doc.toObject(
                            Conversation::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                        val ms = conv?.lastMessageAt?.toDate()?.time ?: 0L
                        lastMessageTimeByConv[doc.id] = ms
                    }
                    seededInitialSnapshot = true
                    return@addSnapshotListener
                }

                for (change in snapshots.documentChanges) {
                    if (change.type != DocumentChange.Type.ADDED && change.type != DocumentChange.Type.MODIFIED) {
                        continue
                    }
                    val conv = change.document.toObject(
                        Conversation::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ) ?: continue
                    val msgTime = conv.lastMessageAt?.toDate()?.time ?: 0L
                    val prevTime = lastMessageTimeByConv[conv.id] ?: 0L
                    lastMessageTimeByConv[conv.id] = maxOf(prevTime, msgTime)

                    val msgType = MessageType.fromRaw(conv.lastMessageType)
                    val isNewIncoming = msgTime > prevTime &&
                        conv.lastMessageSenderId.isNotBlank() &&
                        conv.lastMessageSenderId != uid &&
                        msgType != MessageType.NONE

                    if (isNewIncoming && ActiveChatTracker.shouldNotifyFor(conv.id)) {
                        val senderName = conv.peerDisplayName(uid).ifBlank { "@${conv.peerUsername(uid)}" }
                        val senderInitials = conv.peerInitials(uid).ifBlank { senderName.take(2) }
                        val senderPhotoUrl = conv.peerPhotoUrl(uid)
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
                            senderPhotoUrl = senderPhotoUrl,
                            preview = preview,
                            messageTimestampMs = msgTime
                        )
                    }
                }
            }
    }

    private fun stopListener() {
        listenerRegistration?.remove()
        listenerRegistration = null
        seededInitialSnapshot = false
        lastMessageTimeByConv.clear()
    }

    override fun onDestroy() {
        stopListener()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "WyzeBgService"
        private const val ACTION_START = "com.example.wyze.ACTION_START_SYNC"
        private const val ACTION_STOP = "com.example.wyze.ACTION_STOP_SYNC"

        fun start(context: Context) {
            WyzeNotificationHelper.ensureChannelsAndCleanLegacy(context)
            val intent = Intent(context, WyzeBackgroundService::class.java).apply {
                action = ACTION_START
            }
            runCatching {
                context.startService(intent)
            }.onFailure {
                Log.w(TAG, "Could not start notification listener service: ${it.message}")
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
