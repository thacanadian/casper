package com.casper.ai.providers

import android.content.Context
import com.casper.ai.ai.CasperBrain
import com.casper.ai.security.SecretStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URL
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.net.ssl.HttpsURLConnection

class VercelBrain(context: Context) : CasperBrain {
    private val vault = SecretStore(context)
    private val config = ProviderConfig(context)
    private fun slot(origin: String) = "casper_cloud_device_" + cloudOrigin(origin)

    @Synchronized fun enrollmentDigest(origin: String): String {
        val name = slot(origin)
        val token = vault.get(name) ?: ByteArray(32).also(SecureRandom()::nextBytes)
            .let { Base64.getUrlEncoder().withoutPadding().encodeToString(it) }.also { vault.put(name, it) }
        return MessageDigest.getInstance("SHA-256").digest(token.toByteArray(Charsets.US_ASCII))
            .joinToString("") { "%02x".format(it) }
    }

    override suspend fun respond(system: String, prompt: String, memoryContext: String): String =
        error("Approve the current cloud message in chat first.")

    suspend fun status(origin: String): String = withContext(Dispatchers.IO) {
        val json = exchange(cloudOrigin(origin) + "/api/status")
        check(json.optString("service") == "casper" && json.optInt("version") == 1 && json.optString("status") == "ok") {
            "This endpoint did not return CASPER status."
        }
        "CASPER backend is online."
    }

    suspend fun sendApproved(message: CloudMessage): String = withContext(Dispatchers.IO) {
        check(!config.localOnly && config.selected == "vercel" && message.origin == config.endpoint &&
            message.generation == config.consentGeneration) { "Cloud selection changed. Ask again." }
        val token = vault.get(slot(message.origin)) ?: error("Enroll this device in Connections first.")
        val body = JSONObject().put("mode", message.mode).put("text", message.text).put("consent", true)
        val json = exchange(message.origin + "/api/assist", token, body)
        check(json.optString("mode") == message.mode) { "Unexpected backend response." }
        json.getString("answer").takeIf { it.isNotBlank() } ?: error("Empty backend response.")
    }

    private fun exchange(url: String, token: String? = null, body: JSONObject? = null): JSONObject {
        val connection = URL(url).openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 5000
            connection.readTimeout = 25_000
            connection.useCaches = false
            if (body != null) {
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Authorization", "Bearer " + requireNotNull(token))
                connection.setRequestProperty("Content-Type", "application/json")
                val bytes = body.toString().toByteArray(Charsets.UTF_8)
                connection.setFixedLengthStreamingMode(bytes.size)
                connection.outputStream.use { it.write(bytes) }
            }
            when (connection.responseCode) {
                200 -> Unit
                401, 403 -> error("Device authorization rejected. Check enrollment or deployment protection.")
                429 -> error("Cloud rate limit reached. Try again in a minute.")
                503 -> error("Cloud setup is incomplete. Check device enrollment or the private model in Vercel.")
                else -> error("Cloud request failed (HTTP ${connection.responseCode}).")
            }
            val bytes = connection.inputStream.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(4096)
                while (true) {
                    val read = input.read(buffer)
                    if (read == -1) break
                    check(output.size() + read <= 96_000) { "Cloud reply too large." }
                    output.write(buffer, 0, read)
                }
                output.toByteArray()
            }
            return JSONObject(String(bytes, Charsets.UTF_8))
        } finally { connection.disconnect() }
    }
}
