package com.casper.ai.tools

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import com.casper.ai.google.GoogleSessionStore
import com.casper.ai.google.GoogleWorkspaceClient
import com.casper.ai.memory.MemoryStore
import com.casper.ai.notifications.NotificationControlStore
import com.casper.ai.notifications.NotificationIntelligence
import com.casper.ai.permissions.ActionRisk
import com.casper.ai.research.ResearchClient
import com.casper.ai.security.SecretStore
import com.casper.ai.services.ScreenContextStore
import com.casper.ai.workgraph.WorkGraphToolExecutor
import com.casper.ai.voicemail.VoicemailToolExecutor
import java.util.Locale

class ToolRouter(private val context: Context, private val memory: MemoryStore) {
    private val secrets = SecretStore(context)
    private val research = ResearchClient(secrets)
    private val google = GoogleWorkspaceClient(GoogleSessionStore(context))
    private val workGraph = WorkGraphToolExecutor(secrets)
    private val voicemail = VoicemailToolExecutor(context, memory)

    fun parseDirect(raw: String): ToolCall? {
        val text = raw.trim()
        val lower = text.lowercase(Locale.US)
        return when {
            lower == "go home" || lower == "home screen" || lower == "take me home" -> ToolCall("android.home", risk = ActionRisk.LOW)
            lower == "go back" || lower == "back" -> ToolCall("android.back", risk = ActionRisk.LOW)
            lower.contains("recent apps") || lower == "recents" -> ToolCall("android.recents", risk = ActionRisk.LOW)
            lower.contains("what's on my screen") || lower.contains("what is on my screen") || lower == "read my screen" -> ToolCall("android.read_screen", risk = ActionRisk.READ_ONLY)
            lower == "map my screen" || lower == "screen map" || lower == "map the screen" -> ToolCall("android.screen_map", risk = ActionRisk.READ_ONLY)
            lower == "show notifications" || lower.contains("recent notifications") -> ToolCall("notifications.recent", mapOf("limit" to "12"), ActionRisk.READ_ONLY)
            lower == "notification digest" || lower == "summarize notifications" || lower == "what did i miss" -> ToolCall("notifications.digest", mapOf("hours" to "12", "limit" to "25"), ActionRisk.READ_ONLY)
            lower.startsWith("search notifications for ") -> ToolCall("notifications.search", mapOf("query" to text.substringAfter("search notifications for ").trim()), ActionRisk.READ_ONLY)
            lower == "brief me" || lower == "give me a briefing" || lower == "show my briefing" || lower == "what needs my attention" -> ToolCall("assistant.briefing", risk = ActionRisk.READ_ONLY)
            lower == "show missions" || lower == "show my missions" || lower == "mission control" -> ToolCall("missions.list", mapOf("status" to "active"), ActionRisk.READ_ONLY)
            lower.startsWith("search web for ") -> ToolCall("web.search", mapOf("query" to text.substringAfter("search web for ").trim()), ActionRisk.READ_ONLY)
            lower.startsWith("read https://") || lower.startsWith("read http://") -> ToolCall("web.read", mapOf("url" to text.substringAfter("read ").trim()), ActionRisk.READ_ONLY)
            lower.startsWith("open https://") || lower.startsWith("open http://") -> ToolCall("android.open_url", mapOf("url" to text.substringAfter("open ").trim()), ActionRisk.LOW)
            lower.startsWith("search gmail for ") -> ToolCall("google.gmail.search", mapOf("query" to text.substringAfter("search gmail for ").trim()), ActionRisk.READ_ONLY)
            lower == "what's on my calendar" || lower == "what is on my calendar" || lower == "show my calendar" -> ToolCall("google.calendar.upcoming", mapOf("hours" to "168"), ActionRisk.READ_ONLY)
            lower.startsWith("search drive for ") -> ToolCall("google.drive.search", mapOf("query" to text.substringAfter("search drive for ").trim()), ActionRisk.READ_ONLY)
            lower.startsWith("find contact ") -> ToolCall("google.contacts.search", mapOf("query" to text.substringAfter("find contact ").trim()), ActionRisk.READ_ONLY)
            lower == "show monday boards" || lower == "show my monday boards" -> ToolCall("monday.boards", mapOf("limit" to "25"), ActionRisk.READ_ONLY)
            lower == "show github repos" || lower == "show my github repos" || lower == "show github repositories" -> ToolCall("github.repos", mapOf("limit" to "30"), ActionRisk.READ_ONLY)
            lower == "check my voicemails" || lower == "check voicemail" || lower == "review my voicemails" || lower == "review voicemail" || lower == "summarize my voicemails" -> ToolCall("voicemail.review", mapOf("limit" to "12", "transcribe_missing" to "true"), ActionRisk.READ_ONLY)
            lower == "voicemail status" || lower == "check voicemail access" -> ToolCall("voicemail.status", risk = ActionRisk.READ_ONLY)
            lower == "open voicemail" || lower == "open my voicemail" || lower == "open voicemails" -> ToolCall("voicemail.open_inbox", risk = ActionRisk.LOW)
            lower.startsWith("dial ") -> ToolCall("android.dial", mapOf("number" to text.substringAfter("dial ").trim()), ActionRisk.LOW)
            lower.startsWith("open ") -> ToolCall("android.open_app", mapOf("name" to text.substringAfter("open ").trim()), ActionRisk.LOW)
            lower.startsWith("navigate to ") -> ToolCall("android.navigate", mapOf("destination" to text.substringAfter("navigate to ").trim()), ActionRisk.LOW)
            lower.startsWith("set alarm for ") -> ToolCall("android.set_alarm", mapOf("time" to text.substringAfter("set alarm for ").trim()), ActionRisk.WRITE)
            lower.startsWith("tap ") || lower.startsWith("click ") -> ToolCall("android.tap", mapOf("target" to text.substringAfter(" ").trim()), ActionRisk.WRITE)
            lower == "scroll down" || lower == "scroll up" -> ToolCall("android.scroll", mapOf("direction" to lower.substringAfter("scroll ")), ActionRisk.LOW)
            lower.startsWith("type ") -> ToolCall("android.type_text", mapOf("text" to text.substringAfter("type ")), ActionRisk.SENSITIVE)
            lower.startsWith("remember permanently ") -> ToolCall("memory.remember", mapOf("content" to text.substringAfter("remember permanently ").trim()), ActionRisk.WRITE)
            else -> null
        }
    }

