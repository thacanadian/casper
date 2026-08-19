package com.casper.ai.workgraph

import android.net.Uri
import com.casper.ai.security.SecretStore
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.Base64

class GitHubClient(private val secrets: SecretStore) {
    fun isConfigured(): Boolean = secrets.has(SecretStore.GITHUB_TOKEN)
    fun saveToken(token: String) = secrets.put(SecretStore.GITHUB_TOKEN, token.trim())
    fun removeToken() = secrets.remove(SecretStore.GITHUB_TOKEN)

    fun status(): Result<String> = runCatching {
        val user = getObject("/user")
        "GitHub connected as ${user.optString("login")} (${user.optString("name").ifBlank { "no profile name" }})."
    }

    fun repositories(limit: Int = 30): Result<String> = runCatching {
        val safe = limit.coerceIn(1, 100)
        val rows = getArray("/user/repos?per_page=$safe&sort=updated&affiliation=owner%2Ccollaborator%2Corganization_member")
        if (rows.length() == 0) return@runCatching "No GitHub repositories were returned."
        buildList {
            for (i in 0 until rows.length()) {
                val repo = rows.optJSONObject(i) ?: continue
                add(buildString {
                    append("[REPO ${i + 1}] ${repo.optString("full_name")}")
                    append("\nVisibility: ${repo.optString("visibility").ifBlank { if (repo.optBoolean("private")) "private" else "public" }}")
                    repo.optString("description").takeIf(String::isNotBlank)?.let { append("\n${it.take(500)}") }
                    repo.optString("html_url").takeIf(String::isNotBlank)?.let { append("\nURL: $it") }
                    repo.optString("default_branch").takeIf(String::isNotBlank)?.let { append("\nDefault branch: $it") }
                })
            }
        }.joinToString("\n\n")
    }

    fun issues(repository: String, state: String = "open", limit: Int = 30): Result<String> = runCatching {
        val repo = normalizeRepo(repository)
        val safeState = state.lowercase().takeIf { it in setOf("open", "closed", "all") } ?: "open"
        val rows = getArray("/repos/$repo/issues?state=$safeState&per_page=${limit.coerceIn(1, 100)}&sort=updated&direction=desc")
        val actual = buildList {
            for (i in 0 until rows.length()) {
                val item = rows.optJSONObject(i) ?: continue
                if (item.has("pull_request")) continue
                add(item)
            }
        }
        if (actual.isEmpty()) return@runCatching "No $safeState issues found in $repo."
        actual.mapIndexed { index, issue ->
            buildString {
                append("[ISSUE ${index + 1}] #${issue.optInt("number")} ${issue.optString("title")}")
                append("\nState: ${issue.optString("state")}")
                issue.optJSONObject("user")?.optString("login")?.takeIf(String::isNotBlank)?.let { append(" · Author: $it") }
                issue.optString("updated_at").takeIf(String::isNotBlank)?.let { append("\nUpdated: $it") }
                issue.optString("body").takeIf(String::isNotBlank)?.let { append("\nBody: ${it.replace(Regex("\\s+"), " ").take(800)}") }
                issue.optString("html_url").takeIf(String::isNotBlank)?.let { append("\nURL: $it") }
            }
        }.joinToString("\n\n")
    }

    fun readFile(repository: String, path: String, ref: String = ""): Result<String> = runCatching {
        val repo = normalizeRepo(repository)
        require(path.isNotBlank()) { "GitHub file path is required." }
        val encodedPath = path.trim().split('/').filter(String::isNotBlank).joinToString("/") { Uri.encode(it) }
        val suffix = if (ref.isBlank()) "" else "?ref=${Uri.encode(ref.trim())}"
        val file = getObject("/repos/$repo/contents/$encodedPath$suffix")
        require(file.optString("type") == "file") { "GitHub path is not a file." }
        val encoding = file.optString("encoding")
        val content = file.optString("content").replace("\n", "")
        val decoded = if (encoding == "base64") {
            String(Base64.getDecoder().decode(content), StandardCharsets.UTF_8)
        } else content
        buildString {
            append("GITHUB FILE\nRepository: $repo\nPath: ${file.optString("path")}\nSHA: ${file.optString("sha")}\n")
            file.optString("html_url").takeIf(String::isNotBlank)?.let { append("URL: $it\n") }
            append("\n${decoded.take(40_000)}")
        }
    }

