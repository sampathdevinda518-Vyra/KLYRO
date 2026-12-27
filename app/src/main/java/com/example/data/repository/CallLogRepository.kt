package com.example.data.repository

import android.content.Context
import com.example.R
import com.example.data.remote.OperationType
import com.example.data.remote.handleFirestoreError
import com.example.model.CallLogEntry
import com.example.model.CallType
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
 * Persists and observes audio/video call history entries under /callLogs.
 */
class CallLogRepository(private val db: FirebaseFirestore) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private val auth = Firebase.auth

    fun observeCallLogs(): Flow<List<CallLogEntry>> = flow {
        val uid = auth.currentUser?.uid ?: return@flow
        emitAll(
            db.collection("callLogs")
                .whereArrayContains("participantUids", uid)
                .limit(80)
                .snapshots()
                .map { snap ->
                    snap.toObjects(CallLogEntry::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .filter { uid !in it.deletedBy }
                        .sortedByDescending { it.createdAt?.toDate()?.time ?: 0L }
                }
                .catch { error ->
                    val fsErr = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsErr == null && error is CancellationException) throw error
                    if (auth.currentUser?.uid == uid) {
                        handleFirestoreError(fsErr ?: error, OperationType.LIST, "callLogs")
                    }
                    emit(emptyList())
                }
        )
    }

    suspend fun logCall(
        callId: String,
        participantUids: List<String>,
        callerId: String,
        calleeId: String,
        callerDisplayName: String,
        calleeDisplayName: String,
        callerUsername: String,
        calleeUsername: String,
        callerInitials: String,
        calleeInitials: String,
        callerPhotoUrl: String?,
        calleePhotoUrl: String?,
        callType: CallType,
        status: String,
        durationSec: Long
    ) {
        if (auth.currentUser?.uid == null || participantUids.size != 2) return
        val logId = "log_${callId.replace(Regex("[^a-zA-Z0-9_\\-]"), "_")}".take(120)
        val payload = buildMap<String, Any> {
            put("participantUids", participantUids.sorted())
            put("callerId", callerId)
            put("calleeId", calleeId)
            put("callerDisplayName", callerDisplayName.take(50))
            put("calleeDisplayName", calleeDisplayName.take(50))
            put("callerUsername", callerUsername)
            put("calleeUsername", calleeUsername)
            put("callerInitials", callerInitials.ifBlank { "WZ" }.take(3))
            put("calleeInitials", calleeInitials.ifBlank { "WZ" }.take(3))
            callerPhotoUrl?.takeIf { it.isNotBlank() && it.length <= 80_000 }?.let { put("callerPhotoUrl", it) }
            calleePhotoUrl?.takeIf { it.isNotBlank() && it.length <= 80_000 }?.let { put("calleePhotoUrl", it) }
            put("callType", callType.name)
            put("status", status)
            put("durationSec", durationSec.coerceAtLeast(0L))
            put("createdAt", FieldValue.serverTimestamp())
        }
        runCatching {
            db.collection("callLogs").document(logId).set(payload).await()
        }
    }

    suspend fun deleteCallLog(logId: String): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.success(Unit)
        return try {
            db.collection("callLogs").document(logId)
                .update(mapOf("deletedBy" to FieldValue.arrayUnion(uid)))
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