    fun execute(call: ToolCall): ToolResult = when (call.name) {
        "android.home" -> boolAction("Done.") { ScreenContextStore.service?.home() == true }
        "android.back" -> boolAction("Done.") { ScreenContextStore.service?.back() == true }
        "android.recents" -> boolAction("Opening recent apps.") { ScreenContextStore.service?.recents() == true }
        "android.read_screen" -> ToolResult(true, ScreenContextStore.service?.currentScreenText() ?: accessibilityNeeded())
        "android.screen_map" -> ToolResult(true, ScreenContextStore.service?.screenMap() ?: accessibilityNeeded())
        "android.tap" -> {
            val target = call.arguments["target"].orEmpty()
            boolAction("Tapped $target.") { ScreenContextStore.service?.clickByText(target) == true }
        }
        "android.tap_coordinates" -> {
            val x = call.arguments["x"]?.toIntOrNull()
            val y = call.arguments["y"]?.toIntOrNull()
            if (x == null || y == null) ToolResult(false, "CASPER needs integer x and y coordinates.") else boolAction("Tap gesture dispatched at ($x,$y).") { ScreenContextStore.service?.tapCoordinates(x, y) == true }
        }
        "android.swipe" -> {
            val sx = call.arguments["start_x"]?.toIntOrNull()
            val sy = call.arguments["start_y"]?.toIntOrNull()
            val ex = call.arguments["end_x"]?.toIntOrNull()
            val ey = call.arguments["end_y"]?.toIntOrNull()
            val duration = call.arguments["duration_ms"]?.toLongOrNull() ?: 350L
            if (listOf(sx, sy, ex, ey).any { it == null }) ToolResult(false, "CASPER needs integer start/end coordinates for a swipe.") else boolAction("Swipe gesture dispatched.") {
                ScreenContextStore.service?.swipe(sx!!, sy!!, ex!!, ey!!, duration) == true
            }
        }
        "android.scroll" -> {
            val direction = call.arguments["direction"] ?: "down"
            boolAction("Scrolled $direction.") { ScreenContextStore.service?.scroll(direction) == true }
        }
        "android.type_text" -> {
            val value = call.arguments["text"].orEmpty()
            boolAction("Entered the requested text.") { ScreenContextStore.service?.typeText(value) == true }
        }
        "android.open_app" -> textResult(openApp(call.arguments["name"].orEmpty()))
        "android.open_url" -> textResult(openUrl(call.arguments["url"].orEmpty()))
        "android.navigate" -> textResult(openNavigation(call.arguments["destination"].orEmpty()))
        "android.set_alarm" -> textResult(setAlarm(call.arguments["time"].orEmpty()))
        "android.share_text" -> textResult(openShareSheet(call.arguments["text"].orEmpty(), call.arguments["subject"].orEmpty()))
        "android.dial" -> textResult(openDialer(call.arguments["number"].orEmpty()))
        "android.compose_sms" -> textResult(openSmsComposer(call.arguments["number"].orEmpty(), call.arguments["body"].orEmpty()))
        "notifications.recent" -> recentNotifications(call.arguments["limit"]?.toIntOrNull() ?: 12)
        "notifications.digest" -> notificationDigest(call.arguments["hours"]?.toIntOrNull() ?: 12, call.arguments["limit"]?.toIntOrNull() ?: 25)
        "notifications.search" -> searchNotifications(call.arguments["query"].orEmpty(), call.arguments["limit"]?.toIntOrNull() ?: 25)
        "notifications.actions" -> notificationActions(call.arguments["id"]?.toLongOrNull())
        "notifications.reply" -> replyNotification(call.arguments["id"]?.toLongOrNull(), call.arguments["text"].orEmpty(), call.arguments["action"])
        "notifications.dismiss" -> dismissNotification(call.arguments["id"]?.toLongOrNull())
        "memory.search" -> {
            val query = call.arguments["query"].orEmpty()
            val hits = memory.searchMemories(query, 12)
            ToolResult(true, if (hits.isEmpty()) "No matching memories." else hits.joinToString("\n") { it.content })
        }
        "memory.remember" -> {
            val content = call.arguments["content"].orEmpty().trim()
            if (content.isBlank()) ToolResult(false, "Nothing to remember.") else {
                memory.addMemory(content, "permanent", "explicit", null)
                ToolResult(true, "Remembered permanently.")
            }
        }
        "missions.create" -> createMission(call)
        "missions.list" -> listMissions(call)
        "missions.update_status" -> updateMission(call)
        "web.search" -> searchWeb(call.arguments["query"].orEmpty(), call.arguments["count"]?.toIntOrNull() ?: 8)
        "web.read" -> readWebPage(call.arguments["url"].orEmpty())
        "google.status" -> ToolResult(true, google.connectionStatus())
        "google.gmail.search" -> fromResult(google.searchGmail(call.arguments["query"].orEmpty(), call.arguments["limit"]?.toIntOrNull() ?: 8))
        "google.gmail.draft" -> fromResult(google.createGmailDraft(to = call.arguments["to"].orEmpty(), subject = call.arguments["subject"].orEmpty(), body = call.arguments["body"].orEmpty(), cc = call.arguments["cc"].orEmpty(), bcc = call.arguments["bcc"].orEmpty()))
        "google.gmail.send" -> fromResult(google.sendGmail(to = call.arguments["to"].orEmpty(), subject = call.arguments["subject"].orEmpty(), body = call.arguments["body"].orEmpty(), cc = call.arguments["cc"].orEmpty(), bcc = call.arguments["bcc"].orEmpty()))
        "google.gmail.reply" -> fromResult(google.replyGmail(call.arguments["message_id"].orEmpty(), call.arguments["body"].orEmpty()))
        "google.calendar.upcoming" -> fromResult(google.upcomingCalendar(call.arguments["hours"]?.toIntOrNull() ?: 168, call.arguments["limit"]?.toIntOrNull() ?: 20))
        "google.calendar.create" -> fromResult(google.createCalendarEvent(summary = call.arguments["summary"].orEmpty(), start = call.arguments["start"].orEmpty(), end = call.arguments["end"].orEmpty(), location = call.arguments["location"].orEmpty(), description = call.arguments["description"].orEmpty(), attendees = call.arguments["attendees"].orEmpty(), timeZone = call.arguments["time_zone"].orEmpty(), sendUpdates = call.arguments["send_updates"].asBool()))
        "google.calendar.update" -> fromResult(google.updateCalendarEvent(eventId = call.arguments["event_id"].orEmpty(), summary = call.arguments["summary"].orEmpty(), start = call.arguments["start"].orEmpty(), end = call.arguments["end"].orEmpty(), location = call.arguments["location"], description = call.arguments["description"], timeZone = call.arguments["time_zone"].orEmpty(), sendUpdates = call.arguments["send_updates"].asBool()))
        "google.calendar.delete" -> fromResult(google.deleteCalendarEvent(eventId = call.arguments["event_id"].orEmpty(), sendUpdates = call.arguments["send_updates"].asBool()))
        "google.drive.search" -> fromResult(google.searchDrive(call.arguments["query"].orEmpty(), call.arguments["limit"]?.toIntOrNull() ?: 12))
        "google.drive.read" -> fromResult(google.readDriveFile(call.arguments["file_id"].orEmpty(), call.arguments["mime_type"].orEmpty()))
        "google.drive.create_text" -> fromResult(google.createDriveText(name = call.arguments["name"].orEmpty(), content = call.arguments["content"].orEmpty(), mimeType = call.arguments["mime_type"].orEmpty().ifBlank { "text/plain" }, folderId = call.arguments["folder_id"].orEmpty()))
        "google.contacts.search" -> fromResult(google.searchContacts(call.arguments["query"].orEmpty(), call.arguments["limit"]?.toIntOrNull() ?: 20))
        "assistant.briefing" -> ToolResult(true, buildBriefing())
        "assistant.insights" -> ToolResult(true, formatInsights(call.arguments["limit"]?.toIntOrNull() ?: 12))
        else -> voicemail.execute(call) ?: workGraph.execute(call) ?: ToolResult(false, "Unknown tool: ${call.name}")
    }

