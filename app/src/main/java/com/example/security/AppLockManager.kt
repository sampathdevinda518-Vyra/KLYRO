package com.example.security

import android.content.Context
import android.os.Build
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

/**
 * Wraps AndroidX BiometricPrompt supporting Fingerprint / Face biometrics AND
 * the phone's built-in lock screen credential (PIN, Pattern, or Password).
 */
object AppLockManager {

    /**
     * Tracks a short skip window when launching external system pickers (e.g., Photo Picker)
     * so returning from picking a photo doesn't unnecessarily trigger the lock screen.
     */
    @Volatile
    var suppressNextBackgroundLock: Boolean = false

    fun canUseAppLock(context: Context): Boolean {
        val manager = BiometricManager.from(context)
        val authenticators = defaultAuthenticators()
        return manager.canAuthenticate(authenticators) == BiometricManager.BIOMETRIC_SUCCESS
    }

    fun hasBiometrics(context: Context): Boolean {
        val manager = BiometricManager.from(context)
        val auth = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK
        } else {
            BiometricManager.Authenticators.BIOMETRIC_WEAK
        }
        return manager.canAuthenticate(auth) == BiometricManager.BIOMETRIC_SUCCESS
    }

    fun hasDeviceCredentialOnly(context: Context): Boolean {
        val manager = BiometricManager.from(context)
        return manager.canAuthenticate(BiometricManager.Authenticators.DEVICE_CREDENTIAL) ==
            BiometricManager.BIOMETRIC_SUCCESS
    }

    private fun defaultAuthenticators(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.BIOMETRIC_WEAK or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
        } else {
            BiometricManager.Authenticators.BIOMETRIC_WEAK or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
        }

    fun promptUnlock(
        activity: FragmentActivity,
        title: String = "Unlock KLYRO",
        subtitle: String = "Use your fingerprint or phone lock to continue",
        deviceCredentialOnly: Boolean = false,
        onSuccess: () -> Unit,
        onFailure: (String) -> Unit
    ) {
        val executor = ContextCompat.getMainExecutor(activity)
        val authenticators = if (deviceCredentialOnly) {
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
        } else {
            defaultAuthenticators()
        }

        val manager = BiometricManager.from(activity)
        val status = manager.canAuthenticate(authenticators)
        if (status != BiometricManager.BIOMETRIC_SUCCESS) {
            val msg = when (status) {
                BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED ->
                    "No fingerprint or screen lock is set up on this phone. Please enable one in phone Settings."
                BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE,
                BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE ->
                    if (!deviceCredentialOnly && hasDeviceCredentialOnly(activity)) {
                        promptUnlock(activity, title, "Use your phone PIN, pattern, or password", true, onSuccess, onFailure)
                        return
                    } else {
                        "Screen lock authentication is not available on this device."
                    }
                else -> "Unable to start device lock check."
            }
            onFailure(msg)
            return
        }

        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                super.onAuthenticationSucceeded(result)
                onSuccess()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                super.onAuthenticationError(errorCode, errString)
                if (errorCode != BiometricPrompt.ERROR_USER_CANCELED &&
                    errorCode != BiometricPrompt.ERROR_CANCELED &&
                    errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON
                ) {
                    onFailure(errString.toString())
                }
            }

            override fun onAuthenticationFailed() {
                super.onAuthenticationFailed()
                onFailure("Not recognized. Try again or use your phone lock.")
            }
        }

        val prompt = BiometricPrompt(activity, executor, callback)
        val infoBuilder = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setAllowedAuthenticators(authenticators)

        runCatching {
            prompt.authenticate(infoBuilder.build())
        }.onFailure { err ->
            onFailure(err.message ?: "Could not open lock prompt.")
        }
    }
}
