package com.casper.ai.google

import android.net.Uri
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.Duration
import java.time.Instant

class GoogleWorkspaceClient(private val sessionStore: GoogleSessionStore) {
    fun connectionStatus(): String {
        val session = sessionStore.session()
            ?: return "Google is not connected. Open CASPER Settings → Google Brainstem and connect your account."
        return buildString {
            append("Google connected")
            session.accountEmail?.let { append(" as $it") }
            append(". Read access: Gmail, Calendar, Drive/Docs/Sheets, and Contacts.")
        }
    }

    fun searchGmail(query: String, limit: Int = 8): Result<String> = runCatching {
        val safeLimit = limit.coerceIn(1, 15)
        val listUrl = Uri.parse("https://gmail.googleapis.com/gmail/v1/users/me/messages")
            .buildUpon()
            .appendQueryParameter("q", query.trim())
            .appendQueryParameter("maxResults", safeLimit.toString())
            .build()
            .toString()
        val root = getJson(listUrl)
        val messages = root.optJSONArray("messages")
            ?: return@runCatching "No Gmail messages matched that search."
        if (messages.length() == 0) return@runCatching "No Gmail messages matched that search."

        buildList {
            for (i in 0 until minOf(messages.length(), safeLimit)) {
                val id = messages.optJSONObject(i)?.optString("id").orEmpty()
                if (id.isBlank()) continue
                val detailUrl = Uri.parse("https://gmail.googleapis.com/gmail/v1/users/me/messages/$id")
                    .buildUpon()
                    .appendQueryParameter("format", "metadata")
                    .appendQueryParameter("metadataHeaders", "Subject")
                    .appendQueryParameter("metadataHeaders", "From")
                    .appendQueryParameter("metadataHeaders", "Date")
                    .build()
                    .toString()
                val detail = getJson(detailUrl)
                val headers = detail.optJSONObject("payload")?.optJSONArray("headers")
                fun header(name: String): String {
                    if (headers == null) return ""
                    for (j in 0 until headers.length()) {
                        val header = headers.optJSONObject(j) ?: continue
                        if (header.optString("name").equals(name, ignoreCase = true)) return header.optString("value")
                    }
                    return ""
                }
                val subject = header("Subject").ifBlank { "(no subject)" }
                val from = header("From").ifBlank { "Unknown sender" }
                val date = header("Date")
                val snippet = detail.optString("snippet").replace(Regex("\\s+"), " ").trim()
                add(
                    buildString {
                        append("[EMAIL ${i + 1}] $subject\n")
                        append("From: $from")
                        if (date.isNotBlank()) append("\nDate: $date")
                        if (snippet.isNotBlank()) append("\nSnippet: $snippet")
                    }
                )
            }
        }.joinToString("\n\n")
    }

    fun upcomingCalendar(hours: Int = 168, limit: Int = 20): Result<String> = runCatching {
        val start = Instant.now()
        val end = start.plus(Duration.ofHours(hours.coerceIn(1, 24 * 90).toLong()))
        val url = Uri.parse("https://www.googleapis.com/calendar/v3/calendars/primary/events")
            .buildUpon()
            .appendQueryParameter("timeMin", start.toString())
            .appendQueryParameter("timeMax", end.toString())
            .appendQueryParameter("singleEvents", "true")
            .appendQueryParameter("orderBy", "startTime")
            .appendQueryParameter("maxResults", limit.coerceIn(1, 50).toString())
            .build()
            .toString()
        val items = getJson(url).optJSONArray("items")
            ?: return@runCatching "No calendar events found in that window."
        if (items.length() == 0) return@runCatching "No calendar events found in that window."

        buildList {
            for (i in 0 until items.length()) {
                val event = items.optJSONObject(i) ?: continue
                val summary = event.optString("summary").ifBlank { "Untitled event" }
                val startObj = event.optJSONObject("start")
                val endObj = event.optJSONObject("end")
                val starts = startObj?.optString("dateTime")?.ifBlank { startObj.optString("date") }.orEmpty()
                val ends = endObj?.optString("dateTime")?.ifBlank { endObj.optString("date") }.orEmpty()
                val location = event.optString("location")
                val link = event.optString("htmlLink")
                add(
                    buildString {
                        append("[EVENT ${i + 1}] $summary")
                        if (starts.isNotBlank()) append("\nStart: $starts")
                        if (ends.isNotBlank()) append("\nEnd: $ends")
                        if (location.isNotBlank()) append("\nLocation: $location")
                        if (link.isNotBlank()) append("\nURL: $link")
                    }
                )
            }
        }.joinToString("\n\n")
    }

