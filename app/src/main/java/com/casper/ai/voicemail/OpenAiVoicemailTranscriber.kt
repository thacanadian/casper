package com.casper.ai.voicemail

import android.content.Context
import android.net.Uri
import com.casper.ai.security.SecretStore
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.DataOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.UUID

/**
 * Streams voicemail audio directly from Android's voicemail content provider to OpenAI's
 * transcription endpoint. CASPER does not persist a copy of the audio file.
 */
class OpenAiVoicemailTranscriber(context: Context) {
    private val appContext = context.applicationContext
    private val resolver = appContext.contentResolver
    private val secrets = SecretStore(appContext)

    fun isConfigured(): Boolean = secrets.has(SecretStore.OPENAI_API_KEY)

    fun transcribe(uri: Uri, mimeType: String?): Result<String> = runCatching {
        val key = secrets.get(SecretStore.OPENAI_API_KEY)
            ?: error("OpenAI Cloud Brain key is not configured.")

        val boundary = "CASPER-" + UUID.randomUUID().toString()
        val connection = (URL(TRANSCRIPTIONS_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 90_000
            doOutput = true
            setChunkedStreamingMode(16 * 1024)
            setRequestProperty("Authorization", "Bearer " + key)
            setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary)
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "CASPER-Android/0.10.1")
        }

        try {
            DataOutputStream(BufferedOutputStream(connection.outputStream)).use { out ->
                writeField(out, boundary, "model", TRANSCRIPTION_MODEL)
                writeField(
                    out,
                    boundary,
                    "prompt",
                    "Transcribe this voicemail accurately. Preserve names, callback numbers, dates, times, companies, and action requests.",
                )

                val safeMime = mimeType?.takeIf { it.startsWith("audio/") } ?: "application/octet-stream"
                val filename = "voicemail." + extensionFor(safeMime)
                out.writeBytes("--" + boundary + "\r\n")
                out.writeBytes("Content-Disposition: form-data; name=\"file\"; filename=\"" + filename + "\"\r\n")
                out.writeBytes("Content-Type: " + safeMime + "\r\n\r\n")
                resolver.openInputStream(uri)?.use { input ->
                    input.copyTo(out, 16 * 1024)
                } ?: error("Android did not expose voicemail audio content.")
                out.writeBytes("\r\n--" + boundary + "--\r\n")
                out.flush()
            }

            val status = connection.responseCode
            val body = (if (status in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()

            if (status !in 200..299) {
                val providerMessage = runCatching {
                    JSONObject(body).optJSONObject("error")?.optString("message").orEmpty()
                }.getOrDefault("")
                val suffix = if (providerMessage.isNotBlank()) ": " + providerMessage else ""
                error(
                    when (status) {
                        401 -> "OpenAI rejected the Cloud Brain API key."
                        413 -> "That voicemail audio is too large to transcribe."
                        429 -> "OpenAI transcription is temporarily rate-limited or out of API credit."
                        else -> "OpenAI transcription returned HTTP " + status + suffix
                    }
                )
            }

            JSONObject(body).optString("text").trim().ifBlank {
                error("OpenAI returned an empty voicemail transcript.")
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun writeField(out: DataOutputStream, boundary: String, name: String, value: String) {
        out.writeBytes("--" + boundary + "\r\n")
        out.writeBytes("Content-Disposition: form-data; name=\"" + name + "\"\r\n\r\n")
        out.write(value.toByteArray(StandardCharsets.UTF_8))
        out.writeBytes("\r\n")
    }

    private fun extensionFor(mime: String): String = when (mime.lowercase()) {
        "audio/mpeg", "audio/mp3" -> "mp3"
        "audio/mp4", "audio/x-m4a" -> "m4a"
        "audio/amr" -> "amr"
        "audio/ogg" -> "ogg"
        "audio/wav", "audio/x-wav" -> "wav"
        else -> "audio"
    }

    companion object {
        private const val TRANSCRIPTIONS_URL = "https://api.openai.com/v1/audio/transcriptions"
        private const val TRANSCRIPTION_MODEL = "gpt-transcribe"
    }
}
