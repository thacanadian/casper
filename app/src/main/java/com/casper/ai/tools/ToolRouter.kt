package com.casper.ai.tools

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import com.casper.ai.google.GoogleSessionStore
import com.casper.ai.google.GoogleWorkspaceClient
import com.casper.ai.memory.MemoryStore
import com.casper.ai.permissions.ActionRisk
import com.casper.ai.research.ResearchClient
import com.casper.ai.security.SecretStore
import com.casper.ai.services.ScreenContextStore
import java.util.Locale

class ToolRouter(private val context: Context, private val memory: MemoryStore) {
    private val research = ResearchClient(SecretStore(context))
    private val google = GoogleWorkspaceClient(GoogleSessionStore(context))

    fun parseDirect(raw: String): ToolCall? {
        val text = raw.trim()
        val lower = text.lowercase(Locale.US)
        return when {
            lower == "go home" || lower == "home screen" || lower == "take me home" ->
                ToolCall("android.home", risk = ActionRisk.LOW)
            lower == "go back" || lower == "back" ->
                ToolCall("android.back", risk = ActionRisk.LOW)
            lower.contains("recent apps") || lower == "recents" ->
                ToolCall("android.recents", risk = ActionRisk.LOW)
            lower.contains("what's on my screen") || lower.contains("what is on my screen") || lower == "read my screen" ->
                ToolCall("android.read_screen", risk = ActionRisk.READ_ONLY)
            lower == "show notifications" || lower.contains("recent notifications") ->
                ToolCall("notifications.recent", mapOf("limit" to "10"), ActionRisk.READ_ONLY)
            lower.startsWith("search web for ") ->
                ToolCall("web.search", mapOf("query" to text.substringAfter("search web for ").trim()), ActionRisk.READ_ONLY)
            lower.startsWith("read https://") || lower.startsWith("read http://") ->
                ToolCall("web.read", mapOf("url" to text.substringAfter("read ").trim()), ActionRisk.READ_ONLY)
            lower.startsWith("search gmail for ") ->
                ToolCall("google.gmail.search", mapOf("query" to text.substringAfter("search gmail for ").trim()), ActionRisk.READ_ONLY)
            lower == "what's on my calendar" || lower == "what is on my calendar" || lower == "show my calendar" ->
                ToolCall("google.calendar.upcoming", mapOf("hours" to "168"), ActionRisk.READ_ONLY)
            lower.startsWith("search drive for ") ->
                ToolCall("google.drive.search", mapOf("query" to text.substringAfter("search drive for ").trim()), ActionRisk.READ_ONLY)
            lower.startsWith("find contact ") ->
                ToolCall("google.contacts.search", mapOf("query" to text.substringAfter("find contact ").trim()), ActionRisk.READ_ONLY)
            lower.startsWith("open ") ->
                ToolCall("android.open_app", mapOf("name" to text.substringAfter("open ").trim()), ActionRisk.LOW)
            lower.startsWith("navigate to ") ->
                ToolCall("android.navigate", mapOf("destination" to text.substringAfter("navigate to ").trim()), ActionRisk.LOW)
            lower.startsWith("set alarm for ") ->
                ToolCall("android.set_alarm", mapOf("time" to text.substringAfter("set alarm for ").trim()), ActionRisk.WRITE)
            lower.startsWith("tap ") || lower.startsWith("click ") ->
                ToolCall("android.tap", mapOf("target" to text.substringAfter(" ").trim()), ActionRisk.WRITE)
            lower == "scroll down" || lower == "scroll up" ->
                ToolCall("android.scroll", mapOf("direction" to lower.substringAfter("scroll ")), ActionRisk.LOW)
            lower.startsWith("type ") ->
                ToolCall("android.type_text", mapOf("text" to text.substringAfter("type ")), ActionRisk.SENSITIVE)
            lower.startsWith("remember permanently ") ->
                ToolCall("memory.remember", mapOf("content" to text.substringAfter("remember permanently ").trim()), ActionRisk.WRITE)
            else -> null
        }
    }

