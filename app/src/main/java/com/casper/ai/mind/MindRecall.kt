package com.casper.ai.mind

import java.util.Locale

/**
 * Specific questions use MindStore's relevance scorer. Broad identity/recall questions are a
 * separate intent: the useful answer is a compact profile, not only facts sharing query tokens.
 */
fun MindStore.buildBroadRecallContext(query: String, limit: Int = 24): String {
    val lower = query.lowercase(Locale.US).replace(Regex("\\s+"), " ").trim()
    if (BROAD_RECALL_TRIGGERS.none { it in lower }) return ""

    val facts = currentFacts(limit.coerceIn(8, 40), includeSensitive = false)
    val entities = entities(limit = 12)
    if (facts.isEmpty() && entities.isEmpty()) return ""

    return buildString {
        append("[CASPER MIND // BROAD PERSONAL RECALL]\n")
        facts.distinctBy { "${it.subject}|${it.predicate}" }.forEach { fact ->
            append("[${fact.subject}.${fact.predicate}] ${fact.value}\n")
        }
        if (entities.isNotEmpty()) {
            append("[KNOWN ENTITIES]\n")
            entities.forEach { entity ->
                append("[${entity.type}] ${entity.displayName}")
                entity.summary?.takeIf(String::isNotBlank)?.let { append(" — $it") }
                append('\n')
            }
        }
        val privateCount = privateFactCount()
        if (privateCount > 0) append("[privacy] $privateCount encrypted private fact(s) exist but are intentionally omitted.\n")
    }.trim()
}

private val BROAD_RECALL_TRIGGERS = setOf(
    "what do you know about me",
    "what do you remember about me",
    "tell me what you know about me",
    "tell me what you remember about me",
    "who am i",
    "summarize me",
    "my profile",
    "show me what you know",
    "show what you remember",
)
