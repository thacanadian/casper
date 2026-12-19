package com.casper.ai.providers

import java.net.URI

data class CloudMessage(val origin: String, val mode: String, val text: String, val generation: Long)

fun cloudOrigin(value: String): String {
    val origin = URI(value.trim().trimEnd('/'))
    require(origin.scheme == "https" && !origin.host.isNullOrBlank() && origin.rawUserInfo == null &&
        origin.rawQuery == null && origin.rawFragment == null && origin.rawPath.isNullOrEmpty() && origin.port == -1) {
        "Enter the HTTPS production origin without a path, port or credentials."
    }
    return "https://" + origin.host.lowercase()
}

/** An intervening chat turn, settings change, timeout or process restart invalidates the draft. */
class CloudApproval(private val elapsed: () -> Long) {
    private var pending: CloudMessage? = null
    private var expiresAt = 0L

    @Synchronized fun discard(): Boolean {
        val hadDraft = pending != null
        pending = null
        return hadDraft
    }

    @Synchronized fun stage(origin: String, text: String, generation: Long): CloudMessage {
        val isPlan = text.startsWith("plan:", ignoreCase = true)
        val prompt = if (isPlan) text.substringAfter(':').trim() else text
        require(prompt.isNotBlank() && prompt.length <= 4000) { "Enter between 1 and 4000 characters." }
        return CloudMessage(cloudOrigin(origin), if (isPlan) "plan" else "reason", prompt, generation).also {
            pending = it
            expiresAt = elapsed() + 120_000
        }
    }

    @Synchronized fun take(origin: String, generation: Long): CloudMessage? {
        val draft = pending
        pending = null
        return draft?.takeIf { it.origin == origin && it.generation == generation && elapsed() < expiresAt }
    }
}
