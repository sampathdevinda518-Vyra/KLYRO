package com.example.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.VisualMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.wyzePrefs by preferencesDataStore(name = "wyze_chat_prefs")

class PreferencesManager(private val context: Context) {
    private val visualModeKey = stringPreferencesKey("visual_mode")
    private val appLockEnabledKey = booleanPreferencesKey("app_lock_enabled")
    private val backgroundAlertsEnabledKey = booleanPreferencesKey("background_alerts_enabled")
    private val messageSoundEnabledKey = booleanPreferencesKey("message_sound_enabled")
    private val callRingtoneEnabledKey = booleanPreferencesKey("call_ringtone_enabled")

    private fun draftKey(threadId: String) = stringPreferencesKey("draft_$threadId")

    val visualMode: Flow<VisualMode> = context.wyzePrefs.data.map { prefs ->
        val raw = prefs[visualModeKey]
        VisualMode.entries.firstOrNull { it.name == raw } ?: VisualMode.BALANCED
    }

    val appLockEnabled: Flow<Boolean> = context.wyzePrefs.data.map { prefs ->
        prefs[appLockEnabledKey] ?: false
    }

    val backgroundAlertsEnabled: Flow<Boolean> = context.wyzePrefs.data.map { prefs ->
        prefs[backgroundAlertsEnabledKey] ?: true
    }

    val messageSoundEnabled: Flow<Boolean> = context.wyzePrefs.data.map { prefs ->
        prefs[messageSoundEnabledKey] ?: true
    }

    val callRingtoneEnabled: Flow<Boolean> = context.wyzePrefs.data.map { prefs ->
        prefs[callRingtoneEnabledKey] ?: true
    }

    suspend fun setVisualMode(mode: VisualMode) {
        context.wyzePrefs.edit { it[visualModeKey] = mode.name }
    }

    suspend fun setAppLockEnabled(enabled: Boolean) {
        context.wyzePrefs.edit { it[appLockEnabledKey] = enabled }
    }

    suspend fun setBackgroundAlertsEnabled(enabled: Boolean) {
        context.wyzePrefs.edit { it[backgroundAlertsEnabledKey] = enabled }
    }

    suspend fun setMessageSoundEnabled(enabled: Boolean) {
        context.wyzePrefs.edit { it[messageSoundEnabledKey] = enabled }
    }

    suspend fun setCallRingtoneEnabled(enabled: Boolean) {
        context.wyzePrefs.edit { it[callRingtoneEnabledKey] = enabled }
    }

    suspend fun getDraft(threadId: String): String =
        context.wyzePrefs.data.first()[draftKey(threadId)].orEmpty()

    suspend fun saveDraft(threadId: String, text: String) {
        if (threadId.isBlank()) return
        context.wyzePrefs.edit { prefs ->
            val key = draftKey(threadId)
            if (text.isEmpty()) prefs.remove(key) else prefs[key] = text.take(2000)
        }
    }
}
