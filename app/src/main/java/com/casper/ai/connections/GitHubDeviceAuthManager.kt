package com.casper.ai.connections

import com.casper.ai.security.SecretStore
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * Private-app GitHub connection without asking the user to paste a PAT.
 *
 * GitHub's Device Authorization Grant only needs a public client ID. CASPER opens GitHub's own
 * authorization page, the user approves access there, and the resulting token is encrypted in the
 * existing Android Keystore vault. The advanced fine-grained PAT path remains available for users
 * who want tighter per-repository permissions.
 */
class GitHubDeviceAuthManager(private val secrets: SecretStore) {
    data class DeviceSession(
        val deviceCode: String,
        val userCode: String,
        val verificationUri: String,
        val expiresInSeconds: Int,
        val intervalSeconds: Int,
        val createdAt: Long = System.currentTimeMillis(),
    )

    data class ConnectedToken(
        val accessToken: String,
        val tokenType: String,
        val scope: String,
    )

    fun begin(clientId: String, scopes: String = DEFAULT_SCOPES): Result<DeviceSession> = runCatching {
        require(clientId.isNotBlank()) { "CASPER's GitHub OAuth client ID is not provisioned yet." }
        val response = postForm(
            DEVICE_CODE_URL,
            mapOf("client_id" to clientId.trim(), "scope" to scopes.trim()),
        )
        val json = JSONObject(response)
        json.optString("error").takeIf(String::isNotBlank)?.let { error ->
            throw IllegalStateException(json.optString("error_description").ifBlank { error })
        }
        DeviceSession(
            deviceCode = json.getString("device_code"),
            userCode = json.getString("user_code"),
            verificationUri = json.getString("verification_uri"),
            expiresInSeconds = json.optInt("expires_in", 900).coerceAtLeast(60),
            intervalSeconds = json.optInt("interval", 5).coerceAtLeast(5),
        )
    }

    suspend fun finish(
        clientId: String,
        session: DeviceSession,
        onStatus: (String) -> Unit = {},
    ): Result<ConnectedToken> = runCatching {
        var interval = session.intervalSeconds
        val deadline = session.createdAt + session.expiresInSeconds * 1000L
        while (System.currentTimeMillis() < deadline) {
            delay(interval * 1000L)
            val response = postForm(
                ACCESS_TOKEN_URL,
                mapOf(
                    "client_id" to clientId.trim(),
                    "device_code" to session.deviceCode,
                    "grant_type" to DEVICE_GRANT,
                ),
            )
            val json = JSONObject(response)
            val accessToken = json.optString("access_token")
            if (accessToken.isNotBlank()) {
                secrets.put(SecretStore.GITHUB_TOKEN, accessToken)
                return@runCatching ConnectedToken(
                    accessToken = accessToken,
                    tokenType = json.optString("token_type", "bearer"),
                    scope = json.optString("scope"),
                )
            }
            when (val error = json.optString("error")) {
                "authorization_pending", "" -> onStatus("Waiting for GitHub approval…")
                "slow_down" -> {
                    interval += 5
                    onStatus("GitHub asked CASPER to slow the authorization check…")
                }
                "access_denied" -> throw IllegalStateException("GitHub authorization was denied.")
                "expired_token", "token_expired" -> throw IllegalStateException("GitHub authorization expired. Tap Connect and try again.")
                "device_flow_disabled" -> throw IllegalStateException("Device authorization is not enabled for CASPER's GitHub app registration.")
                else -> throw IllegalStateException(json.optString("error_description").ifBlank { "GitHub authorization failed: $error" })
            }
        }
        throw IllegalStateException("GitHub authorization timed out. Tap Connect and try again.")
    }

    fun disconnect() = secrets.remove(SecretStore.GITHUB_TOKEN)

    private fun postForm(url: String, fields: Map<String, String>): String {
        val body = fields.entries.joinToString("&") { (key, value) ->
            "${encode(key)}=${encode(value)}"
        }.toByteArray(StandardCharsets.UTF_8)
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 30_000
            doOutput = true
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            setRequestProperty("User-Agent", "CASPER-Android/0.7")
            setFixedLengthStreamingMode(body.size)
        }
        return try {
            connection.outputStream.use { it.write(body) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            check(status in 200..299) { "GitHub authorization returned HTTP $status: ${response.take(400)}" }
            response
        } finally {
            connection.disconnect()
        }
    }

    private fun encode(value: String): String = URLEncoder.encode(value, StandardCharsets.UTF_8.name())

    companion object {
        private const val DEVICE_CODE_URL = "https://github.com/login/device/code"
        private const val ACCESS_TOKEN_URL = "https://github.com/login/oauth/access_token"
        private const val DEVICE_GRANT = "urn:ietf:params:oauth:grant-type:device_code"
        private const val DEFAULT_SCOPES = "repo read:user"
    }
}
