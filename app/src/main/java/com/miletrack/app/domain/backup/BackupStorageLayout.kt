package com.miletrack.app.domain.backup

import java.time.Year
import java.time.YearMonth

/** Top-level folder created inside the user-picked location. */
const val APP_ROOT_FOLDER = "LocalMiles"

/**
 * The folder name used before the app was renamed to LocalMiles. A phone that already has this
 * folder (and no LocalMiles folder) keeps writing there, so its backups and reports stay together.
 */
const val LEGACY_APP_ROOT_FOLDER = "MileTrack"

/** Report file names start with this; files made before the rename start with [LEGACY_REPORT_PREFIX]. */
const val REPORT_PREFIX = "LocalMiles"
const val LEGACY_REPORT_PREFIX = "MileTrack"

const val MONTHLY_SUBFOLDER = "Monthly"
const val YEARLY_SUBFOLDER = "Yearly"
const val DAILY_BACKUPS_SUBFOLDER = "Daily Backups"

/** Legacy layout (v10 and earlier) at the picked tree root — never deleted; new writes use the app root folder. */
const val LEGACY_BACKUPS_SUBFOLDER = "Backups"
const val LEGACY_REPORTS_SUBFOLDER = "Reports"

/** @deprecated Use [DAILY_BACKUPS_SUBFOLDER] */
const val BACKUPS_SUBFOLDER = LEGACY_BACKUPS_SUBFOLDER

/** @deprecated Use [MONTHLY_SUBFOLDER] under the app root folder */
const val REPORTS_SUBFOLDER = LEGACY_REPORTS_SUBFOLDER

data class MileTrackStoragePaths(
    val rootFolder: String = APP_ROOT_FOLDER,
    val monthly: List<String> = listOf(rootFolder, MONTHLY_SUBFOLDER),
    val yearly: List<String> = listOf(rootFolder, YEARLY_SUBFOLDER),
    val dailyBackups: List<String> = listOf(rootFolder, DAILY_BACKUPS_SUBFOLDER),
    val hadLegacyLayoutAtRoot: Boolean = false,
) {
    val monthlyRelative: String get() = monthly.joinToString(" › ")
    val yearlyRelative: String get() = yearly.joinToString(" › ")
    val dailyBackupsRelative: String get() = dailyBackups.joinToString(" › ")
}

object BackupFolderLayout {
    /** Keep using an existing MileTrack folder until a LocalMiles one exists; new setups get LocalMiles. */
    fun rootFolder(rootChildFolderNames: List<String>): String =
        if (LEGACY_APP_ROOT_FOLDER in rootChildFolderNames && APP_ROOT_FOLDER !in rootChildFolderNames) {
            LEGACY_APP_ROOT_FOLDER
        } else {
            APP_ROOT_FOLDER
        }

    fun resolve(rootChildFolderNames: List<String>): MileTrackStoragePaths {
        val hadLegacy = LEGACY_BACKUPS_SUBFOLDER in rootChildFolderNames ||
            LEGACY_REPORTS_SUBFOLDER in rootChildFolderNames
        return MileTrackStoragePaths(
            rootFolder = rootFolder(rootChildFolderNames),
            hadLegacyLayoutAtRoot = hadLegacy,
        )
    }

    fun displayPath(providerLabel: String, rootFolder: String = APP_ROOT_FOLDER): String {
        val clean = providerLabel.trim().ifBlank { "Google Drive" }
        return "$clean › $rootFolder"
    }

    fun requiredSubfolders(rootFolder: String = APP_ROOT_FOLDER): List<List<String>> = listOf(
        listOf(rootFolder, MONTHLY_SUBFOLDER),
        listOf(rootFolder, YEARLY_SUBFOLDER),
        listOf(rootFolder, DAILY_BACKUPS_SUBFOLDER),
    )
}

object ReportNaming {
    fun monthlyBaseFile(month: YearMonth): String = "$REPORT_PREFIX-$month.csv"

    fun monthlyVersionedFile(month: YearMonth, version: Int): String =
        "$REPORT_PREFIX-$month-v$version.csv"

    fun yearlyBaseFile(year: Year): String = "$REPORT_PREFIX-Year-${year.value}.csv"

    fun yearlyVersionedFile(year: Year, version: Int): String =
        "$REPORT_PREFIX-Year-${year.value}-v$version.csv"

    // Old MileTrack-named reports still count as reports, so they are never pruned.
    private val ANY_PREFIX = "(?:$REPORT_PREFIX|$LEGACY_REPORT_PREFIX)"
    private val monthlyPattern = Regex("^$ANY_PREFIX-(\\d{4}-\\d{2})(?:-v(\\d+))?\\.csv$")
    private val yearlyPattern = Regex("^$ANY_PREFIX-Year-(\\d{4})(?:-v(\\d+))?\\.csv$")

