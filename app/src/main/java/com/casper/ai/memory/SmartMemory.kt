package com.casper.ai.memory

import java.util.Locale

/**
 * v0.8 conversational-memory gate. The old MemoryStore.autoRemember implementation remains for
 * compatibility, but runtime uses this stricter path so "confirm", navigation commands, tiny
 * fragments and ordinary questions do not pollute the 14-day recall pool.
 */
fun MemoryStore.smartAutoRemember(text: String): SmartRememberResult {
    val clean = text.trim().replace(Regex("\\s+"), " ")
    val lower = clean.lowercase(Locale.US)
    if (clean.isBlank()) return SmartRememberResult(false, "blank")

    if (lower.startsWith("forget ") || lower.startsWith("delete that memory")) {
        val needle = clean.substringAfter(' ', "").trim()
        if (needle.isNotBlank()) forgetMatching(needle)
        return SmartRememberResult(false, "forget-command")
    }

    val explicitPermanent = lower.contains("remember this") || lower.contains("never forget") || lower.startsWith("remember permanently ")
    if (!explicitPermanent) {
        if (clean.length < 12) return SmartRememberResult(false, "too-short")
        if (lower in CONTROL_PHRASES) return SmartRememberResult(false, "control-phrase")
        if (lower.endsWith('?') || QUESTION_PREFIXES.any(lower::startsWith)) return SmartRememberResult(false, "question")
        if (COMMAND_PREFIXES.any(lower::startsWith)) return SmartRememberResult(false, "command")
    }

    val duplicate = searchMemories(clean, 1).any { it.content.equals(clean, ignoreCase = true) }
    if (duplicate) return SmartRememberResult(false, "duplicate")

    val permanent = explicitPermanent
    addMemory(
        content = clean,
        category = if (permanent) "permanent" else "temporary",
        source = if (permanent) "explicit" else "conversation-smart",
        expiresAt = if (permanent) null else System.currentTimeMillis() + FOURTEEN_DAYS_MS,
    )
    return SmartRememberResult(true, if (permanent) "permanent" else "temporary")
}

data class SmartRememberResult(val stored: Boolean, val reason: String)

private const val FOURTEEN_DAYS_MS = 14L * 24L * 60L * 60L * 1000L

private val CONTROL_PHRASES = setOf(
    "confirm", "confirmed", "yes", "no", "cancel", "never mind", "nevermind", "thanks", "thank you",
    "go back", "back", "go home", "home", "stop", "continue", "do it", "done", "okay", "ok",
)

private val QUESTION_PREFIXES = listOf(
    "what ", "when ", "where ", "who ", "why ", "how ", "can ", "could ", "would ", "should ", "is ", "are ", "do ", "does ",
)

private val COMMAND_PREFIXES = listOf(
    "open ", "tap ", "click ", "scroll ", "type ", "dial ", "navigate ", "set alarm ", "search web ", "read http",
    "search gmail ", "search drive ", "find contact ", "show notifications", "show missions", "brief me",
)
