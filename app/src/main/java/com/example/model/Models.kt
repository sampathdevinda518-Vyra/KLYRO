package com.example.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.PropertyName

enum class VisualMode(
    val label: String,
    val description: String
) {
    PERFORMANCE("Performance", "1GB–2GB RAM · Flat obsidian, zero animations for max speed & battery life"),
    BALANCED("Balanced", "4GB–6GB RAM · Smooth subtle crimson glow & light glass panels (recommended)"),
    APPEARANCE("Appearance", "6GB+ RAM · Full dynamic crimson glow shift and richer glass cards")
}

enum class MessageType {
    NONE,
    TEXT,
    VOICE,
    IMAGE,
    VIDEO,
    FILE;

    companion object {
        fun fromRaw(raw: String?): MessageType =
            entries.firstOrNull { it.name == raw } ?: TEXT
    }
}

enum class StoryMediaType {
    TEXT,
    IMAGE,
    VIDEO;

    companion object {
        fun fromRaw(raw: String?): StoryMediaType =
            entries.firstOrNull { it.name == raw } ?: TEXT
    }
}

enum class CallType {
    AUDIO,
    VIDEO;

    companion object {
        fun fromRaw(raw: String?): CallType =
            entries.firstOrNull { it.name == raw } ?: AUDIO
    }
}

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val docId: String = "",
    val userId: String = "",
    val username: String = "",
    val displayName: String = "",
    val email: String? = null,
    val photoUrl: String? = null,
    val avatarInitials: String = "",
    val createdAt: Timestamp? = null,
    val lastSeen: Timestamp? = null,
    val e2eePublicKey: String? = null,
    val e2eeDevices: Map<String, String> = emptyMap()
)

@Keep
@IgnoreExtraProperties
data class DirectoryEntry(
    @DocumentId val docId: String = "",
    val userId: String = "",
    val username: String = "",
    val displayName: String = "",
    val photoUrl: String? = null,
    val avatarInitials: String = "",
    val createdAt: Timestamp? = null,
    val lastSeen: Timestamp? = null,
    val e2eePublicKey: String? = null,
    val e2eeDevices: Map<String, String> = emptyMap()
)

@Keep
@IgnoreExtraProperties
data class Friendship(
    @DocumentId val id: String = "",
    val uids: List<String> = emptyList(),
    val userA: String = "",
    val userB: String = "",
    val requestedBy: String = "",
    val status: String = "PENDING",
    val displayNameA: String = "",
    val displayNameB: String = "",
    val usernameA: String = "",
    val usernameB: String = "",
    val initialsA: String = "",
    val initialsB: String = "",
    val photoUrlA: String? = null,
    val photoUrlB: String? = null,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    val isAccepted: Boolean get() = status == "ACCEPTED"
    fun isIncomingFor(myUid: String): Boolean = status == "PENDING" && requestedBy != myUid
    fun isOutgoingFor(myUid: String): Boolean = status == "PENDING" && requestedBy == myUid
    fun peerUid(myUid: String): String = if (userA == myUid) userB else userA
    fun peerDisplayName(myUid: String): String = if (userA == myUid) displayNameB else displayNameA
    fun peerUsername(myUid: String): String = if (userA == myUid) usernameB else usernameA
    fun peerInitials(myUid: String): String = if (userA == myUid) initialsB else initialsA
    fun peerPhotoUrl(myUid: String): String? = if (userA == myUid) photoUrlB else photoUrlA
}

