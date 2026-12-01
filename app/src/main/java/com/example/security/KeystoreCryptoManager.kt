package com.example.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class EncryptedPayload(
    val ciphertextB64: String,
    val ivB64: String
)

/**
 * Hardware-backed Android Keystore AES-256-GCM encryption for BYOK provider keys and Voice Vault notes.
 * Keys never leave the device keystore and are never logged or stored in plaintext.
 */
object KeystoreCryptoManager {

    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "voicepilot_aes256_gcm_master"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128
    private const val PREFS_NAME = "voicepilot_byok_encrypted_store"

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(spec)
        return generator.generateKey()
    }

    fun encrypt(plaintext: String): EncryptedPayload {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val cipherBytes = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        return EncryptedPayload(
            ciphertextB64 = Base64.encodeToString(cipherBytes, Base64.NO_WRAP),
            ivB64 = Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
        )
    }

    fun decrypt(ciphertextB64: String, ivB64: String): String? {
        return try {
            val cipherBytes = Base64.decode(ciphertextB64, Base64.NO_WRAP)
            val iv = Base64.decode(ivB64, Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    // v3 Phase 2 fix #21: up to 10 keys per provider, auto-rotation.
    // Slot 0 is the original single-key slot, so existing saved keys keep
    // working unchanged. New keys go to the first free slot (0..9).
    const val MAX_KEYS_PER_PROVIDER = 10

    fun loadProviderKeys(context: Context, providerId: String): List<String> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val out = mutableListOf<String>()
        for (i in 0 until MAX_KEYS_PER_PROVIDER) {
            val ct = prefs.getString("${providerId}_${i}_ct", null) ?: continue
            val iv = prefs.getString("${providerId}_${i}_iv", null) ?: continue
            decrypt(ct, iv)?.takeIf { it.isNotBlank() }?.let { out.add(it) }
        }
        // Back-compat: the old single-key slot is slot 0's legacy name.
        if (out.isEmpty()) {
            loadProviderKey(context, providerId)?.takeIf { it.isNotBlank() }?.let { out.add(it) }
        }
        return out
    }

    fun saveProviderKeyAt(context: Context, providerId: String, slot: Int, rawApiKey: String) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val s = slot.coerceIn(0, MAX_KEYS_PER_PROVIDER - 1)
        if (rawApiKey.isBlank()) {
            prefs.edit().remove("${providerId}_${s}_ct").remove("${providerId}_${s}_iv").apply()
            return
        }
        val enc = encrypt(rawApiKey.trim())
        prefs.edit().putString("${providerId}_${s}_ct", enc.ciphertextB64)
            .putString("${providerId}_${s}_iv", enc.ivB64).apply()
    }

    fun addProviderKey(context: Context, providerId: String, rawApiKey: String): Int {
        if (rawApiKey.isBlank()) return -1
        val existing = loadProviderKeys(context, providerId)
        if (existing.any { it == rawApiKey.trim() }) return existing.indexOf(rawApiKey.trim())
        for (i in 0 until MAX_KEYS_PER_PROVIDER) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            if (prefs.getString("${providerId}_${i}_ct", null).isNullOrBlank()) {
                saveProviderKeyAt(context, providerId, i, rawApiKey)
                return i
            }
        }
        return -1 // all 10 slots full
    }

    fun deleteProviderKeyAt(context: Context, providerId: String, slot: Int) {
        saveProviderKeyAt(context, providerId, slot, "")
    }

    fun saveProviderKey(context: Context, providerId: String, rawApiKey: String) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (rawApiKey.isBlank()) {
            prefs.edit()
                .remove("${providerId}_ct")
                .remove("${providerId}_iv")
                .apply()
            return
        }
        val enc = encrypt(rawApiKey.trim())
        prefs.edit()
            .putString("${providerId}_ct", enc.ciphertextB64)
            .putString("${providerId}_iv", enc.ivB64)
            .apply()
    }

    fun loadProviderKey(context: Context, providerId: String): String? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val ct = prefs.getString("${providerId}_ct", null) ?: return null
        val iv = prefs.getString("${providerId}_iv", null) ?: return null
        return decrypt(ct, iv)
    }

    fun hasProviderKey(context: Context, providerId: String): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return !prefs.getString("${providerId}_ct", null).isNullOrBlank()
    }
}
