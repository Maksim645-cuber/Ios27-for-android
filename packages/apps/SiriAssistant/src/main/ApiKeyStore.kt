package com.ios27.siri

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Siri-UID-owned encrypted credential storage. The AndroidKeyStore key never leaves the device. */
class ApiKeyStore(private val context: Context) {
    private val prefs by lazy { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

    @Synchronized
    fun save(apiKey: String) {
        require(apiKey.isNotBlank()) { "API key must not be empty; use clear() to remove it" }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val ciphertext = cipher.doFinal(apiKey.toByteArray(Charsets.UTF_8))
        val committed = prefs.edit()
            .putString(KEY_IV, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .putString(KEY_CIPHERTEXT, Base64.encodeToString(ciphertext, Base64.NO_WRAP))
            .commit()
        check(committed) { "Could not persist encrypted Siri API key" }
        scrubLegacyPlaintext()
    }

    @Synchronized
    fun read(): String? {
        migrateLegacy()
        val encodedCiphertext = prefs.getString(KEY_CIPHERTEXT, null)
        val encodedIv = prefs.getString(KEY_IV, null)
        if (encodedCiphertext == null && encodedIv == null) return null
        return try {
            require(!encodedCiphertext.isNullOrEmpty() && !encodedIv.isNullOrEmpty()) { "Encrypted API key is incomplete" }
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(TAG_BITS, Base64.decode(encodedIv, Base64.DEFAULT)))
            String(cipher.doFinal(Base64.decode(encodedCiphertext, Base64.DEFAULT)), Charsets.UTF_8)
        } catch (e: Exception) {
            clear()
            throw IllegalStateException("Stored Siri API key could not be decrypted; it was cleared", e)
        }
    }

    /** Deletes both ciphertext and the wrapping key so a later credential starts with a fresh key. */
    @Synchronized
    fun clear() {
        check(prefs.edit().remove(KEY_IV).remove(KEY_CIPHERTEXT).commit()) { "Could not clear encrypted Siri API key" }
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (keyStore.containsAlias(ALIAS)) keyStore.deleteEntry(ALIAS)
        scrubLegacyPlaintext()
    }

    /** One-time plaintext migration. Never deletes the old value until encrypted commit succeeds. */
    @Synchronized
    fun migrateLegacy(): Boolean {
        val existing = prefs.getString(KEY_CIPHERTEXT, null)
        if (!existing.isNullOrEmpty()) {
            scrubLegacyPlaintext()
            return false
        }
        val ownPrefsSecret = context.getSharedPreferences("ios27_siri", Context.MODE_PRIVATE).getString("api_key", null)
        val legacy = ownPrefsSecret?.takeIf { it.isNotBlank() }
        if (legacy.isNullOrBlank()) {
            scrubLegacyPlaintext()
            return false
        }
        saveWithoutScrub(legacy)
        check(context.getSharedPreferences("ios27_siri", Context.MODE_PRIVATE).edit().remove("api_key").commit()) {
            "Encrypted key committed but legacy Siri preference cleanup failed"
        }
        return true
    }

    private fun saveWithoutScrub(apiKey: String) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val ciphertext = cipher.doFinal(apiKey.toByteArray(Charsets.UTF_8))
        check(prefs.edit().putString(KEY_IV, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .putString(KEY_CIPHERTEXT, Base64.encodeToString(ciphertext, Base64.NO_WRAP)).commit()) {
            "Could not commit migrated encrypted Siri API key"
        }
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(256)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .build())
        return generator.generateKey()
    }

    private fun scrubLegacyPlaintext() {
        check(context.getSharedPreferences("ios27_siri", Context.MODE_PRIVATE).edit().remove("api_key").commit()) {
            "Could not remove legacy API key from Siri preferences"
        }
    }

    companion object {
        const val PREFS = "ios27_siri_keystore"
        const val KEY_IV = "api_key_iv"
        const val KEY_CIPHERTEXT = "api_key_ciphertext"
        const val ALIAS = "com.ios27.siri.api-key.aes-gcm.v1"
        const val AUTHORITY = "com.ios27.siri.config"
        const val URI = "content://$AUTHORITY"
        const val METHOD_SAVE = "save_api_key"
        const val METHOD_CLEAR = "clear_api_key"
        const val METHOD_HAS_KEY = "has_api_key"
        const val METHOD_TEST = "test_backend_connection"
        const val EXTRA_API_KEY = "api_key_value"
        const val EXTRA_RESULT = "result"
        const val EXTRA_ERROR = "error"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val TAG_BITS = 128
    }
}
