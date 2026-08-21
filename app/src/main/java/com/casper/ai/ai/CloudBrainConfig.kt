package com.casper.ai.ai

import android.content.Context

/** Public/non-secret Cloud Brain preferences. API credentials remain in SecretStore. */
class CloudBrainConfig(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = prefs.getBoolean(KEY_ENABLED, true)
        set(value) { prefs.edit().putBoolean(KEY_ENABLED, value).apply() }

    var model: String
        get() = prefs.getString(KEY_MODEL, DEFAULT_MODEL).orEmpty().ifBlank { DEFAULT_MODEL }
        set(value) {
            val normalized = value.trim().takeIf { it in SUPPORTED_MODELS } ?: DEFAULT_MODEL
            prefs.edit().putString(KEY_MODEL, normalized).apply()
        }

    companion object {
        const val DEFAULT_MODEL = "gpt-5.4-mini"
        const val BEST_MODEL = "gpt-5.4"
        val SUPPORTED_MODELS = setOf(DEFAULT_MODEL, BEST_MODEL)

        private const val PREFS = "casper_cloud_brain_v1"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_MODEL = "model"
    }
}
