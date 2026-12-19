package com.casper.ai.providers

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object ProviderHttp {
    fun request(url: String, token: String? = null, body: String? = null, form: Boolean = false): HttpURLConnection {
        EndpointPolicy.validate(url)
        return (URL(url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = false
            connectTimeout = 15_000
            readTimeout = 120_000
            if (!token.isNullOrBlank()) setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", if (form) "application/x-www-form-urlencoded" else "application/json")
                val bytes = body.toByteArray(Charsets.UTF_8)
                setFixedLengthStreamingMode(bytes.size)
                outputStream.use { it.write(bytes) }
            }
        }
    }
    fun json(url: String, token: String? = null, body: String? = null, form: Boolean = false): JSONObject {
        val c = request(url, token, body, form)
        return try {
            checkStatus(c)
            JSONObject(c.inputStream.bufferedReader().use { it.readText() })
        } finally { c.disconnect() }
    }
    fun checkStatus(c: HttpURLConnection) {
        check(c.responseCode in 200..299) {
            when(c.responseCode) {
                401, 403 -> "Provider authorization was rejected. Reconnect in Connections."
                429 -> "Provider allowance or rate limit reached. Manage usage or select a local provider. No paid fallback was used."
                else -> "Provider request failed (HTTP ${c.responseCode})."
            }
        }
    }
}

object ResponseStream {
    fun read(reader: java.io.BufferedReader): String {
        val text = StringBuilder()
        var completed = false
        val data = StringBuilder()
        fun event() {
            if (data.isEmpty()) return
            val raw = data.toString(); data.setLength(0)
            if (raw == "[DONE]") return
            check(raw.length <= 2_000_000) { "Provider event exceeds the response limit." }
            val json = JSONObject(raw)
            when(json.optString("type")) {
                "response.output_text.delta" -> {
                    check(text.length < 100_000) { "Provider response exceeds the display limit." }
                    text.append(json.optString("delta"))
                }
                "response.completed" -> completed = true
                "response.failed", "response.incomplete", "error" -> error("ChatGPT could not complete the response. Check account access and usage limits. No paid fallback was used.")
            }
        }
        reader.forEachLine { line ->
            if (line.isEmpty()) event()
            else if (line.startsWith("data:")) {
                if (data.isNotEmpty()) data.append('\n')
                data.append(line.removePrefix("data:").trimStart())
            }
        }
        event()
        check(completed) { "ChatGPT stream interrupted before completion. Please retry." }
        return text.toString().trim().ifBlank { error("The completed response contained no text.") }
    }
}
