package com.armageddon.yonetici.ui

import android.content.Context
import android.content.ContextWrapper
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import javax.crypto.Cipher

object Bio {
    private const val LOCK = BIOMETRIC_WEAK or DEVICE_CREDENTIAL
    fun canStrong(c: Context) = BiometricManager.from(c).canAuthenticate(BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS
    fun canLock(c: Context) = BiometricManager.from(c).canAuthenticate(LOCK) == BiometricManager.BIOMETRIC_SUCCESS

    tailrec fun activity(c: Context): FragmentActivity? = when (c) { is FragmentActivity -> c; is ContextWrapper -> activity(c.baseContext); else -> null }

    private fun prompt(c: Context, ok: (Cipher?) -> Unit): BiometricPrompt? = activity(c)?.let { a ->
        BiometricPrompt(a, ContextCompat.getMainExecutor(a), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(r: BiometricPrompt.AuthenticationResult) = ok(r.cryptoObject?.cipher)
        })
    }
    fun crypto(c: Context, title: String, cancel: String, cipher: Cipher, ok: (Cipher) -> Unit) {
        prompt(c) { it?.let(ok) }?.authenticate(BiometricPrompt.PromptInfo.Builder().setTitle(title).setNegativeButtonText(cancel).setAllowedAuthenticators(BIOMETRIC_STRONG).build(), BiometricPrompt.CryptoObject(cipher))
    }
    fun lock(c: Context, title: String, ok: () -> Unit) {
        prompt(c) { ok() }?.authenticate(BiometricPrompt.PromptInfo.Builder().setTitle(title).setAllowedAuthenticators(LOCK).build())
    }
}
