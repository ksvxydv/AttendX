package io.github.ksvxydv.bunkmath.data.scan.remote

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Encryption abstraction wrapping Android Keystore `AES/GCM/NoPadding` so JVM/Robolectric tests
 * can verify ciphertext round-trips, random IVs, and corruption handling deterministically.
 */
interface ByokCipher {
    fun encrypt(plaintext: ByteArray): EncryptedPayload
    fun decrypt(payload: EncryptedPayload): ByteArray
}

/** Ciphertext + IV tuple persisted inside app-private preferences. */
data class EncryptedPayload(
    val iv: ByteArray,
    val ciphertext: ByteArray,
)

/**
 * Platform Android Keystore-backed `AES/GCM/NoPadding` cipher (zero deprecated `security-crypto`
 * dependency, zero APK bloat).
 */
class AndroidKeystoreByokCipher(
    private val keyAlias: String = KEY_ALIAS,
) : ByokCipher {

    override fun encrypt(plaintext: ByteArray): EncryptedPayload {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
        val ciphertext = cipher.doFinal(plaintext)
        return EncryptedPayload(iv = cipher.iv, ciphertext = ciphertext)
    }

    override fun decrypt(payload: EncryptedPayload): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        val spec = GCMParameterSpec(GCM_TAG_BITS, payload.iv)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), spec)
        return cipher.doFinal(payload.ciphertext)
    }

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(keyAlias, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    companion object {
        const val KEY_ALIAS = "bunkmath_byok_gemini_key_v1"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
    }
}

/** Contract for storing the user's optional personal Gemini API key encrypted on-device. */
interface ByokKeyStore {
    /** Emits `true` while an encrypted BYOK key is configured. Never exposes the raw key. */
    val isKeyConfigured: StateFlow<Boolean>

    fun hasKey(): Boolean
    fun getKey(): String?
    fun setKey(apiKey: String)
    fun clearKey()
}

/**
 * Encrypted SharedPreferences-free BYOK key store backed directly by Android Keystore AES/GCM.
 *
 * Stored strictly inside [PREFS_NAME] (isolated from `SettingsPreferences` and NEVER exported
 * by `BackupManager` / `BunkMathBackupCodec`).
 */
@Singleton
class EncryptedByokKeyStore private constructor(
    private val prefs: SharedPreferences,
    private val cipher: ByokCipher,
) : ByokKeyStore {

    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : this(
        prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
        cipher = AndroidKeystoreByokCipher(),
    )

    /** Direct constructor for unit tests verifying encryption behavior and backup isolation. */
    constructor(
        prefs: SharedPreferences,
        cipher: ByokCipher,
        forTesting: Boolean = true,
    ) : this(prefs, cipher)

    private val _isKeyConfigured = MutableStateFlow(computeHasKey())
    override val isKeyConfigured: StateFlow<Boolean> = _isKeyConfigured.asStateFlow()

    override fun hasKey(): Boolean = computeHasKey()

    override fun getKey(): String? {
        val raw = prefs.getString(KEY_ENCRYPTED_BLOB, null) ?: return null
        val parts = raw.split(SEPARATOR, limit = 2)
        if (parts.size != 2) return null
        return runCatching {
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val ciphertext = Base64.decode(parts[1], Base64.NO_WRAP)
            val decrypted = cipher.decrypt(EncryptedPayload(iv = iv, ciphertext = ciphertext))
            String(decrypted, Charsets.UTF_8).trim().takeIf { it.isNotEmpty() }
        }.getOrNull()
    }

    override fun setKey(apiKey: String) {
        val trimmed = apiKey.trim()
        if (trimmed.isEmpty()) {
            clearKey()
            return
        }
        val encrypted = cipher.encrypt(trimmed.toByteArray(Charsets.UTF_8))
        val encoded = buildString {
            append(Base64.encodeToString(encrypted.iv, Base64.NO_WRAP))
            append(SEPARATOR)
            append(Base64.encodeToString(encrypted.ciphertext, Base64.NO_WRAP))
        }
        prefs.edit().putString(KEY_ENCRYPTED_BLOB, encoded).apply()
        _isKeyConfigured.value = true
    }

    override fun clearKey() {
        prefs.edit().remove(KEY_ENCRYPTED_BLOB).apply()
        _isKeyConfigured.value = false
    }

    private fun computeHasKey(): Boolean = getKey() != null

    companion object {
        const val PREFS_NAME = "bunkmath_byok_secure_prefs"
        const val KEY_ENCRYPTED_BLOB = "gemini_api_key_gcm_v1"
        private const val SEPARATOR = ":"
    }
}

/** Lightweight in-memory [ByokKeyStore] for JVM/ViewModel unit tests. */
class InMemoryByokKeyStore(initialKey: String? = null) : ByokKeyStore {
    private var stored: String? = initialKey?.trim()?.takeIf { it.isNotEmpty() }
    private val _isKeyConfigured = MutableStateFlow(stored != null)
    override val isKeyConfigured: StateFlow<Boolean> = _isKeyConfigured.asStateFlow()

    override fun hasKey(): Boolean = stored != null
    override fun getKey(): String? = stored

    override fun setKey(apiKey: String) {
        stored = apiKey.trim().takeIf { it.isNotEmpty() }
        _isKeyConfigured.value = stored != null
    }

    override fun clearKey() {
        stored = null
        _isKeyConfigured.value = false
    }
}

/** Helper generating anonymous per-install UUID persisted separately from backups & BYOK keys. */
@Singleton
class InstallIdProvider @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Volatile
    private var cached: String? = null

    fun getOrCreate(): String {
        cached?.let { return it }
        synchronized(this) {
            cached?.let { return it }
            val existing = prefs.getString(KEY_INSTALL_ID, null)
                ?.takeIf { INSTALL_ID_REGEX.matches(it) }
            if (existing != null) {
                cached = existing
                return existing
            }
            val bytes = ByteArray(12)
            SecureRandom().nextBytes(bytes)
            val generated = "inst_" + bytes.joinToString("") { "%02x".format(it) }
            prefs.edit().putString(KEY_INSTALL_ID, generated).apply()
            cached = generated
            return generated
        }
    }

    companion object {
        private const val PREFS_NAME = "bunkmath_scanner_identity"
        private const val KEY_INSTALL_ID = "install_id"
        private val INSTALL_ID_REGEX = Regex("""^[A-Za-z0-9_-]{8,64}$""")
    }
}
