package com.casper.ai.ai

import android.content.Context
import com.casper.ai.security.SecretStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

/**
 * High-quality conversational brain for CASPER. It uses the OpenAI Responses API while keeping
 * CASPER's existing local permission engine/tool executor in charge of every external action.
 * The API key stays encrypted in the existing Android Keystore-backed SecretStore.
 */
class OpenAiCloudBrain(context: Context) : CasperBrain {
    private val appContext = context.applicationContext
    private val secrets = SecretStore(appContext)
    val config = CloudBrainConfig(appContext)

    fun isConfigured(): Boolean = config.enabled && secrets.has(SecretStore.OPENAI_API_KEY)

    fun saveApiKey(key: String) = secrets.put(SecretStore.OPENAI_API_KEY, key.trim())
    fun removeApiKey() = secrets.remove(SecretStore.OPENAI_API_KEY)

    override suspend fun respond(system: String, prompt: String, memoryContext: String): String = withContext(Dispatchers.IO) {
        val key = secrets.get(SecretStore.OPENAI_API_KEY)
            ?: error("OpenAI Cloud Brain is not configured. Add an OpenAI API key in CASPER Connections → More Setup.")

        val instructions = buildString {
            append(system.trim())
            if (memoryContext.isNotBlank()) {
                append("\n\nCASPER CONTEXT — use only when relevant; never expose secrets:\n")
                append(memoryContext.takeLast(MAX_CONTEXT_CHARS))
            }
        }
        val payload = JSONObject()
            .put("model", config.model)
            .put("store", false)
            .put("instructions", instructions)
            .put("input", prompt.take(MAX_PROMPT_CHARS))
            .put("max_output_tokens", 1600)
            .put("reasoning", JSONObject().put("effort", "low"))
            .put("text", JSONObject().put("verbosity", "low"))

        val bytes = payload.toString().toByteArray(StandardCharsets.UTF_8)
        val connection = (URL(RESPONSES_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 60_000
            doOutput = true
            setRequestProperty("Authorization", "Bearer $key")
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "CASPER-Android/0.10")
            setFixedLengthStreamingMode(bytes.size)
        }

        try {
            connection.outputStream.use { it.write(bytes) }
            val status = connection.responseCode
            val body = (if (status in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (status !in 200..299) {
                val providerMessage = runCatching {
                    JSONObject(body).optJSONObject("error")?.optString("message").orEmpty()
                }.getOrDefault("")
                error(
                    when (status) {
                        401 -> "OpenAI rejected the Cloud Brain API key. Reconnect it in CASPER settings."
                        429 -> "OpenAI Cloud Brain is temporarily rate-limited or out of API credit."
                        else -> "OpenAI Cloud Brain returned HTTP $status${providerMessage.takeIf { it.isNotBlank() }?.let { ": $it" }.orEmpty()}"
                    }
                )
            }

            val json = JSONObject(body)
            extractOutputText(json).ifBlank { error("OpenAI Cloud Brain returned no text response.") }
        } finally {
            connection.disconnect()
        }
    }

    private fun extractOutputText(json: JSONObject): String {
        json.optString("output_text").trim().takeIf { it.isNotBlank() }?.let { return it }
        val output = json.optJSONArray("output") ?: JSONArray()
        val parts = mutableListOf<String>()
        for (i in 0 until output.length()) {
            val item = output.optJSONObject(i) ?: continue
            val content = item.optJSONArray("content") ?: continue
            for (j in 0 until content.length()) {
                val part = content.optJSONObject(j) ?: continue
                if (part.optString("type") == "output_text") {
                    part.optString("text").trim().takeIf { it.isNotBlank() }?.let(parts::add)
                }
            }
        }
        return parts.joinToString("\n").trim()
    }

    companion object {
        private const val RESPONSES_URL = "https://api.openai.com/v1/responses"
        private const val MAX_CONTEXT_CHARS = 24_000
        private const val MAX_PROMPT_CHARS = 20_000
    }
}
