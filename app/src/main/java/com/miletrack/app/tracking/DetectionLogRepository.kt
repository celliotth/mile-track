package com.miletrack.app.tracking

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val Context.detectionLogStore: DataStore<Preferences> by preferencesDataStore(name = "detection_log")

class DetectionLogRepository(private val context: Context) {
    private val zone = ZoneId.systemDefault()
    private val timeFmt = DateTimeFormatter.ofPattern("MMM d, h:mm:ss a")

    val lines: Flow<List<String>> = context.detectionLogStore.data.map { prefs ->
        prefs[Keys.ENTRIES]?.split(ENTRY_DELIMITER)?.filter { it.isNotBlank() } ?: emptyList()
    }

    suspend fun currentLines(): List<String> = withContext(Dispatchers.IO) {
        context.detectionLogStore.data.first()[Keys.ENTRIES]
            ?.split(ENTRY_DELIMITER)
            ?.filter { it.isNotBlank() }
            ?: emptyList()
    }

    suspend fun append(message: String) = withContext(Dispatchers.IO) {
        val stamp = timeFmt.format(Instant.now().atZone(zone))
        val line = "$stamp — $message"
        context.detectionLogStore.edit { prefs ->
            val existing = prefs[Keys.ENTRIES]?.split(ENTRY_DELIMITER)?.filter { it.isNotBlank() } ?: emptyList()
            val trimmed = (existing + line).takeLast(MAX_LINES)
            prefs[Keys.ENTRIES] = trimmed.joinToString(ENTRY_DELIMITER)
        }
    }

    private object Keys {
        val ENTRIES = stringPreferencesKey("entries")
    }

    companion object {
        const val MAX_LINES = 150
        private const val ENTRY_DELIMITER = "\u0001"
    }
}