    fun workflowRuns(repository: String, limit: Int = 15): Result<String> = runCatching {
        val repo = normalizeRepo(repository)
        val root = getObject("/repos/$repo/actions/runs?per_page=${limit.coerceIn(1, 50)}")
        val rows = root.optJSONArray("workflow_runs") ?: JSONArray()
        if (rows.length() == 0) return@runCatching "No GitHub Actions runs returned for $repo."
        buildList {
            for (i in 0 until rows.length()) {
                val run = rows.optJSONObject(i) ?: continue
                add(buildString {
                    append("[RUN ${i + 1}] ${run.optString("name")} #${run.optInt("run_number")}")
                    append("\nStatus: ${run.optString("status")}")
                    run.optString("conclusion").takeIf(String::isNotBlank)?.let { append(" · Conclusion: $it") }
                    append("\nBranch: ${run.optString("head_branch")} · SHA: ${run.optString("head_sha").take(12)}")
                    run.optString("html_url").takeIf(String::isNotBlank)?.let { append("\nURL: $it") }
                })
            }
        }.joinToString("\n\n")
    }

    fun createIssue(repository: String, title: String, body: String = ""): Result<String> = runCatching {
        val repo = normalizeRepo(repository)
        require(title.isNotBlank()) { "GitHub issue title is required." }
        val result = requestObject("POST", "/repos/$repo/issues", JSONObject().put("title", title.trim()).put("body", body))
        "GitHub issue created: #${result.optInt("number")} ${result.optString("title")}\nURL: ${result.optString("html_url")}"
    }

    fun commentIssue(repository: String, issueNumber: Int, body: String): Result<String> = runCatching {
        val repo = normalizeRepo(repository)
        require(issueNumber > 0) { "GitHub issue or pull-request number is required." }
        require(body.isNotBlank()) { "GitHub comment body is empty." }
        val result = requestObject("POST", "/repos/$repo/issues/$issueNumber/comments", JSONObject().put("body", body))
        "GitHub comment posted.\nURL: ${result.optString("html_url")}"
    }

    private fun normalizeRepo(raw: String): String {
        val parts = raw.trim().removePrefix("https://github.com/").trim('/').split('/').filter(String::isNotBlank)
        require(parts.size >= 2) { "Repository must be owner/name." }
        return "${Uri.encode(parts[0])}/${Uri.encode(parts[1])}"
    }

    private fun getObject(path: String): JSONObject = requestObject("GET", path)
    private fun getArray(path: String): JSONArray = JSONArray(request("GET", path))

    private fun requestObject(method: String, path: String, body: JSONObject? = null): JSONObject = JSONObject(request(method, path, body))

    private fun request(method: String, path: String, body: JSONObject? = null): String {
        val token = secrets.get(SecretStore.GITHUB_TOKEN)
            ?: error("GitHub is not configured. Add a fine-grained personal access token in CASPER Settings → Work Graph.")
        val connection = (URL("$API${if (path.startsWith('/')) path else "/$path"}").openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("X-GitHub-Api-Version", API_VERSION)
            setRequestProperty("User-Agent", "CASPER-Android/0.5")
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            }
        }
        try {
            if (body != null) connection.outputStream.use { it.write(body.toString().toByteArray(StandardCharsets.UTF_8)) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            check(status in 200..299) {
                when (status) {
                    401 -> "GitHub rejected the token. Replace it in CASPER Settings → Work Graph."
                    403 -> "GitHub denied this operation. The fine-grained token may not have permission for this repository/action. ${response.take(350)}"
                    404 -> "GitHub resource was not found or the token cannot see it. ${response.take(300)}"
                    else -> "GitHub returned HTTP $status: ${response.take(500)}"
                }
            }
            return response
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        private const val API = "https://api.github.com"
        private const val API_VERSION = "2026-03-10"
    }
}
