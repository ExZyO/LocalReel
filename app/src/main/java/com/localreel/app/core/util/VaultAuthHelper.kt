package com.localreel.app.core.util

import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.core.content.ContextCompat

/**
 * Pure framework BiometricPrompt authentication for the Private Vault.
 * Supports Fingerprint, Face, and Device PIN/Pattern (API 30+), falling back gracefully on API 26-29.
 */
object VaultAuthHelper {

    fun authenticate(
        context: Context,
        title: String = "Unlock Private Vault",
        subtitle: String = "Verify identity to access hidden media",
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        val keyguard = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        if (keyguard == null || !keyguard.isDeviceSecure) {
            onError("Set a device screen lock (PIN, pattern, or biometrics) in Android Settings to use Private Vault")
            return
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            onError("Private Vault lock requires Android 9 or newer")
            return
        }

        val executor = ContextCompat.getMainExecutor(context)
        val builder = BiometricPrompt.Builder(context)
            .setTitle(title)
            .setSubtitle(subtitle)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            @Suppress("DEPRECATION")
            builder.setDeviceCredentialAllowed(true)
        } else {
            builder.setNegativeButton("Cancel", executor) { _, _ -> onError("Cancelled") }
        }

        val prompt = builder.build()
        val cancelSignal = CancellationSignal()
        runCatching {
            prompt.authenticate(
                cancelSignal,
                executor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                        VaultCrypto.isVaultUnlocked = true
                        onSuccess()
                    }
                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                        onError(errString?.toString() ?: "Authentication cancelled")
                    }
                }
            )
        }.onFailure { err ->
            onError(err.message ?: "Biometric prompt unavailable")
        }
    }
}
