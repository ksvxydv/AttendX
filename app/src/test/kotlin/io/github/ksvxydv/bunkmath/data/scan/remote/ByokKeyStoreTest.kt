package io.github.ksvxydv.bunkmath.data.scan.remote

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.ksvxydv.bunkmath.data.backup.BunkMathBackupCodec
import io.github.ksvxydv.bunkmath.data.backup.BunkMathBackupPayload
import io.github.ksvxydv.bunkmath.data.backup.BackupPreferences
import io.github.ksvxydv.bunkmath.data.backup.BackupSemester
import io.github.ksvxydv.bunkmath.data.preferences.SettingsPreferences
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class ByokKeyStoreTest {

    private fun testAesGcmCipher(): ByokCipher {
        val secretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        return object : ByokCipher {
            override fun encrypt(plaintext: ByteArray): EncryptedPayload {
                val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE, secretKey, GCMParameterSpec(128, iv))
                return EncryptedPayload(iv = iv, ciphertext = cipher.doFinal(plaintext))
            }

            override fun decrypt(payload: EncryptedPayload): ByteArray {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(128, payload.iv))
                return cipher.doFinal(payload.ciphertext)
            }
        }
    }

    @Test
    fun encryptedByokStore_neverWritesPlaintextAndRoundTripsWithUniqueIv() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("test_byok_prefs", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        val store = EncryptedByokKeyStore(prefs = prefs, cipher = testAesGcmCipher())
        assertFalse(store.hasKey())
        assertFalse(store.isKeyConfigured.value)
        assertNull(store.getKey())

        val secret = "AIzaSySecretKey_1234567890"
        store.setKey(secret)
        assertTrue(store.hasKey())
        assertTrue(store.isKeyConfigured.value)
        assertEquals(secret, store.getKey())

        val firstRawBlob = prefs.getString(EncryptedByokKeyStore.KEY_ENCRYPTED_BLOB, null)!!
        assertFalse("Raw key must never be stored in plaintext!", firstRawBlob.contains(secret))

        // Re-saving produces a fresh random IV / ciphertext blob
        store.setKey(secret)
        val secondRawBlob = prefs.getString(EncryptedByokKeyStore.KEY_ENCRYPTED_BLOB, null)!!
        assertNotEquals(firstRawBlob, secondRawBlob)
        assertEquals(secret, store.getKey())

        // Corrupt ciphertext fails closed to null
        prefs.edit().putString(EncryptedByokKeyStore.KEY_ENCRYPTED_BLOB, "corrupt:blob").commit()
        assertNull(store.getKey())

        // Clearing removes stored blob and flips state flow to false
        store.setKey(secret)
        store.clearKey()
        assertFalse(store.hasKey())
        assertFalse(store.isKeyConfigured.value)
        assertNull(store.getKey())
    }

    @Test
    fun backupCodecAndPreferences_neverIncludeByokApiKey() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val byokPrefs = context.getSharedPreferences(EncryptedByokKeyStore.PREFS_NAME, Context.MODE_PRIVATE)
        byokPrefs.edit().clear().commit()
        val store = EncryptedByokKeyStore(prefs = byokPrefs, cipher = testAesGcmCipher())
        val secretKey = "AIzaSyMustNeverLeakIntoBackup_999"
        store.setKey(secretKey)

        // Ensure SettingsPreferences backup payload contains zero BYOK fields or values
        val settingsPrefs = SettingsPreferences(context)
        val reminderSnapshot = settingsPrefs.getReminderPreferences()
        val backupJson = BunkMathBackupCodec.encode(
            BunkMathBackupPayload(
                exportedAtMillis = 123_456L,
                semesters = listOf(
                    BackupSemester(
                        id = "sem_1",
                        name = "Odd 2026",
                        startDateEpochDay = 20_000L,
                        endDateEpochDay = 20_120L,
                        defaultTargetPercent = 75,
                        excusedPolicy = "EXCLUDE_FROM_BOTH",
                        isActive = true,
                        updatedAt = 1L,
                    ),
                ),
                subjects = emptyList(),
                preferences = BackupPreferences(
                    remindersEnabled = reminderSnapshot.remindersEnabled,
                    exactAlarmEnabled = reminderSnapshot.exactAlarmEnabled,
                    themeMode = reminderSnapshot.themeMode.name,
                    favoriteSubjectIds = reminderSnapshot.favoriteSubjectIds.sorted(),
                    defaultLabUnits = reminderSnapshot.defaultLabUnits,
                ),
            ),
        )

        assertFalse(backupJson.contains(secretKey))
        assertFalse(backupJson.contains("apiKey", ignoreCase = true))
        assertFalse(backupJson.contains("byok", ignoreCase = true))
        assertFalse(backupJson.contains("gemini", ignoreCase = true))
        assertFalse(backupJson.contains(EncryptedByokKeyStore.KEY_ENCRYPTED_BLOB))
    }
}
