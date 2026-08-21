package com.casper.ai.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Small Android-Keystore-backed secret vault for API/OAuth tokens that CASPER must use locally.
 * Ciphertext lives in private SharedPreferences; the AES key never leaves Android Keystore.
 */
class SecretStore(context: Context) {
    // IMPORTANT: keep this preference file and key alias stable across upgrades. v0.10 only adds
    // another encrypted slot; it does not migrate/reset any existing credentials.
    private val prefs = context.getSharedPreferences("casper_secret_ciphertexts", Context.MODE_PRIVATE)
    private val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }

    fun put(name: String, secret: String) {
        if (secret.isBlank()) {
            remove(name)
            return
        }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(secret.toByteArray(Charsets.UTF_8))
        prefs.edit()
            .putString("$name.iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .putString("$name.data", Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .apply()
    }

    fun get(name: String): String? = runCatching {
        val iv = prefs.getString("$name.iv", null) ?: return null
        val data = prefs.getString("$name.data", null) ?: return null
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            getOrCreateKey(),
            GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)),
        )
        String(cipher.doFinal(Base64.decode(data, Base64.NO_WRAP)), Charsets.UTF_8)
    }.getOrNull()

    fun has(name: String): Boolean = !get(name).isNullOrBlank()

    fun remove(name: String) {
        prefs.edit().remove("$name.iv").remove("$name.data").apply()
    }

    private fun getOrCreateKey(): SecretKey {
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    companion object {
        const val OPENAI_API_KEY = "openai_api_key"
        const val BRAVE_SEARCH_KEY = "brave_search_api_key"
        const val TAVILY_SEARCH_KEY = "tavily_search_api_key"
        const val HUGGING_FACE_TOKEN = "hugging_face_token"
        const val GOOGLE_ACCESS_TOKEN = "google_access_token"
        const val MONDAY_API_TOKEN = "monday_api_token"
        const val MONDAY_REFRESH_TOKEN = "monday_refresh_token"
        const val GITHUB_TOKEN = "github_fine_grained_token"
        const val GITHUB_REFRESH_TOKEN = "github_refresh_token"
        const val MICROSOFT_ACCESS_TOKEN = "microsoft_access_token"
        const val MICROSOFT_REFRESH_TOKEN = "microsoft_refresh_token"
        const val SPOTIFY_ACCESS_TOKEN = "spotify_access_token"
        const val SPOTIFY_REFRESH_TOKEN = "spotify_refresh_token"
        private const val KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "casper.local.secret.v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