@Keep
@IgnoreExtraProperties
data class Conversation(
    @DocumentId val id: String = "",
    val participantUids: List<String> = emptyList(),
    val userA: String = "",
    val userB: String = "",
    val displayNameA: String = "",
    val displayNameB: String = "",
    val usernameA: String = "",
    val usernameB: String = "",
    val initialsA: String = "",
    val initialsB: String = "",
    val photoUrlA: String? = null,
    val photoUrlB: String? = null,
    val lastMessagePreview: String = "",
    val lastMessageType: String = MessageType.NONE.name,
    val lastMessageSenderId: String = "",
    val lastMessageAt: Timestamp? = null,
    val unreadCounts: Map<String, Long> = emptyMap(),
    val typingAt: Map<String, Timestamp> = emptyMap(),
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    fun peerUid(myUid: String): String = if (userA == myUid) userB else userA
    fun peerDisplayName(myUid: String): String = if (userA == myUid) displayNameB else displayNameA
    fun peerUsername(myUid: String): String = if (userA == myUid) usernameB else usernameA
    fun peerInitials(myUid: String): String = if (userA == myUid) initialsB else initialsA
    fun peerPhotoUrl(myUid: String): String? = if (userA == myUid) photoUrlB else photoUrlA
    fun unreadCountFor(uid: String): Int = (unreadCounts[uid] ?: 0L).toInt().coerceAtLeast(0)
    fun isPeerTyping(myUid: String, nowMs: Long): Boolean {
        val ts = typingAt[peerUid(myUid)] ?: return false
        return (nowMs - ts.toDate().time) <= ChatHelpers.TYPING_TTL_MS
    }
}

@Keep
@IgnoreExtraProperties
data class GroupMemberInfo(
    val userId: String = "",
    val displayName: String = "",
    val username: String = "",
    val initials: String = "WZ",
    val photoUrl: String? = null
)

@Keep
@IgnoreExtraProperties
data class GroupChat(
    @DocumentId val id: String = "",
    val name: String = "",
    val photoUrl: String? = null,
    val initials: String = "GR",
    val adminId: String = "",
    val memberUids: List<String> = emptyList(),
    val members: Map<String, Map<String, Any?>> = emptyMap(),
    val lastMessagePreview: String = "",
    val lastMessageType: String = MessageType.NONE.name,
    val lastMessageSenderId: String = "",
    val lastMessageSenderName: String = "",
    val lastMessageAt: Timestamp? = null,
    val unreadCounts: Map<String, Long> = emptyMap(),
    val typingAt: Map<String, Timestamp> = emptyMap(),
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    fun unreadCountFor(uid: String): Int = (unreadCounts[uid] ?: 0L).toInt().coerceAtLeast(0)

    fun memberInfo(uid: String): GroupMemberInfo {
        val m = members[uid] ?: return GroupMemberInfo(userId = uid, displayName = "Member", username = "member")
        return GroupMemberInfo(
            userId = uid,
            displayName = (m["displayName"] as? String).orEmpty().ifBlank { "Member" },
            username = (m["username"] as? String).orEmpty(),
            initials = (m["initials"] as? String).orEmpty().ifBlank { "WZ" },
            photoUrl = m["photoUrl"] as? String
        )
    }

    fun allMembersList(): List<GroupMemberInfo> =
        memberUids.map { memberInfo(it) }

    fun typingNamesExcluding(myUid: String, nowMs: Long): List<String> =
        typingAt.entries
            .filter { (uid, ts) -> uid != myUid && (nowMs - ts.toDate().time) <= ChatHelpers.TYPING_TTL_MS }
            .map { (uid, _) -> memberInfo(uid).displayName.substringBefore(" ") }
}

