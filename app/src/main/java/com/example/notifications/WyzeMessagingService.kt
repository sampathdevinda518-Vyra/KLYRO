package com.example.notifications

import android.content.Context
import android.util.Log
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import java.security.MessageDigest

/**
 * Firebase Cloud Messaging service for receiving push notifications when WYZE is
 * in the background or completely closed.
 */
class WyzeMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        saveTokenForCurrentUser(applicationContext, token)
    }

    override fun onMessageReceived(remoteMessage: RemoteMessage) {
        super.onMessageReceived(remoteMessage)
        val data = remoteMessage.data
        val conversationId = data["conversationId"] ?: data["groupId"] ?: return
        val isGroup = !data["groupId"].isNullOrBlank() || data["isGroup"] == "true"

        if (!ActiveChatTracker.shouldNotifyFor(conversationId)) return

        val senderName = data["senderName"]
            ?: remoteMessage.notification?.title
            ?: "New Message"
        val preview = data["message"]
            ?: data["body"]
            ?: remoteMessage.notification?.body
            ?: "Sent a message"
        val senderInitials = data["senderInitials"] ?: senderName.take(2)
        val senderPhotoUrl = data["senderPhotoUrl"]
        val ts = data["timestampMs"]?.toLongOrNull() ?: System.currentTimeMillis()

        WyzeNotificationHelper.showIncomingMessageNotification(
            context = applicationContext,
            conversationId = conversationId,
            senderName = senderName,
            senderInitials = senderInitials,
            senderPhotoUrl = senderPhotoUrl,
            preview = preview,
            messageTimestampMs = ts,
            isGroup = isGroup
        )
    }

    companion object {
        private const val TAG = "WyzeFCM"

        fun syncCurrentFcmToken(context: Context) {
            runCatching {
                FirebaseMessaging.getInstance().token
                    .addOnSuccessListener { token ->
                        if (!token.isNullOrBlank()) {
                            saveTokenForCurrentUser(context.applicationContext, token)
                        }
                    }
                    .addOnFailureListener { e ->
                        Log.w(TAG, "FCM token fetch skipped: ${e.message}")
                    }
            }
        }

        fun saveTokenForCurrentUser(context: Context, token: String) {
            val uid = Firebase.auth.currentUser?.uid ?: return
            if (token.length < 10 || token.length > 512) return
            val tokenId = "tok_" + MessageDigest.getInstance("SHA-256")
                .digest(token.toByteArray())
                .joinToString("") { "%02x".format(it) }
                .take(24)

            runCatching {
                val db = FirebaseFirestore.getInstance(
                    context.getString(R.string.firestore_database_id)
                )
                db.collection("users").document(uid)
                    .collection("fcmTokens").document(tokenId)
                    .set(
                        mapOf(
                            "token" to token,
                            "platform" to "android",
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
            }.onFailure {
                Log.w(TAG, "Could not persist FCM token: ${it.message}")
            }
        }
    }
}
