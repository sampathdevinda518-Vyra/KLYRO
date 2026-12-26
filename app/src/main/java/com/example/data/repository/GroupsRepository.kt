package com.example.data.repository

import android.content.Context
import com.example.R
import com.example.data.remote.OperationType
import com.example.data.remote.handleFirestoreError
import com.example.model.ChatHelpers
import com.example.model.ChatMessage
import com.example.model.DirectoryEntry
import com.example.model.GroupChat
import com.example.model.MessageType
import com.example.model.ReplyTarget
import com.example.model.UserProfile
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.UUID

/**
 * Manages group chats under /groups/{groupId} (completely separate from 1-on-1 conversations).
 */
class GroupsRepository(private val db: FirebaseFirestore) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private val auth = Firebase.auth

    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in.")

    fun observeGroups(): Flow<List<GroupChat>> = flow {
        val uid = requireUserId()
        emitAll(
            db.collection("groups")
                .whereArrayContains("memberUids", uid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(GroupChat::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.lastMessageAt?.toDate()?.time ?: 0L }
                }
                .catch { error ->
                    val fsErr = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsErr == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(fsErr ?: error, OperationType.LIST, "groups")
                    }
                    emit(emptyList())
                }
        )
    }

    suspend fun createGroup(
        me: UserProfile,
        rawName: String,
        photoUrl: String?,
        initialMembers: List<DirectoryEntry>
    ): Result<String> {
        val uid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        val name = rawName.trim().take(60)
        if (name.isEmpty()) return Result.failure(IllegalArgumentException("Group name cannot be empty."))

        val membersMap = linkedMapOf<String, Map<String, Any?>>()
        membersMap[uid] = memberMapOf(uid, me.displayName, me.username, me.avatarInitials, me.photoUrl)
        initialMembers
            .filter { it.userId.isNotBlank() && it.userId != uid }
            .take(49)
            .forEach { entry ->
                membersMap[entry.userId] = memberMapOf(
                    entry.userId,
                    entry.displayName,
                    entry.username,
                    entry.avatarInitials,
                    entry.photoUrl
                )
            }
        val memberUids = membersMap.keys.toList()
        val groupId = "grp_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}"
        val unread = memberUids.associateWith { 0L }

        val payload = buildMap<String, Any> {
            put("name", name)
            photoUrl?.takeIf { it.isNotBlank() && it.length <= 80_000 }?.let { put("photoUrl", it) }
            put("initials", ChatHelpers.initialsFor(name))
            put("adminId", uid)
            put("memberUids", memberUids)
            put("members", membersMap)
            put("lastMessagePreview", "${me.displayName} created \"$name\"")
            put("lastMessageType", MessageType.NONE.name)
            put("lastMessageSenderId", uid)
            put("lastMessageSenderName", me.displayName.take(50))
            put("lastMessageAt", FieldValue.serverTimestamp())
            put("unreadCounts", unread)
            put("typingAt", emptyMap<String, Any>())
            put("createdAt", FieldValue.serverTimestamp())
            put("updatedAt", FieldValue.serverTimestamp())
        }
        return try {
            db.collection("groups").document(groupId).set(payload).await()
            Result.success(groupId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, "groups/$groupId")
            Result.failure(e)
        }
    }

    suspend fun updateGroupInfo(groupId: String, rawName: String, photoUrl: String?): Result<Unit> {
        val name = rawName.trim().take(60)
        if (name.isEmpty()) return Result.failure(IllegalArgumentException("Group name cannot be empty."))
        val updates = buildMap<String, Any> {
            put("name", name)
            put("initials", ChatHelpers.initialsFor(name))
            put("updatedAt", FieldValue.serverTimestamp())
            if (photoUrl != null) {
                if (photoUrl.isBlank()) put("photoUrl", FieldValue.delete())
                else if (photoUrl.length <= 80_000) put("photoUrl", photoUrl)
            }
        }
        return try {
            requireUserId()
            db.collection("groups").document(groupId).update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "groups/$groupId")
            Result.failure(e)
        }
    }

    suspend fun addMember(group: GroupChat, entry: DirectoryEntry): Result<Unit> {
        if (entry.userId in group.memberUids) {
            return Result.failure(IllegalStateException("@${entry.username} is already in this group."))
        }
        if (group.memberUids.size >= 50) {
            return Result.failure(IllegalStateException("Group limit of 50 members reached."))
        }
        val newUids = (group.memberUids + entry.userId).distinct()
        val newMembers = group.members.toMutableMap().apply {
            put(
                entry.userId,
                memberMapOf(entry.userId, entry.displayName, entry.username, entry.avatarInitials, entry.photoUrl)
            )
        }
        return try {
            requireUserId()
            db.collection("groups").document(group.id)
                .update(
                    mapOf(
                        "memberUids" to newUids,
                        "members" to newMembers,
                        "unreadCounts.${entry.userId}" to 0L,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "groups/${group.id}")
            Result.failure(e)
        }
    }

    suspend fun removeMember(group: GroupChat, memberUid: String): Result<Unit> {
        if (memberUid == group.adminId) {
            return Result.failure(IllegalArgumentException("The group admin cannot be removed."))
        }
        val newUids = group.memberUids.filterNot { it == memberUid }
        val newMembers = group.members.toMutableMap().apply { remove(memberUid) }
        return try {
            requireUserId()
            db.collection("groups").document(group.id)
                .update(
                    mapOf(
                        "memberUids" to newUids,
                        "members" to newMembers,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "groups/${group.id}")
            Result.failure(e)
        }
    }

    suspend fun leaveGroup(group: GroupChat): Result<Unit> {
        val uid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        return try {
            val ref = db.collection("groups").document(group.id)
            if (group.memberUids.size <= 1) {
                ref.delete().await()
            } else {
                val newUids = group.memberUids.filterNot { it == uid }
                val newMembers = group.members.toMutableMap().apply { remove(uid) }
                val updates = mutableMapOf<String, Any>(
                    "memberUids" to newUids,
                    "members" to newMembers,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (group.adminId == uid) {
                    updates["adminId"] = newUids.first()
                }
                ref.update(updates).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "groups/${group.id}")
            Result.failure(e)
        }
    }

    fun observeGroupMessages(groupId: String, pageLimit: Long): Flow<List<ChatMessage>> = flow {
        val uid = requireUserId()
        val path = "groups/$groupId/messages"
        emitAll(
            db.collection("groups").document(groupId)
                .collection("messages")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(pageLimit.coerceIn(20L, 400L))
                .snapshots()
                .map { snap ->
                    snap.toObjects(ChatMessage::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedBy { it.createdAt?.toDate()?.time ?: Long.MAX_VALUE }
                }
                .catch { error ->
                    val fsErr = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsErr == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(fsErr ?: error, OperationType.LIST, path)
                    }
                    emit(emptyList())
                }
        )
    }

    suspend fun sendGroupMessage(
        group: GroupChat,
        me: UserProfile,
        type: MessageType,
        preview: String,
        extraFields: Map<String, Any>,
        replyTo: ReplyTarget? = null
    ): Result<Unit> {
        val uid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        val groupRef = db.collection("groups").document(group.id)
        val msgRef = groupRef.collection("messages").document()
        val msgPayload = buildMap<String, Any> {
            put("senderId", uid)
            put("senderUsername", me.username)
            put("senderDisplayName", me.displayName.take(50))
            put("participantUids", group.memberUids)
            put("type", type.name)
            putAll(extraFields)
            replyTo?.let {
                put("replyToId", it.messageId)
                put("replyToSenderName", it.senderName.take(50))
                put("replyToPreview", it.preview.take(160))
                put("replyToType", it.type.name)
            }
            put("readBy", listOf(uid))
            put("createdAt", FieldValue.serverTimestamp())
        }
        val groupUpdate = mutableMapOf<String, Any>(
            "lastMessagePreview" to preview.take(160),
            "lastMessageType" to type.name,
            "lastMessageSenderId" to uid,
            "lastMessageSenderName" to me.displayName.take(50),
            "lastMessageAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp(),
            "typingAt.$uid" to FieldValue.delete()
        )
        group.memberUids.filter { it != uid }.forEach { memberUid ->
            groupUpdate["unreadCounts.$memberUid"] = FieldValue.increment(1L)
        }
        return try {
            db.runBatch { batch ->
                batch.set(msgRef, msgPayload)
                batch.update(groupRef, groupUpdate)
            }.await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, msgRef.path)
            Result.failure(e)
        }
    }

    suspend fun clearUnread(groupId: String) {
        val uid = auth.currentUser?.uid ?: return
        runCatching {
            db.collection("groups").document(groupId)
                .update("unreadCounts.$uid", 0L)
                .await()
        }
    }

    suspend fun setTyping(groupId: String, isTyping: Boolean) {
        val uid = auth.currentUser?.uid ?: return
        runCatching {
            db.collection("groups").document(groupId)
                .update(
                    "typingAt.$uid",
                    if (isTyping) FieldValue.serverTimestamp() else FieldValue.delete()
                )
                .await()
        }
    }

    suspend fun markGroupMessagesRead(groupId: String, messages: List<ChatMessage>) {
        val uid = auth.currentUser?.uid ?: return
        val unread = messages.filter { it.senderId != uid && uid !in it.readBy }
        if (unread.isEmpty()) return
        runCatching {
            db.runBatch { batch ->
                unread.take(25).forEach { msg ->
                    val ref = db.collection("groups").document(groupId)
                        .collection("messages").document(msg.id)
                    val updatedReadBy = (msg.readBy + uid).distinct().take(50)
                    batch.update(ref, mapOf("readBy" to updatedReadBy))
                }
            }.await()
        }
    }

    suspend fun toggleReaction(groupId: String, message: ChatMessage, emoji: String): Result<Unit> {
        val uid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        val current = message.reactions[uid]
        val value: Any = if (current == emoji) FieldValue.delete() else emoji
        return try {
            db.collection("groups").document(groupId)
                .collection("messages").document(message.id)
                .update("reactions.$uid", value)
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun editGroupMessage(groupId: String, messageId: String, rawText: String): Result<Unit> {
        val text = rawText.trim()
        if (text.isEmpty() || text.length > 2000) {
            return Result.failure(IllegalArgumentException("Message must be 1–2000 characters."))
        }
        return try {
            requireUserId()
            db.collection("groups").document(groupId)
                .collection("messages").document(messageId)
                .update(mapOf("text" to text, "editedAt" to FieldValue.serverTimestamp()))
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun softDeleteGroupMessage(groupId: String, messageId: String): Result<Unit> = try {
        requireUserId()
        db.collection("groups").document(groupId)
            .collection("messages").document(messageId)
            .update(
                mapOf(
                    "isDeleted" to true,
                    "text" to "This message was deleted",
                    "imageUrl" to FieldValue.delete(),
                    "imageBase64" to FieldValue.delete(),
                    "videoUrl" to FieldValue.delete(),
                    "fileUrl" to FieldValue.delete(),
                    "isEncrypted" to FieldValue.delete(),
                    "encKeys" to FieldValue.delete(),
                    "audioBase64" to FieldValue.delete(),
                    "waveform" to FieldValue.delete()
                )
            )
            .await()
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    private fun memberMapOf(
        uid: String,
        displayName: String,
        username: String,
        initials: String,
        photoUrl: String?
    ): Map<String, Any?> = buildMap {
        put("userId", uid)
        put("displayName", displayName.take(50))
        put("username", username)
        put("initials", initials.ifBlank { "WZ" }.take(3))
        photoUrl?.takeIf { it.isNotBlank() && it.length <= 80_000 }?.let { put("photoUrl", it) }
    }
}
