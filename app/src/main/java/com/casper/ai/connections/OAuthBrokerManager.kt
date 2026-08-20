package com.casper.ai.connections

import android.content.Context
import android.net.Uri
import android.util.Base64
import com.casper.ai.security.SecretStore
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.security.SecureRandom

/**
 * Provider-neutral browser OAuth handoff for services that require CASPER's private relay.
 * Spotify is intentionally handled natively with Authorization Code + PKCE in v0.9.1 so no
 * client secret or relay is required on Android.
 */
class OAuthBrokerManager(
    context: Context,
    private val config: ConnectionConfigStore,
    private val secrets: SecretStore,
) {
    data class CallbackResult(
        val provider: String,
        val accountLabel: String,
        val scopes: String,
    )

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isProvisioned(): Boolean = config.oauthBrokerBaseUrl.startsWith("https://")

    fun begin(provider: String): Result<Uri> {
        val normalized = provider.lowercase().trim()
        if (normalized == "spotify") {
            return SpotifyPkceAuthManager(appContext, config, secrets).begin()
        }
        return runCatching {
            val base = config.oauthBrokerBaseUrl
            require(base.startsWith("https://")) { "CASPER OAuth Relay has not been provisioned yet." }
            require(normalized in SUPPORTED_RELAY_PROVIDERS) { "Unsupported OAuth provider: $normalized" }
            val state = randomState()
            prefs.edit()
                .putString(KEY_PENDING_STATE, state)
                .putString(KEY_PENDING_PROVIDER, normalized)
                .putLong(KEY_PENDING_CREATED_AT, System.currentTimeMillis())
                .apply()
            Uri.parse("$base/connect/$normalized").buildUpon()
                .appendQueryParameter("return_uri", CALLBACK_URI)
                .appendQueryParameter("state", state)
                .appendQueryParameter("client", "casper-android")
                .build()
        }
    }

    fun handleCallback(uri: Uri): Result<CallbackResult> = runCatching {
        require(uri.scheme == "casper" && uri.host == "connect" && uri.path == "/complete") { "Not a CASPER connection callback." }
        val returnedState = uri.getQueryParameter("state").orEmpty()
        val provider = uri.getQueryParameter("provider").orEmpty().lowercase()
        val handoff = uri.getQueryParameter("handoff").orEmpty()
        val error = uri.getQueryParameter("error").orEmpty()
        if (error.isNotBlank()) throw IllegalStateException("Connection authorization failed: $error")

        val pendingState = prefs.getString(KEY_PENDING_STATE, "").orEmpty()
        val pendingProvider = prefs.getString(KEY_PENDING_PROVIDER, "").orEmpty()
        val createdAt = prefs.getLong(KEY_PENDING_CREATED_AT, 0L)
        require(pendingState.isNotBlank() && returnedState == pendingState) { "OAuth state mismatch. Connection was rejected." }
        require(provider == pendingProvider && provider in SUPPORTED_RELAY_PROVIDERS) { "OAuth provider mismatch. Connection was rejected." }
        require(System.currentTimeMillis() - createdAt <= MAX_PENDING_AGE_MS) { "OAuth connection session expired. Tap Connect and try again." }
        require(handoff.isNotBlank()) { "OAuth callback did not contain a secure handoff code." }

        val base = config.oauthBrokerBaseUrl
        require(base.startsWith("https://")) { "CASPER OAuth Relay is not configured." }
        val payload = JSONObject().put("provider", provider).put("handoff", handoff).put("state", returnedState).put("client", "casper-android")
        val response = postJson("$base/exchange", payload)
        val json = JSONObject(response)
        val accessToken = json.optString("access_token")
        require(accessToken.isNotBlank()) { json.optString("error_description").ifBlank { "OAuth relay returned no access token." } }
        val refreshToken = json.optString("refresh_token")
        storeProviderToken(provider, accessToken, refreshToken)
        clearPending()
        CallbackResult(provider, json.optString("account_label").ifBlank { "Connected" }, json.optString("scope"))
    }

    fun disconnect(provider: String) {
        when (provider.lowercase()) {
            "monday" -> {
                secrets.remove(SecretStore.MONDAY_API_TOKEN)
                secrets.remove(SecretStore.MONDAY_REFRESH_TOKEN)
            }
            "microsoft" -> {
                secrets.remove(SecretStore.MICROSOFT_ACCESS_TOKEN)
                secrets.remove(SecretStore.MICROSOFT_REFRESH_TOKEN)
            }
            "spotify" -> SpotifyPkceAuthManager(appContext, config, secrets).disconnect()
            "github" -> {
                secrets.remove(SecretStore.GITHUB_TOKEN)
                secrets.remove(SecretStore.GITHUB_REFRESH_TOKEN)
            }
        }
    }

    private fun storeProviderToken(provider: String, access: String, refresh: String) {
        when (provider) {
            "monday" -> {
                secrets.put(SecretStore.MONDAY_API_TOKEN, access)
                if (refresh.isNotBlank()) secrets.put(SecretStore.MONDAY_REFRESH_TOKEN, refresh)
            }
            "microsoft" -> {
                secrets.put(SecretStore.MICROSOFT_ACCESS_TOKEN, access)
                if (refresh.isNotBlank()) secrets.put(SecretStore.MICROSOFT_REFRESH_TOKEN, refresh)
            }
            "github" -> {
                secrets.put(SecretStore.GITHUB_TOKEN, access)
                if (refresh.isNotBlank()) secrets.put(SecretStore.GITHUB_REFRESH_TOKEN, refresh)
            }
        }
    }

    private fun clearPending() {
        prefs.edit().remove(KEY_PENDING_STATE).remove(KEY_PENDING_PROVIDER).remove(KEY_PENDING_CREATED_AT).apply()
    }

    private fun randomState(): String {
        val bytes = ByteArray(24).also { SecureRandom().nextBytes(it) }
        return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    private fun postJson(url: String, body: JSONObject): String {
        val bytes = body.toString().toByteArray(StandardCharsets.UTF_8)
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 30_000
            doOutput = true
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("User-Agent", "CASPER-Android/0.9.1")
            setFixedLengthStreamingMode(bytes.size)
        }
        return try {
            connection.outputStream.use { it.write(bytes) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            check(status in 200..299) { "CASPER OAuth Relay returned HTTP $status: ${response.take(400)}" }
            response
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        const val CALLBACK_URI = "casper://connect/complete"
        private const val PREFS = "casper_oauth_broker_state_v1"
        private const val KEY_PENDING_STATE = "pending_state"
        private const val KEY_PENDING_PROVIDER = "pending_provider"
        private const val KEY_PENDING_CREATED_AT = "pending_created_at"
        private const val MAX_PENDING_AGE_MS = 15L * 60L * 1000L
        private val SUPPORTED_RELAY_PROVIDERS = setOf("github", "monday", "microsoft")
    }
}