@Keep
@IgnoreExtraProperties
data class ChatMessage(
    @DocumentId val id: String = "",
    val senderId: String = "",
    val senderUsername: String = "",
    val senderDisplayName: String? = null,
    val participantUids: List<String> = emptyList(),
    val type: String = MessageType.TEXT.name,
    val text: String? = null,
    val imageUrl: String? = null,
    val imageBase64: String? = null,
    val imageMime: String? = null,
    val videoUrl: String? = null,
    val videoMime: String? = null,
    val videoDurationMs: Long? = null,
    val audioBase64: String? = null,
    val audioDurationMs: Long? = null,
    val waveform: List<Double>? = null,
    val fileUrl: String? = null,
    val fileName: String? = null,
    val fileMime: String? = null,
    val fileSize: Long? = null,
    @get:PropertyName("isEncrypted")
    @set:PropertyName("isEncrypted")
    var isEncrypted: Boolean = false,
    val encVersion: Int? = null,
    val encMime: String? = null,
    val encFileName: String? = null,
    val encSize: Long? = null,
    val encKeys: Map<String, Map<String, String>> = emptyMap(),
    @get:PropertyName("isDeleted")
    @set:PropertyName("isDeleted")
    var isDeleted: Boolean = false,
    val editedAt: Timestamp? = null,
    val reactions: Map<String, String> = emptyMap(),
    val replyToId: String? = null,
    val replyToSenderName: String? = null,
    val replyToPreview: String? = null,
    val replyToType: String? = null,
    val readBy: List<String> = emptyList(),
    val createdAt: Timestamp? = null
) {
    val messageType: MessageType get() = MessageType.fromRaw(type)
    val isEdited: Boolean get() = editedAt != null && !isDeleted
    val hasReply: Boolean get() = !replyToId.isNullOrBlank()
    val effectiveMime: String? get() = encMime ?: fileMime ?: imageMime ?: videoMime
    val effectiveFileName: String? get() = encFileName ?: fileName
    val effectiveFileSize: Long? get() = encSize ?: fileSize
}

data class ReplyTarget(
    val messageId: String,
    val senderName: String,
    val preview: String,
    val type: MessageType
)

@Keep
@IgnoreExtraProperties
data class CallLogEntry(
    @DocumentId val id: String = "",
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
    val status: String = "COMPLETED",
    val durationSec: Long = 0L,
    val deletedBy: List<String> = emptyList(),
    val createdAt: Timestamp? = null
) {
    val isVideo: Boolean get() = callType == CallType.VIDEO.name
    fun isOutgoing(myUid: String): Boolean = callerId == myUid
    fun isMissedFor(myUid: String): Boolean =
        calleeId == myUid && (status == "MISSED" || (status == "DECLINED" && durationSec == 0L))
    fun peerUid(myUid: String): String = if (callerId == myUid) calleeId else callerId
    fun peerDisplayName(myUid: String): String = if (callerId == myUid) calleeDisplayName else callerDisplayName
    fun peerUsername(myUid: String): String = if (callerId == myUid) calleeUsername else callerUsername
    fun peerInitials(myUid: String): String = if (callerId == myUid) calleeInitials else callerInitials
    fun peerPhotoUrl(myUid: String): String? = if (callerId == myUid) calleePhotoUrl else callerPhotoUrl
}

@Keep
@IgnoreExtraProperties
data class Story(
    @DocumentId val id: String = "",
    val authorId: String = "",
    val authorUsername: String = "",
    val authorDisplayName: String = "",
    val authorInitials: String = "",
    val authorPhotoUrl: String? = null,
    val mediaType: String = StoryMediaType.TEXT.name,
    val text: String? = null,
    val bgColorHex: String? = null,
    val imageUrl: String? = null,
    val imageBase64: String? = null,
    val videoUrl: String? = null,
    val viewerUids: List<String> = emptyList(),
    val createdAt: Timestamp? = null,
    val expiresAt: Timestamp? = null
) {
    val storyMediaType: StoryMediaType get() = StoryMediaType.fromRaw(mediaType)
}

data class StoryGroup(
    val authorId: String,
    val authorUsername: String,
    val authorDisplayName: String,
    val authorInitials: String,
    val authorPhotoUrl: String?,
    val stories: List<Story>,
    val hasUnviewed: Boolean
)

data class StoryViewerInfo(
    val userId: String,
    val displayName: String,
    val username: String,
    val initials: String,
    val photoUrl: String?
)

data class ViewedUserProfile(
    val userId: String,
    val username: String,
    val displayName: String,
    val initials: String,
    val photoUrl: String?,
    val createdAt: Timestamp? = null
)

