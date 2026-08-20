package com.casper.ai.settings

import android.content.Context

/** Additive v0.9.1 accessibility controls. Existing AccessibilityService permission is unchanged. */
class AccessibilityControlPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    var screenAwareness: Boolean
        get() = prefs.getBoolean(KEY_SCREEN_AWARENESS, true)
        set(value) = prefs.edit().putBoolean(KEY_SCREEN_AWARENESS, value).apply()

    var semanticTaps: Boolean
        get() = prefs.getBoolean(KEY_SEMANTIC_TAPS, true)
        set(value) = prefs.edit().putBoolean(KEY_SEMANTIC_TAPS, value).apply()

    var gestureControl: Boolean
        get() = prefs.getBoolean(KEY_GESTURES, true)
        set(value) = prefs.edit().putBoolean(KEY_GESTURES, value).apply()

    var textEntry: Boolean
        get() = prefs.getBoolean(KEY_TEXT_ENTRY, true)
        set(value) = prefs.edit().putBoolean(KEY_TEXT_ENTRY, value).apply()

    var globalNavigation: Boolean
        get() = prefs.getBoolean(KEY_GLOBAL_NAV, true)
        set(value) = prefs.edit().putBoolean(KEY_GLOBAL_NAV, value).apply()

    var protectSensitiveFields: Boolean
        get() = prefs.getBoolean(KEY_PROTECT_SENSITIVE, true)
        set(value) = prefs.edit().putBoolean(KEY_PROTECT_SENSITIVE, value).apply()

    var detailedScreenMaps: Boolean
        get() = prefs.getBoolean(KEY_DETAILED_MAPS, true)
        set(value) = prefs.edit().putBoolean(KEY_DETAILED_MAPS, value).apply()

    companion object {
        private const val PREFS = "casper_accessibility_controls_v1"
        private const val KEY_SCREEN_AWARENESS = "screen_awareness"
        private const val KEY_SEMANTIC_TAPS = "semantic_taps"
        private const val KEY_GESTURES = "gesture_control"
        private const val KEY_TEXT_ENTRY = "text_entry"
        private const val KEY_GLOBAL_NAV = "global_navigation"
        private const val KEY_PROTECT_SENSITIVE = "protect_sensitive_fields"
        private const val KEY_DETAILED_MAPS = "detailed_screen_maps"
    }
}
