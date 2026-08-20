package com.casper.ai.settings

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.casperDataStore by preferencesDataStore(name = "casper_settings")

class CasperPreferences(private val context: Context) {
    // Keep every existing key/name intact so upgrades remain in-place with no preference wipe.
    private val assistantModeKey = booleanPreferencesKey("assistant_mode")
    private val assistantModeLevelKey = stringPreferencesKey("assistant_mode_level_v09")
    private val speakRepliesKey = booleanPreferencesKey("speak_replies")
    private val wakeWordKey = booleanPreferencesKey("wake_word_enabled")
    private val urgentAssistantAlertsKey = booleanPreferencesKey("urgent_assistant_alerts")
    private val assistantPulseMinutesKey = intPreferencesKey("assistant_pulse_minutes")
    private val tapToInterruptKey = booleanPreferencesKey("tap_to_interrupt")
    private val dailyBriefEnabledKey = booleanPreferencesKey("daily_brief_enabled_v09")
    private val dailyBriefHourKey = intPreferencesKey("daily_brief_hour_v09")
    // New additive v0.9.2 key. Default FALSE intentionally prevents native LiteRT from loading in
    // the main app process after repeated process-level crashes on the target Samsung device.
    // The user's existing model file/path is not deleted or modified.
    private val experimentalLocalBrainKey = booleanPreferencesKey("experimental_local_brain_v092")

    /**
     * Migration is intentionally read-through rather than destructive: existing v0.5-v0.8 users
     * who had Actual Assistant Mode on become ASSISTANT; everyone else becomes ASK_ONLY.
     */
    val assistantModeLevel: Flow<AssistantModeLevel> = context.casperDataStore.data.map { prefs ->
        AssistantModeLevel.fromStored(prefs[assistantModeLevelKey])
            ?: if (prefs[assistantModeKey] == true) AssistantModeLevel.ASSISTANT else AssistantModeLevel.ASK_ONLY
    }

    /** Backwards-compatible boolean used by old UI/worker code: only proactive modes are 'on'. */
    val assistantMode: Flow<Boolean> = assistantModeLevel.map { it.proactive }
    val speakReplies: Flow<Boolean> = context.casperDataStore.data.map { it[speakRepliesKey] ?: true }
    val wakeWordEnabled: Flow<Boolean> = context.casperDataStore.data.map { it[wakeWordKey] ?: true }
    val urgentAssistantAlerts: Flow<Boolean> = context.casperDataStore.data.map { it[urgentAssistantAlertsKey] ?: true }
    val assistantPulseMinutes: Flow<Int> = context.casperDataStore.data.map { (it[assistantPulseMinutesKey] ?: 60).coerceIn(15, 360) }
    val tapToInterrupt: Flow<Boolean> = context.casperDataStore.data.map { it[tapToInterruptKey] ?: true }
    val dailyBriefEnabled: Flow<Boolean> = context.casperDataStore.data.map { it[dailyBriefEnabledKey] ?: true }
    val dailyBriefHour: Flow<Int> = context.casperDataStore.data.map { (it[dailyBriefHourKey] ?: 7).coerceIn(0, 23) }
    val experimentalLocalBrain: Flow<Boolean> = context.casperDataStore.data.map { it[experimentalLocalBrainKey] ?: false }

    suspend fun isWakeWordEnabled(): Boolean = wakeWordEnabled.first()
    suspend fun isAssistantModeEnabled(): Boolean = assistantMode.first()
    suspend fun assistantModeLevelNow(): AssistantModeLevel = assistantModeLevel.first()
    suspend fun areUrgentAssistantAlertsEnabled(): Boolean = urgentAssistantAlerts.first()
    suspend fun assistantPulseMinutesNow(): Int = assistantPulseMinutes.first()
    suspend fun isTapToInterruptEnabled(): Boolean = tapToInterrupt.first()
    suspend fun isDailyBriefEnabled(): Boolean = dailyBriefEnabled.first()
    suspend fun dailyBriefHourNow(): Int = dailyBriefHour.first()
    suspend fun isExperimentalLocalBrainEnabled(): Boolean = experimentalLocalBrain.first()

    suspend fun setAssistantModeLevel(mode: AssistantModeLevel) {
        context.casperDataStore.edit {
            it[assistantModeLevelKey] = mode.name
            // Preserve/update the legacy flag so downgrades do not become confusing.
            it[assistantModeKey] = mode.proactive
        }
    }

    suspend fun setAssistantMode(enabled: Boolean) {
        setAssistantModeLevel(if (enabled) AssistantModeLevel.ASSISTANT else AssistantModeLevel.ASK_ONLY)
    }

    suspend fun setSpeakReplies(enabled: Boolean) {
        context.casperDataStore.edit { it[speakRepliesKey] = enabled }
    }

    suspend fun setWakeWordEnabled(enabled: Boolean) {
        context.casperDataStore.edit { it[wakeWordKey] = enabled }
    }

    suspend fun setUrgentAssistantAlerts(enabled: Boolean) {
        context.casperDataStore.edit { it[urgentAssistantAlertsKey] = enabled }
    }

    suspend fun setAssistantPulseMinutes(minutes: Int) {
        context.casperDataStore.edit { it[assistantPulseMinutesKey] = minutes.coerceIn(15, 360) }
    }

    suspend fun setTapToInterrupt(enabled: Boolean) {
        context.casperDataStore.edit { it[tapToInterruptKey] = enabled }
    }

    suspend fun setDailyBriefEnabled(enabled: Boolean) {
        context.casperDataStore.edit { it[dailyBriefEnabledKey] = enabled }
    }

    suspend fun setDailyBriefHour(hour: Int) {
        context.casperDataStore.edit { it[dailyBriefHourKey] = hour.coerceIn(0, 23) }
    }

    suspend fun setExperimentalLocalBrain(enabled: Boolean) {
        context.casperDataStore.edit { it[experimentalLocalBrainKey] = enabled }
    }
}
