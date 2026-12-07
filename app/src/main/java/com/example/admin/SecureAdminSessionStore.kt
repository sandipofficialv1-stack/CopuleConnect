package com.example.admin

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class SuperAdminPersistedSession(
    val sessionId: String,
    val sessionToken: String = "",
    val adminUid: String,
    val keyAuthUsername: String,
    val expiresAtMillis: Long
)

class SecureAdminSessionStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun saveSession(session: SuperAdminPersistedSession) {
        val json = JSONObject().apply {
            put("sessionId", session.sessionId)
            put("sessionToken", session.sessionToken)
            put("adminUid", session.adminUid)
            put("keyAuthUsername", session.keyAuthUsername)
            put("expiresAtMillis", session.expiresAtMillis)
        }.toString()

        val encrypted = encryptWithKeystore(json.toByteArray(Charsets.UTF_8))
        prefs.edit().apply {
            if (encrypted != null) {
                putString(KEY_BLOB, encrypted.first)
                putString(KEY_IV, encrypted.second)
                putBoolean(KEY_ENCRYPTED, true)
                remove(KEY_FALLBACK_PLAIN)
            } else {
                // Unit test / emulator fallback when AndroidKeyStore provider is unavailable
                putString(KEY_FALLBACK_PLAIN, Base64.encodeToString(json.toByteArray(Charsets.UTF_8), Base64.NO_WRAP))
                putBoolean(KEY_ENCRYPTED, false)
            }
        }.apply()
    }

    fun loadSession(): SuperAdminPersistedSession? {
        return try {
            val isEncrypted = prefs.getBoolean(KEY_ENCRYPTED, true)
            val jsonBytes = if (isEncrypted) {
                val blob = prefs.getString(KEY_BLOB, null) ?: return null
                val iv = prefs.getString(KEY_IV, null) ?: return null
                decryptWithKeystore(blob, iv) ?: return null
            } else {
                val encoded = prefs.getString(KEY_FALLBACK_PLAIN, null) ?: return null
                Base64.decode(encoded, Base64.NO_WRAP)
            }
            val obj = JSONObject(String(jsonBytes, Charsets.UTF_8))
            val sessionId = obj.optString("sessionId").trim()
            val sessionToken = obj.optString("sessionToken").trim()
            val adminUid = obj.optString("adminUid").trim()
            val keyAuthUsername = obj.optString("keyAuthUsername").trim()
            val expiresAtMillis = obj.optLong("expiresAtMillis", 0L)
            if (sessionId.isEmpty() || sessionToken.isEmpty() || adminUid.isEmpty()) {
                null
            } else {
                SuperAdminPersistedSession(
                    sessionId = sessionId,
                    sessionToken = sessionToken,
                    adminUid = adminUid,
                    keyAuthUsername = keyAuthUsername,
                    expiresAtMillis = expiresAtMillis
                )
            }
        } catch (_: Throwable) {
            clearSession()
            null
        }
    }

    fun clearSession() {
        prefs.edit()
            .remove(KEY_BLOB)
            .remove(KEY_IV)
            .remove(KEY_ENCRYPTED)
            .remove(KEY_FALLBACK_PLAIN)
            .apply()
    }

    private fun getOrCreateAesKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = (ks.getEntry(KEYSTORE_ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey
        if (existing != null) return existing
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEYSTORE_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        gen.init(spec)
        return gen.generateKey()
    }

    private fun encryptWithKeystore(plain: ByteArray): Pair<String, String>? {
        return try {
            val key = getOrCreateAesKey()
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val cipherBytes = cipher.doFinal(plain)
            val ivB64 = Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
            val blobB64 = Base64.encodeToString(cipherBytes, Base64.NO_WRAP)
            blobB64 to ivB64
        } catch (_: Throwable) {
            null
        }
    }

    private fun decryptWithKeystore(blobB64: String, ivB64: String): ByteArray? {
        return try {
            val key = getOrCreateAesKey()
            val iv = Base64.decode(ivB64, Base64.NO_WRAP)
            val cipherBytes = Base64.decode(blobB64, Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            cipher.doFinal(cipherBytes)
        } catch (_: Throwable) {
            null
        }
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEYSTORE_ALIAS = "CopuleConnectSuperAdminKey"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val PREFS_NAME = "copule_super_admin_secure_prefs"
        private const val KEY_BLOB = "sa_blob"
        private const val KEY_IV = "sa_iv"
        private const val KEY_ENCRYPTED = "sa_enc"
        private const val KEY_FALLBACK_PLAIN = "sa_fb"
    }
}
