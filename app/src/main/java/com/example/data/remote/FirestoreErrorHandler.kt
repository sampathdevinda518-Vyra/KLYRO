package com.example.data.remote

import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

enum class OperationType(val value: String) {
    CREATE("create"),
    UPDATE("update"),
    DELETE("delete"),
    LIST("list"),
    GET("get"),
    WRITE("write"),
}

fun handleFirestoreError(exception: Throwable, operationType: OperationType, path: String?): String {
    val causes = generateSequence(exception) { it.cause }
    val rootError = causes.firstOrNull { it is FirebaseFirestoreException }
        ?: causes.firstOrNull { it !is CancellationException }
        ?: exception

    val currentUser = try {
        FirebaseAuth.getInstance().currentUser
    } catch (_: Exception) {
        null
    }

    val providerInfoList = currentUser?.providerData?.map { provider ->
        JSONObject().apply {
            put("providerId", provider.providerId)
            put("email", provider.email)
        }
    } ?: emptyList()

    val authInfoJson = JSONObject().apply {
        put("userId", currentUser?.uid)
        put("email", currentUser?.email)
        put("emailVerified", currentUser?.isEmailVerified)
        put("tenantId", currentUser?.tenantId)
        put("providerInfo", JSONArray(providerInfoList))
    }

    val errorInfoJson = JSONObject().apply {
        put("error", rootError.message ?: rootError.toString())
        put("operationType", operationType.value)
        put("path", path)
        put("authInfo", authInfoJson)
    }

    val jsonString = errorInfoJson.toString()
    Log.e("FirestoreError", "Firestore Error: $jsonString")
    return jsonString
}

fun friendlyFirestoreMessage(exception: Throwable, path: String? = null): String {
    val causes = generateSequence(exception) { it.cause }
    val fsErr = causes.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
    val raw = fsErr?.message ?: exception.localizedMessage.orEmpty()
    val locationSuffix = if (!path.isNullOrBlank()) " ($path)" else ""
    return when {
        raw.contains("Quota exceeded", ignoreCase = true) ->
            "Daily free Firestore quota exceeded. Please try again tomorrow."
        fsErr?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED ->
            "Permission denied on Firestore$locationSuffix. Check your Firestore Rules in Profile & Settings."
        fsErr?.code == FirebaseFirestoreException.Code.UNAVAILABLE ->
            "Network unavailable. Changes will sync when back online."
        else -> fsErr?.message ?: exception.localizedMessage ?: "Something went wrong."
    }
}
