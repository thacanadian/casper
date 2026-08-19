package com.casper.ai.google

import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.time.Instant
import java.util.Base64
import java.util.UUID

class GoogleWorkspaceClient(private val sessionStore: GoogleSessionStore) {
    fun connectionStatus(): String {
        val session = sessionStore.session()
            ?: return "Google is not connected. Open CASPER Settings → Google Brainstem and connect your account."
        return buildString {
            append("Google connected")
            session.accountEmail?.let { append(" as $it") }
            append(". Read access: Gmail, Calendar, Drive/Docs/Sheets, Contacts. Confirmation-gated write access: Gmail drafts/send/reply, Calendar events, and CASPER-created Drive files.")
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
                    .appendQueryParameter("metadataHeaders", "Message-ID")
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
                        append("Message ID: $id")
                        detail.optString("threadId").takeIf { it.isNotBlank() }?.let { append("\nThread ID: $it") }
                        append("\nFrom: $from")
                        if (date.isNotBlank()) append("\nDate: $date")
                        if (snippet.isNotBlank()) append("\nSnippet: $snippet")
                    }
                )
            }
        }.joinToString("\n\n")
    }

    fun createGmailDraft(
        to: String,
        subject: String,
        body: String,
        cc: String = "",
        bcc: String = "",
    ): Result<String> = runCatching {
        val raw = buildRawEmail(to, subject, body, cc, bcc)
        val request = JSONObject().put("message", JSONObject().put("raw", raw))
        val result = postJson("https://gmail.googleapis.com/gmail/v1/users/me/drafts", request)
        val id = result.optString("id")
        val message = result.optJSONObject("message")
        "Gmail draft created${id.takeIf { it.isNotBlank() }?.let { " (draft $it)" } ?: ""}${message?.optString("threadId")?.takeIf { it.isNotBlank() }?.let { ". Thread $it." } ?: "."}"
    }

    fun sendGmail(
        to: String,
        subject: String,
        body: String,
        cc: String = "",
        bcc: String = "",
    ): Result<String> = runCatching {
        val raw = buildRawEmail(to, subject, body, cc, bcc)
        val result = postJson(
            "https://gmail.googleapis.com/gmail/v1/users/me/messages/send",
            JSONObject().put("raw", raw),
        )
        "Email sent successfully${result.optString("id").takeIf { it.isNotBlank() }?.let { " (message $it)" } ?: ""}."
    }

    fun replyGmail(messageId: String, body: String): Result<String> = runCatching {
        require(messageId.isNotBlank()) { "Original Gmail message ID is required." }
        require(body.isNotBlank()) { "Reply body is empty." }
        val detailUrl = Uri.parse("https://gmail.googleapis.com/gmail/v1/users/me/messages/$messageId")
            .buildUpon()
            .appendQueryParameter("format", "metadata")
            .appendQueryParameter("metadataHeaders", "Subject")
            .appendQueryParameter("metadataHeaders", "From")
            .appendQueryParameter("metadataHeaders", "Reply-To")
            .appendQueryParameter("metadataHeaders", "Message-ID")
            .build()
            .toString()
        val detail = getJson(detailUrl)
        val headers = detail.optJSONObject("payload")?.optJSONArray("headers")
        fun header(name: String): String {
            if (headers == null) return ""
            for (i in 0 until headers.length()) {
                val item = headers.optJSONObject(i) ?: continue
                if (item.optString("name").equals(name, ignoreCase = true)) return item.optString("value")
            }
            return ""
        }
        val recipient = header("Reply-To").ifBlank { header("From") }
        require(recipient.isNotBlank()) { "Could not determine the reply recipient." }
        val originalSubject = header("Subject")
        val subject = if (originalSubject.startsWith("Re:", ignoreCase = true)) originalSubject else "Re: $originalSubject"
        val rfcMessageId = header("Message-ID")
        val raw = buildRawEmail(
            to = recipient,
            subject = subject,
            body = body,
            inReplyTo = rfcMessageId,
            references = rfcMessageId,
        )
        val request = JSONObject().put("raw", raw)
        detail.optString("threadId").takeIf { it.isNotBlank() }?.let { request.put("threadId", it) }
        val result = postJson("https://gmail.googleapis.com/gmail/v1/users/me/messages/send", request)
        "Reply sent successfully${result.optString("id").takeIf { it.isNotBlank() }?.let { " (message $it)" } ?: ""}."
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
                        event.optString("id").takeIf { it.isNotBlank() }?.let { append("\nEvent ID: $it") }
                        if (starts.isNotBlank()) append("\nStart: $starts")
                        if (ends.isNotBlank()) append("\nEnd: $ends")
                        if (location.isNotBlank()) append("\nLocation: $location")
                        if (link.isNotBlank()) append("\nURL: $link")
                    }
                )
            }
        }.joinToString("\n\n")
    }

    fun createCalendarEvent(
        summary: String,
        start: String,
        end: String,
        location: String = "",
        description: String = "",
        attendees: String = "",
        timeZone: String = "",
        sendUpdates: Boolean = false,
    ): Result<String> = runCatching {
        require(summary.isNotBlank()) { "Calendar event title is required." }
        val event = JSONObject()
            .put("summary", summary.trim())
            .put("start", eventTime(start, timeZone))
            .put("end", eventTime(end, timeZone))
        if (location.isNotBlank()) event.put("location", location.trim())
        if (description.isNotBlank()) event.put("description", description)
        val attendeeList = parseAttendees(attendees)
        if (attendeeList.length() > 0) event.put("attendees", attendeeList)
        val url = Uri.parse("https://www.googleapis.com/calendar/v3/calendars/primary/events")
            .buildUpon()
            .appendQueryParameter("sendUpdates", if (sendUpdates) "all" else "none")
            .build()
            .toString()
        val result = postJson(url, event)
        buildString {
            append("Calendar event created: ${result.optString("summary").ifBlank { summary.trim() }}")
            result.optString("id").takeIf { it.isNotBlank() }?.let { append("\nEvent ID: $it") }
            result.optString("htmlLink").takeIf { it.isNotBlank() }?.let { append("\nURL: $it") }
            if (attendeeList.length() > 0 && !sendUpdates) append("\nAttendees were added without sending update emails.")
        }
    }

    fun updateCalendarEvent(
        eventId: String,
        summary: String = "",
        start: String = "",
        end: String = "",
        location: String? = null,
        description: String? = null,
        timeZone: String = "",
        sendUpdates: Boolean = false,
    ): Result<String> = runCatching {
        require(eventId.isNotBlank()) { "Calendar event ID is required." }
        val patch = JSONObject()
        if (summary.isNotBlank()) patch.put("summary", summary.trim())
        if (start.isNotBlank()) patch.put("start", eventTime(start, timeZone))
        if (end.isNotBlank()) patch.put("end", eventTime(end, timeZone))
        if (location != null) patch.put("location", location)
        if (description != null) patch.put("description", description)
        require(patch.length() > 0) { "No calendar changes were supplied." }
        val url = Uri.parse("https://www.googleapis.com/calendar/v3/calendars/primary/events/${Uri.encode(eventId)}")
            .buildUpon()
            .appendQueryParameter("sendUpdates", if (sendUpdates) "all" else "none")
            .build()
            .toString()
        val result = patchJson(url, patch)
        "Calendar event updated: ${result.optString("summary").ifBlank { eventId }}."
    }

    fun deleteCalendarEvent(eventId: String, sendUpdates: Boolean = false): Result<String> = runCatching {
        require(eventId.isNotBlank()) { "Calendar event ID is required." }
        val url = Uri.parse("https://www.googleapis.com/calendar/v3/calendars/primary/events/${Uri.encode(eventId)}")
            .buildUpon()
            .appendQueryParameter("sendUpdates", if (sendUpdates) "all" else "none")
            .build()
            .toString()
        requestText("DELETE", url, maxChars = 8_000)
        "Calendar event deleted."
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
                ) { "This reader supports Google Docs, Google Sheets, and text-like Drive files. PDF/binary parsing remains handled by CASPER's web/PDF research path." }
                Uri.parse("https://www.googleapis.com/drive/v3/files/$fileId")
                    .buildUpon().appendQueryParameter("alt", "media").build().toString()
            }
        }
        val text = getText(url, maxChars = 30_000).trim()
        if (text.isBlank()) "The Drive file was readable but contained no text." else text
    }

    /**
     * Creates a plain-text/Markdown/JSON file owned by CASPER using drive.file scope.
     * This does not grant CASPER blanket write access to arbitrary pre-existing Drive files.
     */
    fun createDriveText(
        name: String,
        content: String,
        mimeType: String = "text/plain",
        folderId: String = "",
    ): Result<String> = runCatching {
        require(name.isNotBlank()) { "Drive file name is required." }
        val safeMime = mimeType.trim().ifBlank { "text/plain" }
        require(safeMime.startsWith("text/") || safeMime in setOf("application/json", "application/xml")) {
            "CASPER v0.5 only creates text-like Drive files through this tool."
        }
        val boundary = "casper-${UUID.randomUUID()}"
        val metadata = JSONObject().put("name", name.trim())
        if (folderId.isNotBlank()) metadata.put("parents", JSONArray().put(folderId.trim()))
        val multipart = buildString {
            append("--$boundary\r\n")
            append("Content-Type: application/json; charset=UTF-8\r\n\r\n")
            append(metadata.toString())
            append("\r\n--$boundary\r\n")
            append("Content-Type: $safeMime; charset=UTF-8\r\n\r\n")
            append(content)
            append("\r\n--$boundary--\r\n")
        }
        val url = Uri.parse("https://www.googleapis.com/upload/drive/v3/files")
            .buildUpon()
            .appendQueryParameter("uploadType", "multipart")
            .appendQueryParameter("fields", "id,name,mimeType,webViewLink")
            .build()
            .toString()
        val response = requestText(
            method = "POST",
            url = url,
            body = multipart,
            contentType = "multipart/related; boundary=$boundary",
            maxChars = 100_000,
        )
        val result = JSONObject(response)
        buildString {
            append("Drive file created: ${result.optString("name").ifBlank { name.trim() }}")
            result.optString("id").takeIf { it.isNotBlank() }?.let { append("\nFile ID: $it") }
            result.optString("webViewLink").takeIf { it.isNotBlank() }?.let { append("\nURL: $it") }
        }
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

    private fun buildRawEmail(
        to: String,
        subject: String,
        body: String,
        cc: String = "",
        bcc: String = "",
        inReplyTo: String = "",
        references: String = "",
    ): String {
        require(to.isNotBlank()) { "Email recipient is required." }
        val safeTo = headerValue(to)
        val safeCc = headerValue(cc)
        val safeBcc = headerValue(bcc)
        val safeSubject = headerValue(subject)
        val safeReply = headerValue(inReplyTo)
        val safeReferences = headerValue(references)
        val raw = buildString {
            append("To: $safeTo\r\n")
            if (safeCc.isNotBlank()) append("Cc: $safeCc\r\n")
            if (safeBcc.isNotBlank()) append("Bcc: $safeBcc\r\n")
            append("Subject: $safeSubject\r\n")
            if (safeReply.isNotBlank()) append("In-Reply-To: $safeReply\r\n")
            if (safeReferences.isNotBlank()) append("References: $safeReferences\r\n")
            append("MIME-Version: 1.0\r\n")
            append("Content-Type: text/plain; charset=UTF-8\r\n")
            append("Content-Transfer-Encoding: 8bit\r\n\r\n")
            append(body)
        }
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.toByteArray(StandardCharsets.UTF_8))
    }

    private fun headerValue(value: String): String = value.replace('\r', ' ').replace('\n', ' ').trim()

    private fun eventTime(value: String, timeZone: String): JSONObject {
        val clean = value.trim()
        require(clean.isNotBlank()) { "Calendar time is required." }
        return if (Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(clean)) {
            JSONObject().put("date", clean)
        } else {
            require(clean.contains('T')) { "Use RFC3339 date-time (for example 2026-08-20T15:00:00-05:00) or YYYY-MM-DD for all-day events." }
            JSONObject().put("dateTime", clean).apply {
                if (timeZone.isNotBlank()) put("timeZone", timeZone.trim())
            }
        }
    }

    private fun parseAttendees(attendees: String): JSONArray {
        val array = JSONArray()
        attendees.split(',', ';')
            .map(String::trim)
            .filter(String::isNotBlank)
            .distinct()
            .forEach { array.put(JSONObject().put("email", it)) }
        return array
    }

    private fun getJson(url: String): JSONObject = JSONObject(getText(url, maxChars = 2_000_000))

    private fun postJson(url: String, body: JSONObject): JSONObject =
        JSONObject(requestText("POST", url, body.toString(), "application/json; charset=UTF-8", 2_000_000))

    private fun patchJson(url: String, body: JSONObject): JSONObject =
        JSONObject(requestText("PATCH", url, body.toString(), "application/json; charset=UTF-8", 2_000_000))

    private fun getText(url: String, maxChars: Int): String = requestText("GET", url, maxChars = maxChars)

    private fun requestText(
        method: String,
        url: String,
        body: String? = null,
        contentType: String? = null,
        maxChars: Int = 2_000_000,
    ): String {
        val token = sessionStore.accessToken()
            ?: error("Google access needs to be refreshed. Open CASPER Settings → Google Brainstem and tap Connect / Refresh.")
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Accept", "application/json, text/plain, text/csv, */*")
            setRequestProperty("Accept-Encoding", "identity")
            setRequestProperty("User-Agent", "CASPER-Android/0.5")
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", contentType ?: "application/json; charset=UTF-8")
            }
        }
        try {
            if (body != null) {
                connection.outputStream.use { it.write(body.toByteArray(StandardCharsets.UTF_8)) }
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.bufferedReader()?.use { reader ->
                val output = StringBuilder()
                val buffer = CharArray(8192)
                val safeMax = maxChars.coerceIn(1_000, 4_000_000)
                while (output.length < safeMax) {
                    val count = reader.read(buffer, 0, minOf(buffer.size, safeMax - output.length))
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
                    403 -> "Google denied this request. Reconnect CASPER to approve v0.5 permissions and make sure the required Google Workspace API is enabled. ${response.take(450)}"
                    else -> "Google API returned HTTP $status: ${response.take(450)}"
                }
            }
            return response
        } finally {
            connection.disconnect()
        }
    }
}
