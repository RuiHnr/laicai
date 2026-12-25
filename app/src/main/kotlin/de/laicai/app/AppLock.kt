package de.laicai.app

import android.app.KeyguardManager
import android.content.Context
import android.os.Build
import androidx.biometric.BiometricManager.Authenticators
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

object AppLock {
    fun phoneHasLock(context: Context) = context.getSystemService(KeyguardManager::class.java).isDeviceSecure

    /** Asks for fingerprint, face, or the phone's PIN. */
    fun ask(activity: FragmentActivity, title: String, onResult: (Boolean) -> Unit) {
        val prompt = BiometricPrompt(
            activity,
            ContextCompat.getMainExecutor(activity),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onResult(true)
                override fun onAuthenticationError(code: Int, message: CharSequence) = onResult(false)
            },
        )
        // Before Android 11 the system can't combine strong biometrics with the phone's PIN.
        val biometric = if (Build.VERSION.SDK_INT >= 30) Authenticators.BIOMETRIC_STRONG else Authenticators.BIOMETRIC_WEAK
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle(title)
                .setAllowedAuthenticators(biometric or Authenticators.DEVICE_CREDENTIAL)
                .build(),
        )
    }
}
