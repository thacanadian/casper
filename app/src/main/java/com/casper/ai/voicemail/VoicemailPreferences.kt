package com.casper.ai.voicemail

import android.content.Context

/**
 * User-controlled voicemail privacy/safety settings.
 *
 * This preference file is additive. It does not touch CASPER's existing settings, tokens,
 * memory database, OAuth state, or Android Keystore aliases.
 */
class VoicemailPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = prefs.getBoolean(KEY_ENABLED, true)
        set(value) { prefs.edit().putBoolean(KEY_ENABLED, value).apply() }

    /**
     * When enabled, CASPER may send voicemail audio to the configured OpenAI transcription
     * endpoint only when Android grants direct access to the voicemail media.
     */
    var allowCloudTranscription: Boolean
        get() = prefs.getBoolean(KEY_CLOUD_TRANSCRIPTION, false)
        set(value) { prefs.edit().putBoolean(KEY_CLOUD_TRANSCRIPTION, value).apply() }

    var protectKnownContacts: Boolean
        get() = prefs.getBoolean(KEY_PROTECT_CONTACTS, true)
        set(value) { prefs.edit().putBoolean(KEY_PROTECT_CONTACTS, value).apply() }

    var protectMissingTranscript: Boolean
        get() = prefs.getBoolean(KEY_PROTECT_MISSING_TRANSCRIPT, true)
        set(value) { prefs.edit().putBoolean(KEY_PROTECT_MISSING_TRANSCRIPT, value).apply() }

    companion object {
        private const val PREFS = "casper_voicemail_intelligence_v1"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_CLOUD_TRANSCRIPTION = "allow_cloud_transcription"
        private const val KEY_PROTECT_CONTACTS = "protect_known_contacts"
        private const val KEY_PROTECT_MISSING_TRANSCRIPT = "protect_missing_transcript"
    }
}
