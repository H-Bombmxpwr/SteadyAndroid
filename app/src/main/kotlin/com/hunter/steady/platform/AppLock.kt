package com.hunter.steady.platform

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** Source `ProtectedArea`: photos, cycle and weight are each gated; locking one is not locking the app. */
enum class ProtectedArea { PHOTOS, CYCLE, WEIGHT }

/**
 * Port of 75/App/AppLock.swift with Android primitives.
 * - Device auth via BiometricPrompt (biometric or device credential, whichever the device actually has).
 * - Optional app PIN: random salt + PBKDF2-HMAC-SHA256 (210k iterations), persistent attempt throttling,
 *   no plaintext recovery (spec §9.2 — deliberately stronger than the source's single fast hash).
 * - Unlocks live only in memory: backgrounding or process death re-locks every area.
 *
 * Honest limit: this is an access gate. Progress photos are stored in app-private storage, which Android
 * sandboxes per app, but they are not additionally encrypted with a PIN-wrapped key (DECISIONS.md D-12).
 */
class AppLock(private val context: Context) {
    private val prefs = context.getSharedPreferences("steady_lock", Context.MODE_PRIVATE)
    private val _unlocked = MutableStateFlow<Set<ProtectedArea>>(emptySet())
    val unlocked: StateFlow<Set<ProtectedArea>> = _unlocked

    fun isUnlocked(a: ProtectedArea) = a in _unlocked.value
    fun lockAll() { _unlocked.value = emptySet() }
    private fun grant(a: ProtectedArea) { _unlocked.value = _unlocked.value + a }

    fun deviceAuthAvailable(): Boolean =
        BiometricManager.from(context).canAuthenticate(BIOMETRIC_WEAK or DEVICE_CREDENTIAL) == BiometricManager.BIOMETRIC_SUCCESS

    fun authenticate(activity: FragmentActivity, area: ProtectedArea, onResult: (Boolean, String?) -> Unit) {
        if (!deviceAuthAvailable()) { onResult(false, "No screen lock is set up on this phone. Use your Steady PIN, or add a screen lock in system Settings."); return }
        val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { grant(area); onResult(true, null) }
            override fun onAuthenticationError(code: Int, msg: CharSequence) { onResult(false, msg.toString()) }
        })
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock ${area.name.lowercase().replaceFirstChar { it.uppercase() }}")
            .setSubtitle("Private to this phone")
            .setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL)
            .build()
        prompt.authenticate(info)
    }

    // ---- PIN ----
    val hasPin get() = prefs.contains("pin.hash")

    fun setPin(pin: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        prefs.edit().putString("pin.salt", salt.b64()).putString("pin.hash", derive(pin, salt).b64())
            .putInt("pin.fails", 0).putLong("pin.lockedUntil", 0).apply()
    }
    fun clearPin() { prefs.edit().remove("pin.salt").remove("pin.hash").remove("pin.fails").remove("pin.lockedUntil").apply() }

    /** Seconds remaining in a throttle window, 0 when a guess is allowed. */
    fun throttleSeconds(now: Long = System.currentTimeMillis()) = maxOf(0L, (prefs.getLong("pin.lockedUntil", 0) - now) / 1000)

    fun verifyPin(pin: String, area: ProtectedArea, now: Long = System.currentTimeMillis()): Boolean {
        if (throttleSeconds(now) > 0) return false
        val salt = prefs.getString("pin.salt", null)?.unb64() ?: return false
        val expected = prefs.getString("pin.hash", null)?.unb64() ?: return false
        val ok = MessageDigest.isEqual(derive(pin, salt), expected)
        if (ok) { prefs.edit().putInt("pin.fails", 0).apply(); grant(area) }
        else {
            val fails = prefs.getInt("pin.fails", 0) + 1
            // 5 free tries, then 30 s doubling each further miss, capped at 1 h. Persisted across restarts.
            val wait = if (fails < 5) 0L else minOf(3_600_000L, 30_000L shl minOf(10, fails - 5))
            prefs.edit().putInt("pin.fails", fails).putLong("pin.lockedUntil", now + wait).apply()
        }
        return ok
    }

    companion object {
        const val ITERATIONS = 210_000
        fun derive(pin: String, salt: ByteArray): ByteArray =
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(pin.toCharArray(), salt, ITERATIONS, 256)).encoded
        private fun ByteArray.b64() = android.util.Base64.encodeToString(this, android.util.Base64.NO_WRAP)
        private fun String.unb64() = android.util.Base64.decode(this, android.util.Base64.NO_WRAP)
    }
}
