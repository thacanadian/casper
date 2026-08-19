package com.casper.ai.memory

import com.casper.ai.mind.FactExtractor
import java.util.Locale
import kotlin.math.ln
import kotlin.math.max

/**
 * Hybrid local retrieval that stays deterministic and battery-light.
 *
 * v0.8 improves the old overlap-only scorer with normalized stems, corpus rarity weighting,
 * phrase/prefix matches, permanence/explicit-memory boosts, recency decay, and duplicate
 * suppression. It intentionally does not require a second embedding model to make ordinary CASPER
 * conversations more context-aware on the phone.
 */
fun MemoryStore.buildRelevantContext(query: String, limit: Int = 14): String {
    val now = System.currentTimeMillis()
    val queryTerms = tokenize(query)
    val candidates = recentMemories(260)
        .filterNot { it.category.equals("sensitive", ignoreCase = true) }
        .filterNot { FactExtractor.looksSensitive(it.content) }
        .distinctBy { normalizeForDedup(it.content) }

    val documentFrequency = mutableMapOf<String, Int>()
    val candidateTerms = candidates.associateWith { row ->
        tokenize(row.content).also { terms -> terms.forEach { term -> documentFrequency[term] = (documentFrequency[term] ?: 0) + 1 } }
    }
    val corpusSize = max(1, candidates.size)

    val ranked = candidates.map { row ->
        val terms = candidateTerms[row].orEmpty()
        val overlapScore = queryTerms.sumOf { queryTerm ->
            val best = terms.maxOfOrNull { memoryTerm -> lexicalSimilarity(queryTerm, memoryTerm) } ?: 0.0
            val df = documentFrequency[queryTerm] ?: 0
            val rarity = ln((corpusSize + 1.0) / (df + 1.0)) + 1.0
            best * rarity * 2.4
        }
        val normalizedQuery = normalizeForDedup(query)
        val normalizedMemory = normalizeForDedup(row.content)
        val phraseBoost = when {
            normalizedQuery.length >= 5 && normalizedMemory.contains(normalizedQuery) -> 6.0
            queryTerms.size >= 2 && queryTerms.all { q -> terms.any { lexicalSimilarity(q, it) >= 0.82 } } -> 2.2
            else -> 0.0
        }
        val permanentBoost = when (row.category.lowercase(Locale.US)) {
            "permanent" -> 3.2
            "working" -> 2.0
            else -> 0.0
        }
        val explicitBoost = if (row.source == "explicit") 2.1 else 0.0
        val ageDays = ((now - row.createdAt).coerceAtLeast(0L) / DAY_MS.toDouble())
        val recencyBoost = max(0.0, 2.2 - ageDays / 5.5)
        row to (overlapScore + phraseBoost + permanentBoost + explicitBoost + recencyBoost)
    }.sortedWith(
        compareByDescending<Pair<MemoryRow, Double>> { it.second }
            .thenByDescending { it.first.createdAt }
    )

    val chosen = ranked
        .filter { (_, score) -> score > 1.15 || queryTerms.isEmpty() }
        .take(limit.coerceIn(4, 30))
        .map { it.first }
        .ifEmpty { candidates.take(minOf(limit, 6)) }

    val lines = mutableListOf<String>()
    chosen.forEach { row -> lines += "[memory:${row.category}:${row.source}] ${row.content}" }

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

private fun lexicalSimilarity(a: String, b: String): Double {
    if (a == b) return 1.0
    if (a.length >= 4 && b.length >= 4 && (a.startsWith(b) || b.startsWith(a))) return 0.86
    if (a.length >= 5 && b.length >= 5 && a.take(4) == b.take(4)) return 0.66
    return 0.0
}

private fun tokenize(value: String): Set<String> = value
    .lowercase(Locale.US)
    .split(Regex("[^a-z0-9@._+-]+"))
    .asSequence()
    .map(::stem)
    .filter { it.length >= 3 && it !in STOP_WORDS }
    .take(100)
    .toSet()

private fun stem(raw: String): String {
    var value = raw.trim()
    if (value.length > 6 && value.endsWith("ing")) value = value.dropLast(3)
    if (value.length > 5 && value.endsWith("ed")) value = value.dropLast(2)
    if (value.length > 4 && value.endsWith("es")) value = value.dropLast(2)
    if (value.length > 4 && value.endsWith("s")) value = value.dropLast(1)
    return value
}

private fun normalizeForDedup(value: String): String = value
    .lowercase(Locale.US)
    .replace(Regex("[^a-z0-9]+"), " ")
    .trim()
    .replace(Regex("\\s+"), " ")

private const val DAY_MS = 24L * 60L * 60L * 1000L
private val STOP_WORDS = setOf(
    "the", "and", "for", "that", "this", "with", "from", "have", "you", "your", "but", "not",
    "what", "when", "where", "who", "why", "how", "can", "could", "would", "should", "just",
    "into", "about", "then", "than", "they", "them", "are", "was", "were", "been", "being",
)