object ChatHelpers {
    private val usernameRegex = Regex("^[a-z0-9_]{3,24}$")

    fun normalizeUsername(raw: String): String =
        raw.trim().removePrefix("@").lowercase()

    fun isValidUsername(raw: String): Boolean =
        usernameRegex.matches(normalizeUsername(raw))

    fun suggestUsername(displayName: String?, email: String?, uid: String): String {
        val seed = (displayName?.takeIf { it.isNotBlank() }
            ?: email?.substringBefore("@")
            ?: "user")
            .lowercase()
            .replace(Regex("[^a-z0-9_]"), "_")
            .replace(Regex("_+"), "_")
            .trim('_')
            .take(18)
        val suffix = uid.lowercase().replace(Regex("[^a-z0-9]"), "").take(4).ifEmpty { "01" }
        val combined = if (seed.length >= 3) seed else "${seed}_$suffix"
        return combined.take(24).padEnd(3, '0')
    }

    fun initialsFor(displayName: String): String {
        val parts = displayName.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        return when {
            parts.size >= 2 -> "${parts[0].first().uppercaseChar()}${parts[1].first().uppercaseChar()}"
            parts.size == 1 -> parts[0].take(2).uppercase()
            else -> "WZ"
        }
    }

    fun conversationIdFor(uid1: String, uid2: String): String {
        val sorted = listOf(uid1, uid2).sorted()
        return "${sorted[0]}_${sorted[1]}"
    }

    fun friendshipIdFor(uid1: String, uid2: String): String = conversationIdFor(uid1, uid2)

    fun messagePreviewFor(msg: ChatMessage): String = when {
        msg.isDeleted -> "This message was deleted"
        msg.messageType == MessageType.IMAGE -> msg.text?.takeIf { it.isNotBlank() }?.let { "Photo: $it" } ?: "Photo"
        msg.messageType == MessageType.VIDEO -> msg.text?.takeIf { it.isNotBlank() }?.let { "Video: $it" } ?: "Video"
        msg.messageType == MessageType.VOICE -> "Voice note (${formatDuration(msg.audioDurationMs ?: 0L)})"
        msg.messageType == MessageType.FILE -> msg.effectiveFileName?.takeIf { it.isNotBlank() }?.let { "File: $it" } ?: "File"
        else -> msg.text.orEmpty().ifBlank { "Message" }
    }.take(160)

    fun formatTime(timestamp: Timestamp?): String {
        if (timestamp == null) return ""
        val cal = java.util.Calendar.getInstance().apply { time = timestamp.toDate() }
        val now = java.util.Calendar.getInstance()
        val sameDay = cal.get(java.util.Calendar.YEAR) == now.get(java.util.Calendar.YEAR) &&
            cal.get(java.util.Calendar.DAY_OF_YEAR) == now.get(java.util.Calendar.DAY_OF_YEAR)
        val fmt = if (sameDay) {
            java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
        } else {
            java.text.SimpleDateFormat("MMM d", java.util.Locale.getDefault())
        }
        return fmt.format(timestamp.toDate())
    }

    fun formatDuration(ms: Long): String {
        val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
        val mins = totalSeconds / 60L
        val secs = totalSeconds % 60L
        return String.format(java.util.Locale.US, "%d:%02d", mins, secs)
    }

    const val ONLINE_TTL_MS = 180_000L
    const val TYPING_TTL_MS = 7_500L

    fun isEffectivelyOnline(presence: UserPresence?, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (presence == null || !presence.isOnline) return false
        val seenMs = presence.lastSeen?.toDate()?.time ?: return false
        return (nowMs - seenMs) <= ONLINE_TTL_MS
    }

