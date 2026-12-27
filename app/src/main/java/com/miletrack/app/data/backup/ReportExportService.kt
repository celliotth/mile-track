package com.miletrack.app.data.backup

import com.miletrack.app.data.DriveRepository
import com.miletrack.app.data.local.DriveDao
import com.miletrack.app.data.settings.UserSettingsRepository
import com.miletrack.app.domain.backup.BackupFolderLayout
import com.miletrack.app.domain.backup.ReportNaming
import com.miletrack.app.domain.backup.ReportVersioning
import com.miletrack.app.domain.export.CsvDriveRow
import com.miletrack.app.domain.export.CsvExporter
import com.miletrack.app.data.toCsvRow
import com.miletrack.app.domain.reporting.OdometerYear
import kotlinx.coroutines.flow.first
import java.time.Year
import java.time.YearMonth
import java.time.ZoneId

class ReportExportService(
    private val driveDao: DriveDao,
    private val userSettings: UserSettingsRepository,
    private val repository: DriveRepository,
    private val saf: SafTreeStorage,
    private val use24HourTime: () -> Boolean = { true },
) {
  private fun monthlyPath(rootNames: List<String>) =
        BackupFolderLayout.resolve(rootNames).monthly

    private fun yearlyPath(rootNames: List<String>) =
        BackupFolderLayout.resolve(rootNames).yearly

    suspend fun buildMonthlyReportBody(month: YearMonth, zone: ZoneId = ZoneId.systemDefault()): String {
        val from = month.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val to = month.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val summary = repository.monthSummary(month)
        val mark = repository.marksEditedTrips()
        val rows = driveDao.getBetween(from, to).map { it.toCsvRow(markEdited = mark) }
        val export = CsvExporter(zone, repository.rateResolver(), use24HourTime()).export(rows)
        return buildString {
            appendLine("Monthly summary,$month")
            appendLine("Drive count,${summary.driveCount}")
            appendLine("Personal miles,${"%.2f".format(summary.personalMiles)}")
            appendLine("Business miles,${"%.2f".format(summary.businessMiles)}")
            appendLine("Volunteer miles,${"%.2f".format(summary.volunteerMiles)}")
            appendLine("Deduction est.,${"%.2f".format(summary.deductionEstimate)}")
            appendLine("Volunteer deduction est.,${"%.2f".format(summary.volunteerDeductionEstimate)}")
            appendLine()
            append(export.csv)
        }
    }

    suspend fun buildYearlyReportBody(year: Year, zone: ZoneId = ZoneId.systemDefault()): String {
        val from = year.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val to = year.plusYears(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val drives = driveDao.getBetween(from, to)
        val mark = repository.marksEditedTrips()
        val export = CsvExporter(zone, repository.rateResolver(), use24HourTime())
            .export(drives.map { it.toCsvRow(markEdited = mark) })
        val odometer = OdometerYear.from(
            repository.allOdometerReadings().map { it.timestampMillis to it.reading },
            from,
            to,
        )
        return buildString {
            appendLine("Yearly summary,${year.value}")
            appendLine("Drive count,${drives.size}")
            appendLine("Personal miles,${"%.2f".format(export.totalPersonalMiles)}")
            appendLine("Business miles,${"%.2f".format(export.totalBusinessMiles)}")
            appendLine("Volunteer miles,${"%.2f".format(export.totalVolunteerMiles)}")
            appendLine("Deduction est.,${"%.2f".format(export.businessDeductionEstimate)}")
            appendLine("Volunteer deduction est.,${"%.2f".format(export.volunteerDeductionEstimate)}")
            appendLine("Odometer start of year,${odometer.start?.let { "%.0f".format(it) } ?: "not logged"}")
            appendLine("Odometer end of year,${odometer.end?.let { "%.0f".format(it) } ?: "not logged"}")
            odometer.milesDriven?.let { appendLine("Total miles driven (odometer),${"%.0f".format(it)}") }
            appendLine()
            append(export.csv)
        }
    }

    suspend fun writeMonthlyToFolder(
        treeUriString: String,
        month: YearMonth,
    ): Result<String> {
        saf.prepareMileTrackFolderTree(treeUriString)
        val path = monthlyPath(saf.listRootChildNames(treeUriString))
        val body = buildMonthlyReportBody(month)
        val existing = saf.listFileNames(treeUriString, path)
        val base = ReportNaming.monthlyBaseFile(month)
        val existingBase = saf.readTextFile(treeUriString, path, base)
        val plan = ReportVersioning.planMonthlyWrite(month, existing, body, existingBase)
            ?: return Result.success(base)
        plan.renameBaseTo?.let { archive ->
            check(saf.renameFile(treeUriString, path, base, archive)) {
                "Could not archive $base"
            }
        }
        check(
            saf.writeTextFile(
                treeUriString,
                path,
                plan.writeFileName,
                body,
                mime = "text/csv",
                replaceIfExists = false,
            ),
        ) { "Could not write ${plan.writeFileName}" }
        return Result.success(plan.writeFileName)
    }

    suspend fun writeYearlyToFolder(treeUriString: String, year: Year): Result<String> {
        saf.prepareMileTrackFolderTree(treeUriString)
        val path = yearlyPath(saf.listRootChildNames(treeUriString))
        val body = buildYearlyReportBody(year)
        val existing = saf.listFileNames(treeUriString, path)
        val base = ReportNaming.yearlyBaseFile(year)
        val existingBase = saf.readTextFile(treeUriString, path, base)
        val plan = ReportVersioning.planYearlyWrite(year, existing, body, existingBase)
            ?: return Result.success(base)
        plan.renameBaseTo?.let { archive ->
            check(saf.renameFile(treeUriString, path, base, archive)) {
                "Could not archive $base"
            }
        }
        check(
            saf.writeTextFile(
                treeUriString,
                path,
                plan.writeFileName,
                body,
                mime = "text/csv",
                replaceIfExists = false,
            ),
        ) { "Could not write ${plan.writeFileName}" }
        return Result.success(plan.writeFileName)
    }

    suspend fun writeAdHocCsvToReports(
        treeUriString: String,
        fromMillis: Long,
        toMillis: Long,
        label: String,
    ): Result<String> {
        saf.prepareMileTrackFolderTree(treeUriString)
        val path = monthlyPath(saf.listRootChildNames(treeUriString))
        val csv = repository.exportCsv(fromMillis, toMillis)
        val name = "LocalMiles-Custom-$label.csv"
        var attempt = name
        var n = 2
        val existing = saf.listFileNames(treeUriString, path)
        while (attempt in existing) {
            attempt = "LocalMiles-Custom-$label-v$n.csv"
            n++
        }
        check(
            saf.writeTextFile(
                treeUriString,
                path,
                attempt,
                csv,
                mime = "text/csv",
            ),
        ) { "Write failed" }
        return Result.success(attempt)
    }
}