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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.backupDataStore: DataStore<Preferences> by preferencesDataStore(name = "backup_settings")

data class BackupSettings(
    val backupFolderUri: String? = null,
    val autoBackupSchedule: AutoBackupSchedule = AutoBackupSchedule.OFF,
    val requireCharging: Boolean = false,
    val requireUnmetered: Boolean = true,
    val autoMonthlyReport: Boolean = true,
    val autoYearlyReport: Boolean = true,
    val lastAutoReportedYearMonth: String? = null,
    val lastAutoYearlyReported: Int? = null,
    val lastBackupTimeMillis: Long = 0L,
    val lastBackupStatus: String = "Never backed up",
)

class BackupSettingsRepository(private val context: Context) {
    val settings: Flow<BackupSettings> = context.backupDataStore.data.map { p ->
        BackupSettings(
            backupFolderUri = p[Keys.FOLDER_URI],
            autoBackupSchedule = runCatching {
                AutoBackupSchedule.valueOf(p[Keys.SCHEDULE] ?: AutoBackupSchedule.OFF.name)
            }.getOrDefault(AutoBackupSchedule.OFF),
            requireCharging = p[Keys.REQUIRE_CHARGING] ?: false,
            requireUnmetered = p[Keys.REQUIRE_UNMETERED] ?: true,
            autoMonthlyReport = p[Keys.AUTO_MONTHLY] ?: true,
            autoYearlyReport = p[Keys.AUTO_YEARLY] ?: true,
            lastAutoReportedYearMonth = p[Keys.LAST_REPORT_MONTH],
            lastAutoYearlyReported = p[Keys.LAST_REPORT_YEAR],
            lastBackupTimeMillis = p[Keys.LAST_BACKUP_MS] ?: 0L,
            lastBackupStatus = p[Keys.LAST_STATUS] ?: "Never backed up",
        )
    }

    suspend fun update(transform: (BackupSettings) -> BackupSettings) {
        val current = settings.first()
        val next = transform(current)
        context.backupDataStore.edit { p ->
            if (next.backupFolderUri == null) {
                p.remove(Keys.FOLDER_URI)
            } else {
                p[Keys.FOLDER_URI] = next.backupFolderUri
            }
            p[Keys.SCHEDULE] = next.autoBackupSchedule.name
            p[Keys.REQUIRE_CHARGING] = next.requireCharging
            p[Keys.REQUIRE_UNMETERED] = next.requireUnmetered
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
        }
    }

    suspend fun recordBackupResult(success: Boolean, message: String) {
        update {
            it.copy(
                lastBackupTimeMillis = if (success) System.currentTimeMillis() else it.lastBackupTimeMillis,
                lastBackupStatus = message,
            )
        }
    }

    private object Keys {
        val FOLDER_URI = stringPreferencesKey("folder_uri")
        val SCHEDULE = stringPreferencesKey("schedule")
        val REQUIRE_CHARGING = booleanPreferencesKey("require_charging")
        val REQUIRE_UNMETERED = booleanPreferencesKey("require_unmetered")
        val AUTO_MONTHLY = booleanPreferencesKey("auto_monthly")
        val AUTO_YEARLY = booleanPreferencesKey("auto_yearly")
        val LAST_REPORT_MONTH = stringPreferencesKey("last_report_month")
        val LAST_REPORT_YEAR = intPreferencesKey("last_report_year")
        val LAST_BACKUP_MS = longPreferencesKey("last_backup_ms")
        val LAST_STATUS = stringPreferencesKey("last_status")
    }
}