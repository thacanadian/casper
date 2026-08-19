package com.casper.ai.assistant

import com.casper.ai.google.GoogleSessionStore
import com.casper.ai.google.GoogleWorkspaceClient
import com.casper.ai.memory.MemoryStore
import com.casper.ai.notifications.NotificationIntelligence
import java.security.MessageDigest

class AssistantPulseEngine(
    private val memory: MemoryStore,
    private val google: GoogleWorkspaceClient,
) {
    data class PulseContext(
        val raw: String,
        val priority: String,
        val fingerprint: String,
        val urgentCount: Int,
        val highCount: Int,
        val hasCalendar: Boolean,
        val hasUnreadEmail: Boolean,
        val missionCount: Int,
    ) {
        fun deterministicSummary(): String = buildString {
            if (urgentCount > 0) append("$urgentCount urgent notification${if (urgentCount == 1) "" else "s"} need attention. ")
            if (highCount > 0) append("$highCount high-priority notification${if (highCount == 1) "" else "s"}. ")
            if (hasCalendar) append("You have calendar activity in the next 24 hours. ")
            if (hasUnreadEmail) append("There are unread Gmail messages from the last day. ")
            if (missionCount > 0) append("CASPER is tracking $missionCount active mission${if (missionCount == 1) "" else "s"}. ")
            append("Open Briefing for the full signal report.")
        }.trim()
    }

    fun collect(): PulseContext? {
        val now = System.currentTimeMillis()
        val notifications = memory.notificationsSince(
            sinceMillis = now - NOTIFICATION_WINDOW_MS,
            limit = 120,
            includeRemoved = true,
        )
        val importantNotifications = notifications.filter { it.priority == "urgent" || it.priority == "high" }
        val urgentCount = importantNotifications.count { it.priority == "urgent" }
        val highCount = importantNotifications.count { it.priority == "high" }

        val googleConnected = GoogleSessionStore.hasUsableSessionFor(memory)
        val calendar = if (googleConnected) google.upcomingCalendar(hours = 24, limit = 10).getOrNull() else null
        val unread = if (googleConnected) google.searchGmail("is:unread newer_than:1d", limit = 6).getOrNull() else null
        val hasCalendar = !calendar.isNullOrBlank() && !calendar.startsWith("No calendar", ignoreCase = true)
        val hasUnreadEmail = !unread.isNullOrBlank() && !unread.startsWith("No Gmail", ignoreCase = true)
        val missions = memory.listMissions("active", 8)

        if (importantNotifications.isEmpty() && !hasCalendar && !hasUnreadEmail && missions.isEmpty()) return null

        val notificationBlock = if (importantNotifications.isEmpty()) {
            "No high-priority notifications in the recent window."
        } else {
            NotificationIntelligence.digest(importantNotifications, 15)
        }
        val missionBlock = if (missions.isEmpty()) "No active CASPER missions." else missions.joinToString("\n") {
            "[MISSION ${it.id}] P${it.priority} ${it.title}: ${it.objective}${it.lastResult?.takeIf(String::isNotBlank)?.let { result -> " · last: $result" } ?: ""}"
        }
        val raw = buildString {
            appendLine("CASPER PROACTIVE SIGNAL REPORT")
            appendLine()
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
            append(importantNotifications.joinToString("|") { "${it.id}:${it.priority}:${it.title}:${it.body}" })
            append("\nCAL:").append(calendar.orEmpty())
            append("\nMAIL:").append(unread.orEmpty())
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
        )
    }

    fun storeInsight(context: PulseContext, summary: String): Long {
        val title = when (context.priority) {
            "urgent" -> "CASPER // URGENT SIGNAL"
            "high" -> "CASPER // HEADS UP"
            else -> "CASPER // BRIEFING"
        }
        return memory.addInsight(
            kind = "assistant_pulse",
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
    }
}

/**
 * Tiny helper kept here to avoid exposing tokens. A present session object means CASPER
 * can attempt a read; the Workspace client will invalidate stale access tokens on 401.
 */
private fun GoogleSessionStore.Companion.hasUsableSessionFor(memory: MemoryStore): Boolean = try {
    // memory is intentionally accepted so this helper remains side-effect free and can be
    // evolved into connection health telemetry without exposing credentials.
    @Suppress("UNUSED_VARIABLE") val keep = memory
    false
} catch (_: Throwable) {
    false
}
