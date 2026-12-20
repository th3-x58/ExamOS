package com.examos.core.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class KeystoreCryptoManager @Inject constructor() {

    private fun getOrCreateKey(alias: String): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(alias, null) as? SecretKey
        if (existing != null) return existing

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    fun encrypt(alias: String, plaintext: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(AES_GCM_NO_PADDING)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey(alias))
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext)
        // Format: [1 byte ivLen][iv][ciphertext]
        return ByteArray(1 + iv.size + ciphertext.size).apply {
            this[0] = iv.size.toByte()
            System.arraycopy(iv, 0, this, 1, iv.size)
            System.arraycopy(ciphertext, 0, this, 1 + iv.size, ciphertext.size)
        }
    }

    fun decrypt(alias: String, blob: ByteArray): ByteArray {
        require(blob.size > 2) { "Encrypted blob is invalid" }
        val ivLen = blob[0].toInt() and 0xFF
        require(blob.size > 1 + ivLen) { "Encrypted blob missing payload" }
        val iv = blob.copyOfRange(1, 1 + ivLen)
        val ciphertext = blob.copyOfRange(1 + ivLen, blob.size)
        val cipher = Cipher.getInstance(AES_GCM_NO_PADDING)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(alias), GCMParameterSpec(128, iv))
        return cipher.doFinal(ciphertext)
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val AES_GCM_NO_PADDING = "AES/GCM/NoPadding"
    }
}

@Singleton
class DatabasePassphraseManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val cryptoManager: KeystoreCryptoManager
) {
    private val keyFile: File
        get() = File(File(context.filesDir, "security").apply { mkdirs() }, "examos_db_key.bin")

    @Synchronized
    fun getOrCreateDatabasePassphrase(): ByteArray {
        val file = keyFile
        if (file.exists() && file.length() > 0L) {
            return cryptoManager.decrypt(DB_KEY_ALIAS, file.readBytes())
        }
        val rawBytes = ByteArray(32)
        SecureRandom().nextBytes(rawBytes)
        val encrypted = cryptoManager.encrypt(DB_KEY_ALIAS, rawBytes)
        file.writeBytes(encrypted)
        return rawBytes
    }

    companion object {
        private const val DB_KEY_ALIAS = "examos_sqlcipher_master_key_v1"
    }
}

object PinHasher {
    private const val ITERATIONS = 100_000
    private const val KEY_LENGTH_BITS = 256

    data class HashedPin(val hashBase64: String, val saltBase64: String)

    fun hashPin(pin: String): HashedPin {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val hash = pbkdf2(pin.toCharArray(), salt)
        return HashedPin(
            hashBase64 = Base64.getEncoder().encodeToString(hash),
            saltBase64 = Base64.getEncoder().encodeToString(salt)
        )
    }

    fun verifyPin(pin: String, expectedHashBase64: String, saltBase64: String): Boolean {
        val salt = Base64.getDecoder().decode(saltBase64)
        val expected = Base64.getDecoder().decode(expectedHashBase64)
        val actual = pbkdf2(pin.toCharArray(), salt)
        return MessageDigest.isEqual(expected, actual)
    }

    private fun pbkdf2(chars: CharArray, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(chars, salt, ITERATIONS, KEY_LENGTH_BITS)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}

@Singleton
class EncryptedApiKeyStore @Inject constructor(
    @ApplicationContext private val context: Context,
    private val cryptoManager: KeystoreCryptoManager
) {
    private fun keyFile(profileId: String): File {
        val safeId = profileId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        return File(File(context.filesDir, "security").apply { mkdirs() }, "ai_key_$safeId.bin")
    }

    fun saveApiKey(profileId: String, apiKey: String) {
        val trimmed = apiKey.trim()
        require(trimmed.isNotEmpty()) { "API key cannot be blank" }
        val encrypted = cryptoManager.encrypt(AI_KEY_ALIAS, trimmed.toByteArray(Charsets.UTF_8))
        keyFile(profileId).writeBytes(encrypted)
    }

    fun getApiKey(profileId: String): String? {
        val file = keyFile(profileId)
        if (!file.exists()) return null
        return runCatching {
            String(cryptoManager.decrypt(AI_KEY_ALIAS, file.readBytes()), Charsets.UTF_8)
        }.getOrNull()
    }

    fun hasApiKey(profileId: String): Boolean = keyFile(profileId).exists()

    fun deleteApiKey(profileId: String) {
        val file = keyFile(profileId)
        if (file.exists()) {
            file.delete()
        }
    }

    companion object {
        private const val AI_KEY_ALIAS = "examos_optional_ai_key_v1"

        const val CLIENT_SIDE_KEY_LIMITATION_NOTICE =
            "Security disclosure: Your API key is encrypted at rest using Android Keystore, " +
                "but an API key used directly by a client application cannot be guaranteed secret " +
                "against a sufficiently capable user or process with full device access. " +
                "Encryption protects casual access at rest—it does not make a client-side key " +
                "impossible to extract. Use a dedicated, quota-capped key and remove it anytime."
    }
}
