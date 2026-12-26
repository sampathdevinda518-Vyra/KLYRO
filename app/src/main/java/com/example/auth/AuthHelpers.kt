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
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.OAuthProvider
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

/**
 * 3-tier Google Sign-In:
 * 1) Play Services Credential Manager (GetSignInWithGoogleOption)
 * 2) Play Services Credential Manager (GetGoogleIdOption, all accounts)
 * 3) Firebase Auth web OAuth (OAuthProvider "google.com") — works even when Play Services
 *    throws false GetCredentialCancellationException or APK SHA-1 isn't registered yet.
 */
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
            if (result != null) {
                val cred = result.credential
                if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                    val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                    val authResult = withTimeoutOrNull(SIGN_IN_TIMEOUT_MS) {
                        Firebase.auth.signInWithCredential(
                            GoogleAuthProvider.getCredential(token, null)
                        ).await()
                    }
                    if (authResult?.user != null || Firebase.auth.currentUser != null) {
                        onAuthSuccess()
                        return@launch
                    }
                }
            }
            Log.w("Auth", "Primary Credential Manager returned no session; trying GoogleIdOption fallback.")
        } catch (e: GetCredentialCancellationException) {
            Log.w("Auth", "Credential Manager threw cancellation (often false-positive on SHA-1/Android 14+): ${e.message}")
        } catch (e: CancellationException) {
            throw e
        } catch (e: NoCredentialException) {
            Log.w("Auth", "NoCredentialException, trying GoogleIdOption fallback: ${e.message}")
        } catch (e: GetCredentialException) {
            Log.w("Auth", "GetCredentialException (${e.type}), trying fallback: ${e.message}")
        } catch (e: Exception) {
            Log.w("Auth", "Primary Google Sign-In failed, trying fallback: ${e.message}")
        }

        val tier2Ok = tryFallbackGoogleIdSignIn(
            activity = activity,
            credentialManager = credentialManager,
            clientId = clientId,
            onAuthSuccess = onAuthSuccess
        )
        if (tier2Ok) return@launch

        // Tier 3: Firebase Auth web OAuth — completely bypasses Play Services Credential Manager & SHA-1 issues.
        launchFirebaseWebGoogleSignIn(
            activity = activity,
            context = context,
            onAuthSuccess = onAuthSuccess,
            onAuthError = onAuthError,
            onAuthCancelled = onAuthCancelled
        )
    }
}

private suspend fun tryFallbackGoogleIdSignIn(
    activity: Activity,
    credentialManager: CredentialManager,
    clientId: String,
    onAuthSuccess: () -> Unit
): Boolean {
    return try {
        val option = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(false)
            .setServerClientId(clientId)
            .build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(option)
            .build()
        val result = withTimeoutOrNull(18_000L) {
            credentialManager.getCredential(activity, request)
        } ?: return false
        val cred = result.credential
        if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
            val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
            val authResult = withTimeoutOrNull(SIGN_IN_TIMEOUT_MS) {
                Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
            }
            if (authResult?.user != null || Firebase.auth.currentUser != null) {
                onAuthSuccess()
                return true
            }
        }
        false
    } catch (e: GetCredentialCancellationException) {
        Log.w("Auth", "Fallback GoogleIdOption cancelled; proceeding to web OAuth: ${e.message}")
        false
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w("Auth", "Fallback GoogleIdOption failed; proceeding to web OAuth: ${e.message}")
        false
    }
}

private fun launchFirebaseWebGoogleSignIn(
    activity: Activity,
    context: Context,
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit,
    onAuthCancelled: () -> Unit
) {
    val provider = OAuthProvider.newBuilder("google.com")
        .addCustomParameter("prompt", "select_account")
        .build()

    val existingPending = Firebase.auth.pendingAuthResult
    val task = existingPending ?: Firebase.auth.startActivityForSignInWithProvider(activity, provider)

    task.addOnSuccessListener { authResult ->
        if (authResult.user != null || Firebase.auth.currentUser != null) {
            onAuthSuccess()
        } else {
            onAuthError("Google Sign-In completed, but no session was created. Please try again.")
        }
    }.addOnFailureListener { err ->
        val code = (err as? FirebaseAuthException)?.errorCode.orEmpty()
        val raw = err.localizedMessage ?: err.message ?: "Google Sign-In failed."
        val lower = raw.lowercase()
        val userCancelled = code == "ERROR_WEB_CONTEXT_CANCELED" ||
            lower.contains("canceled by user") ||
            lower.contains("cancelled by user")
        if (userCancelled) {
            onAuthCancelled()
        } else {
            Log.e("Auth", "Web OAuth Google Sign-In failed ($code): $raw", err)
            onAuthError(formatAuthFailureMessage(context, raw))
        }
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