    fun searchDrive(query: String, limit: Int = 12): Result<String> = runCatching {
        val builder = Uri.parse("https://www.googleapis.com/drive/v3/files")
            .buildUpon()
            .appendQueryParameter("pageSize", limit.coerceIn(1, 40).toString())
            .appendQueryParameter("orderBy", "modifiedTime desc")
            .appendQueryParameter("fields", "files(id,name,mimeType,modifiedTime,webViewLink,size)")
        val clean = query.trim()
        if (clean.isNotBlank()) {
            val escaped = clean.replace("\\", "\\\\").replace("'", "\\'")
            builder.appendQueryParameter("q", "trashed = false and (name contains '$escaped' or fullText contains '$escaped')")
        } else {
            builder.appendQueryParameter("q", "trashed = false")
        }
        val files = getJson(builder.build().toString()).optJSONArray("files")
            ?: return@runCatching "No Drive files matched that search."
        if (files.length() == 0) return@runCatching "No Drive files matched that search."

        buildList {
            for (i in 0 until files.length()) {
                val file = files.optJSONObject(i) ?: continue
                add(
                    buildString {
                        append("[FILE ${i + 1}] ${file.optString("name").ifBlank { "Untitled" }}")
                        append("\nFile ID: ${file.optString("id")}")
                        append("\nMIME: ${file.optString("mimeType")}")
                        file.optString("modifiedTime").takeIf { it.isNotBlank() }?.let { append("\nModified: $it") }
                        file.optString("webViewLink").takeIf { it.isNotBlank() }?.let { append("\nURL: $it") }
                    }
                )
            }
        }.joinToString("\n\n")
    }

    fun readDriveFile(fileId: String, mimeType: String): Result<String> = runCatching {
        require(fileId.isNotBlank()) { "Drive file ID is required." }
        val mime = mimeType.trim()
        val url = when (mime) {
            "application/vnd.google-apps.document" -> Uri.parse("https://www.googleapis.com/drive/v3/files/$fileId/export")
                .buildUpon().appendQueryParameter("mimeType", "text/plain").build().toString()
            "application/vnd.google-apps.spreadsheet" -> Uri.parse("https://www.googleapis.com/drive/v3/files/$fileId/export")
                .buildUpon().appendQueryParameter("mimeType", "text/csv").build().toString()
            else -> {
                require(
                    mime.startsWith("text/") ||
                        mime == "application/json" ||
                        mime == "application/xml" ||
                        mime == "application/javascript"
                ) { "This v0.4 reader supports Google Docs, Google Sheets, and text-like Drive files. PDF/binary parsing comes next." }
                Uri.parse("https://www.googleapis.com/drive/v3/files/$fileId")
                    .buildUpon().appendQueryParameter("alt", "media").build().toString()
            }
        }
        val text = getText(url, maxChars = 30_000).trim()
        if (text.isBlank()) "The Drive file was readable but contained no text." else text
    }

    fun searchContacts(query: String, limit: Int = 20): Result<String> = runCatching {
        val url = Uri.parse("https://people.googleapis.com/v1/people/me/connections")
            .buildUpon()
            .appendQueryParameter("personFields", "names,emailAddresses,phoneNumbers,organizations")
            .appendQueryParameter("pageSize", "1000")
            .build()
            .toString()
        val connections = getJson(url).optJSONArray("connections")
            ?: return@runCatching "No Google contacts were returned."
        val needle = query.trim().lowercase()
        val rows = mutableListOf<String>()
        for (i in 0 until connections.length()) {
            val person = connections.optJSONObject(i) ?: continue
            val name = person.optJSONArray("names")?.optJSONObject(0)?.optString("displayName").orEmpty()
            val email = person.optJSONArray("emailAddresses")?.optJSONObject(0)?.optString("value").orEmpty()
            val phone = person.optJSONArray("phoneNumbers")?.optJSONObject(0)?.optString("value").orEmpty()
            val org = person.optJSONArray("organizations")?.optJSONObject(0)
            val company = org?.optString("name").orEmpty()
            val title = org?.optString("title").orEmpty()
            val haystack = "$name $email $phone $company $title".lowercase()
            if (needle.isNotBlank() && !haystack.contains(needle)) continue
            rows += buildString {
                append("[CONTACT ${rows.size + 1}] ${name.ifBlank { "Unnamed contact" }}")
                if (email.isNotBlank()) append("\nEmail: $email")
                if (phone.isNotBlank()) append("\nPhone: $phone")
                if (company.isNotBlank()) append("\nCompany: $company")
                if (title.isNotBlank()) append("\nTitle: $title")
            }
            if (rows.size >= limit.coerceIn(1, 50)) break
        }
        if (rows.isEmpty()) "No Google contacts matched that search." else rows.joinToString("\n\n")
    }

    private fun getJson(url: String): JSONObject = JSONObject(getText(url, maxChars = 2_000_000))

    private fun getText(url: String, maxChars: Int): String {
        val token = sessionStore.accessToken()
            ?: error("Google access needs to be refreshed. Open CASPER Settings → Google Brainstem and tap Connect / Refresh.")
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 25_000
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Accept", "application/json, text/plain, text/csv, */*")
            setRequestProperty("Accept-Encoding", "identity")
            setRequestProperty("User-Agent", "CASPER-Android/0.4")
        }
        try {
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader()?.use { reader ->
                val output = StringBuilder()
                val buffer = CharArray(8192)
                while (output.length < maxChars) {
                    val count = reader.read(buffer, 0, minOf(buffer.size, maxChars - output.length))
                    if (count <= 0) break
                    output.append(buffer, 0, count)
                }
                output.toString()
            }.orEmpty()
            if (status == 401) {
                sessionStore.markTokenStale()
                error("Google access token expired or was revoked. Open CASPER Settings → Google Brainstem and tap Connect / Refresh.")
            }
            check(status in 200..299) {
                when (status) {
                    403 -> "Google denied this request. Make sure the required Google Workspace API is enabled in CASPER's Google Cloud project. ${body.take(350)}"
                    else -> "Google API returned HTTP $status: ${body.take(350)}"
                }
            }
            return body
        } finally {
            connection.disconnect()
        }
    }
}
