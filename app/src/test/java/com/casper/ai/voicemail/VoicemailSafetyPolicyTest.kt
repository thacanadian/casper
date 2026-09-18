package com.casper.ai.voicemail

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoicemailSafetyPolicyTest {
    @Test
    fun protectsKnownContactsEvenWhenSpamWordsAppear() {
        val decision = VoicemailSafetyPolicy.evaluate(
            contactName = "Mom",
            transcript = "This is an automated sales call about your extended vehicle warranty.",
        )
        assertFalse(decision.allowed)
    }

    @Test
    fun protectsMissingTranscript() {
        val decision = VoicemailSafetyPolicy.evaluate(
            contactName = null,
            transcript = null,
        )
        assertFalse(decision.allowed)
    }

    @Test
    fun protectsImportantAppointmentMessage() {
        val decision = VoicemailSafetyPolicy.evaluate(
            contactName = null,
            transcript = "Hi, this is the clinic calling about your appointment tomorrow at 2 PM.",
        )
        assertFalse(decision.allowed)
    }

    @Test
    fun allowsHighConfidenceWarrantySpam() {
        val decision = VoicemailSafetyPolicy.evaluate(
            contactName = null,
            transcript = "This is an automated sales call. Your extended vehicle warranty is about to expire.",
        )
        assertTrue(decision.allowed)
    }

    @Test
    fun keepsAmbiguousUnknownHumanMessage() {
        val decision = VoicemailSafetyPolicy.evaluate(
            contactName = null,
            transcript = "Hey, I was trying to reach you. Give me a call when you get a chance.",
        )
        assertFalse(decision.allowed)
    }
}