    private fun recentNotifications(limit: Int): ToolResult {
        val items = memory.recentNotifications(limit.coerceIn(1, 60))
        val output = if (items.isEmpty()) "I haven't captured any active notifications yet." else items.mapIndexed { index, row -> NotificationIntelligence.format(row, index + 1) }.joinToString("\n\n")
        return ToolResult(true, output)
    }

    private fun notificationDigest(hours: Int, limit: Int): ToolResult {
        val safeHours = hours.coerceIn(1, 24 * 14)
        val rows = memory.notificationsSince(System.currentTimeMillis() - safeHours * 60L * 60L * 1000L, limit.coerceIn(1, 100), includeRemoved = true)
        return ToolResult(true, NotificationIntelligence.digest(rows, limit))
    }

    private fun searchNotifications(query: String, limit: Int): ToolResult {
        val rows = memory.searchNotifications(query, limit)
        return ToolResult(true, if (rows.isEmpty()) "No captured notifications matched that search." else rows.mapIndexed { index, row -> NotificationIntelligence.format(row, index + 1) }.joinToString("\n\n"))
    }

    private fun notificationActions(id: Long?): ToolResult {
        if (id == null) return ToolResult(false, "CASPER needs the notification ID shown in notification results.")
        val row = memory.notificationById(id) ?: return ToolResult(false, "I couldn't find CASPER notification ID $id.")
        if (row.removedAt != null) return ToolResult(false, "That notification is no longer active.")
        val key = row.notificationKey ?: return ToolResult(false, "That notification does not have live action metadata.")
        val service = NotificationControlStore.service ?: return ToolResult(false, "Notification control is not connected. Enable CASPER Notification Intelligence in Android settings.")
        val actions = service.replyActionsForKey(key)
        return ToolResult(true, if (actions.isEmpty()) "That notification does not expose an Android direct-reply action." else actions.joinToString("\n") { "[REPLY ACTION ${it.index}] ${it.title}" })
    }