    fun execute(call: ToolCall): ToolResult = when (call.name) {
        "android.home" -> boolAction("Done.") { ScreenContextStore.service?.home() == true }
        "android.back" -> boolAction("Done.") { ScreenContextStore.service?.back() == true }
        "android.recents" -> boolAction("Opening recent apps.") { ScreenContextStore.service?.recents() == true }
        "android.read_screen" -> ToolResult(true, ScreenContextStore.service?.currentScreenText() ?: accessibilityNeeded())
        "android.tap" -> {
            val target = call.arguments["target"].orEmpty()
            boolAction("Tapped $target.") { ScreenContextStore.service?.clickByText(target) == true }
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
        "android.navigate" -> textResult(openNavigation(call.arguments["destination"].orEmpty()))
        "android.set_alarm" -> textResult(setAlarm(call.arguments["time"].orEmpty()))
        "notifications.recent" -> {
            val limit = call.arguments["limit"]?.toIntOrNull()?.coerceIn(1, 50) ?: 10
            val items = memory.recentNotifications(limit)
            val output = if (items.isEmpty()) "I haven't captured any notifications yet." else items.joinToString("\n") {
                "${it.title ?: it.packageName}: ${it.body ?: ""}".trim()
            }
            ToolResult(true, output)
        }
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
        "web.search" -> searchWeb(call.arguments["query"].orEmpty(), call.arguments["count"]?.toIntOrNull() ?: 8)
        "web.read" -> readWebPage(call.arguments["url"].orEmpty())
        "google.status" -> ToolResult(true, google.connectionStatus())
        "google.gmail.search" -> fromResult(google.searchGmail(call.arguments["query"].orEmpty(), call.arguments["limit"]?.toIntOrNull() ?: 8))
        "google.calendar.upcoming" -> fromResult(google.upcomingCalendar(call.arguments["hours"]?.toIntOrNull() ?: 168, call.arguments["limit"]?.toIntOrNull() ?: 20))
        "google.drive.search" -> fromResult(google.searchDrive(call.arguments["query"].orEmpty(), call.arguments["limit"]?.toIntOrNull() ?: 12))
        "google.drive.read" -> fromResult(google.readDriveFile(call.arguments["file_id"].orEmpty(), call.arguments["mime_type"].orEmpty()))
        "google.contacts.search" -> fromResult(google.searchContacts(call.arguments["query"].orEmpty(), call.arguments["limit"]?.toIntOrNull() ?: 20))
        else -> ToolResult(false, "Unknown tool: ${call.name}")
    }

    private fun searchWeb(query: String, count: Int): ToolResult {
        val result = research.search(query, count)
        return result.fold(
            onSuccess = { hits ->
                if (hits.isEmpty()) ToolResult(true, "No web results found for: $query")
                else ToolResult(true, hits.mapIndexed { index, hit ->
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
            onSuccess = { page ->
                ToolResult(
                    true,
                    "SOURCE PAGE\nTitle: ${page.title}\nURL: ${page.url}\n\n${page.text}",
                )
            },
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
            "monday" to "com.monday.monday"
        )
        val packageName = aliases[name.lowercase(Locale.US)]
        if (packageName != null) {
            val launch = context.packageManager.getLaunchIntentForPackage(packageName)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (launch != null) {
                context.startActivity(launch)
                return "Opening $name."
            }
        }
        val matches = context.packageManager.getInstalledApplications(0)
            .firstOrNull { context.packageManager.getApplicationLabel(it).toString().equals(name, ignoreCase = true) }
        val launch = matches?.packageName?.let(context.packageManager::getLaunchIntentForPackage)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return if (launch != null) {
            context.startActivity(launch)
            "Opening $name."
        } else "I couldn't find an installed app called $name."
    }

    private fun openNavigation(destination: String): String {
        if (destination.isBlank()) return "I need a destination."
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=${Uri.encode(destination)}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(intent); "Opening navigation to $destination." }
            .getOrElse { "I couldn't open navigation: ${it.message}" }
    }

    private fun setAlarm(spec: String): String {
        val match = Regex("""(\d{1,2})(?::(\d{2}))?\s*(am|pm)?""", RegexOption.IGNORE_CASE).find(spec)
            ?: return "Tell me a time like 'set alarm for 7:30 AM'."
        var hour = match.groupValues[1].toInt()
        val minute = match.groupValues[2].ifBlank { "0" }.toInt()
        when (match.groupValues[3].lowercase()) {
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
        return runCatching { context.startActivity(intent); "Alarm ready." }
            .getOrElse { "I couldn't open the alarm screen: ${it.message}" }
    }

    private fun textResult(text: String): ToolResult = ToolResult(!text.startsWith("I couldn't"), text)

    private fun accessibilityNeeded() = "Enable CASPER Device Control in Android Accessibility settings first."
}
