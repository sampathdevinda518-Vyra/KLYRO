package com.example.call

import androidx.annotation.Keep
import com.example.model.CallType
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties

enum class CallPhase {
    IDLE,
    OUTGOING,
    INCOMING,
    CONNECTING,
    CONNECTED,
    ENDED
}

@Keep
@IgnoreExtraProperties
data class VoiceCallDoc(
    @DocumentId val id: String = "",
    val conversationId: String = "",
    val participantUids: List<String> = emptyList(),
    val callerId: String = "",
    val calleeId: String = "",
    val callerDisplayName: String = "",
    val calleeDisplayName: String = "",
    val callerUsername: String = "",
    val calleeUsername: String = "",
    val callerInitials: String = "",
    val calleeInitials: String = "",
    val callerPhotoUrl: String? = null,
    val calleePhotoUrl: String? = null,
    val callType: String = CallType.AUDIO.name,
    val status: String = "RINGING",
    val offerSdp: String = "",
    val answerSdp: String? = null,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)

data class CallUiState(
    val phase: CallPhase = CallPhase.IDLE,
    val callId: String? = null,
    val isCaller: Boolean = false,
    val peerUid: String = "",
    val peerDisplayName: String = "",
    val peerUsername: String = "",
    val peerInitials: String = "WZ",
    val peerPhotoUrl: String? = null,
    val isMuted: Boolean = false,
    val isSpeakerOn: Boolean = false,
    val durationSec: Long = 0L,
    val endReason: String? = null
)
