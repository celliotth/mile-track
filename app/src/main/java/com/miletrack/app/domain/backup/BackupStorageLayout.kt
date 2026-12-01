package com.miletrack.app.domain.backup

import java.time.Year
import java.time.YearMonth

/** Top-level folder created inside the user-picked location. */
const val MILETRACK_ROOT_FOLDER = "MileTrack"

const val MONTHLY_SUBFOLDER = "Monthly"
const val YEARLY_SUBFOLDER = "Yearly"
const val DAILY_BACKUPS_SUBFOLDER = "Daily Backups"

/** Legacy layout (v10 and earlier) at the picked tree root — never deleted; new writes use [MILETRACK_ROOT_FOLDER]. */
const val LEGACY_BACKUPS_SUBFOLDER = "Backups"
const val LEGACY_REPORTS_SUBFOLDER = "Reports"

/** @deprecated Use [DAILY_BACKUPS_SUBFOLDER] */
const val BACKUPS_SUBFOLDER = LEGACY_BACKUPS_SUBFOLDER

/** @deprecated Use [MONTHLY_SUBFOLDER] under [MILETRACK_ROOT_FOLDER] */
const val REPORTS_SUBFOLDER = LEGACY_REPORTS_SUBFOLDER

data class MileTrackStoragePaths(
    val monthly: List<String> = listOf(MILETRACK_ROOT_FOLDER, MONTHLY_SUBFOLDER),
    val yearly: List<String> = listOf(MILETRACK_ROOT_FOLDER, YEARLY_SUBFOLDER),
    val dailyBackups: List<String> = listOf(MILETRACK_ROOT_FOLDER, DAILY_BACKUPS_SUBFOLDER),
    val hadLegacyLayoutAtRoot: Boolean = false,
) {
    val monthlyRelative: String get() = monthly.joinToString(" › ")
    val yearlyRelative: String get() = yearly.joinToString(" › ")
    val dailyBackupsRelative: String get() = dailyBackups.joinToString(" › ")
}

object BackupFolderLayout {
    fun resolve(rootChildFolderNames: List<String>): MileTrackStoragePaths {
        val hadLegacy = LEGACY_BACKUPS_SUBFOLDER in rootChildFolderNames ||
            LEGACY_REPORTS_SUBFOLDER in rootChildFolderNames
        return MileTrackStoragePaths(hadLegacyLayoutAtRoot = hadLegacy)
    }

    fun displayPath(providerLabel: String): String {
        val clean = providerLabel.trim().ifBlank { "Google Drive" }
        return "$clean › $MILETRACK_ROOT_FOLDER"
    }

    fun requiredSubfolders(): List<List<String>> = listOf(
        listOf(MILETRACK_ROOT_FOLDER, MONTHLY_SUBFOLDER),
        listOf(MILETRACK_ROOT_FOLDER, YEARLY_SUBFOLDER),
        listOf(MILETRACK_ROOT_FOLDER, DAILY_BACKUPS_SUBFOLDER),
    )
}

object ReportNaming {
    fun monthlyBaseFile(month: YearMonth): String = "MileTrack-$month.csv"

    fun monthlyVersionedFile(month: YearMonth, version: Int): String =
        "MileTrack-$month-v$version.csv"

    fun yearlyBaseFile(year: Year): String = "MileTrack-Year-${year.value}.csv"

    fun yearlyVersionedFile(year: Year, version: Int): String =
        "MileTrack-Year-${year.value}-v$version.csv"

    private val monthlyPattern = Regex("^MileTrack-(\\d{4}-\\d{2})(?:-v(\\d+))?\\.csv$")
    private val yearlyPattern = Regex("^MileTrack-Year-(\\d{4})(?:-v(\\d+))?\\.csv$")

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
        val prefix = "MileTrack-$month"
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
        return fileName.startsWith(BACKUP_FILE_PREFIX) && fileName.endsWith(".json")
    }

    /**
     * @param entries pairs of (parent leaf folder name e.g. "Daily Backups", file name)
     */
    fun fileNamesEligibleForPrune(entries: List<Pair<String?, String?>>, keepCount: Int): List<String> {
        return entries
            .filter { (sub, name) -> shouldPruneBackupFile(sub, name) }
            .mapNotNull { it.second }
            .sortedByDescending { it }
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
        val yearPrefix = "MileTrack-Year-${year.value}"
        val yearFiles = existingNames.filter { it.startsWith(yearPrefix) && it.endsWith(".csv") }
        if (base !in yearFiles) {
            return YearlyWritePlan(base)
        }
        if (existingBaseContent == newContent) {
            return null
        }
        val versions = yearFiles.mapNotNull { name ->
            Regex("^MileTrack-Year-\\d{4}-v(\\d+)\\.csv$").find(name)?.groupValues?.get(1)?.toInt()
        }
        val nextArchive = (versions.maxOrNull() ?: 1) + 1
        return YearlyWritePlan(
            writeFileName = base,
            renameBaseTo = ReportNaming.yearlyVersionedFile(year, nextArchive),
        )
    }
}