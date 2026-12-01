package com.miletrack.app.domain.backup

import java.time.Year
import java.time.YearMonth

const val BACKUPS_SUBFOLDER = "Backups"
const val REPORTS_SUBFOLDER = "Reports"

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

/** Pure policy: only JSON backups inside [BACKUPS_SUBFOLDER] may be pruned. Reports are never pruned. */
object BackupPrunePolicy {
    fun shouldPruneBackupFile(parentSubfolder: String?, fileName: String?): Boolean {
        if (parentSubfolder != BACKUPS_SUBFOLDER) return false
        if (fileName.isNullOrBlank()) return false
        if (ReportNaming.isAnyReportFile(fileName)) return false
        return fileName.startsWith(BACKUP_FILE_PREFIX) && fileName.endsWith(".json")
    }

    /**
     * @param entries pairs of (parent subfolder name or null for tree root, file name)
     * @return file names that pruning is allowed to delete (newest [keepCount] are kept)
     */
    fun fileNamesEligibleForPrune(entries: List<Pair<String?, String?>>, keepCount: Int): List<String> {
        return entries
            .filter { (sub, name) -> shouldPruneBackupFile(sub, name) }
            .mapNotNull { it.second }
            .sortedByDescending { it }
            .drop(keepCount)
    }
}

/**
 * When monthly content changes, archive the current base file to the next -vN name, then write a fresh base file.
 */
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