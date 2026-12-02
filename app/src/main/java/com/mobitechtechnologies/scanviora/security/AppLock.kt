package com.mobitechtechnologies.scanviora.security

import android.os.SystemClock
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * App-wide lock using the device's biometric or screen-lock credential.
 * Re-locks after the app has been in the background longer than [GRACE_MS]
 * (short trips to the camera picker or Sharesheet don't re-lock).
 */
class AppLockController {
    private val _locked = MutableStateFlow(false)
    val locked: StateFlow<Boolean> = _locked
    var enabled: Boolean = false
        private set
    private var backgroundedAt = 0L

    fun setEnabled(on: Boolean, initial: Boolean) {
        enabled = on
        if (!on) _locked.value = false else if (initial) _locked.value = true
    }

    fun onBackground() { backgroundedAt = SystemClock.elapsedRealtime() }

    /** Returns true when the app was away long enough that sensitive sessions should be closed. */
    fun onForeground(): Boolean {
        val away = backgroundedAt != 0L && SystemClock.elapsedRealtime() - backgroundedAt > GRACE_MS
        if (away && enabled) _locked.value = true
        return away
    }

    fun canUse(activity: FragmentActivity): Boolean =
        BiometricManager.from(activity).canAuthenticate(BIOMETRIC_WEAK or DEVICE_CREDENTIAL) == BiometricManager.BIOMETRIC_SUCCESS

    fun prompt(activity: FragmentActivity, onResult: (Boolean) -> Unit = {}) {
        val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { _locked.value = false; onResult(true) }
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) { onResult(false) }
        })
        runCatching {
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle("Unlock Scanviora")
                .setSubtitle("Your documents are protected")
                .setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL)
                .build()
        )
        }.onFailure { onResult(false) }
    }

    companion object { const val GRACE_MS = 30_000L }
}
