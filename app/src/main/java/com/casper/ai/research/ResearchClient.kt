package com.casper.ai.research

import android.annotation.TargetApi
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import com.casper.ai.security.SecretStore
import org.json.JSONObject
import org.jsoup.Jsoup
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URI
import java.net.URL
import java.nio.charset.StandardCharsets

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

    private data class FetchedResponse(
        val finalUrl: String,
        val contentType: String,
        val bytes: ByteArray,
    )

    fun hasSearchProvider(): Boolean =
        secrets.has(SecretStore.TAVILY_SEARCH_KEY) || secrets.has(SecretStore.BRAVE_SEARCH_KEY)

    fun searchProviderLabel(): String = when {
        secrets.has(SecretStore.TAVILY_SEARCH_KEY) -> "Tavily"
        secrets.has(SecretStore.BRAVE_SEARCH_KEY) -> "Brave"
        else -> "None"
    }

    fun saveTavilyKey(key: String) { secrets.put(SecretStore.TAVILY_SEARCH_KEY, key.trim()) }
    fun removeTavilyKey() { secrets.remove(SecretStore.TAVILY_SEARCH_KEY) }
    fun saveBraveKey(key: String) { secrets.put(SecretStore.BRAVE_SEARCH_KEY, key.trim()) }
    fun removeBraveKey() { secrets.remove(SecretStore.BRAVE_SEARCH_KEY) }

    /** Prefer Tavily when configured; keep the user's existing Brave credential as a fallback. */
    fun search(query: String, count: Int = 8): Result<List<SearchResult>> = runCatching {
        val cleanQuery = query.trim()
        require(cleanQuery.isNotBlank()) { "Search query is empty." }
        when {
            secrets.has(SecretStore.TAVILY_SEARCH_KEY) -> searchTavily(cleanQuery, count)
            secrets.has(SecretStore.BRAVE_SEARCH_KEY) -> searchBrave(cleanQuery, count)
            else -> error("Web search is not configured. Add a Tavily or Brave Search API key in CASPER Settings.")
        }
    }

    private fun searchTavily(query: String, count: Int): List<SearchResult> {
        val key = secrets.get(SecretStore.TAVILY_SEARCH_KEY) ?: error("Tavily key is missing.")
        val payload = JSONObject()
            .put("query", query)
            .put("search_depth", "basic")
            .put("max_results", count.coerceIn(1, 12))
            .put("include_answer", false)
            .put("include_raw_content", false)
            .put("include_images", false)
        val bytes = payload.toString().toByteArray(StandardCharsets.UTF_8)
        val connection = (URL("https://api.tavily.com/search").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 12_000
            readTimeout = 20_000
            doOutput = true
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("Authorization", "Bearer $key")
            setRequestProperty("User-Agent", USER_AGENT)
            setFixedLengthStreamingMode(bytes.size)
        }
        try {
            connection.outputStream.use { it.write(bytes) }
            val status = connection.responseCode
            val body = (if (status in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            check(status in 200..299) { "Tavily Search returned HTTP $status: ${body.take(300)}" }
            val results = JSONObject(body).optJSONArray("results") ?: return emptyList()
            return buildList {
                for (i in 0 until results.length()) {
                    val item = results.optJSONObject(i) ?: continue
                    val url = item.optString("url").trim()
                    if (url.isBlank()) continue
                    add(
                        SearchResult(
                            title = item.optString("title").trim().ifBlank { url },
                            url = url,
                            snippet = item.optString("content").trim(),
                            sourceQuality = qualityHint(url),
                        )
                    )
                }
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun searchBrave(query: String, count: Int): List<SearchResult> {
        val key = secrets.get(SecretStore.BRAVE_SEARCH_KEY) ?: error("Brave Search key is missing.")
        val safeCount = count.coerceIn(1, 12)
        val endpoint = Uri.parse("https://api.search.brave.com/res/v1/web/search")
            .buildUpon()
            .appendQueryParameter("q", query)
            .appendQueryParameter("count", safeCount.toString())
            .appendQueryParameter("country", "us")
            .appendQueryParameter("search_lang", "en")
            .appendQueryParameter("safesearch", "moderate")
            .build().toString()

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
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            check(status in 200..299) { "Brave Search returned HTTP $status: ${body.take(300)}" }
            val web = JSONObject(body).optJSONObject("web")
            val results = web?.optJSONArray("results") ?: return emptyList()
            return buildList {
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
        val safeMax = maxChars.coerceIn(1_000, 30_000)
        val fetched = fetchPublic(rawUrl, MAX_DOCUMENT_BYTES)
        val isPdf = fetched.contentType.contains("application/pdf", ignoreCase = true) ||
            fetched.finalUrl.substringBefore('?').endsWith(".pdf", ignoreCase = true)

        if (isPdf) {
            check(Build.VERSION.SDK_INT >= 35) { "PDF text extraction requires Android 15/API 35 or newer in this CASPER build." }
            readPdf(fetched, safeMax)
        } else {
            readHtml(fetched, safeMax)
        }
    }

    private fun readHtml(fetched: FetchedResponse, maxChars: Int): PageResult {
        val document = Jsoup.parse(ByteArrayInputStream(fetched.bytes), null, fetched.finalUrl)
        document.select("script,style,noscript,svg,canvas,nav,footer,header,form").remove()
        val uri = Uri.parse(fetched.finalUrl)
        val title = document.title().trim().ifBlank { uri.host ?: fetched.finalUrl }
        val text = document.body()?.text()?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
        check(text.isNotBlank()) { "The page did not expose readable text." }
        return PageResult(title, fetched.finalUrl, text.take(maxChars), qualityHint(fetched.finalUrl))
    }

    @TargetApi(35)
    private fun readPdf(fetched: FetchedResponse, maxChars: Int): PageResult {
        val temp = File.createTempFile("casper-research-", ".pdf")
        try {
            temp.writeBytes(fetched.bytes)
            val descriptor = ParcelFileDescriptor.open(temp, ParcelFileDescriptor.MODE_READ_ONLY)
            val renderer = PdfRenderer(descriptor)
            val output = StringBuilder()
            try {
                for (pageIndex in 0 until renderer.pageCount) {
                    if (output.length >= maxChars) break
                    renderer.openPage(pageIndex).use { page ->
                        val pageText = page.textContents.joinToString(" ") { it.text }.replace(Regex("\\s+"), " ").trim()
                        if (pageText.isNotBlank()) {
                            if (output.isNotEmpty()) output.append("\n\n")
                            output.append("[PDF page ${pageIndex + 1}] ").append(pageText)
                        }
                    }
                }
            } finally { renderer.close() }
            val text = output.toString().trim()
            check(text.isNotBlank()) { "The PDF contains no extractable text. Scanned/image-only PDF OCR is not enabled yet." }
            return PageResult(
                Uri.parse(fetched.finalUrl).lastPathSegment?.ifBlank { "PDF document" } ?: "PDF document",
                fetched.finalUrl,
                text.take(maxChars),
                qualityHint(fetched.finalUrl),
            )
        } finally { temp.delete() }
    }

    private fun fetchPublic(rawUrl: String, maxBytes: Int): FetchedResponse {
        var current = validatePublicWebUrl(rawUrl).toString()
        repeat(MAX_REDIRECTS + 1) { redirectCount ->
            val connection = (URL(current).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                connectTimeout = 12_000
                readTimeout = 20_000
                setRequestProperty("Accept", "text/html,application/xhtml+xml,application/pdf;q=0.9,*/*;q=0.5")
                setRequestProperty("Accept-Encoding", "identity")
                setRequestProperty("User-Agent", USER_AGENT)
            }
            try {
                val status = connection.responseCode
                if (status in 300..399) {
                    check(redirectCount < MAX_REDIRECTS) { "Too many redirects." }
                    val location = connection.getHeaderField("Location")?.trim() ?: error("Redirect response had no Location header.")
                    current = resolveRedirect(current, location)
                    validatePublicWebUrl(current)
                    return@repeat
                }
                check(status in 200..299) { "Page returned HTTP $status." }
                val declaredLength = connection.contentLengthLong
                check(declaredLength <= 0L || declaredLength <= maxBytes.toLong()) {
                    "Document is too large for CASPER research (${declaredLength / 1_000_000.0} MB)."
                }
                val contentType = connection.contentType.orEmpty()
                val body = connection.inputStream.use { readLimited(it, maxBytes) }
                return FetchedResponse(current, contentType, body)
            } finally { connection.disconnect() }
        }
        error("Too many redirects.")
    }

    private fun readLimited(input: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream(minOf(maxBytes, 64 * 1024))
        val buffer = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            check(total <= maxBytes) { "Document exceeded CASPER's ${maxBytes / 1_000_000} MB research limit." }
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private fun resolveRedirect(base: String, location: String): String = URI(base).resolve(location).toString()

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
        private const val USER_AGENT = "CASPER-Android/0.9 (+private personal research assistant)"
        private const val MAX_REDIRECTS = 5
        private const val MAX_DOCUMENT_BYTES = 15_000_000
    }
}