    fun formatLastSeen(timestamp: Timestamp?, nowMs: Long = System.currentTimeMillis()): String {
        if (timestamp == null) return "Offline"
        val date = timestamp.toDate()
        val diffMs = (nowMs - date.time).coerceAtLeast(0L)
        val mins = diffMs / 60_000L
        if (mins < 1L) return "Last seen just now"
        if (mins < 60L) return "Last seen ${mins}m ago"

        val cal = java.util.Calendar.getInstance().apply { time = date }
        val now = java.util.Calendar.getInstance().apply { timeInMillis = nowMs }
        val timeStr = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(date)

        val sameDay = cal.get(java.util.Calendar.YEAR) == now.get(java.util.Calendar.YEAR) &&
            cal.get(java.util.Calendar.DAY_OF_YEAR) == now.get(java.util.Calendar.DAY_OF_YEAR)
        if (sameDay) return "Last seen today at $timeStr"

        val yesterday = java.util.Calendar.getInstance().apply {
            timeInMillis = nowMs
            add(java.util.Calendar.DAY_OF_YEAR, -1)
        }
        val isYesterday = cal.get(java.util.Calendar.YEAR) == yesterday.get(java.util.Calendar.YEAR) &&
            cal.get(java.util.Calendar.DAY_OF_YEAR) == yesterday.get(java.util.Calendar.DAY_OF_YEAR)
        if (isYesterday) return "Last seen yesterday at $timeStr"

        val dayStr = java.text.SimpleDateFormat("MMM d", java.util.Locale.getDefault()).format(date)
        return "Last seen $dayStr at $timeStr"
    }

    fun formatPresenceLabel(presence: UserPresence?, nowMs: Long = System.currentTimeMillis()): String =
        if (isEffectivelyOnline(presence, nowMs)) "Online"
        else formatLastSeen(presence?.lastSeen, nowMs)

    fun extractEmojiOnlyList(raw: String?): List<String>? {
        val text = raw?.trim() ?: return null
        if (text.isEmpty() || text.length > 32) return null
        val compact = text.replace(Regex("\\s+"), "")
        if (compact.isEmpty()) return null

        val iterator = java.text.BreakIterator.getCharacterInstance()
        iterator.setText(compact)
        val clusters = mutableListOf<String>()
        var start = iterator.first()
        var end = iterator.next()
        while (end != java.text.BreakIterator.DONE) {
            val cluster = compact.substring(start, end)
            if (!isEmojiCluster(cluster)) return null
            clusters.add(cluster)
            if (clusters.size > 3) return null
            start = end
            end = iterator.next()
        }
        return clusters.takeIf { it.isNotEmpty() }
    }

    private fun isEmojiCluster(cluster: String): Boolean {
        if (cluster.isEmpty()) return false
        var hasEmojiSignal = false
        var i = 0
        while (i < cluster.length) {
            val cp = cluster.codePointAt(i)
            i += Character.charCount(cp)
            val isEmojiCp =
                cp in 0x1F300..0x1FAFF ||
                    cp in 0x2600..0x27BF ||
                    cp in 0x2300..0x23FF ||
                    cp in 0x1F1E6..0x1F1FF ||
                    cp == 0x2764 || cp == 0x2665 || cp == 0x26A1 || cp == 0x2B50 ||
                    cp == 0x2728 || cp == 0x2705 || cp == 0x2753 || cp == 0x2757 ||
                    cp == 0x2600 || cp == 0x2615 || cp == 0x263A || cp == 0x270C
            val isJoinerOrMod =
                cp == 0xFE0F || cp == 0xFE0E || cp == 0x200D ||
                    cp in 0x1F3FB..0x1F3FF
            if (isEmojiCp) {
                hasEmojiSignal = true
            } else if (!isJoinerOrMod) {
                return false
            }
        }
        return hasEmojiSignal
    }
}

@Keep
@IgnoreExtraProperties
data class UserPresence(
    @DocumentId val docId: String = "",
    val userId: String = "",
    @get:PropertyName("isOnline")
    @set:PropertyName("isOnline")
    var isOnline: Boolean = false,
    val lastSeen: Timestamp? = null
)
