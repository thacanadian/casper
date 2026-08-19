package com.casper.ai.memory

import java.util.Locale
import kotlin.math.max

/**
 * Lightweight local retrieval without a second model. This gives v0.5 much better
 * context selection immediately, while leaving room for an embedding index later.
 */
fun MemoryStore.buildRelevantContext(query: String, limit: Int = 14): String {
    val now = System.currentTimeMillis()
    val queryTerms = tokenize(query)
    val candidates = recentMemories(180)
    val ranked = candidates.map { row ->
        val terms = tokenize(row.content)
        val overlap = queryTerms.count { it in terms }
        val exactPhraseBoost = if (query.length >= 5 && row.content.contains(query, ignoreCase = true)) 5.0 else 0.0
        val permanentBoost = if (row.category == "permanent") 2.8 else 0.0
        val ageDays = ((now - row.createdAt).coerceAtLeast(0L) / DAY_MS.toDouble())
        val recencyBoost = max(0.0, 2.0 - ageDays / 7.0)
        val sourceBoost = if (row.source == "explicit") 1.5 else 0.0
        val lexical = overlap * 2.4
        row to (lexical + exactPhraseBoost + permanentBoost + recencyBoost + sourceBoost)
    }.sortedWith(
        compareByDescending<Pair<MemoryRow, Double>> { it.second }
            .thenByDescending { it.first.createdAt }
    )

    val chosen = ranked
        .filter { (_, score) -> score > 0.8 || queryTerms.isEmpty() }
        .take(limit.coerceIn(4, 30))
        .map { it.first }
        .ifEmpty { candidates.take(minOf(limit, 6)) }

    val lines = mutableListOf<String>()
    chosen.forEach { row -> lines += "[${row.category}:${row.source}] ${row.content}" }

    val missions = listMissions("active", 8)
    if (missions.isNotEmpty()) {
        lines += "[mission-control] Active durable objectives:"
        missions.forEach { mission ->
            lines += buildString {
                append("[mission:${mission.id}:P${mission.priority}] ${mission.title} — ${mission.objective}")
                mission.lastResult?.takeIf(String::isNotBlank)?.let { append(" · last result: $it") }
            }
        }
    }
    return lines.joinToString("\n")
}

private fun tokenize(value: String): Set<String> = value
    .lowercase(Locale.US)
    .split(Regex("[^a-z0-9@._+-]+"))
    .asSequence()
    .map(String::trim)
    .filter { it.length >= 3 && it !in STOP_WORDS }
    .take(80)
    .toSet()

private const val DAY_MS = 24L * 60L * 60L * 1000L
private val STOP_WORDS = setOf(
    "the", "and", "for", "that", "this", "with", "from", "have", "you", "your", "but", "not",
    "what", "when", "where", "who", "why", "how", "can", "could", "would", "should", "just",
    "into", "about", "then", "than", "they", "them", "are", "was", "were", "been", "being",
)
