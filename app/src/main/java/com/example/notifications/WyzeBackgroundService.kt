package com.example.notifications

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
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
 * Persistent foreground sync service keeping real-time message, 1-on-1 voice call,
 * and group voice call listeners alive even when KLYRO is swiped closed or backgrounded.
 */
class WyzeBackgroundService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        promoteToForeground()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        WyzeNotificationHelper.ensureChannelsAndCleanLegacy(this)
        when (intent?.action) {
            ACTION_STOP -> {
                stopListeners()
                runCatching {
                    ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                }
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_DECLINE_CALL -> {
                promoteToForeground()
                val callId = intent.getStringExtra(WyzeNotificationHelper.EXTRA_CALL_ID).orEmpty()
                WyzeNotificationHelper.cancelCallNotification(this)
                if (callId.isNotBlank()) {
                    declineCallInFirestore(this, callId)
                }
                val uid = Firebase.auth.currentUser?.uid
                if (!uid.isNullOrBlank()) {
                    ensureListeners(applicationContext, uid)
                    return START_STICKY
                }
                stopSelf()
                return START_NOT_STICKY
            }
        }

        promoteToForeground()
        val uid = Firebase.auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            stopListeners()
            runCatching {
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            }
            stopSelf()
            return START_NOT_STICKY
        }
        if (activeUid != uid) {
            stopListeners()
            activeUid = uid
        }
        ensureListeners(applicationContext, uid)
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        if (Firebase.auth.currentUser != null) {
            scheduleRestart(applicationContext)
        }
    }

    override fun onDestroy() {
        if (Firebase.auth.currentUser != null && !explicitlyStopped) {
            scheduleRestart(applicationContext)
        }
        super.onDestroy()
    }

    private fun promoteToForeground() {
        runCatching {
            val notification = WyzeNotificationHelper.buildSilentSyncNotification(this)
            val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0
            }
            ServiceCompat.startForeground(
                this,
                WyzeNotificationHelper.FOREGROUND_SYNC_NOTIFICATION_ID,
                notification,
                serviceType
            )
        }.onFailure { e ->
            Log.w(TAG, "Could not promote to foreground: ${e.message}")
        }
    }

    companion object {
        private const val TAG = "WyzeRealtimeAlerts"
        private const val STALE_CALL_MS = 120_000L
        private const val RESTART_REQUEST_CODE = 7102
        const val ACTION_START = "com.example.wyze.ACTION_START_SYNC"
        const val ACTION_STOP = "com.example.wyze.ACTION_STOP_SYNC"
        const val ACTION_DECLINE_CALL = "com.example.wyze.ACTION_DECLINE_CALL"
        const val ACTION_RESTART_SYNC = "com.example.wyze.ACTION_RESTART_SYNC"

        @Volatile
        private var explicitlyStopped = false

        private var dmListener: ListenerRegistration? = null
        private var groupListener: ListenerRegistration? = null
        private var callListener: ListenerRegistration? = null
        private var groupCallListener: ListenerRegistration? = null
        private var activeUid: String? = null
        private var seededDm = false
        private var seededGroups = false
        private var currentRingingCallId: String? = null
        private var currentRingingGroupCallId: String? = null
        private val lastDmTimeByConv = ConcurrentHashMap<String, Long>()
        private val lastGroupTimeById = ConcurrentHashMap<String, Long>()

        fun start(context: Context) {
            val appContext = context.applicationContext
            WyzeNotificationHelper.ensureChannelsAndCleanLegacy(appContext)
            val uid = Firebase.auth.currentUser?.uid
            if (uid.isNullOrBlank()) {
                explicitlyStopped = true
                stopListeners()
                return
            }
            explicitlyStopped = false
            if (activeUid != uid) {
                stopListeners()
                activeUid = uid
            }
            ensureListeners(appContext, uid)
            runCatching {
                val svcIntent = Intent(appContext, WyzeBackgroundService::class.java).apply {
                    action = ACTION_START
                }
                ContextCompat.startForegroundService(appContext, svcIntent)
            }.onFailure { e ->
                // Android 12+ may restrict starting FGS from certain background contexts;
                // direct listeners remain attached whenever the process is alive.
                Log.w(TAG, "startForegroundService fallback: ${e.message}")
            }
        }

        fun stop(context: Context) {
            val appContext = context.applicationContext
            explicitlyStopped = true
            WyzeNotificationHelper.ensureChannelsAndCleanLegacy(appContext)
            cancelScheduledRestart(appContext)
            stopListeners()
            runCatching {
                val stopIntent = Intent(appContext, WyzeBackgroundService::class.java).apply {
                    action = ACTION_STOP
                }
                appContext.startService(stopIntent)
            }.onFailure {
                runCatching { appContext.stopService(Intent(appContext, WyzeBackgroundService::class.java)) }
            }
        }

        private fun scheduleRestart(context: Context) {
            runCatching {
                val restartIntent = Intent(context, BootCompletedReceiver::class.java).apply {
                    action = ACTION_RESTART_SYNC
                }
                val pi = PendingIntent.getBroadcast(
                    context,
                    RESTART_REQUEST_CODE,
                    restartIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
                am.set(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    SystemClock.elapsedRealtime() + 1_500L,
                    pi
                )
            }.onFailure { e ->
                Log.w(TAG, "Failed to schedule service restart: ${e.message}")
            }
        }

        private fun cancelScheduledRestart(context: Context) {
            runCatching {
                val restartIntent = Intent(context, BootCompletedReceiver::class.java).apply {
                    action = ACTION_RESTART_SYNC
                }
                val pi = PendingIntent.getBroadcast(
                    context,
                    RESTART_REQUEST_CODE,
                    restartIntent,
                    PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
                ) ?: return
                val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
                am.cancel(pi)
                pi.cancel()
            }
        }

        private fun declineCallInFirestore(context: Context, callId: String) {
            runCatching {
                val db = FirebaseFirestore.getInstance(context.getString(R.string.firestore_database_id))
                if (callId.startsWith("gcall_")) {
                    val uid = Firebase.auth.currentUser?.uid ?: return
                    db.collection("groupCalls").document(callId)
                        .update(
                            mapOf(
                                "invitedUids" to FieldValue.arrayRemove(uid),
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                } else {
                    db.collection("calls").document(callId)
                        .update(
                            mapOf(
                                "status" to "DECLINED",
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                }
            }
        }

        private fun wakeScreenBriefly(context: Context) {
            runCatching {
                val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
                @Suppress("DEPRECATION")
                val wl = pm.newWakeLock(
                    PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP or PowerManager.ON_AFTER_RELEASE,
                    "klyro:incoming_call_wake"
                )
                wl.acquire(5_000L)
            }
        }

        private fun ensureListeners(appContext: Context, uid: String) {
            val db = try {
                FirebaseFirestore.getInstance(appContext.getString(R.string.firestore_database_id))
            } catch (e: Exception) {
                Log.w(TAG, "Firestore init failed: ${e.message}")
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
                                        MessageType.FILE -> "Sent a file"
                                        else -> "New message"
                                    }
                                }
                                WyzeNotificationHelper.showIncomingMessageNotification(
                                    context = appContext,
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
                                        MessageType.FILE -> "Sent a file"
                                        else -> "New message"
                                    }
                                }
                                val preview = if (senderPrefix != null) "$senderPrefix: $rawPreview" else rawPreview
                                WyzeNotificationHelper.showIncomingMessageNotification(
                                    context = appContext,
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
                                    wakeScreenBriefly(appContext)
                                    WyzeNotificationHelper.showIncomingCallNotification(
                                        context = appContext,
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
                            if (currentRingingGroupCallId == null) {
                                WyzeNotificationHelper.cancelCallNotification(appContext)
                            }
                        }
                    }
            }

            if (groupCallListener == null) {
                groupCallListener = db.collection("groupCalls")
                    .whereArrayContains("invitedUids", uid)
                    .addSnapshotListener { snapshots, error ->
                        if (error != null || snapshots == null) return@addSnapshotListener
                        val now = System.currentTimeMillis()
                        var activeCallId: String? = null
                        var activeGroupName = "Group Voice Call"
                        var activeGroupPhoto: String? = null
                        var activeCreatedMs = 0L

                        for (doc in snapshots.documents) {
                            val status = doc.getString("status") ?: continue
                            if (status == "ENDED") continue
                            val activeUids = (doc.get("activeUids") as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
                            if (activeUids.contains(uid)) continue
                            val createdMs = doc.getTimestamp("createdAt")?.toDate()?.time ?: 0L
                            val isFresh = createdMs == 0L || (now - createdMs) <= STALE_CALL_MS
                            if (!isFresh) continue
                            if (activeCallId == null || createdMs > activeCreatedMs) {
                                activeCallId = doc.id
                                activeGroupName = doc.getString("groupName").orEmpty().ifBlank { "Group Voice Call" }
                                activeGroupPhoto = doc.getString("groupPhotoUrl")
                                activeCreatedMs = createdMs
                            }
                        }

                        if (activeCallId != null) {
                            if (activeCallId != currentRingingGroupCallId) {
                                currentRingingGroupCallId = activeCallId
                                if (!ActiveChatTracker.isAppForeground()) {
                                    wakeScreenBriefly(appContext)
                                    WyzeNotificationHelper.showIncomingCallNotification(
                                        context = appContext,
                                        callId = activeCallId,
                                        callerName = activeGroupName,
                                        callerUsername = "",
                                        callerInitials = activeGroupName.take(2).uppercase(),
                                        callerPhotoUrl = activeGroupPhoto
                                    )
                                }
                            }
                        } else if (currentRingingGroupCallId != null) {
                            currentRingingGroupCallId = null
                            if (currentRingingCallId == null) {
                                WyzeNotificationHelper.cancelCallNotification(appContext)
                            }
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
            groupCallListener?.remove()
            groupCallListener = null
            activeUid = null
            seededDm = false
            seededGroups = false
            currentRingingCallId = null
            currentRingingGroupCallId = null
            lastDmTimeByConv.clear()
            lastGroupTimeById.clear()
        }
    }
}
