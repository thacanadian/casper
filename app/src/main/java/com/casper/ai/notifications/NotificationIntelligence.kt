package com.casper.ai.notifications

import android.app.Notification
import com.casper.ai.memory.NotificationRow
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/**
 * Fast, deterministic notification triage that runs without sending notification
 * content to any cloud model. The local CASPER brain can reason over the digest later.
 */
object NotificationIntelligence {
    data class Classification(
        val priority: String,
        val score: Int,
        val reason: String,
    )

    fun classify(notification: Notification, packageName: String, title: String?, body: String?): Classification {
        val text = "${title.orEmpty()} ${body.orEmpty()}".lowercase(Locale.US)
        var score = 20
        val reasons = mutableListOf<String>()

        when (notification.category) {
            Notification.CATEGORY_CALL, Notification.CATEGORY_ALARM -> {
                score += 60
                reasons += "call/alarm"
            }
            Notification.CATEGORY_REMINDER, Notification.CATEGORY_EVENT -> {
                score += 35
                reasons += "reminder/event"
            }
            Notification.CATEGORY_MESSAGE, Notification.CATEGORY_EMAIL -> {
                score += 15
                reasons += "message"
            }
            Notification.CATEGORY_ERROR -> {
                score += 35
                reasons += "error"
            }
            Notification.CATEGORY_PROMO, Notification.CATEGORY_RECOMMENDATION, Notification.CATEGORY_SOCIAL -> {
                score -= 18
                reasons += "promotional/social"
            }
        }

        val urgentTerms = listOf(
            "urgent", "asap", "emergency", "immediately", "fraud", "suspicious activity",
            "account locked", "security alert", "declined", "payment failed", "past due",
            "overdue", "interview", "cancelled", "canceled", "rescheduled", "starts in 10",
            "starts in 5", "action required", "failed to", "delivery issue"
        )
        val importantTerms = listOf(
            "meeting", "appointment", "due today", "deadline", "offer", "application",
            "reply", "missed call", "voicemail", "invoice", "receipt", "booking", "reservation"
        )
        urgentTerms.firstOrNull(text::contains)?.let {
            score += 45
            reasons += "keyword:$it"
        }
        importantTerms.firstOrNull(text::contains)?.let {
            score += 20
            reasons += "keyword:$it"
        }

        if (notification.flags and Notification.FLAG_ONGOING_EVENT != 0) {
            score -= 15
            reasons += "ongoing"
        }
        if (notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) {
            score -= 18
            reasons += "group-summary"
        }
        if (title.isNullOrBlank() && body.isNullOrBlank()) score -= 30

        // These are infrastructure/system packages whose continuous notices are rarely urgent.
        if (packageName in LOW_SIGNAL_PACKAGES) {
            score -= 15
            reasons += "low-signal-app"
        }

        val clamped = score.coerceIn(0, 100)
        val priority = when {
            clamped >= 80 -> "urgent"
            clamped >= 55 -> "high"
            clamped >= 25 -> "normal"
            else -> "low"
        }
        return Classification(priority, clamped, reasons.joinToString(",").ifBlank { "baseline" })
    }

    fun digest(rows: List<NotificationRow>, limit: Int = 20): String {
        if (rows.isEmpty()) return "No captured notifications in that window."
        val ranked = rows.sortedWith(
            compareByDescending<NotificationRow> { priorityRank(it.priority) }
                .thenByDescending { it.postedAt }
        ).take(limit.coerceIn(1, 60))

        val urgent = ranked.count { it.priority == "urgent" }
        val high = ranked.count { it.priority == "high" }
        return buildString {
            append("Notification digest: ${rows.size} captured")
            if (urgent + high > 0) append(" · $urgent urgent · $high high")
            append("\n\n")
            ranked.forEachIndexed { index, row ->
                append(format(row, index + 1))
                if (index != ranked.lastIndex) append("\n\n")
            }
        }
    }

    fun format(row: NotificationRow, index: Int? = null): String = buildString {
        val label = row.appLabel?.takeIf { it.isNotBlank() } ?: row.packageName
        append("[${row.priority.uppercase(Locale.US)}")
        if (index != null) append(" $index")
        append("] $label")
        append(" · CASPER ID ${row.id}")
        row.title?.takeIf { it.isNotBlank() }?.let { append("\n$it") }
        row.body?.takeIf { it.isNotBlank() }?.let { append("\n${it.replace(Regex("\\s+"), " ").take(420)}") }
        append("\n${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(row.postedAt))}")
        if (row.removedAt != null) append(" · no longer active")
    }

    fun priorityRank(priority: String): Int = when (priority.lowercase(Locale.US)) {
        "urgent" -> 4
        "high" -> 3
        "normal" -> 2
        else -> 1
    }

    private val LOW_SIGNAL_PACKAGES = setOf(
        "android",
        "com.android.systemui",
        "com.google.android.gms",
        "com.google.android.googlequicksearchbox",
    )
}
