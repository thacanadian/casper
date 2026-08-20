package com.casper.ai.assistant

import com.casper.ai.google.GoogleSessionStore
import com.casper.ai.google.GoogleWorkspaceClient
import com.casper.ai.memory.MemoryStore
import com.casper.ai.mind.MindStore
import com.casper.ai.notifications.NotificationIntelligence
import java.security.MessageDigest

class AssistantPulseEngine(
    private val memory: MemoryStore,
    private val google: GoogleWorkspaceClient,
    private val googleSession: GoogleSessionStore,
    private val mind: MindStore,
) {
    private val weather = WeatherClient()

    data class PulseContext(
        val raw: String,
        val priority: String,
        val fingerprint: String,
        val urgentCount: Int,
        val highCount: Int,
        val hasCalendar: Boolean,
        val hasUnreadEmail: Boolean,
        val missionCount: Int,
        val dailyBrief: Boolean,
        val weatherSummary: String?,
    ) {
        fun deterministicSummary(): String = buildString {
            if (dailyBrief) append("Daily brief. ")
            weatherSummary?.let { append("Weather: $it. ") }
            if (urgentCount > 0) append("$urgentCount urgent notification${if (urgentCount == 1) "" else "s"} need attention. ")
            if (highCount > 0) append("$highCount high-priority notification${if (highCount == 1) "" else "s"}. ")
            if (hasCalendar) append("You have calendar activity in the next 24 hours. ")
            if (hasUnreadEmail) append("There are unread Gmail messages from the last day. ")
            if (missionCount > 0) append("CASPER is tracking $missionCount active mission${if (missionCount == 1) "" else "s"}. ")
            if (!dailyBrief) append("Open Briefing for the full signal report.")
        }.trim()
    }

    fun collect(dailyBrief: Boolean = false): PulseContext? {
        val now = System.currentTimeMillis()
        val notifications = memory.notificationsSince(
            sinceMillis = now - if (dailyBrief) DAILY_NOTIFICATION_WINDOW_MS else NOTIFICATION_WINDOW_MS,
            limit = 160,
            includeRemoved = true,
        )
        val importantNotifications = notifications.filter { it.priority == "urgent" || it.priority == "high" }
        val urgentCount = importantNotifications.count { it.priority == "urgent" }
        val highCount = importantNotifications.count { it.priority == "high" }

        val googleConnected = googleSession.hasReadAccess()
        val calendar = if (googleConnected) google.upcomingCalendar(hours = 24, limit = 12).getOrNull() else null
        val unread = if (googleConnected) google.searchGmail("is:unread newer_than:1d", limit = 8).getOrNull() else null
        val hasCalendar = !calendar.isNullOrBlank() && !calendar.startsWith("No calendar", ignoreCase = true)
        val hasUnreadEmail = !unread.isNullOrBlank() && !unread.startsWith("No Gmail", ignoreCase = true)
        val missions = memory.listMissions("active", 10)

        val homeLocation = mind.currentFact("user", "home_location")?.value
        val weatherSummary = if (dailyBrief && !homeLocation.isNullOrBlank()) {
            weather.current(homeLocation).getOrNull()?.text()
        } else null

        if (!dailyBrief && importantNotifications.isEmpty() && !hasCalendar && !hasUnreadEmail && missions.isEmpty()) return null

        val notificationBlock = if (importantNotifications.isEmpty()) {
            "No high-priority notifications in the recent window."
        } else {
            NotificationIntelligence.digest(importantNotifications, 18)
        }
        val missionBlock = if (missions.isEmpty()) "No active CASPER missions." else missions.joinToString("\n") {
            "[MISSION ${it.id}] P${it.priority} ${it.title}: ${it.objective}${it.lastResult?.takeIf { result -> result.isNotBlank() }?.let { result -> " · last: $result" } ?: ""}"
        }
        val weatherBlock = when {
            !dailyBrief -> "Not requested for this pulse."
            weatherSummary != null -> weatherSummary
            homeLocation.isNullOrBlank() -> "Weather unavailable because CASPER MIND has no current home/base location."
            else -> "Weather service unavailable for ${homeLocation.take(120)}."
        }
        val raw = buildString {
            appendLine(if (dailyBrief) "CASPER DAILY BRIEF SIGNAL REPORT" else "CASPER PROACTIVE SIGNAL REPORT")
            appendLine()
            if (dailyBrief) {
                appendLine("WEATHER")
                appendLine(weatherBlock)
                appendLine()
            }
            appendLine("NOTIFICATIONS")
            appendLine(notificationBlock)
            appendLine()
            appendLine("NEXT 24H CALENDAR")
            appendLine(calendar ?: "Google Calendar unavailable/not connected.")
            appendLine()
            appendLine("UNREAD GMAIL · LAST 24H")
            appendLine(unread ?: "Gmail unavailable/not connected.")
            appendLine()
            appendLine("ACTIVE MISSIONS")
            append(missionBlock)
        }.trim()

        val priority = when {
            urgentCount > 0 -> "urgent"
            highCount > 0 || hasCalendar -> "high"
            else -> "normal"
        }
        val fingerprintMaterial = buildString {
            if (dailyBrief) append("DAILY:").append(java.time.LocalDate.now()).append('|')
            append(importantNotifications.joinToString("|") { "${it.id}:${it.priority}:${it.title}:${it.body}" })
            append("\nCAL:").append(calendar.orEmpty())
            append("\nMAIL:").append(unread.orEmpty())
            append("\nWEATHER:").append(weatherSummary.orEmpty())
            append("\nMISSIONS:").append(missions.joinToString("|") { "${it.id}:${it.status}:${it.updatedAt}:${it.lastResult.orEmpty()}" })
        }
        return PulseContext(
            raw = raw,
            priority = priority,
            fingerprint = sha256(fingerprintMaterial),
            urgentCount = urgentCount,
            highCount = highCount,
            hasCalendar = hasCalendar,
            hasUnreadEmail = hasUnreadEmail,
            missionCount = missions.size,
            dailyBrief = dailyBrief,
            weatherSummary = weatherSummary,
        )
    }

    fun storeInsight(context: PulseContext, summary: String): Long {
        val title = when {
            context.dailyBrief -> "CASPER // DAILY BRIEF"
            context.priority == "urgent" -> "CASPER // URGENT SIGNAL"
            context.priority == "high" -> "CASPER // HEADS UP"
            else -> "CASPER // BRIEFING"
        }
        return memory.addInsight(
            kind = if (context.dailyBrief) "assistant_daily_brief" else "assistant_pulse",
            title = title,
            body = summary.trim(),
            priority = context.priority,
            fingerprint = context.fingerprint,
        )
    }

    private fun sha256(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val NOTIFICATION_WINDOW_MS = 2L * 60L * 60L * 1000L
        private const val DAILY_NOTIFICATION_WINDOW_MS = 16L * 60L * 60L * 1000L
    }
}
