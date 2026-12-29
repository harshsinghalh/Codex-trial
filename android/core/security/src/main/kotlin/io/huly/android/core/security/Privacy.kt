// SPDX-License-Identifier: EPL-2.0
package io.huly.android.core.security

import android.os.Build
import android.view.WindowManager
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

fun FragmentActivity.protectScreen(enabled: Boolean) {
    val secure = WindowManager.LayoutParams.FLAG_SECURE
    if (enabled) window.addFlags(secure) else window.clearFlags(secure)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) setRecentsScreenshotEnabled(!enabled)
}

fun FragmentActivity.verifyOwner(done: (Boolean) -> Unit) {
    val biometric =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            BiometricManager.Authenticators.BIOMETRIC_STRONG
        } else {
            BiometricManager.Authenticators.BIOMETRIC_WEAK
        }
    val mode = biometric or BiometricManager.Authenticators.DEVICE_CREDENTIAL
    if (BiometricManager.from(this).canAuthenticate(mode) != BiometricManager.BIOMETRIC_SUCCESS) {
        done(false)
        return
    }
    val callback =
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = done(true)

            override fun onAuthenticationError(
                errorCode: Int,
                errString: CharSequence,
            ) = done(false)
        }
    val prompt =
        BiometricPrompt.PromptInfo
            .Builder()
            .setTitle("Unlock Huly")
            .setSubtitle("Confirm your identity to access workspaces")
            .setAllowedAuthenticators(mode)
            .build()
    BiometricPrompt(this, ContextCompat.getMainExecutor(this), callback).authenticate(prompt)
}
