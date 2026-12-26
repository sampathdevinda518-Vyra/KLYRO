package com.example.auth

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.security.MessageDigest

private const val FALLBACK_WEB_CLIENT_ID =
    "831490734942-vp9pcb8sb949f4bccci20a3s5k63shrg.apps.googleusercontent.com"
private const val SIGN_IN_TIMEOUT_MS = 25_000L

tailrec fun Context?.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

fun attemptAutoSignIn(
    context: Context,
    credentialManager: CredentialManager,
    onAuthSuccess: () -> Unit,
    onUnauthenticated: () -> Unit,
    scope: CoroutineScope
) {
    if (Firebase.auth.currentUser != null) {
        onAuthSuccess()
        return
    }
    val activity = context.findActivity() ?: run {
        onUnauthenticated()
        return
    }
    val clientId = resolveDefaultWebClientId(context)
    val googleIdOption = GetGoogleIdOption.Builder()
        .setFilterByAuthorizedAccounts(true)
        .setServerClientId(clientId)
        .setAutoSelectEnabled(true)
        .build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(googleIdOption)
        .build()
    scope.launch {
        try {
            val result = withTimeoutOrNull(12_000L) {
                credentialManager.getCredential(activity, request)
            } ?: run {
                onUnauthenticated()
                return@launch
            }
            val cred = result.credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                val authRes = withTimeoutOrNull(SIGN_IN_TIMEOUT_MS) {
                    Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                }
                if (authRes?.user != null || Firebase.auth.currentUser != null) {
                    onAuthSuccess()
                } else {
                    onUnauthenticated()
                }
            } else {
                onUnauthenticated()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            onUnauthenticated()
        }
    }
}

fun onGoogleSignInClicked(
    context: Context,
    credentialManager: CredentialManager,
    scope: CoroutineScope,
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit,
    onAuthCancelled: () -> Unit = {}
) {
    val activity = context.findActivity() ?: run {
        onAuthError("Unable to launch Google Sign-In without an Activity context.")
        return
    }
    val clientId = resolveDefaultWebClientId(context)
    val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(signInOption)
        .build()

    scope.launch {
        try {
            val result = withTimeoutOrNull(SIGN_IN_TIMEOUT_MS) {
                credentialManager.getCredential(activity, request)
            }
            if (result == null) {
                onAuthError("Google Sign-In timed out. Check your internet connection and try again.")
                return@launch
            }

            val cred = result.credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                val authResult = withTimeoutOrNull(SIGN_IN_TIMEOUT_MS) {
                    Firebase.auth.signInWithCredential(
                        GoogleAuthProvider.getCredential(token, null)
                    ).await()
                }
                if (authResult == null) {
                    onAuthError("Firebase login timed out after Google Sign-In. Please retry.")
                    return@launch
                }
                if (authResult.user != null || Firebase.auth.currentUser != null) {
                    onAuthSuccess()
                } else {
                    onAuthError("Login succeeded but no Firebase session was created. Please retry.")
                }
            } else {
                onAuthError("Unexpected credential type returned from Google.")
            }
        } catch (e: GetCredentialCancellationException) {
            Log.w("Auth", "Google Sign-In flow cancelled or dismissed: ${e.message}", e)
            onAuthCancelled()
        } catch (e: CancellationException) {
            throw e
        } catch (e: NoCredentialException) {
            Log.w("Auth", "NoCredentialException, trying GoogleIdOption fallback: ${e.message}")
            tryFallbackGoogleIdSignIn(
                activity = activity,
                context = context,
                credentialManager = credentialManager,
                clientId = clientId,
                onAuthSuccess = onAuthSuccess,
                onAuthError = onAuthError,
                onAuthCancelled = onAuthCancelled
            )
        } catch (e: GetCredentialException) {
            Log.e("Auth", "GetCredentialException during Google Sign-In", e)
            onAuthError(formatAuthFailureMessage(context, e.message ?: e.type))
        } catch (e: Exception) {
            Log.e("Auth", "Google Sign-In failed", e)
            onAuthError(formatAuthFailureMessage(context, e.localizedMessage ?: "Sign in failed. Please try again."))
        }
    }
}

private suspend fun tryFallbackGoogleIdSignIn(
    activity: Activity,
    context: Context,
    credentialManager: CredentialManager,
    clientId: String,
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit,
    onAuthCancelled: () -> Unit
) {
    try {
        val option = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(false)
            .setServerClientId(clientId)
            .build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(option)
            .build()
        val result = withTimeoutOrNull(SIGN_IN_TIMEOUT_MS) {
            credentialManager.getCredential(activity, request)
        } ?: run {
            onAuthError("Google Sign-In timed out. Please try again.")
            return
        }
        val cred = result.credential
        if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
            val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
            val authResult = withTimeoutOrNull(SIGN_IN_TIMEOUT_MS) {
                Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
            }
            if (authResult?.user != null || Firebase.auth.currentUser != null) {
                onAuthSuccess()
            } else {
                onAuthError("Firebase login timed out. Please retry.")
            }
        } else {
            onAuthError("Unexpected credential type returned.")
        }
    } catch (_: GetCredentialCancellationException) {
        onAuthCancelled()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        onAuthError(formatAuthFailureMessage(context, e.localizedMessage ?: "No Google account available."))
    }
}

fun signOut(
    credentialManager: CredentialManager,
    scope: CoroutineScope,
    onSignOutComplete: () -> Unit = {}
) {
    scope.launch {
        withContext(NonCancellable) {
            try {
                credentialManager.clearCredentialState(ClearCredentialStateRequest())
            } catch (e: Exception) {
                Log.w("Auth", "Failed to clear credential state: ${e.message}")
            } finally {
                Firebase.auth.signOut()
                onSignOutComplete()
            }
        }
    }
}

private fun resolveDefaultWebClientId(context: Context): String {
    val resId = context.resources.getIdentifier(
        "default_web_client_id",
        "string",
        context.packageName
    )
    if (resId != 0) {
        val value = runCatching { context.getString(resId) }.getOrNull()?.trim()
        if (!value.isNullOrBlank()) return value
    }
    return FALLBACK_WEB_CLIENT_ID
}

private fun formatAuthFailureMessage(context: Context, raw: String): String {
    val lower = raw.lowercase()
    val looksLikeShaMismatch = lower.contains("developer_error") ||
        lower.contains("reauth failed") ||
        lower.contains("10:") ||
        lower.contains("28444") ||
        lower.contains("apiexception: 10") ||
        lower.contains("calling uid") ||
        lower.contains("certificate") ||
        lower.contains("credential manager")

    return if (looksLikeShaMismatch) {
        val sha1 = getAppSha1Fingerprint(context)
        if (!sha1.isNullOrBlank()) {
            "Google Sign-In failed ($raw).\nAdd this app SHA-1 in Firebase Console:\n$sha1"
        } else {
            "Google Sign-In failed ($raw). Verify your APK SHA-1/SHA-256 fingerprint in Firebase Console."
        }
    } else {
        raw
    }
}

@Suppress("DEPRECATION")
fun getAppSha1Fingerprint(context: Context): String? = runCatching {
    val pm = context.packageManager
    val sigBytes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val info = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        info.signingInfo?.apkContentsSigners?.firstOrNull()?.toByteArray()
    } else {
        val info = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
        info.signatures?.firstOrNull()?.toByteArray()
    } ?: return@runCatching null

    val digest = MessageDigest.getInstance("SHA-1").digest(sigBytes)
    digest.joinToString(":") { "%02X".format(it) }
}.getOrNull()
