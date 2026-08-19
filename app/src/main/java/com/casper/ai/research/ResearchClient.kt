package com.casper.ai.research

import android.net.Uri
import com.casper.ai.security.SecretStore
import org.json.JSONObject
import org.jsoup.Jsoup
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL

class ResearchClient(private val secrets: SecretStore) {
    data class SearchResult(
        val title: String,
        val url: String,
        val snippet: String,
        val age: String? = null,
        val sourceQuality: String = "standard",
    )

    data class PageResult(
        val title: String,
        val url: String,
        val text: String,
        val sourceQuality: String,
    )

    fun hasSearchProvider(): Boolean = secrets.has(SecretStore.BRAVE_SEARCH_KEY)

    fun saveBraveKey(key: String) {
        secrets.put(SecretStore.BRAVE_SEARCH_KEY, key.trim())
    }

    fun removeBraveKey() {
        secrets.remove(SecretStore.BRAVE_SEARCH_KEY)
    }

    fun search(query: String, count: Int = 8): Result<List<SearchResult>> = runCatching {
        val cleanQuery = query.trim()
        require(cleanQuery.isNotBlank()) { "Search query is empty." }
        val key = secrets.get(SecretStore.BRAVE_SEARCH_KEY)
            ?: error("Web search is not configured. Add a Brave Search API key in CASPER Settings.")
        val safeCount = count.coerceIn(1, 12)
        val endpoint = Uri.parse("https://api.search.brave.com/res/v1/web/search")
            .buildUpon()
            .appendQueryParameter("q", cleanQuery)
            .appendQueryParameter("count", safeCount.toString())
            .appendQueryParameter("country", "us")
            .appendQueryParameter("search_lang", "en")
            .appendQueryParameter("safesearch", "moderate")
            .build()
            .toString()

        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 12_000
            readTimeout = 18_000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Accept-Encoding", "identity")
            setRequestProperty("X-Subscription-Token", key)
            setRequestProperty("User-Agent", USER_AGENT)
        }
        try {
            val status = connection.responseCode
            val body = (if (status in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader()
                ?.use { it.readText() }
                .orEmpty()
            check(status in 200..299) { "Search provider returned HTTP $status: ${body.take(300)}" }
            val web = JSONObject(body).optJSONObject("web")
            val results = web?.optJSONArray("results") ?: return@runCatching emptyList()
            buildList {
                for (i in 0 until results.length()) {
                    val item = results.optJSONObject(i) ?: continue
                    val url = item.optString("url").trim()
                    if (url.isBlank()) continue
                    add(
                        SearchResult(
                            title = item.optString("title").trim().ifBlank { url },
                            url = url,
                            snippet = item.optString("description").trim(),
                            age = item.optString("age").trim().takeIf { it.isNotBlank() },
                            sourceQuality = qualityHint(url),
                        )
                    )
                }
            }
        } finally {
            connection.disconnect()
        }
    }

    fun readPage(rawUrl: String, maxChars: Int = 14_000): Result<PageResult> = runCatching {
        val url = validatePublicWebUrl(rawUrl)
        val response = Jsoup.connect(url.toString())
            .userAgent(USER_AGENT)
            .timeout(18_000)
            .maxBodySize(3_000_000)
            .followRedirects(true)
            .ignoreHttpErrors(false)
            .get()

        // Re-check the final location after redirects so a public URL cannot bounce CASPER into LAN services.
        val finalUrl = validatePublicWebUrl(response.location())
        response.select("script,style,noscript,svg,canvas,nav,footer,header,form").remove()
        val title = response.title().trim().ifBlank { finalUrl.host ?: finalUrl.toString() }
        val text = response.body()?.text()?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
        check(text.isNotBlank()) { "The page did not expose readable text." }
        PageResult(
            title = title,
            url = finalUrl.toString(),
            text = text.take(maxChars.coerceIn(1_000, 30_000)),
            sourceQuality = qualityHint(finalUrl.toString()),
        )
    }

    private fun qualityHint(rawUrl: String): String {
        val uri = Uri.parse(rawUrl)
        val host = uri.host?.lowercase().orEmpty()
        return when {
            host.endsWith(".gov") || host.endsWith(".mil") -> "primary-government"
            host.endsWith(".edu") -> "academic"
            host.startsWith("docs.") || host.contains("developer.") || host.contains("developers.") -> "primary-documentation"
            uri.scheme.equals("https", true) -> "standard-https"
            else -> "standard-http"
        }
    }

    private fun validatePublicWebUrl(rawUrl: String): Uri {
        val value = rawUrl.trim()
        val uri = Uri.parse(value)
        require(uri.scheme.equals("https", true) || uri.scheme.equals("http", true)) { "Only HTTP/HTTPS pages are allowed." }
        val host = uri.host?.trim()?.lowercase() ?: error("URL has no host.")
        require(host != "localhost" && !host.endsWith(".local") && !host.endsWith(".internal")) { "Local/private hosts are blocked." }
        val addresses = InetAddress.getAllByName(host)
        require(addresses.isNotEmpty()) { "Host could not be resolved." }
        require(addresses.none { address ->
            address.isAnyLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress || address.isSiteLocalAddress || address.isMulticastAddress
        }) { "Private/local network targets are blocked." }
        return uri
    }

    companion object {
        private const val USER_AGENT = "CASPER-Android/0.3 (+private personal research assistant)"
    }
}
