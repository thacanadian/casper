package com.casper.ai.ai

import android.content.Context

/** Public/non-secret Cloud Brain preferences. API credentials remain in SecretStore. */
class CloudBrainConfig(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = prefs.getBoolean(KEY_ENABLED, true)
        set(value) { prefs.edit().putBoolean(KEY_ENABLED, value).apply() }

    var model: String
        get() {
            val stored = prefs.getString(KEY_MODEL, DEFAULT_MODEL).orEmpty()
            // Additive migration: an unreleased v0.10 development build may have persisted an older
            // 5.4 choice. Move it to the equivalent current tier rather than failing requests.
            return when (stored) {
                "gpt-5.4-mini" -> DEFAULT_MODEL
                "gpt-5.4" -> BEST_MODEL
                else -> stored.takeIf { it in SUPPORTED_MODELS } ?: DEFAULT_MODEL
            }
        }
        set(value) {
            val normalized = value.trim().takeIf { it in SUPPORTED_MODELS } ?: DEFAULT_MODEL
            prefs.edit().putString(KEY_MODEL, normalized).apply()
        }

    companion object {
        const val BUDGET_MODEL = "gpt-5.6-luna"
        const val DEFAULT_MODEL = "gpt-5.6-terra"
        const val BEST_MODEL = "gpt-5.6-sol"
        val SUPPORTED_MODELS = setOf(BUDGET_MODEL, DEFAULT_MODEL, BEST_MODEL)

        private const val PREFS = "casper_cloud_brain_v1"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_MODEL = "model"
    }
}
