package com.example.data.repository

import android.content.Context
import com.example.R
import com.example.data.remote.OperationType
import com.example.data.remote.handleFirestoreError
import com.example.model.ChatHelpers
import com.example.model.ChatMessage
import com.example.model.Conversation
import com.example.model.DirectoryEntry
import com.example.model.MessageType
import com.example.model.ReplyTarget
import com.example.model.Story
import com.example.model.StoryMediaType
import com.example.model.UserProfile
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class ChatRepository(private val db: FirebaseFirestore) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private val auth = Firebase.auth

    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in before accessing Firestore.")

    fun observeMyProfile(): Flow<UserProfile?> = flow {
        val uid = requireUserId()
        val path = "users/$uid"
        emitAll(
            db.collection("users").document(uid)
                .snapshots()
                .map { snapshot ->
                    if (!snapshot.exists()) null
                    else snapshot.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    val fsErr = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsErr == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(fsErr ?: error, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    suspend fun createOrCompleteProfile(
        rawUsername: String,
        rawDisplayName: String,
        email: String?
    ): Result<UserProfile> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in."))
        val username = ChatHelpers.normalizeUsername(rawUsername)
        val displayName = rawDisplayName.trim().take(50)
        if (!ChatHelpers.isValidUsername(username)) {
            return Result.failure(IllegalArgumentException("Username must be 3–24 lowercase letters, numbers, or underscores."))
        }
        if (displayName.isEmpty()) {
            return Result.failure(IllegalArgumentException("Display name cannot be empty."))
        }
        val initials = ChatHelpers.initialsFor(displayName)
        val userRef = db.collection("users").document(uid)
        val dirRef = db.collection("directory").document(username)

        return try {
            db.runTransaction { tx ->
                val existingDir = tx.get(dirRef)
                if (existingDir.exists() && existingDir.getString("userId") != uid) {
                    throw IllegalStateException("@$username is already taken. Choose another.")
                }
                val userPayload = buildMap<String, Any> {
                    put("userId", uid)
                    put("username", username)
                    put("displayName", displayName)
                    email?.takeIf { it.isNotBlank() && it.length <= 120 }?.let { put("email", it) }
                    put("avatarInitials", initials)
                    put("createdAt", FieldValue.serverTimestamp())
                    put("lastSeen", FieldValue.serverTimestamp())
                }
                val dirPayload = mapOf(
                    "userId" to uid,
                    "username" to username,
                    "displayName" to displayName,
                    "avatarInitials" to initials,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "lastSeen" to FieldValue.serverTimestamp()
                )
                tx.set(userRef, userPayload)
                if (!existingDir.exists()) {
                    tx.set(dirRef, dirPayload)
                }
            }.await()

            Result.success(
                UserProfile(
                    docId = uid,
                    userId = uid,
                    username = username,
                    displayName = displayName,
                    email = email,
                    avatarInitials = initials
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e !is IllegalStateException) {
                handleFirestoreError(e, OperationType.WRITE, "users/$uid")
            }
            Result.failure(e)
        }
    }

    suspend fun updateProfile(
        currentProfile: UserProfile,
        rawDisplayName: String,
        rawUsername: String
    ): Result<Unit> {
        val uid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        val newDisplayName = rawDisplayName.trim().take(50)
        val newUsername = ChatHelpers.normalizeUsername(rawUsername)
        if (newDisplayName.isEmpty()) {
            return Result.failure(IllegalArgumentException("Display name cannot be empty."))
        }
        if (!ChatHelpers.isValidUsername(newUsername)) {
            return Result.failure(IllegalArgumentException("Username must be 3–24 lowercase letters, numbers, or underscores."))
        }
        val newInitials = ChatHelpers.initialsFor(newDisplayName)
        val userRef = db.collection("users").document(uid)
        val oldDirRef = db.collection("directory").document(currentProfile.username)
        val newDirRef = db.collection("directory").document(newUsername)
        val renamed = newUsername != currentProfile.username

        return try {
            db.runTransaction { tx ->
                val userSnap = tx.get(userRef)
                if (renamed) {
                    val target = tx.get(newDirRef)
                    if (target.exists() && target.getString("userId") != uid) {
                        throw IllegalStateException("@$newUsername is already taken.")
                    }
                }
                val photo = userSnap.getString("photoUrl")
                val e2eePub = userSnap.getString("e2eePublicKey")
                val e2eeDev = userSnap.get("e2eeDevices") as? Map<*, *>
                tx.update(
                    userRef,
                    mapOf(
                        "username" to newUsername,
                        "displayName" to newDisplayName,
                        "avatarInitials" to newInitials,
                        "lastSeen" to FieldValue.serverTimestamp()
                    )
                )
                if (renamed) {
                    tx.delete(oldDirRef)
                    val newDirPayload = buildMap<String, Any> {
                        put("userId", uid)
                        put("username", newUsername)
                        put("displayName", newDisplayName)
                        put("avatarInitials", newInitials)
                        if (!photo.isNullOrBlank() && photo.length <= 80_000) put("photoUrl", photo)
                        if (!e2eePub.isNullOrBlank() && e2eePub.length <= 512) put("e2eePublicKey", e2eePub)
                        if (e2eeDev != null && e2eeDev.isNotEmpty() && e2eeDev.size <= 12) put("e2eeDevices", e2eeDev)
                        put("createdAt", FieldValue.serverTimestamp())
                        put("lastSeen", FieldValue.serverTimestamp())
                    }
                    tx.set(newDirRef, newDirPayload)
                } else {
                    tx.update(
                        oldDirRef,
                        mapOf(
                            "displayName" to newDisplayName,
                            "avatarInitials" to newInitials,
                            "lastSeen" to FieldValue.serverTimestamp()
                        )
                    )
                }
            }.await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e !is IllegalStateException) {
                handleFirestoreError(e, OperationType.UPDATE, "users/$uid")
            }
            Result.failure(e)
        }
    }

    suspend fun updateProfilePhoto(
        currentProfile: UserProfile,
        dataUrl: String?
    ): Result<Unit> {
        val uid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        if (dataUrl != null && dataUrl.length > 80_000) {
            return Result.failure(IllegalArgumentException("Profile photo exceeds free-tier limit (80 KB)."))
        }
        val value: Any = dataUrl ?: FieldValue.delete()
        val userRef = db.collection("users").document(uid)
        val dirRef = db.collection("directory").document(currentProfile.username)
        return try {
            val convSnap = db.collection("conversations")
                .whereArrayContains("participantUids", uid)
                .get()
                .await()
            val friendSnap = runCatching {
                db.collection("friendships").whereArrayContains("uids", uid).get().await()
            }.getOrNull()
            val groupSnap = runCatching {
                db.collection("groups").whereArrayContains("memberUids", uid).get().await()
            }.getOrNull()

            db.runBatch { batch ->
                batch.update(
                    userRef,
                    mapOf("photoUrl" to value, "lastSeen" to FieldValue.serverTimestamp())
                )
                batch.update(
                    dirRef,
                    mapOf("photoUrl" to value, "lastSeen" to FieldValue.serverTimestamp())
                )
                convSnap.documents.forEach { doc ->
                    val field = if (doc.getString("userA") == uid) "photoUrlA" else "photoUrlB"
                    batch.update(
                        doc.reference,
                        mapOf(field to value, "updatedAt" to FieldValue.serverTimestamp())
                    )
                }
                friendSnap?.documents?.forEach { doc ->
                    val field = if (doc.getString("userA") == uid) "photoUrlA" else "photoUrlB"
                    batch.update(
                        doc.reference,
                        mapOf(field to value, "updatedAt" to FieldValue.serverTimestamp())
                    )
                }
            }.await()
            // Best-effort sync of member photo inside groups where user is admin or member
            groupSnap?.documents?.forEach { doc ->
                runCatching {
                    val field = "members.$uid.photoUrl"
                    doc.reference.update(field, value).await()
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "users/$uid")
            Result.failure(e)
        }
    }

    suspend fun registerE2eeDeviceKey(context: Context, profile: UserProfile) {
        val uid = auth.currentUser?.uid ?: return
        if (profile.username.isBlank()) return
        runCatching {
            val identity = com.example.security.KlyroMediaCrypto.ensureDeviceIdentity(context)
            val updatedDevices = profile.e2eeDevices.toMutableMap().apply {
                put(identity.deviceId, identity.publicKeySpkiB64)
            }
            // Keep at most 12 devices per user to respect Firestore rules
            val trimmedDevices = updatedDevices.entries.toList().takeLast(12).associate { it.key to it.value }
            db.collection("users").document(uid)
                .update(
                    mapOf(
                        "e2eePublicKey" to identity.publicKeySpkiB64,
                        "e2eeDevices" to trimmedDevices
                    )
                )
                .await()
            db.collection("directory").document(profile.username)
                .update(
                    mapOf(
                        "e2eePublicKey" to identity.publicKeySpkiB64,
                        "e2eeDevices" to trimmedDevices
                    )
                )
                .await()
        }
    }

    suspend fun getE2eeDevicesForUsernames(usernames: List<String>): Map<String, Map<String, String>> {
        val result = linkedMapOf<String, Map<String, String>>()
        usernames
            .map { ChatHelpers.normalizeUsername(it) }
            .filter { ChatHelpers.isValidUsername(it) }
            .distinct()
            .take(50)
            .forEach { username ->
                runCatching {
                    val snap = db.collection("directory").document(username).get().await()
                    if (!snap.exists()) return@runCatching
                    val uid = snap.getString("userId").orEmpty()
                    if (uid.isBlank()) return@runCatching
                    val rawMap = snap.get("e2eeDevices") as? Map<*, *>
                    val deviceMap = linkedMapOf<String, String>()
                    rawMap?.forEach { (k, v) ->
                        if (k is String && v is String && k.isNotBlank() && v.isNotBlank()) {
                            deviceMap[k] = v
                        }
                    }
                    if (deviceMap.isEmpty()) {
                        val single = snap.getString("e2eePublicKey")
                        if (!single.isNullOrBlank()) deviceMap["default"] = single
                    }
                    if (deviceMap.isNotEmpty()) {
                        result[uid] = deviceMap
                    }
                }
            }
        return result
    }

    suspend fun touchLastSeen(): Result<Unit> = try {
        val uid = requireUserId()
        db.collection("users").document(uid)
            .update("lastSeen", FieldValue.serverTimestamp())
            .await()
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        handleFirestoreError(e, OperationType.UPDATE, "users/${auth.currentUser?.uid}")
        Result.failure(e)
    }

    suspend fun setPresence(isOnline: Boolean): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.success(Unit)
        val path = "presence/$uid"
        return try {
            db.collection("presence").document(uid)
                .set(
                    mapOf(
                        "userId" to uid,
                        "isOnline" to isOnline,
                        "lastSeen" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    fun observePresence(peerUid: String): Flow<com.example.model.UserPresence?> = flow {
        val myUid = auth.currentUser?.uid ?: return@flow
        if (peerUid.isBlank()) return@flow
        val path = "presence/$peerUid"
        emitAll(
            db.collection("presence").document(peerUid)
                .snapshots()
                .map { snapshot ->
                    if (!snapshot.exists()) {
                        null
                    } else {
                        val onlineFlag = snapshot.getBoolean("isOnline")
                            ?: snapshot.getBoolean("online")
                            ?: false
                        val seenTs = snapshot.getTimestamp(
                            "lastSeen",
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                        com.example.model.UserPresence(
                            docId = snapshot.id,
                            userId = snapshot.getString("userId") ?: snapshot.id,
                            isOnline = onlineFlag,
                            lastSeen = seenTs
                        )
                    }
                }
                .catch { error ->
                    val fsErr = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsErr == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == myUid) {
                        handleFirestoreError(fsErr ?: error, OperationType.GET, path)
                    }
                    emit(null)
                }
        )
    }

    suspend fun lookupByUsername(rawUsername: String): Result<DirectoryEntry?> {
        val normalized = ChatHelpers.normalizeUsername(rawUsername)
        if (!ChatHelpers.isValidUsername(normalized)) {
            return Result.failure(IllegalArgumentException("Enter a valid @username (3–24 lowercase letters, digits, or _)."))
        }
        return try {
            requireUserId()
            val snap = db.collection("directory").document(normalized).get().await()
            if (!snap.exists()) {
                Result.success(null)
            } else {
                Result.success(
                    snap.toObject(DirectoryEntry::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, "directory/$normalized")
            Result.failure(e)
        }
    }

    fun observeConversations(): Flow<List<Conversation>> = flow {
        val uid = requireUserId()
        val path = "conversations"
        emitAll(
            db.collection(path)
                .whereArrayContains("participantUids", uid)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(Conversation::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.lastMessageAt?.toDate()?.time ?: 0L }
                }
                .catch { error ->
                    val fsErr = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsErr == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(fsErr ?: error, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun startOrOpenConversation(
        me: UserProfile,
        peer: DirectoryEntry
    ): Result<String> {
        val uid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        if (peer.userId == uid) {
            return Result.failure(IllegalArgumentException("You can't start a chat with yourself."))
        }
        val convId = ChatHelpers.conversationIdFor(uid, peer.userId)
        val convRef = db.collection("conversations").document(convId)
        return try {
            val snap = convRef.get().await()
            if (!snap.exists()) {
                val meIsA = uid < peer.userId
                val userA = if (meIsA) uid else peer.userId
                val userB = if (meIsA) peer.userId else uid
                val payload = buildMap<String, Any> {
                    put("participantUids", listOf(userA, userB))
                    put("userA", userA)
                    put("userB", userB)
                    put("displayNameA", if (meIsA) me.displayName else peer.displayName)
                    put("displayNameB", if (meIsA) peer.displayName else me.displayName)
                    put("usernameA", if (meIsA) me.username else peer.username)
                    put("usernameB", if (meIsA) peer.username else me.username)
                    put("initialsA", if (meIsA) me.avatarInitials else peer.avatarInitials)
                    put("initialsB", if (meIsA) peer.avatarInitials else me.avatarInitials)
                    val pA = if (meIsA) me.photoUrl else peer.photoUrl
                    val pB = if (meIsA) peer.photoUrl else me.photoUrl
                    pA?.takeIf { it.isNotBlank() && it.length <= 80_000 }?.let { put("photoUrlA", it) }
                    pB?.takeIf { it.isNotBlank() && it.length <= 80_000 }?.let { put("photoUrlB", it) }
                    put("lastMessagePreview", "Say hello to @${peer.username}")
                    put("lastMessageType", MessageType.NONE.name)
                    put("lastMessageSenderId", uid)
                    put("lastMessageAt", FieldValue.serverTimestamp())
                    put("createdAt", FieldValue.serverTimestamp())
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                convRef.set(payload).await()
            }
            Result.success(convId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "conversations/$convId")
            Result.failure(e)
        }
    }

    fun observeMessages(conversationId: String, pageLimit: Long = 45L): Flow<List<ChatMessage>> = flow {
        val uid = requireUserId()
        val path = "conversations/$conversationId/messages"
        emitAll(
            db.collection("conversations").document(conversationId)
                .collection("messages")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(pageLimit.coerceIn(20L, 400L))
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(ChatMessage::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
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
                    throw error
                }
        )
    }

    suspend fun clearConversationUnread(conversationId: String) {
        val uid = auth.currentUser?.uid ?: return
        runCatching {
            db.collection("conversations").document(conversationId)
                .update("unreadCounts.$uid", 0L)
                .await()
        }
    }

    suspend fun setConversationTyping(conversationId: String, isTyping: Boolean) {
        val uid = auth.currentUser?.uid ?: return
        runCatching {
            db.collection("conversations").document(conversationId)
                .update(
                    "typingAt.$uid",
                    if (isTyping) FieldValue.serverTimestamp() else FieldValue.delete()
                )
                .await()
        }
    }

    suspend fun sendTextMessage(
        conversation: Conversation,
        me: UserProfile,
        rawText: String,
        replyTo: ReplyTarget? = null
    ): Result<Unit> {
        val text = rawText.trim()
        if (text.isEmpty() || text.length > 2000) {
            return Result.failure(IllegalArgumentException("Message must be between 1 and 2000 characters."))
        }
        return sendMessageInternal(
            conversation = conversation,
            me = me,
            type = MessageType.TEXT,
            preview = text.take(160),
            extraFields = mapOf("text" to text),
            replyTo = replyTo
        )
    }

    suspend fun sendImageMessage(
        conversation: Conversation,
        me: UserProfile,
        imageUrl: String? = null,
        imageBase64: String? = null,
        mime: String,
        caption: String?,
        replyTo: ReplyTarget? = null,
        encryptionExtras: Map<String, Any> = emptyMap()
    ): Result<Unit> {
        val cleanUrl = imageUrl?.trim()?.takeIf { it.startsWith("https://") && it.length <= 500 }
        val cleanBase64 = imageBase64?.takeIf { it.isNotEmpty() && it.length <= 590_000 }
        if (cleanUrl == null && cleanBase64 == null) {
            return Result.failure(IllegalArgumentException("Image upload failed or exceeds free-tier size limit."))
        }
        val cleanCaption = caption?.trim()?.take(2000)?.takeIf { it.isNotEmpty() }
        val extra = buildMap<String, Any> {
            cleanUrl?.let { put("imageUrl", it) }
            cleanBase64?.let { put("imageBase64", it) }
            put("imageMime", mime.take(40))
            cleanCaption?.let { put("text", it) }
            putAll(encryptionExtras)
        }
        return sendMessageInternal(
            conversation = conversation,
            me = me,
            type = MessageType.IMAGE,
            preview = cleanCaption?.let { "Photo: $it".take(160) } ?: "Photo",
            extraFields = extra,
            replyTo = replyTo
        )
    }

    suspend fun sendVoiceMessage(
        conversation: Conversation,
        me: UserProfile,
        audioBase64: String,
        durationMs: Long,
        waveform: List<Double>,
        replyTo: ReplyTarget? = null,
        encryptionExtras: Map<String, Any> = emptyMap()
    ): Result<Unit> {
        if (audioBase64.isEmpty() || audioBase64.length > 590_000) {
            return Result.failure(IllegalArgumentException("Voice note exceeds free-tier size limit."))
        }
        val safeDuration = durationMs.coerceIn(0L, 180_000L)
        val extra = buildMap<String, Any> {
            put("audioBase64", audioBase64)
            put("audioDurationMs", safeDuration)
            put("waveform", waveform.take(64).map { it.coerceIn(0.05, 1.0) })
            putAll(encryptionExtras)
        }
        return sendMessageInternal(
            conversation = conversation,
            me = me,
            type = MessageType.VOICE,
            preview = "Voice note (${ChatHelpers.formatDuration(safeDuration)})",
            extraFields = extra,
            replyTo = replyTo
        )
    }

    suspend fun sendVideoMessage(
        conversation: Conversation,
        me: UserProfile,
        videoUrl: String,
        videoMime: String,
        durationMs: Long,
        caption: String?,
        replyTo: ReplyTarget? = null,
        encryptionExtras: Map<String, Any> = emptyMap()
    ): Result<Unit> {
        val cleanUrl = videoUrl.trim().takeIf { it.startsWith("https://") && it.length <= 500 }
            ?: return Result.failure(IllegalArgumentException("Video upload URL is invalid."))
        val safeDuration = durationMs.coerceIn(0L, 600_000L)
        val cleanCaption = caption?.trim()?.take(2000)?.takeIf { it.isNotEmpty() }
        val extra = buildMap<String, Any> {
            put("videoUrl", cleanUrl)
            put("videoMime", videoMime.take(40))
            put("videoDurationMs", safeDuration)
            cleanCaption?.let { put("text", it) }
            putAll(encryptionExtras)
        }
        val durLabel = if (safeDuration > 0L) " (${ChatHelpers.formatDuration(safeDuration)})" else ""
        return sendMessageInternal(
            conversation = conversation,
            me = me,
            type = MessageType.VIDEO,
            preview = cleanCaption?.let { "Video: $it".take(160) } ?: "Video$durLabel",
            extraFields = extra,
            replyTo = replyTo
        )
    }

    suspend fun sendFileMessage(
        conversation: Conversation,
        me: UserProfile,
        fileUrl: String,
        fileName: String,
        fileMime: String,
        fileSize: Long,
        encryptionExtras: Map<String, Any> = emptyMap(),
        replyTo: ReplyTarget? = null
    ): Result<Unit> {
        val cleanUrl = fileUrl.trim().takeIf { it.startsWith("https://") && it.length <= 500 }
            ?: return Result.failure(IllegalArgumentException("File upload URL is invalid."))
        val extra = buildMap<String, Any> {
            put("fileUrl", cleanUrl)
            put("fileName", fileName.take(120))
            put("fileMime", fileMime.take(80))
            put("fileSize", fileSize.coerceAtLeast(0L))
            putAll(encryptionExtras)
        }
        return sendMessageInternal(
            conversation = conversation,
            me = me,
            type = MessageType.FILE,
            preview = "File: ${fileName.take(100)}",
            extraFields = extra,
            replyTo = replyTo
        )
    }

    /**
     * Observes stories strictly for self + ACCEPTED mutual friends (one query per authorId so
     * Firestore's hardened security rule verifies mutual friendship on every read).
     */
    fun observeStoriesForAuthors(authorIds: List<String>): Flow<List<Story>> {
        val uid = auth.currentUser?.uid ?: return flowOf(emptyList())
        val targets = (authorIds + uid).filter { it.isNotBlank() }.distinct().take(25)
        if (targets.isEmpty()) return flowOf(emptyList())

        val flows = targets.map { authorId ->
            db.collection("stories")
                .whereEqualTo("authorId", authorId)
                .snapshots()
                .map { snap ->
                    val nowMs = System.currentTimeMillis()
                    snap.toObjects(Story::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .filter { (it.expiresAt?.toDate()?.time ?: Long.MAX_VALUE) > nowMs }
                }
                .catch { error ->
                    val fsErr = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsErr == null && error is CancellationException) throw error
                    emit(emptyList())
                }
        }
        return combine(flows) { lists ->
            lists.flatMap { it }.sortedBy { it.createdAt?.toDate()?.time ?: Long.MAX_VALUE }
        }
    }

    suspend fun createStory(
        me: UserProfile,
        mediaType: StoryMediaType,
        text: String? = null,
        bgColorHex: String? = null,
        imageUrl: String? = null,
        imageBase64: String? = null,
        videoUrl: String? = null
    ): Result<Unit> {
        val uid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        val ref = db.collection("stories").document()
        val expiresAt = Timestamp(java.util.Date(System.currentTimeMillis() + 24L * 60L * 60L * 1000L))
        val cleanText = text?.trim()?.take(500)?.takeIf { it.isNotEmpty() }
        val cleanBg = bgColorHex?.takeIf { Regex("^#[0-9A-Fa-f]{6}$").matches(it) }
        val cleanImgUrl = imageUrl?.trim()?.takeIf { it.startsWith("https://") && it.length <= 500 }
        val cleanImgB64 = imageBase64?.takeIf { it.isNotEmpty() && it.length <= 450_000 }
        val cleanVidUrl = videoUrl?.trim()?.takeIf { it.startsWith("https://") && it.length <= 500 }

        val payload = buildMap<String, Any> {
            put("authorId", uid)
            put("authorUsername", me.username)
            put("authorDisplayName", me.displayName)
            put("authorInitials", me.avatarInitials)
            me.photoUrl?.takeIf { it.isNotBlank() && it.length <= 80_000 }?.let { put("authorPhotoUrl", it) }
            put("mediaType", mediaType.name)
            cleanText?.let { put("text", it) }
            cleanBg?.let { put("bgColorHex", it) }
            cleanImgUrl?.let { put("imageUrl", it) }
            cleanImgB64?.let { put("imageBase64", it) }
            cleanVidUrl?.let { put("videoUrl", it) }
            put("viewerUids", emptyList<String>())
            put("createdAt", FieldValue.serverTimestamp())
            put("expiresAt", expiresAt)
        }
        return try {
            ref.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, ref.path)
            Result.failure(e)
        }
    }

    suspend fun markStoryViewed(story: Story): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.success(Unit)
        if (story.id.isBlank() || uid in story.viewerUids || story.viewerUids.size >= 100) {
            return Result.success(Unit)
        }
        return try {
            val updated = (story.viewerUids + uid).distinct().take(100)
            db.collection("stories").document(story.id)
                .update(mapOf("viewerUids" to updated))
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "stories/${story.id}")
            Result.failure(e)
        }
    }

    suspend fun deleteStory(storyId: String): Result<Unit> {
        val path = "stories/$storyId"
        return try {
            requireUserId()
            db.collection("stories").document(storyId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun purgeMyExpiredStories() {
        val uid = auth.currentUser?.uid ?: return
        runCatching {
            val nowMs = System.currentTimeMillis()
            val snap = db.collection("stories")
                .whereEqualTo("authorId", uid)
                .get()
                .await()
            val expired = snap.documents.filter { doc ->
                val expMs = doc.getTimestamp("expiresAt")?.toDate()?.time ?: Long.MAX_VALUE
                expMs <= nowMs
            }
            if (expired.isEmpty()) return
            val batch = db.batch()
            expired.take(50).forEach { batch.delete(it.reference) }
            batch.commit().await()
        }
    }

    private suspend fun sendMessageInternal(
        conversation: Conversation,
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
        val peerUid = conversation.peerUid(uid)
        val convRef = db.collection("conversations").document(conversation.id)
        val msgRef = convRef.collection("messages").document()
        val msgPayload = buildMap<String, Any> {
            put("senderId", uid)
            put("senderUsername", me.username)
            put("senderDisplayName", me.displayName.take(50))
            put("participantUids", conversation.participantUids)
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
        val photoKey = if (conversation.userA == uid) "photoUrlA" else "photoUrlB"
        val convUpdate = buildMap<String, Any> {
            put("lastMessagePreview", preview.take(160))
            put("lastMessageType", type.name)
            put("lastMessageSenderId", uid)
            put("lastMessageAt", FieldValue.serverTimestamp())
            put("updatedAt", FieldValue.serverTimestamp())
            put("unreadCounts.$peerUid", FieldValue.increment(1L))
            put("typingAt.$uid", FieldValue.delete())
            put(if (conversation.userA == uid) "displayNameA" else "displayNameB", me.displayName)
            put(if (conversation.userA == uid) "usernameA" else "usernameB", me.username)
            put(if (conversation.userA == uid) "initialsA" else "initialsB", me.avatarInitials)
            me.photoUrl?.takeIf { it.isNotBlank() && it.length <= 80_000 }?.let { put(photoKey, it) }
        }
        return try {
            db.runBatch { batch ->
                batch.set(msgRef, msgPayload)
                batch.update(convRef, convUpdate)
            }.await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, msgRef.path)
            Result.failure(e)
        }
    }

    suspend fun markMessagesRead(conversationId: String, messages: List<ChatMessage>): Result<Unit> {
        val uid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        val unread = messages.filter { it.senderId != uid && uid !in it.readBy }
        if (unread.isEmpty()) return Result.success(Unit)
        return try {
            db.runBatch { batch ->
                unread.take(25).forEach { msg ->
                    val ref = db.collection("conversations").document(conversationId)
                        .collection("messages").document(msg.id)
                    val updatedReadBy = (msg.readBy + uid).distinct().take(2)
                    batch.update(ref, mapOf("readBy" to updatedReadBy))
                }
            }.await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "conversations/$conversationId/messages")
            Result.failure(e)
        }
    }

    suspend fun toggleReaction(conversationId: String, message: ChatMessage, emoji: String): Result<Unit> {
        val uid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        val current = message.reactions[uid]
        val value: Any = if (current == emoji) FieldValue.delete() else emoji
        return try {
            db.collection("conversations").document(conversationId)
                .collection("messages").document(message.id)
                .update("reactions.$uid", value)
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "conversations/$conversationId/messages/${message.id}")
            Result.failure(e)
        }
    }

    suspend fun editMessage(conversationId: String, messageId: String, rawText: String): Result<Unit> {
        val text = rawText.trim()
        if (text.isEmpty() || text.length > 2000) {
            return Result.failure(IllegalArgumentException("Message must be between 1 and 2000 characters."))
        }
        return try {
            requireUserId()
            db.collection("conversations").document(conversationId)
                .collection("messages").document(messageId)
                .update(
                    mapOf(
                        "text" to text,
                        "editedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "conversations/$conversationId/messages/$messageId")
            Result.failure(e)
        }
    }

    suspend fun deleteMessage(conversationId: String, messageId: String): Result<Unit> {
        val path = "conversations/$conversationId/messages/$messageId"
        return try {
            requireUserId()
            db.collection("conversations").document(conversationId)
                .collection("messages").document(messageId)
                .update(
                    mapOf(
                        "isDeleted" to true,
                        "text" to "This message was deleted",
                        "imageUrl" to FieldValue.delete(),
                        "imageBase64" to FieldValue.delete(),
                        "videoUrl" to FieldValue.delete(),
                        "fileUrl" to FieldValue.delete(),
                        "audioBase64" to FieldValue.delete(),
                        "waveform" to FieldValue.delete(),
                        "isEncrypted" to FieldValue.delete(),
                        "encKeys" to FieldValue.delete()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }
}
