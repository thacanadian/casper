package com.casper.ai.settings

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.casperDataStore by preferencesDataStore(name = "casper_settings")

class CasperPreferences(private val context: Context) {
    private val assistantModeKey = booleanPreferencesKey("assistant_mode")
    private val speakRepliesKey = booleanPreferencesKey("speak_replies")
    private val wakeWordKey = booleanPreferencesKey("wake_word_enabled")

    val assistantMode: Flow<Boolean> = context.casperDataStore.data.map { it[assistantModeKey] ?: false }
    val speakReplies: Flow<Boolean> = context.casperDataStore.data.map { it[speakRepliesKey] ?: true }
    val wakeWordEnabled: Flow<Boolean> = context.casperDataStore.data.map { it[wakeWordKey] ?: true }

    suspend fun isWakeWordEnabled(): Boolean = wakeWordEnabled.first()

    suspend fun setAssistantMode(enabled: Boolean) {
        context.casperDataStore.edit { it[assistantModeKey] = enabled }
    }

    suspend fun setSpeakReplies(enabled: Boolean) {
        context.casperDataStore.edit { it[speakRepliesKey] = enabled }
    }

    suspend fun setWakeWordEnabled(enabled: Boolean) {
        context.casperDataStore.edit { it[wakeWordKey] = enabled }
    }
}