    private fun replyNotification(id: Long?, text: String, preferredAction: String?): ToolResult {
        if (id == null) return ToolResult(false, "CASPER needs the notification ID shown in notification results.")
        if (text.isBlank()) return ToolResult(false, "Reply text is empty.")
        val row = memory.notificationById(id) ?: return ToolResult(false, "I couldn't find CASPER notification ID $id.")
        if (row.removedAt != null) return ToolResult(false, "That notification is no longer active.")
        val key = row.notificationKey ?: return ToolResult(false, "That notification does not have live action metadata.")
        val service = NotificationControlStore.service ?: return ToolResult(false, "Notification control is not connected. Enable CASPER Notification Intelligence in Android settings.")
        return service.replyByKey(key, text, preferredAction).fold(
            onSuccess = { output -> ToolResult(true, output) },
            onFailure = { error -> ToolResult(false, error.message ?: "Direct reply failed.") },
        )
    }

    private fun dismissNotification(id: Long?): ToolResult {
        if (id == null) return ToolResult(false, "CASPER needs the notification ID shown in notification results.")
        val row = memory.notificationById(id) ?: return ToolResult(false, "I couldn't find CASPER notification ID $id.")
        if (row.removedAt != null) return ToolResult(false, "That notification is no longer active.")
        val key = row.notificationKey ?: return ToolResult(false, "That older notification was captured before live dismissal metadata existed.")
        val ok = NotificationControlStore.service?.dismissByKey(key) == true
        return if (ok) {
            memory.markNotificationRemoved(key)
            ToolResult(true, "Dismissed notification $id.")
        } else ToolResult(false, "Notification control is not connected. Enable CASPER Notification Intelligence in Android settings.")
    }

