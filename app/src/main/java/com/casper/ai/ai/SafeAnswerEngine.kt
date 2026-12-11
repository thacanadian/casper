package com.casper.ai.ai

import android.content.Context
import android.net.Uri
import com.casper.ai.research.ResearchClient
import com.casper.ai.security.SecretStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * Crash-safe answer path that never loads or invokes LiteRT/native model code.
 *
 * v0.9.2 uses this by default on phone builds after repeated process-level LiteRT crashes were
 * observed on the target Samsung device. Existing local model files are preserved. Users can
 * explicitly opt back into the experimental local core from Assistant settings.
 */
class SafeAnswerEngine(context: Context) {
    private val research = ResearchClient(SecretStore(context.applicationContext))

    suspend fun answer(question: String, memoryContext: String = "", allowNetwork: Boolean = false): String = withContext(Dispatchers.IO) {
        val clean = question.trim()
        if (clean.isBlank()) return@withContext ""

        commonDeterministicAnswer(clean)?.let { return@withContext it }

        if (allowNetwork && research.hasSearchProvider()) {
            research.search(clean, 4).getOrNull()?.takeIf { it.isNotEmpty() }?.let { rows ->
                val top = rows.first()
                val extra = rows.drop(1).firstOrNull { it.snippet.isNotBlank() }
                return@withContext buildString {
                    append(top.snippet.ifBlank { top.title }.take(900))
                    if (extra != null && extra.snippet.isNotBlank()) {
                        append("\n\nAlso: ").append(extra.snippet.take(500))
                    }
                    append("\n\nSources:\n")
                    rows.take(3).forEach { append("• ").append(it.title).append(" — ").append(it.url).append('\n') }
                }.trim()
            }
        }

        if (allowNetwork) wikipediaAnswer(clean)?.let { return@withContext it }

        val memoryHint = memoryContext.lineSequence().firstOrNull { it.isNotBlank() }?.take(220)
        buildString {
            append("Safe Brain is active, so I kept the app alive instead of invoking the local model that was crashing this device. ")
            if (memoryHint != null) append("I still have your local context. ")
            append("I can handle direct phone, notification, Google, Monday, GitHub and web commands normally. For open-ended reasoning, tap ChatGPT · connect / manage on the CORE page to sign in directly to ChatGPT, or enable an installed on-device model in Assistant settings.")
        }
    }

    private fun commonDeterministicAnswer(question: String): String? {
        val lower = question.lowercase(Locale.US).trim().trimEnd('?', '.', '!')
        return when (lower) {
            "what is the capital of france", "what's the capital of france", "capital of france" -> "The capital of France is Paris."
            "what is the capital of the united states", "what's the capital of the united states", "capital of the united states", "capital of usa", "capital of the usa" -> "The capital of the United States is Washington, D.C."
            "what is 2+2", "what is 2 + 2", "2+2", "2 + 2" -> "2 + 2 = 4."
            else -> null
        }
    }

    private fun wikipediaAnswer(question: String): String? {
        val endpoint = Uri.parse("https://en.wikipedia.org/w/api.php").buildUpon()
            .appendQueryParameter("action", "query")
            .appendQueryParameter("generator", "search")
            .appendQueryParameter("gsrsearch", question)
            .appendQueryParameter("gsrlimit", "1")
            .appendQueryParameter("prop", "extracts")
            .appendQueryParameter("exintro", "1")
            .appendQueryParameter("explaintext", "1")
            .appendQueryParameter("format", "json")
            .appendQueryParameter("utf8", "1")
            .build().toString()

        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8_000
            readTimeout = 12_000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "CASPER-Android/0.9.2")
        }
        return try {
            if (connection.responseCode !in 200..299) return null
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            val pages = JSONObject(body).optJSONObject("query")?.optJSONObject("pages") ?: return null
            val keys = pages.keys()
            if (!keys.hasNext()) return null
            val page = pages.optJSONObject(keys.next()) ?: return null
            val title = page.optString("title").trim()
            val extract = page.optString("extract").replace(Regex("\\s+"), " ").trim()
            if (extract.isBlank()) return null
            val clipped = extract.take(1_350)
            if (title.isBlank()) clipped else "$clipped\n\nSource: Wikipedia — $title"
        } catch (_: Throwable) {
            null
        } finally {
            connection.disconnect()
        }
    }
}

