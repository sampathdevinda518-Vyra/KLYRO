package com.example.data.repository

import android.content.Context
import com.example.R
import com.example.data.remote.OperationType
import com.example.data.remote.handleFirestoreError
import com.example.model.ChatHelpers
import com.example.model.DirectoryEntry
import com.example.model.Friendship
import com.example.model.UserProfile
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

/**
 * Manages mutual friendships and pending friend requests backed by /friendships/{pairId}.
 * Stories enforce ACCEPTED mutual friendships directly in firestore.rules.
 */
class FriendsRepository(private val db: FirebaseFirestore) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private val auth = Firebase.auth

    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in.")

    fun observeFriendships(): Flow<List<Friendship>> = flow {
        val uid = requireUserId()
        emitAll(
            db.collection("friendships")
                .whereArrayContains("uids", uid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(Friendship::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.updatedAt?.toDate()?.time ?: 0L }
                }
                .catch { error ->
                    val fsErr = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsErr == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(fsErr ?: error, OperationType.LIST, "friendships")
                    }
                    emit(emptyList())
                }
        )
    }

    suspend fun sendFriendRequest(me: UserProfile, peer: DirectoryEntry): Result<Unit> {
        val uid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        if (peer.userId == uid) {
            return Result.failure(IllegalArgumentException("You can't send a friend request to yourself."))
        }
        val pairId = ChatHelpers.friendshipIdFor(uid, peer.userId)
        val ref = db.collection("friendships").document(pairId)
        return try {
            val existing = ref.get().await()
            if (existing.exists()) {
                val status = existing.getString("status")
                return when {
                    status == "ACCEPTED" -> Result.failure(IllegalStateException("You are already friends with @${peer.username}."))
                    existing.getString("requestedBy") != uid -> acceptFriendRequest(pairId, me)
                    else -> Result.failure(IllegalStateException("Friend request already sent to @${peer.username}."))
                }
            }
            val meIsA = uid < peer.userId
            val userA = if (meIsA) uid else peer.userId
            val userB = if (meIsA) peer.userId else uid
            val payload = buildMap<String, Any> {
                put("uids", listOf(userA, userB))
                put("userA", userA)
                put("userB", userB)
                put("requestedBy", uid)
                put("status", "PENDING")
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
                put("createdAt", FieldValue.serverTimestamp())
                put("updatedAt", FieldValue.serverTimestamp())
            }
            ref.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, "friendships/$pairId")
            Result.failure(e)
        }
    }

    suspend fun acceptFriendRequest(pairId: String, me: UserProfile): Result<Unit> {
        val uid = try {
            requireUserId()
        } catch (e: Exception) {
            return Result.failure(e)
        }
        return try {
            val ref = db.collection("friendships").document(pairId)
            val snap = ref.get().await()
            if (!snap.exists()) return Result.failure(IllegalStateException("Request no longer exists."))
            val isA = snap.getString("userA") == uid
            val updates = buildMap<String, Any> {
                put("status", "ACCEPTED")
                put("updatedAt", FieldValue.serverTimestamp())
                put(if (isA) "displayNameA" else "displayNameB", me.displayName)
                put(if (isA) "usernameA" else "usernameB", me.username)
                put(if (isA) "initialsA" else "initialsB", me.avatarInitials)
                me.photoUrl?.takeIf { it.isNotBlank() && it.length <= 80_000 }?.let {
                    put(if (isA) "photoUrlA" else "photoUrlB", it)
                }
            }
            ref.update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "friendships/$pairId")
            Result.failure(e)
        }
    }

    suspend fun removeFriendship(pairId: String): Result<Unit> {
        return try {
            requireUserId()
            db.collection("friendships").document(pairId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, "friendships/$pairId")
            Result.failure(e)
        }
    }
}