    private fun createMission(call: ToolCall): ToolResult {
        val title = call.arguments["title"].orEmpty().trim()
        val objective = call.arguments["objective"].orEmpty().trim()
        if (title.isBlank() || objective.isBlank()) return ToolResult(false, "A mission needs both a title and objective.")
        val id = memory.addMission(title, objective, call.arguments["priority"]?.toIntOrNull() ?: 2)
        return ToolResult(id >= 0, if (id >= 0) "Mission $id added to Mission Control: $title." else "Mission could not be created.")
    }

    private fun listMissions(call: ToolCall): ToolResult {
        val status = call.arguments["status"].orEmpty().ifBlank { "active" }
        val rows = memory.listMissions(status, call.arguments["limit"]?.toIntOrNull() ?: 20)
        return ToolResult(true, if (rows.isEmpty()) "No $status missions." else rows.joinToString("\n\n") {
            buildString {
                append("[MISSION ${it.id}] P${it.priority} ${it.title}\n")
                append("Status: ${it.status}\nObjective: ${it.objective}")
                it.lastResult?.takeIf(String::isNotBlank)?.let { result -> append("\nLast result: $result") }
            }
        })
    }

    private fun updateMission(call: ToolCall): ToolResult {
        val id = call.arguments["id"]?.toLongOrNull() ?: return ToolResult(false, "Mission ID is required.")
        val status = call.arguments["status"].orEmpty()
        return runCatching {
            val ok = memory.updateMissionStatus(id, status, call.arguments["last_result"])
            ToolResult(ok, if (ok) "Mission $id marked $status." else "Mission $id was not found.")
        }.getOrElse { ToolResult(false, it.message ?: "Mission update failed.") }
    }

