package com.casper.ai.mind

import java.util.Locale

data class ExtractedFact(
    val subject: String,
    val predicate: String,
    val value: String,
    val confidence: Double,
    val entityType: String? = null,
)

/**
 * Conservative, deterministic personal-fact extraction.
 *
 * This deliberately handles only statements CASPER can identify with high confidence. The local
 * LLM may reason over many more things, but automatic long-term memory should prefer missing a
 * fact over silently inventing one. Explicit Memory/Mind UI controls remain available for facts
 * that do not match these patterns.
 */
object FactExtractor {
    private val patterns = listOf(
        Pattern(Regex("(?i)\\bmy name is\\s+([^,.!?]{1,80})"), "name", 0.99, "person"),
        Pattern(Regex("(?i)\\bcall me\\s+([^,.!?]{1,80})"), "preferred_name", 0.98, "person"),
        Pattern(Regex("(?i)\\bi(?:'m| am)\\s+(\\d{1,3})\\s*(?:years old|yo)\\b"), "age", 0.98, null),
        Pattern(Regex("(?i)\\bi live in\\s+([^,.!?]{2,100})"), "home_location", 0.97, "location"),
        Pattern(Regex("(?i)\\bi(?:'m| am) based in\\s+([^,.!?]{2,100})"), "home_location", 0.94, "location"),
        Pattern(Regex("(?i)\\bi work at\\s+([^,.!?]{2,100})"), "employer", 0.96, "organization"),
        Pattern(Regex("(?i)\\bi work for\\s+([^,.!?]{2,100})"), "employer", 0.94, "organization"),
        Pattern(Regex("(?i)\\bmy phone is\\s+([^,.!?]{2,100})"), "phone", 0.96, "device"),
        Pattern(Regex("(?i)\\bmy (?:car|vehicle) is\\s+([^,.!?]{2,120})"), "vehicle", 0.96, "vehicle"),
        Pattern(Regex("(?i)\\bmy girlfriend(?:'s)? name is\\s+([^,.!?]{1,80})"), "girlfriend_name", 0.98, "person"),
        Pattern(Regex("(?i)\\bmy boyfriend(?:'s)? name is\\s+([^,.!?]{1,80})"), "boyfriend_name", 0.98, "person"),
        Pattern(Regex("(?i)\\bmy wife(?:'s)? name is\\s+([^,.!?]{1,80})"), "wife_name", 0.98, "person"),
        Pattern(Regex("(?i)\\bmy husband(?:'s)? name is\\s+([^,.!?]{1,80})"), "husband_name", 0.98, "person"),
        Pattern(Regex("(?i)\\bmy favorite ([a-z][a-z0-9 _-]{1,40}) is\\s+([^.!?]{1,140})"), null, 0.94, null),
        Pattern(Regex("(?i)\\bi(?:'m| am) working on\\s+([^.!?]{2,140})"), "active_project", 0.86, "project"),
        Pattern(Regex("(?i)\\bmy current project is\\s+([^.!?]{2,140})"), "active_project", 0.95, "project"),

        // v0.9 routine layer. Only explicit "usually/typically" statements are promoted to
        // durable routine facts; one-off plans stay in ordinary/temporary memory instead.
        Pattern(Regex("(?i)\\bi (?:usually|typically) wake up (?:at|around)\\s+([^,.!?]{1,40})"), "usual_wake_time", 0.95, null),
        Pattern(Regex("(?i)\\bi (?:usually|typically) (?:go to bed|fall asleep) (?:at|around)\\s+([^,.!?]{1,40})"), "usual_bed_time", 0.94, null),
        Pattern(Regex("(?i)\\bi (?:usually|typically) (?:start work|go to work|work) (?:at|around)\\s+([^,.!?]{1,40})"), "usual_work_start", 0.93, null),
        Pattern(Regex("(?i)\\bi (?:usually|typically) (?:go to the gym|work out|workout) (?:at|around)\\s+([^,.!?]{1,40})"), "usual_gym_time", 0.92, null),
        Pattern(Regex("(?i)\\bmy usual (?:wake up|wake-up) time is\\s+([^,.!?]{1,40})"), "usual_wake_time", 0.97, null),
        Pattern(Regex("(?i)\\bmy usual (?:work|workday) start time is\\s+([^,.!?]{1,40})"), "usual_work_start", 0.96, null),
    )

    fun extract(text: String): List<ExtractedFact> {
        val clean = text.trim().replace(Regex("\\s+"), " ")
        if (clean.length < 4 || looksSensitive(clean) || looksLikeQuestion(clean)) return emptyList()

        val out = mutableListOf<ExtractedFact>()
        patterns.forEach { pattern ->
            pattern.regex.findAll(clean).forEach { match ->
                val predicate = pattern.predicate ?: run {
                    val slot = sanitizePredicate(match.groupValues.getOrNull(1).orEmpty())
                    if (slot.isBlank()) return@forEach
                    "favorite_$slot"
                }
                val valueIndex = if (pattern.predicate == null) 2 else 1
                val value = cleanValue(match.groupValues.getOrNull(valueIndex).orEmpty())
                if (value.isNotBlank() && value.length <= 180) {
                    out += ExtractedFact(
                        subject = "user",
                        predicate = predicate,
                        value = value,
                        confidence = pattern.confidence,
                        entityType = pattern.entityType,
                    )
                }
            }
        }
        return out.distinctBy { "${it.subject}|${it.predicate}|${it.value.lowercase(Locale.US)}" }
    }

    fun looksSensitive(text: String): Boolean {
        val lower = text.lowercase(Locale.US)
        return SENSITIVE_MARKERS.any { it in lower } ||
            Regex("(?i)\\b(?:sk-[a-z0-9_-]{12,}|gh[pousr]_[a-z0-9]{12,}|hf_[a-z0-9]{12,})\\b").containsMatchIn(text)
    }

    private fun looksLikeQuestion(text: String): Boolean {
        val lower = text.lowercase(Locale.US).trim()
        return lower.endsWith('?') || QUESTION_PREFIXES.any { lower.startsWith(it) }
    }

    private fun cleanValue(raw: String): String {
        var value = raw
            .trim()
            .trim('"', '\'', ' ', ':', ';', '-')
            .replace(Regex("\\s+"), " ")
            .removeSuffix(" right now")
            .trim()
        val boundaries = listOf(" and I ", " but I ", " while I ", " because I ")
        val cut = boundaries.map { marker -> value.indexOf(marker, ignoreCase = true) }.filter { it > 0 }.minOrNull()
        if (cut != null) value = value.take(cut).trim()
        return value
    }

    private fun sanitizePredicate(raw: String): String = raw
        .lowercase(Locale.US)
        .replace(Regex("[^a-z0-9]+"), "_")
        .trim('_')
        .take(48)

    private data class Pattern(
        val regex: Regex,
        val predicate: String?,
        val confidence: Double,
        val entityType: String?,
    )

    private val QUESTION_PREFIXES = listOf(
        "what ", "when ", "where ", "who ", "why ", "how ", "can ", "could ", "should ", "would ", "is ", "are ",
    )

    private val SENSITIVE_MARKERS = setOf(
        "password", "passcode", "pin number", "api key", "secret key", "client secret", "access token",
        "refresh token", "private key", "recovery phrase", "seed phrase", "social security", "ssn", "credit card",
        "cvv", "routing number", "bank account number",
    )
}
