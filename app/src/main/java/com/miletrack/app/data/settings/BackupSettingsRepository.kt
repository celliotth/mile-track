package com.miletrack.app.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.miletrack.app.domain.backup.AutoBackupSchedule
import com.miletrack.app.domain.backup.DEFAULT_NIGHTLY_BACKUP_MINUTES
import com.miletrack.app.domain.backup.NightlyBackupSchedule
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.time.LocalTime

private val Context.backupDataStore: DataStore<Preferences> by preferencesDataStore(name = "backup_settings")

data class BackupSettings(
    val backupFolderUri: String? = null,
    val backupFolderDisplayPath: String? = null,
    /** When null in storage, defaults to ON once a folder URI exists. */
    val nightlyBackupEnabled: Boolean = false,
    val nightlyBackupMinutes: Int = DEFAULT_NIGHTLY_BACKUP_MINUTES,
    val autoMonthlyReport: Boolean = true,
    val autoYearlyReport: Boolean = true,
    val lastAutoReportedYearMonth: String? = null,
    val lastAutoYearlyReported: Int? = null,
    val lastBackupTimeMillis: Long = 0L,
    val lastBackupStatus: String = "Never backed up",
    val lastBackupContentFingerprint: String? = null,
) {
    val nightlyBackupTime: LocalTime
        get() = NightlyBackupSchedule.localTimeFromMinutes(nightlyBackupMinutes)
}

class BackupSettingsRepository(private val context: Context) {
    val settings: Flow<BackupSettings> = context.backupDataStore.data.map { p ->
        val folderUri = p[Keys.FOLDER_URI]
        val legacySchedule = runCatching {
            AutoBackupSchedule.valueOf(p[Keys.SCHEDULE] ?: AutoBackupSchedule.OFF.name)
        }.getOrDefault(AutoBackupSchedule.OFF)
        val nightlyStored = p[Keys.NIGHTLY_ENABLED]
        val nightlyEnabled = nightlyStored
            ?: when (legacySchedule) {
                AutoBackupSchedule.DAILY, AutoBackupSchedule.WEEKLY -> true
                AutoBackupSchedule.OFF -> !folderUri.isNullOrBlank()
            }
        BackupSettings(
            backupFolderUri = folderUri,
            backupFolderDisplayPath = p[Keys.FOLDER_DISPLAY],
            nightlyBackupEnabled = nightlyEnabled && !folderUri.isNullOrBlank(),
            nightlyBackupMinutes = p[Keys.NIGHTLY_MINUTES] ?: DEFAULT_NIGHTLY_BACKUP_MINUTES,
            autoMonthlyReport = p[Keys.AUTO_MONTHLY] ?: true,
            autoYearlyReport = p[Keys.AUTO_YEARLY] ?: true,
            lastAutoReportedYearMonth = p[Keys.LAST_REPORT_MONTH],
            lastAutoYearlyReported = p[Keys.LAST_REPORT_YEAR],
            lastBackupTimeMillis = p[Keys.LAST_BACKUP_MS] ?: 0L,
            lastBackupStatus = p[Keys.LAST_STATUS] ?: "Never backed up",
            lastBackupContentFingerprint = p[Keys.LAST_FINGERPRINT],
        )
    }

    suspend fun update(transform: (BackupSettings) -> BackupSettings) {
        val current = settings.first()
        val next = transform(current)
        context.backupDataStore.edit { p ->
            if (next.backupFolderUri == null) {
                p.remove(Keys.FOLDER_URI)
                p.remove(Keys.FOLDER_DISPLAY)
            } else {
                p[Keys.FOLDER_URI] = next.backupFolderUri
                if (next.backupFolderDisplayPath != null) {
                    p[Keys.FOLDER_DISPLAY] = next.backupFolderDisplayPath
                }
            }
            p[Keys.NIGHTLY_ENABLED] = next.nightlyBackupEnabled
            p[Keys.NIGHTLY_MINUTES] = next.nightlyBackupMinutes
            p[Keys.AUTO_MONTHLY] = next.autoMonthlyReport
            p[Keys.AUTO_YEARLY] = next.autoYearlyReport
            if (next.lastAutoReportedYearMonth == null) {
                p.remove(Keys.LAST_REPORT_MONTH)
            } else {
                p[Keys.LAST_REPORT_MONTH] = next.lastAutoReportedYearMonth
            }
            if (next.lastAutoYearlyReported == null) {
                p.remove(Keys.LAST_REPORT_YEAR)
            } else {
                p[Keys.LAST_REPORT_YEAR] = next.lastAutoYearlyReported
            }
            p[Keys.LAST_BACKUP_MS] = next.lastBackupTimeMillis
            p[Keys.LAST_STATUS] = next.lastBackupStatus
            if (next.lastBackupContentFingerprint == null) {
                p.remove(Keys.LAST_FINGERPRINT)
            } else {
                p[Keys.LAST_FINGERPRINT] = next.lastBackupContentFingerprint
            }
        }
    }

    suspend fun recordBackupResult(success: Boolean, message: String, fingerprint: String? = null) {
        update {
            it.copy(
                lastBackupTimeMillis = if (success) System.currentTimeMillis() else it.lastBackupTimeMillis,
                lastBackupStatus = message,
                lastBackupContentFingerprint = fingerprint ?: it.lastBackupContentFingerprint,
            )
        }
    }

    suspend fun recordBackupSkippedNoChanges() {
        update {
            it.copy(lastBackupStatus = "Skipped — no data changes since last backup")
        }
    }

    private object Keys {
        val FOLDER_URI = stringPreferencesKey("folder_uri")
        val FOLDER_DISPLAY = stringPreferencesKey("folder_display")
        val SCHEDULE = stringPreferencesKey("schedule")
        val NIGHTLY_ENABLED = booleanPreferencesKey("nightly_backup_enabled")
        val NIGHTLY_MINUTES = intPreferencesKey("nightly_backup_minutes")
        val AUTO_MONTHLY = booleanPreferencesKey("auto_monthly")
        val AUTO_YEARLY = booleanPreferencesKey("auto_yearly")
        val LAST_REPORT_MONTH = stringPreferencesKey("last_report_month")
        val LAST_REPORT_YEAR = intPreferencesKey("last_report_year")
        val LAST_BACKUP_MS = longPreferencesKey("last_backup_ms")
        val LAST_STATUS = stringPreferencesKey("last_status")
        val LAST_FINGERPRINT = stringPreferencesKey("last_backup_fingerprint")
    }
}