    fun isMonthlyReportFile(fileName: String): Boolean = monthlyPattern.matches(fileName)

    fun isYearlyReportFile(fileName: String): Boolean = yearlyPattern.matches(fileName)

    fun isAnyReportFile(fileName: String): Boolean =
        isMonthlyReportFile(fileName) || isYearlyReportFile(fileName)

    fun monthFromReportFile(fileName: String): YearMonth? {
        val m = monthlyPattern.find(fileName) ?: return null
        return runCatching { YearMonth.parse(m.groupValues[1]) }.getOrNull()
    }

    fun parseMonthlyVersion(fileName: String): Int? {
        val m = monthlyPattern.find(fileName) ?: return null
        return m.groupValues[2].toIntOrNull() ?: 1
    }

    fun filesForMonth(existingNames: List<String>, month: YearMonth): List<String> {
        val prefix = "$REPORT_PREFIX-$month"
        return existingNames.filter { it == "$prefix.csv" || it.startsWith("$prefix-v") }
    }
}

/** Only JSON backups in Daily Backups (or legacy Backups) may be pruned. Reports are never pruned. */
object BackupPrunePolicy {
    private val backupParentLeaves = setOf(DAILY_BACKUPS_SUBFOLDER, LEGACY_BACKUPS_SUBFOLDER)

    fun shouldPruneBackupFile(parentSubfolderLeaf: String?, fileName: String?): Boolean {
        if (parentSubfolderLeaf !in backupParentLeaves) return false
        if (fileName.isNullOrBlank()) return false
        if (ReportNaming.isAnyReportFile(fileName)) return false
        return backupStamp(fileName) != null && fileName.endsWith(".json")
    }

    /** The time-stamp part of a backup file name, for either the current or the pre-rename prefix. */
    private fun backupStamp(fileName: String): String? = when {
        fileName.startsWith(BACKUP_FILE_PREFIX) -> fileName.removePrefix(BACKUP_FILE_PREFIX)
        fileName.startsWith(LEGACY_BACKUP_FILE_PREFIX) -> fileName.removePrefix(LEGACY_BACKUP_FILE_PREFIX)
        else -> null
    }

    /**
     * @param entries pairs of (parent leaf folder name e.g. "Daily Backups", file name)
     */
    fun fileNamesEligibleForPrune(entries: List<Pair<String?, String?>>, keepCount: Int): List<String> {
        return entries
            .filter { (sub, name) -> shouldPruneBackupFile(sub, name) }
            .mapNotNull { it.second }
            // Newest first by time stamp, so old miletrack-backup-* files don't outrank new ones.
            .sortedByDescending { backupStamp(it) }
            .drop(keepCount)
    }
}

object ReportVersioning {
    data class MonthlyWritePlan(
        val writeFileName: String,
        val renameBaseTo: String? = null,
    )

    fun planMonthlyWrite(
        month: YearMonth,
        existingNames: List<String>,
        newContent: String,
        existingBaseContent: String?,
    ): MonthlyWritePlan? {
        val base = ReportNaming.monthlyBaseFile(month)
        val monthFiles = ReportNaming.filesForMonth(existingNames, month)
        if (base !in monthFiles) {
            return MonthlyWritePlan(base)
        }
        if (existingBaseContent == newContent) {
            return null
        }
        val versionNumbers = monthFiles.mapNotNull { ReportNaming.parseMonthlyVersion(it) }
        val nextArchive = (versionNumbers.maxOrNull() ?: 1) + 1
        val archiveName = ReportNaming.monthlyVersionedFile(month, nextArchive)
        return MonthlyWritePlan(writeFileName = base, renameBaseTo = archiveName)
    }

    data class YearlyWritePlan(
        val writeFileName: String,
        val renameBaseTo: String? = null,
    )

    fun planYearlyWrite(
        year: Year,
        existingNames: List<String>,
        newContent: String,
        existingBaseContent: String?,
    ): YearlyWritePlan? {
        val base = ReportNaming.yearlyBaseFile(year)
        val yearPrefix = "$REPORT_PREFIX-Year-${year.value}"
        val yearFiles = existingNames.filter { it.startsWith(yearPrefix) && it.endsWith(".csv") }
        if (base !in yearFiles) {
            return YearlyWritePlan(base)
        }
        if (existingBaseContent == newContent) {
            return null
        }
        val versions = yearFiles.mapNotNull { name ->
            Regex("^$REPORT_PREFIX-Year-\\d{4}-v(\\d+)\\.csv$").find(name)?.groupValues?.get(1)?.toInt()
        }
        val nextArchive = (versions.maxOrNull() ?: 1) + 1
        return YearlyWritePlan(
            writeFileName = base,
            renameBaseTo = ReportNaming.yearlyVersionedFile(year, nextArchive),
        )
    }
}