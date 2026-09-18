package com.casper.ai.voicemail

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.BaseColumns
import android.provider.ContactsContract
import android.provider.VoicemailContract
import androidx.core.content.ContextCompat
import com.casper.ai.memory.MemoryStore
import com.casper.ai.services.ScreenContextStore
import com.casper.ai.tools.ToolCall
import com.casper.ai.tools.ToolResult
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/**
 * Voicemail Intelligence has two paths:
 *
 * 1) Native voicemail provider access when Android grants the role-protected voicemail
 *    permissions. This gives CASPER real metadata/transcripts/audio and safe batch trash.
 * 2) A Samsung/Google Phone fallback using existing notification + Accessibility context.
 *
 * CASPER does not attempt to silently replace the user's Phone app just to obtain voicemail
 * privileges. Android only grants READ/WRITE_VOICEMAIL to eligible privileged/role holders.
 */
class VoicemailToolExecutor(
    context: Context,
    private val memory: MemoryStore,
) {
    private val appContext = context.applicationContext
    private val resolver = appContext.contentResolver
    val preferences = VoicemailPreferences(appContext)
    private val transcriber = OpenAiVoicemailTranscriber(appContext)

    fun execute(call: ToolCall): ToolResult? = when (call.name) {
        "voicemail.status" -> status()
        "voicemail.review" -> review(
            limit = call.arguments["limit"]?.toIntOrNull() ?: 12,
            transcribeMissing = call.arguments["transcribe_missing"].asBool(default = true),
        )
        "voicemail.transcribe" -> transcribeOne(call.arguments["id"]?.toLongOrNull())
        "voicemail.open_inbox" -> openInbox()
        "voicemail.screen_context" -> screenContext()
        "voicemail.trash_batch" -> trashBatch(call.arguments["ids"].orEmpty())
        "voicemail.trash_visible" -> trashVisible()
        "voicemail.restore" -> restore(call.arguments["id"]?.toLongOrNull())
        else -> null
    }

    fun hasNativeReadAccess(): Boolean = hasPermission(READ_VOICEMAIL_PERMISSION)
    fun hasNativeWriteAccess(): Boolean = hasPermission(WRITE_VOICEMAIL_PERMISSION)

    private fun status(): ToolResult {
        val nativeRead = hasNativeReadAccess()
        val nativeWrite = hasNativeWriteAccess()
        val accessibility = ScreenContextStore.service != null
        val recentSignals = recentVoicemailNotifications(40).size
        val mode = when {
            nativeRead && nativeWrite -> "DIRECT PROVIDER · read/write"
            nativeRead -> "DIRECT PROVIDER · read-only"
            accessibility -> "PHONE UI / TRANSCRIPT FALLBACK"
            else -> "NOTIFICATION-ONLY FALLBACK"
        }
        return ToolResult(
            true,
            buildString {
                appendLine("VOICEMAIL INTELLIGENCE")
                appendLine("Mode: " + mode)
                appendLine("Native voicemail read: " + nativeRead)
                appendLine("Native voicemail write/trash: " + nativeWrite)
                appendLine("Phone-screen Accessibility: " + accessibility)
                appendLine("Recent voicemail notification signals: " + recentSignals)
                appendLine("Cloud audio transcription opt-in: " + preferences.allowCloudTranscription)
                appendLine("OpenAI transcription ready: " + transcriber.isConfigured())
                if (!nativeRead) {
                    appendLine()
                    append("Android is not granting CASPER direct voicemail media access. ")
                    append("That permission is role/privileged on modern Android, so CASPER will use visible Phone-app transcripts and voicemail notifications instead of pretending it can read private voicemail audio.")
                }
            }.trim(),
        )
    }

    private fun review(limit: Int, transcribeMissing: Boolean): ToolResult {
        if (!preferences.enabled) {
            return ToolResult(false, "Voicemail Intelligence is disabled in CASPER settings.")
        }
        val safeLimit = limit.coerceIn(1, 30)
        if (!hasNativeReadAccess()) return fallbackReview(safeLimit)

        val entries = queryNative(safeLimit, includeDeleted = false)
        if (entries.isEmpty()) {
            return ToolResult(true, "Android granted voicemail access, but the voicemail provider exposed no current voicemail rows.")
        }

        var cloudTranscriptions = 0
        val rows = entries.map { original ->
            var transcript = original.transcript
            var transcriptSource = if (transcript.isNullOrBlank()) "none" else "provider"

            if (
                transcript.isNullOrBlank() &&
                original.hasContent &&
                transcribeMissing &&
                preferences.allowCloudTranscription &&
                transcriber.isConfigured() &&
                cloudTranscriptions < MAX_CLOUD_TRANSCRIPTIONS_PER_REVIEW
            ) {
                transcriber.transcribe(original.uri, original.mimeType)
                    .onSuccess {
                        transcript = it
                        transcriptSource = "openai:gpt-transcribe"
                        cloudTranscriptions++
                    }
                    .onFailure {
                        transcriptSource = "transcription-failed"
                        memory.logActivity("voicemail_transcription", "VM " + original.id + ": " + (it.message ?: "failed"), "error")
                    }
            }

            val entry = original.copy(transcript = transcript)
            formatEntry(entry, transcriptSource)
        }

        return ToolResult(
            true,
            buildString {
                appendLine("VOICEMAIL REVIEW // " + entries.size + " message(s)")
                appendLine("Native provider access is active.")
                if (cloudTranscriptions > 0) appendLine("Cloud-transcribed this review: " + cloudTranscriptions)
                appendLine()
                append(rows.joinToString("\n\n"))
                appendLine()
                appendLine()
                append("Use the transcript and CASPER SAFE-JUNK gate to summarize what matters. ")
                append("Only call voicemail.trash_batch for IDs marked SAFE-JUNK-CANDIDATE=YES. ")
                append("The tool will re-check every voicemail before trashing.")
            }.trim(),
        )
    }

    private fun fallbackReview(limit: Int): ToolResult {
        val notifications = recentVoicemailNotifications(limit)
        val screen = ScreenContextStore.service?.screenMap(maxNodes = 140, maxChars = 18_000)
        val phoneScreen = screen?.takeIf(::looksLikePhoneScreen)

        return ToolResult(
            true,
            buildString {
                appendLine("VOICEMAIL REVIEW // FALLBACK MODE")
                appendLine("Android has not granted CASPER role-protected direct voicemail audio access.")
                if (notifications.isNotEmpty()) {
                    appendLine()
                    appendLine("RECENT VOICEMAIL NOTIFICATIONS")
                    notifications.forEachIndexed { index, row ->
                        append("[" + (index + 1) + "] ")
                        append(row.appLabel?.takeIf { it.isNotBlank() } ?: row.packageName)
                        row.title?.takeIf { it.isNotBlank() }?.let { append(" · " + it) }
                        row.body?.takeIf { it.isNotBlank() }?.let { append("\n" + it.replace(Regex("\\s+"), " ").take(900)) }
                        appendLine()
                    }
                }
                if (phoneScreen != null) {
                    appendLine()
                    appendLine("CURRENT PHONE SCREEN")
                    append(phoneScreen)
                } else {
                    appendLine()
                    appendLine("To inspect visual voicemail transcripts, call voicemail.open_inbox, then voicemail.screen_context and use semantic Android controls to open the Voicemail tab/message.")
                }
                appendLine()
                append("Do not claim CASPER heard voicemail audio in fallback mode. It can summarize visible/provider transcripts and notifications. ")
                append("If a voicemail has no transcript, keep it rather than guessing.")
            }.trim(),
        )
    }

    private fun transcribeOne(id: Long?): ToolResult {
        if (id == null) return ToolResult(false, "CASPER needs a voicemail ID from voicemail.review.")
        if (!hasNativeReadAccess()) {
            return ToolResult(false, "Android has not granted direct voicemail audio access. Use voicemail.open_inbox and visible transcripts instead.")
        }
        if (!preferences.allowCloudTranscription) {
            return ToolResult(false, "Cloud voicemail transcription is off. Enable it explicitly in CASPER Voicemail Intelligence settings first.")
        }
        if (!transcriber.isConfigured()) {
            return ToolResult(false, "Cloud Brain/OpenAI API key is not configured, so CASPER cannot transcribe voicemail audio.")
        }

        val entry = readEntry(id, includeDeleted = false)
            ?: return ToolResult(false, "I couldn't find voicemail ID " + id + ".")
        entry.transcript?.takeIf { it.isNotBlank() }?.let {
            return ToolResult(true, "Voicemail " + id + " already has a provider transcript:\n" + it)
        }
        if (!entry.hasContent) return ToolResult(false, "Voicemail " + id + " does not expose audio content yet.")

        return transcriber.transcribe(entry.uri, entry.mimeType).fold(
            onSuccess = { ToolResult(true, "Voicemail " + id + " transcript:\n" + it) },
            onFailure = { ToolResult(false, it.message ?: "Voicemail transcription failed.") },
        )
    }

    private fun trashBatch(rawIds: String): ToolResult {
        if (!hasNativeWriteAccess()) {
            return ToolResult(
                false,
                "Android has not granted CASPER role-protected voicemail write access. I can review/summarize visible transcripts, but I cannot safely modify the voicemail provider directly.",
            )
        }
        val ids = Regex("""\d+""").findAll(rawIds).mapNotNull { it.value.toLongOrNull() }.distinct().take(30).toList()
        if (ids.isEmpty()) return ToolResult(false, "CASPER needs one or more voicemail IDs from voicemail.review.")

        val trashed = mutableListOf<Long>()
        val skipped = mutableListOf<String>()
        ids.forEach { id ->
            val original = readEntry(id, includeDeleted = false)
            if (original == null) {
                skipped += id.toString() + ": not found"
                return@forEach
            }

            var transcript = original.transcript
            if (
                transcript.isNullOrBlank() &&
                original.hasContent &&
                preferences.allowCloudTranscription &&
                transcriber.isConfigured()
            ) {
                transcript = transcriber.transcribe(original.uri, original.mimeType).getOrNull()
            }

            val decision = VoicemailSafetyPolicy.evaluate(
                contactName = original.contactName,
                transcript = transcript,
                protectKnownContacts = preferences.protectKnownContacts,
                protectMissingTranscript = preferences.protectMissingTranscript,
            )
            if (!decision.allowed) {
                skipped += id.toString() + ": " + decision.reason
                return@forEach
            }

            if (markDeleted(original.uri)) {
                trashed += id
                memory.logActivity("voicemail_trash", "VM " + id + " · " + decision.reason, "ok")
            } else {
                skipped += id.toString() + ": provider refused trash update"
            }
        }

        return ToolResult(
            trashed.isNotEmpty(),
            buildString {
                append("Trashed " + trashed.size + " high-confidence junk voicemail(s)")
                if (trashed.isNotEmpty()) append(": " + trashed.joinToString(", "))
                if (skipped.isNotEmpty()) {
                    append("\nProtected/skipped:\n")
                    append(skipped.joinToString("\n") { "- " + it })
                }
            },
        )
    }

    private fun restore(id: Long?): ToolResult {
        if (id == null) return ToolResult(false, "CASPER needs a voicemail ID.")
        if (!hasNativeWriteAccess()) return ToolResult(false, "Android has not granted voicemail write access.")
        val entry = readEntry(id, includeDeleted = true) ?: return ToolResult(false, "I couldn't find voicemail ID " + id + ".")
        val values = ContentValues().apply {
            put(VoicemailContract.Voicemails.DELETED, 0)
            put(VoicemailContract.Voicemails.DIRTY, 1)
        }
        val changed = runCatching { resolver.update(entry.uri, values, null, null) }.getOrDefault(0)
        return if (changed > 0) {
            memory.logActivity("voicemail_restore", "VM " + id, "ok")
            ToolResult(true, "Restored voicemail " + id + " locally. The voicemail source/carrier controls final server sync.")
        } else {
            ToolResult(false, "The voicemail provider did not restore voicemail " + id + ". It may already have synced deletion to the server.")
        }
    }

    private fun openInbox(): ToolResult {
        val packages = listOf(
            "com.samsung.android.dialer",
            "com.google.android.dialer",
            "com.android.dialer",
        )
        packages.forEach { packageName ->
            val intent = appContext.packageManager.getLaunchIntentForPackage(packageName)
                ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (intent != null) {
                return runCatching {
                    appContext.startActivity(intent)
                    ToolResult(true, "Opened the Phone app. Next inspect voicemail.screen_context and use the visible Voicemail tab/transcript.")
                }.getOrElse { ToolResult(false, "I couldn't open the Phone app: " + (it.message ?: "unknown error")) }
            }
        }
        return runCatching {
            appContext.startActivity(Intent(Intent.ACTION_DIAL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            ToolResult(true, "Opened the system dialer. Next inspect voicemail.screen_context.")
        }.getOrElse { ToolResult(false, "I couldn't open a Phone app on this device.") }
    }

    /**
     * Conservative fallback deletion for a currently-open single voicemail detail screen.
     * It will not click a delete button unless the live screen itself contains a strong spam
     * marker, no known-contact number is detected, and exactly one delete/trash control is visible.
     */
    private fun trashVisible(): ToolResult {
        val service = ScreenContextStore.service
            ?: return ToolResult(false, "Enable CASPER Device Control in Android Accessibility settings first.")
        val map = service.screenMap(maxNodes = 140, maxChars = 18_000)
        if (!looksLikePhoneScreen(map)) return ToolResult(false, "The active screen is not a recognized Phone app voicemail screen.")

        val screenText = service.currentScreenText(maxChars = 12_000)
        val knownContact = extractPhoneNumbers(screenText).mapNotNull(::resolveContact).firstOrNull()
        val decision = VoicemailSafetyPolicy.evaluate(
            contactName = knownContact,
            transcript = screenText,
            protectKnownContacts = preferences.protectKnownContacts,
            protectMissingTranscript = preferences.protectMissingTranscript,
        )
        if (!decision.allowed) return ToolResult(false, "I refused to trash this visible voicemail: " + decision.reason + ".")

        val labels = listOf("Delete voicemail", "Trash voicemail", "Delete", "Trash")
        val visible = labels.filter { label ->
            map.lineSequence().any { line -> line.contains("\"" + label + "\"", ignoreCase = true) }
        }.distinct()
        if (visible.size != 1) {
            return ToolResult(false, "I found " + visible.size + " unambiguous delete/trash controls on this screen, so I stopped rather than risk deleting the wrong voicemail.")
        }

        val clicked = service.clickByText(visible.single())
        return if (clicked) {
            memory.logActivity("voicemail_trash_ui", "Phone UI · " + decision.reason, "ok")
            ToolResult(true, "Moved the current obvious-junk voicemail toward trash in the Phone app.")
        } else {
            ToolResult(false, "The Phone app exposed a trash control, but Android Accessibility could not activate it.")
        }
    }

    private fun screenContext(): ToolResult {
        val service = ScreenContextStore.service
            ?: return ToolResult(false, "Enable CASPER Device Control in Android Accessibility settings first.")
        val map = service.screenMap(maxNodes = 140, maxChars = 18_000)
        val notifications = recentVoicemailNotifications(12)
        return ToolResult(
            true,
            buildString {
                appendLine("LIVE VOICEMAIL / PHONE CONTEXT")
                appendLine(map)
                if (notifications.isNotEmpty()) {
                    appendLine()
                    appendLine("RECENT VOICEMAIL SIGNALS")
                    notifications.forEach { row ->
                        append("- ")
                        append(row.title.orEmpty())
                        row.body?.takeIf { it.isNotBlank() }?.let { append(": " + it.replace(Regex("\\s+"), " ").take(500)) }
                        appendLine()
                    }
                }
            }.trim(),
        )
    }

    private fun formatEntry(entry: Entry, transcriptSource: String): String {
        val decision = VoicemailSafetyPolicy.evaluate(
            contactName = entry.contactName,
            transcript = entry.transcript,
            protectKnownContacts = preferences.protectKnownContacts,
            protectMissingTranscript = preferences.protectMissingTranscript,
        )
        return buildString {
            appendLine("[CASPER VM ID " + entry.id + "]")
            appendLine("From: " + (entry.contactName?.let { it + " · " }.orEmpty()) + entry.number.ifBlank { "unknown caller" })
            appendLine("Date: " + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(entry.date)))
            appendLine("Duration: " + entry.durationSeconds + "s · read=" + entry.isRead + " · audio=" + entry.hasContent)
            appendLine("Transcript source: " + transcriptSource)
            appendLine("Transcript: " + (entry.transcript?.replace(Regex("\\s+"), " ")?.trim()?.take(3_500) ?: "[none]"))
            append("SAFE-JUNK-CANDIDATE=" + (if (decision.allowed) "YES" else "NO") + " · " + decision.reason)
        }
    }

    private fun queryNative(limit: Int, includeDeleted: Boolean): List<Entry> = runCatching {
        val out = mutableListOf<Entry>()
        resolver.query(
            VoicemailContract.Voicemails.CONTENT_URI,
            PROJECTION,
            null,
            null,
            VoicemailContract.Voicemails.DATE + " DESC",
        )?.use { cursor ->
            while (cursor.moveToNext() && out.size < limit) {
                val entry = cursorToEntry(cursor)
                if (includeDeleted || !entry.deleted) out += entry
            }
        }
        out
    }.getOrElse {
        memory.logActivity("voicemail_provider", it.message ?: "Voicemail provider query failed", "error")
        emptyList()
    }

    private fun readEntry(id: Long, includeDeleted: Boolean): Entry? = runCatching {
        val uri = ContentUris.withAppendedId(VoicemailContract.Voicemails.CONTENT_URI, id)
        resolver.query(uri, PROJECTION, null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            val entry = cursorToEntry(cursor)
            if (!includeDeleted && entry.deleted) null else entry
        }
    }.getOrNull()

    private fun cursorToEntry(cursor: android.database.Cursor): Entry {
        fun index(name: String) = cursor.getColumnIndex(name)
        fun string(name: String): String? = index(name).takeIf { it >= 0 && !cursor.isNull(it) }?.let(cursor::getString)
        fun long(name: String): Long = index(name).takeIf { it >= 0 && !cursor.isNull(it) }?.let(cursor::getLong) ?: 0L
        fun bool(name: String): Boolean = long(name) != 0L

        val id = long(BaseColumns._ID)
        val number = string(VoicemailContract.Voicemails.NUMBER).orEmpty()
        return Entry(
            id = id,
            uri = ContentUris.withAppendedId(VoicemailContract.Voicemails.CONTENT_URI, id),
            number = number,
            contactName = resolveContact(number),
            date = long(VoicemailContract.Voicemails.DATE),
            durationSeconds = long(VoicemailContract.Voicemails.DURATION),
            transcript = string(VoicemailContract.Voicemails.TRANSCRIPTION),
            hasContent = bool(VoicemailContract.Voicemails.HAS_CONTENT),
            isRead = bool(VoicemailContract.Voicemails.IS_READ),
            deleted = bool(VoicemailContract.Voicemails.DELETED),
            mimeType = string(VoicemailContract.Voicemails.MIME_TYPE),
            sourcePackage = string(VoicemailContract.Voicemails.SOURCE_PACKAGE),
        )
    }

    private fun resolveContact(number: String): String? {
        if (number.isBlank()) return null
        if (ContextCompat.checkSelfPermission(appContext, android.Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return null
        val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        return runCatching {
            resolver.query(
                uri,
                arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0)?.takeIf { it.isNotBlank() } else null
            }
        }.getOrNull()
    }

    private fun markDeleted(uri: Uri): Boolean {
        val values = ContentValues().apply {
            put(VoicemailContract.Voicemails.DELETED, 1)
            put(VoicemailContract.Voicemails.DIRTY, 1)
        }
        return runCatching { resolver.update(uri, values, null, null) > 0 }.getOrDefault(false)
    }

    private fun recentVoicemailNotifications(limit: Int) = memory.recentNotifications(
        limit = (limit * 8).coerceIn(30, 250),
        includeRemoved = true,
    ).filter { row ->
        val text = listOf(row.appLabel, row.title, row.body).joinToString(" ").lowercase(Locale.US)
        text.contains("voicemail") || text.contains("voice mail")
    }.take(limit)

    private fun looksLikePhoneScreen(map: String): Boolean {
        val first = map.lineSequence().firstOrNull().orEmpty().lowercase(Locale.US)
        return PHONE_PACKAGES.any(first::contains)
    }

    private fun extractPhoneNumbers(text: String): List<String> =
        Regex("""\+?\d[\d\s().-]{6,}\d""")
            .findAll(text)
            .map { it.value.trim() }
            .distinct()
            .take(8)
            .toList()

    private fun hasPermission(permission: String): Boolean =
        ContextCompat.checkSelfPermission(appContext, permission) == PackageManager.PERMISSION_GRANTED

    private fun String?.asBool(default: Boolean): Boolean = when (this?.trim()?.lowercase(Locale.US)) {
        null, "" -> default
        "true", "1", "yes", "y", "on" -> true
        "false", "0", "no", "n", "off" -> false
        else -> default
    }

    private data class Entry(
        val id: Long,
        val uri: Uri,
        val number: String,
        val contactName: String?,
        val date: Long,
        val durationSeconds: Long,
        val transcript: String?,
        val hasContent: Boolean,
        val isRead: Boolean,
        val deleted: Boolean,
        val mimeType: String?,
        val sourcePackage: String?,
    )

    companion object {
        const val READ_VOICEMAIL_PERMISSION = "com.android.voicemail.permission.READ_VOICEMAIL"
        const val WRITE_VOICEMAIL_PERMISSION = "com.android.voicemail.permission.WRITE_VOICEMAIL"

        private const val MAX_CLOUD_TRANSCRIPTIONS_PER_REVIEW = 6
        private val PHONE_PACKAGES = listOf(
            "com.samsung.android.dialer",
            "com.google.android.dialer",
            "com.android.dialer",
        )
        private val PROJECTION = arrayOf(
            BaseColumns._ID,
            VoicemailContract.Voicemails.NUMBER,
            VoicemailContract.Voicemails.DATE,
            VoicemailContract.Voicemails.DURATION,
            VoicemailContract.Voicemails.TRANSCRIPTION,
            VoicemailContract.Voicemails.HAS_CONTENT,
            VoicemailContract.Voicemails.IS_READ,
            VoicemailContract.Voicemails.DELETED,
            VoicemailContract.Voicemails.MIME_TYPE,
            VoicemailContract.Voicemails.SOURCE_PACKAGE,
        )
    }
}
