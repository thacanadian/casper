package com.casper.ai.memory

import com.casper.ai.mind.FactExtractor

/**
 * Lightweight continuity over the existing message log. No new conversation database is needed:
 * CASPER simply carries a bounded slice of the recent back-and-forth into the next reasoning call,
 * including after an app process restart. Credential-like legacy messages are never injected.
 */
fun MemoryStore.recentConversationContext(
    withinHours: Int = 6,
    limit: Int = 10,
    excludeExactLastUser: String? = null,
): String {
    val since = System.currentTimeMillis() - withinHours.coerceIn(1, 72) * 60L * 60L * 1000L
    val rows = mutableListOf<Pair<String, String>>()
    readableDatabase.rawQuery(
        "SELECT role, content FROM messages WHERE created_at >= ? ORDER BY created_at DESC LIMIT ?",
        arrayOf(since.toString(), limit.coerceIn(2, 24).toString()),
    ).use { c ->
        while (c.moveToNext()) {
            val role = c.getString(0)
            val content = c.getString(1)
            if (!isSensitiveHistoryRecord(content)) rows += role to content
        }
    }
    if (rows.isEmpty()) return ""
    val ordered = rows.asReversed().toMutableList()
    if (!excludeExactLastUser.isNullOrBlank()) {
        val last = ordered.lastOrNull()
        if (last?.first == "user" && last.second.trim() == excludeExactLastUser.trim()) ordered.removeAt(ordered.lastIndex)
    }
    if (ordered.isEmpty()) return ""
    return buildString {
        append("[RECENT CONVERSATION // CONTINUITY]\n")
        ordered.forEach { (role, content) ->
            append(if (role == "assistant") "CASPER: " else "USER: ")
            append(content.replace(Regex("\\s+"), " ").take(1600))
            append('\n')
        }
    }.trim()
}

/** UI/history view redacts legacy secret-looking messages without modifying the underlying DB. */
fun MemoryStore.recentConversationRows(withinHours: Int = 24, limit: Int = 40): List<ConversationRow> {
    val since = System.currentTimeMillis() - withinHours.coerceIn(1, 24 * 30) * 60L * 60L * 1000L
    val out = mutableListOf<ConversationRow>()
    readableDatabase.rawQuery(
        "SELECT id, role, content, created_at FROM messages WHERE created_at >= ? ORDER BY created_at DESC LIMIT ?",
        arrayOf(since.toString(), limit.coerceIn(1, 200).toString()),
    ).use { c ->
        while (c.moveToNext()) {
            val raw = c.getString(2)
            out += ConversationRow(
                id = c.getLong(0),
                role = c.getString(1),
                content = if (isSensitiveHistoryRecord(raw)) REDACTED_HISTORY else raw,
                createdAt = c.getLong(3),
            )
        }
    }
    return out
}

fun MemoryStore.conversationHealth(): ConversationHealth {
    val now = System.currentTimeMillis()
    val dayAgo = now - 24L * 60L * 60L * 1000L
    var total = 0
    var recent = 0
    readableDatabase.rawQuery("SELECT COUNT(*) FROM messages", emptyArray()).use { c -> if (c.moveToFirst()) total = c.getInt(0) }
    readableDatabase.rawQuery("SELECT COUNT(*) FROM messages WHERE created_at >= ?", arrayOf(dayAgo.toString())).use { c -> if (c.moveToFirst()) recent = c.getInt(0) }
    return ConversationHealth(totalMessages = total, messagesLast24h = recent)
}

private fun isSensitiveHistoryRecord(content: String): Boolean =
    content.startsWith("[SENSITIVE INPUT REDACTED", ignoreCase = true) || FactExtractor.looksSensitive(content)

private const val REDACTED_HISTORY = "[SENSITIVE MESSAGE REDACTED]"

data class ConversationRow(val id: Long, val role: String, val content: String, val createdAt: Long)
data class ConversationHealth(val totalMessages: Int, val messagesLast24h: Int)
