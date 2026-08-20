package com.casper.ai.connections

import android.content.Context
import android.net.Uri
import android.util.Base64
import com.casper.ai.security.SecretStore
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom

/** Native mobile Spotify OAuth using Authorization Code + PKCE. No client secret is stored in CASPER. */
class SpotifyPkceAuthManager(
    context: Context,
    private val config: ConnectionConfigStore,
    private val secrets: SecretStore,
) {
    data class ConnectedAccount(val label: String, val id: String)

    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun begin(): Result<Uri> = runCatching {
        val clientId = config.spotifyClientId.trim()
        require(clientId.isNotBlank()) { "Spotify Client ID is missing. Save it under Connections → More Setup first." }
        val verifier = randomUrlSafe(64)
        val state = randomUrlSafe(24)
        val challenge = Base64.encodeToString(
            MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(StandardCharsets.US_ASCII)),
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING,
        )
        prefs.edit()
            .putString(KEY_VERIFIER, verifier)
            .putString(KEY_STATE, state)
            .putLong(KEY_CREATED_AT, System.currentTimeMillis())
            .apply()

        Uri.parse(AUTH_URL).buildUpon()
            .appendQueryParameter("client_id", clientId)
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("redirect_uri", REDIRECT_URI)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("code_challenge", challenge)
            .appendQueryParameter("state", state)
            .appendQueryParameter("scope", SCOPES)
            .build()
    }

    fun handleCallback(uri: Uri): Result<ConnectedAccount> = runCatching {
        require(uri.scheme.equals(REDIRECT_SCHEME, true) && uri.host.equals(REDIRECT_HOST, true)) {
            "Not a CASPER Spotify callback."
        }
        val error = uri.getQueryParameter("error").orEmpty()
        require(error.isBlank()) { "Spotify authorization failed: $error" }
        val returnedState = uri.getQueryParameter("state").orEmpty()
        val code = uri.getQueryParameter("code").orEmpty()
        val expectedState = prefs.getString(KEY_STATE, "").orEmpty()
        val verifier = prefs.getString(KEY_VERIFIER, "").orEmpty()
        val createdAt = prefs.getLong(KEY_CREATED_AT, 0L)
        require(expectedState.isNotBlank() && returnedState == expectedState) { "Spotify OAuth state mismatch. Connection rejected." }
        require(System.currentTimeMillis() - createdAt <= MAX_PENDING_AGE_MS) { "Spotify sign-in expired. Tap Connect and try again." }
        require(code.isNotBlank() && verifier.isNotBlank()) { "Spotify returned no authorization code." }

        val token = tokenRequest(
            mapOf(
                "client_id" to config.spotifyClientId.trim(),
                "grant_type" to "authorization_code",
                "code" to code,
                "redirect_uri" to REDIRECT_URI,
                "code_verifier" to verifier,
            )
        )
        val access = token.optString("access_token")
        require(access.isNotBlank()) { token.optString("error_description").ifBlank { "Spotify returned no access token." } }
        secrets.put(SecretStore.SPOTIFY_ACCESS_TOKEN, access)
        token.optString("refresh_token").takeIf(String::isNotBlank)?.let { secrets.put(SecretStore.SPOTIFY_REFRESH_TOKEN, it) }
        prefs.edit()
            .putLong(KEY_ACCESS_EXPIRES_AT, System.currentTimeMillis() + token.optLong("expires_in", 3600L) * 1000L)
            .putLong(KEY_AUTHORIZED_AT, System.currentTimeMillis())
            .remove(KEY_STATE).remove(KEY_VERIFIER).remove(KEY_CREATED_AT)
            .apply()
        profile(access)
    }

    fun status(): Result<String> = runCatching {
        val account = verifiedAccount()
        "Spotify connected as ${account.label}."
    }

    fun verifiedAccount(): ConnectedAccount {
        var token = secrets.get(SecretStore.SPOTIFY_ACCESS_TOKEN) ?: error("Spotify is not connected.")
        if (System.currentTimeMillis() >= prefs.getLong(KEY_ACCESS_EXPIRES_AT, 0L) - 30_000L) {
            token = refreshAccessToken()
        }
        return runCatching { profile(token) }.recoverCatching { first ->
            if (!first.message.orEmpty().contains("HTTP 401")) throw first
            token = refreshAccessToken()
            profile(token)
        }.getOrThrow()
    }

    fun disconnect() {
        secrets.remove(SecretStore.SPOTIFY_ACCESS_TOKEN)
        secrets.remove(SecretStore.SPOTIFY_REFRESH_TOKEN)
        prefs.edit().clear().apply()
    }

    private fun refreshAccessToken(): String {
        val refresh = secrets.get(SecretStore.SPOTIFY_REFRESH_TOKEN) ?: error("Spotify authorization expired. Reconnect Spotify.")
        val json = tokenRequest(
            mapOf(
                "client_id" to config.spotifyClientId.trim(),
                "grant_type" to "refresh_token",
                "refresh_token" to refresh,
            )
        )
        val access = json.optString("access_token")
        require(access.isNotBlank()) {
            if (json.optString("error") == "invalid_grant") "Spotify authorization expired. Reconnect Spotify."
            else json.optString("error_description").ifBlank { "Spotify refresh failed." }
        }
        secrets.put(SecretStore.SPOTIFY_ACCESS_TOKEN, access)
        json.optString("refresh_token").takeIf(String::isNotBlank)?.let { secrets.put(SecretStore.SPOTIFY_REFRESH_TOKEN, it) }
        prefs.edit().putLong(KEY_ACCESS_EXPIRES_AT, System.currentTimeMillis() + json.optLong("expires_in", 3600L) * 1000L).apply()
        return access
    }

    private fun profile(accessToken: String): ConnectedAccount {
        val connection = (URL("https://api.spotify.com/v1/me").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 25_000
            setRequestProperty("Authorization", "Bearer $accessToken")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "CASPER-Android/0.9.1")
        }
        return try {
            val status = connection.responseCode
            val body = (if (status in 200..299) connection.inputStream else connection.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            check(status in 200..299) { "Spotify profile returned HTTP $status: ${body.take(300)}" }
            val json = JSONObject(body)
            val id = json.optString("id")
            val label = json.optString("display_name").ifBlank { id.ifBlank { "your Spotify account" } }
            ConnectedAccount(label, id)
        } finally {
            connection.disconnect()
        }
    }

    private fun tokenRequest(fields: Map<String, String>): JSONObject {
        val body = fields.entries.joinToString("&") { (key, value) -> "${encode(key)}=${encode(value)}" }.toByteArray(StandardCharsets.UTF_8)
        val connection = (URL(TOKEN_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 30_000
            doOutput = true
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "CASPER-Android/0.9.1")
            setFixedLengthStreamingMode(body.size)
        }
        return try {
            connection.outputStream.use { it.write(body) }
            val status = connection.responseCode
            val text = (if (status in 200..299) connection.inputStream else connection.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            val json = runCatching { JSONObject(text) }.getOrElse { JSONObject().put("error_description", text.take(400)) }
            check(status in 200..299) { "Spotify token exchange returned HTTP $status: ${json.optString("error_description").ifBlank { json.optString("error") }}" }
            json
        } finally {
            connection.disconnect()
        }
    }

    private fun randomUrlSafe(bytes: Int): String = ByteArray(bytes).also { SecureRandom().nextBytes(it) }.let {
        Base64.encodeToString(it, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    private fun encode(value: String): String = URLEncoder.encode(value, StandardCharsets.UTF_8.name())

    companion object {
        const val REDIRECT_SCHEME = "casper-spotify"
        const val REDIRECT_HOST = "callback"
        const val REDIRECT_URI = "$REDIRECT_SCHEME://$REDIRECT_HOST"
        private const val AUTH_URL = "https://accounts.spotify.com/authorize"
        private const val TOKEN_URL = "https://accounts.spotify.com/api/token"
        private const val PREFS = "casper_spotify_pkce_v1"
        private const val KEY_VERIFIER = "verifier"
        private const val KEY_STATE = "state"
        private const val KEY_CREATED_AT = "created_at"
        private const val KEY_ACCESS_EXPIRES_AT = "access_expires_at"
        private const val KEY_AUTHORIZED_AT = "authorized_at"
        private const val MAX_PENDING_AGE_MS = 15L * 60L * 1000L
        private const val SCOPES = "user-read-private user-read-email user-read-playback-state user-read-currently-playing user-modify-playback-state user-library-read user-library-modify playlist-read-private playlist-modify-private playlist-modify-public user-top-read user-read-recently-played"
    }
}
