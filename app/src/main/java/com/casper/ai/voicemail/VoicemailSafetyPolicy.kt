package com.casper.ai.voicemail

import java.util.Locale

/**
 * Hard safety gate underneath the model.
 *
 * The conversational brain may recommend that a voicemail is junk, but CASPER will only
 * auto-trash through its dedicated voicemail tools when this deterministic gate also agrees.
 * This deliberately favors false negatives over deleting a useful voicemail.
 */
object VoicemailSafetyPolicy {
    data class TrashDecision(
        val allowed: Boolean,
        val reason: String,
    )

    fun evaluate(
        contactName: String?,
        transcript: String?,
        protectKnownContacts: Boolean = true,
        protectMissingTranscript: Boolean = true,
    ): TrashDecision {
        if (protectKnownContacts && !contactName.isNullOrBlank()) {
            return TrashDecision(false, "known contact protected")
        }

        val text = transcript.orEmpty()
            .lowercase(Locale.US)
            .replace(Regex("\\s+"), " ")
            .trim()

        if (text.isBlank()) {
            return TrashDecision(
                allowed = !protectMissingTranscript,
                reason = if (protectMissingTranscript) "no reliable transcript; protected" else "blank transcript protection disabled",
            )
        }

        PROTECT_TERMS.firstOrNull(text::contains)?.let {
            return TrashDecision(false, "important/sensitive term detected: $it")
        }

        JUNK_TERMS.firstOrNull(text::contains)?.let {
            return TrashDecision(true, "high-confidence junk marker: $it")
        }

        if (Regex("""\\bpress (?:one|1)\\b""").containsMatchIn(text) &&
            listOf("offer", "promotion", "sales", "warranty", "loan", "benefits").any(text::contains)
        ) {
            return TrashDecision(true, "automated sales call pattern")
        }

        return TrashDecision(false, "not obvious enough to auto-trash")
    }

    private val PROTECT_TERMS = listOf(
        "appointment",
        "interview",
        "job",
        "application",
        "offer letter",
        "client",
        "customer",
        "meeting",
        "reservation",
        "flight",
        "doctor",
        "hospital",
        "medical",
        "pharmacy",
        "prescription",
        "claim",
        "bank",
        "fraud",
        "security",
        "verification",
        "attorney",
        "lawyer",
        "court",
        "school",
        "emergency",
        "urgent",
        "call me back",
        "return my call",
        "family",
        "payment due",
        "invoice",
        "delivery",
        "package",
    )

    private val JUNK_TERMS = listOf(
        "extended vehicle warranty",
        "vehicle warranty has expired",
        "google business listing",
        "google listing",
        "tax relief program",
        "student loan forgiveness",
        "pre-approved loan",
        "preapproved loan",
        "lower your credit card interest rate",
        "medicare benefits you may qualify for",
        "solar consultation",
        "home warranty",
        "free vacation",
        "you have been selected for a special offer",
        "promotional offer",
        "marketing call",
        "automated sales call",
        "business listing verification service",
    )
}