    private fun buildBriefing(): String {
        val notificationRows = memory.notificationsSince(System.currentTimeMillis() - 12L * 60L * 60L * 1000L, 80, true)
        val important = notificationRows.filter { NotificationIntelligence.priorityRank(it.priority) >= 3 }
        val calendar = google.upcomingCalendar(36, 12).getOrElse { "Calendar unavailable: ${it.message}" }
        val gmail = google.searchGmail("is:unread newer_than:2d", 8).getOrElse { "Gmail unavailable: ${it.message}" }
        val missions = memory.listMissions("active", 8)
        val insights = memory.recentInsights(5, unseenOnly = true)
        return buildString {
            appendLine("CASPER BRIEFING")
            appendLine()
            appendLine("PRIORITY SIGNALS")
            appendLine(if (important.isEmpty()) "No high-priority captured notifications in the last 12 hours." else NotificationIntelligence.digest(important, 12))
            appendLine()
            appendLine("CALENDAR · NEXT 36H")
            appendLine(calendar)
            appendLine()
            appendLine("UNREAD GMAIL · LAST 2 DAYS")
            appendLine(gmail)
            appendLine()
            appendLine("MISSION CONTROL")
            if (missions.isEmpty()) appendLine("No active missions.") else missions.forEach { appendLine("[MISSION ${it.id}] P${it.priority} ${it.title}: ${it.objective}") }
            if (insights.isNotEmpty()) {
                appendLine()
                appendLine("CASPER INSIGHTS")
                insights.forEach { appendLine("[${it.priority.uppercase(Locale.US)}] ${it.title}: ${it.body}") }
            }
        }.trim()
    }

    private fun formatInsights(limit: Int): String {
        val insights = memory.recentInsights(limit.coerceIn(1, 40))
        return if (insights.isEmpty()) "CASPER hasn't generated proactive insights yet." else insights.joinToString("\n\n") { "[INSIGHT ${it.id}] ${it.priority.uppercase(Locale.US)} · ${it.title}\n${it.body}" }
    }

    private fun searchWeb(query: String, count: Int): ToolResult {
        val result = research.search(query, count)
        return result.fold(
            onSuccess = { hits ->
                if (hits.isEmpty()) ToolResult(true, "No web results found for: $query") else ToolResult(true, hits.mapIndexed { index, hit ->
                    buildString {
                        append("[SOURCE ${index + 1}] ")
                        appendLine(hit.title)
                        appendLine("URL: ${hit.url}")
                        if (!hit.age.isNullOrBlank()) appendLine("Age: ${hit.age}")
                        if (hit.snippet.isNotBlank()) append("Snippet: ${hit.snippet}")
                    }.trim()
                }.joinToString("\n\n"))
            },
            onFailure = { ToolResult(false, it.message ?: "Web search failed.") },
        )
    }

    private fun readWebPage(url: String): ToolResult {
        val result = research.readPage(url)
        return result.fold(
            onSuccess = { page -> ToolResult(true, "SOURCE PAGE\nTitle: ${page.title}\nURL: ${page.url}\n\n${page.text}") },
            onFailure = { ToolResult(false, it.message ?: "Page read failed.") },
        )
    }

    private fun fromResult(result: Result<String>): ToolResult = result.fold(
        onSuccess = { ToolResult(true, it) },
        onFailure = { ToolResult(false, it.message ?: "Google tool failed.") },
    )

    private fun boolAction(success: String, action: () -> Boolean): ToolResult {
        val ok = runCatching(action).getOrDefault(false)
        return if (ok) ToolResult(true, success) else ToolResult(false, accessibilityNeeded())
    }

