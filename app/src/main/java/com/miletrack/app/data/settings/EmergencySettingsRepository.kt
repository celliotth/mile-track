package com.miletrack.app.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.miletrack.app.domain.emergency.EmergencyAction
import com.miletrack.app.domain.emergency.EmergencyAlert
import com.miletrack.app.domain.emergency.EmergencySettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.emergencyDataStore: DataStore<Preferences> by preferencesDataStore(name = "emergency")

/** Emergency contacts and "I need help" preferences. Stays on the phone like everything else. */
class EmergencySettingsRepository(context: Context) {
    private val store = context.applicationContext.emergencyDataStore

    val settings: Flow<EmergencySettings> = store.data.map { prefs ->
        EmergencySettings(
            userName = prefs[Keys.USER_NAME] ?: "",
            contacts = EmergencyAlert.decodeContacts(prefs[Keys.CONTACTS]),
            action = runCatching { EmergencyAction.valueOf(prefs[Keys.ACTION] ?: "") }
                .getOrDefault(EmergencyAction.TEXT_AND_CALL),
            countdownSeconds = EmergencyAlert.clampCountdown(
                prefs[Keys.COUNTDOWN] ?: EmergencyAlert.DEFAULT_COUNTDOWN_SECONDS,
            ),
        )
    }

    suspend fun current(): EmergencySettings = settings.first()

    suspend fun update(block: (EmergencySettings) -> EmergencySettings) {
        val next = block(current())
        store.edit { prefs ->
            prefs[Keys.USER_NAME] = next.userName.trim()
            prefs[Keys.CONTACTS] = EmergencyAlert.encodeContacts(next.contacts)
            prefs[Keys.ACTION] = next.action.name
            prefs[Keys.COUNTDOWN] = EmergencyAlert.clampCountdown(next.countdownSeconds)
        }
    }

    private object Keys {
        val USER_NAME = stringPreferencesKey("user_name")
        val CONTACTS = stringPreferencesKey("contacts")
        val ACTION = stringPreferencesKey("action")
        val COUNTDOWN = intPreferencesKey("countdown_seconds")
    }
}