    private fun openApp(name: String): String {
        val aliases = mapOf(
            "gmail" to "com.google.android.gm",
            "spotify" to "com.spotify.music",
            "calendar" to "com.google.android.calendar",
            "drive" to "com.google.android.apps.docs",
            "github" to "com.github.android",
            "teams" to "com.microsoft.teams",
            "monday" to "com.monday.monday",
            "camera" to "com.sec.android.app.camera",
            "messages" to "com.google.android.apps.messaging",
            "phone" to "com.samsung.android.dialer",
            "voicemail" to "com.samsung.android.dialer"
        )
        val packageName = aliases[name.lowercase(Locale.US)]
        if (packageName != null) {
            val launch = context.packageManager.getLaunchIntentForPackage(packageName)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (launch != null) {
                context.startActivity(launch)
                return "Opening $name."
            }
        }
        val matches = context.packageManager.getInstalledApplications(0).firstOrNull { context.packageManager.getApplicationLabel(it).toString().equals(name, ignoreCase = true) }
        val launch = matches?.packageName?.let(context.packageManager::getLaunchIntentForPackage)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return if (launch != null) {
            context.startActivity(launch)
            "Opening $name."
        } else "I couldn't find an installed app called $name."
    }

    private fun openUrl(raw: String): String {
        val uri = Uri.parse(raw.trim())
        if (uri.scheme !in setOf("https", "http")) return "I only open HTTP/HTTPS links through this tool."
        return runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            "Opening $uri."
        }.getOrElse { "I couldn't open that URL: ${it.message}" }
    }

    private fun openNavigation(destination: String): String {
        if (destination.isBlank()) return "I need a destination."
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=${Uri.encode(destination)}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(intent); "Opening navigation to $destination." }.getOrElse { "I couldn't open navigation: ${it.message}" }
    }

    private fun openShareSheet(text: String, subject: String): String {
        if (text.isBlank()) return "I need something to share."
        return runCatching {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, text)
                if (subject.isNotBlank()) putExtra(Intent.EXTRA_SUBJECT, subject)
            }
            context.startActivity(Intent.createChooser(send, "Share with…").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            "Opened the Android share sheet. Nothing has been sent yet."
        }.getOrElse { "I couldn't open the share sheet: ${it.message}" }
    }

    private fun openDialer(number: String): String {
        if (number.isBlank()) return "I need a phone number."
        return runCatching {
            context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${Uri.encode(number)}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            "Opened the dialer with $number. I haven't placed the call."
        }.getOrElse { "I couldn't open the dialer: ${it.message}" }
    }

    private fun openSmsComposer(number: String, body: String): String {
        if (number.isBlank()) return "I need a message recipient."
        return runCatching {
            val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(number)}")).apply {
                putExtra("sms_body", body)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            "Opened the message composer for $number. Nothing has been sent yet."
        }.getOrElse { "I couldn't open the message composer: ${it.message}" }
    }

    private fun setAlarm(spec: String): String {
        val match = Regex("""(\d{1,2})(?::(\d{2}))?\s*(am|pm)?""", RegexOption.IGNORE_CASE).find(spec) ?: return "Tell me a time like 'set alarm for 7:30 AM'."
        var hour = match.groupValues[1].toInt()
        val minute = match.groupValues[2].ifBlank { "0" }.toInt()
        when (match.groupValues[3].lowercase(Locale.US)) {
            "pm" -> if (hour < 12) hour += 12
            "am" -> if (hour == 12) hour = 0
        }
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour)
            putExtra(AlarmClock.EXTRA_MINUTES, minute)
            putExtra(AlarmClock.EXTRA_MESSAGE, "CASPER")
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching { context.startActivity(intent); "Alarm ready." }.getOrElse { "I couldn't open the alarm screen: ${it.message}" }
    }

    private fun String?.asBool(): Boolean = when (this?.trim()?.lowercase(Locale.US)) {
        "true", "1", "yes", "y", "on" -> true
        else -> false
    }

    private fun textResult(text: String): ToolResult = ToolResult(!text.startsWith("I couldn't"), text)
    private fun accessibilityNeeded() = "Enable CASPER Device Control in Android Accessibility settings first."
}
