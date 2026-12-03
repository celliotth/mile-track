package com.miletrack.app.domain.export

import com.miletrack.app.data.local.DriveEntity
import com.miletrack.app.domain.model.DriveCategory
import com.miletrack.app.domain.model.MileageRateResolver
import com.miletrack.app.domain.model.MileageRates
import com.miletrack.app.domain.places.PlaceLabelCandidate
import com.miletrack.app.domain.places.SavedPlaceLabel
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class ReportFormat(val label: String, val extension: String, val mimeType: String) {
    PDF("PDF", "pdf", "application/pdf"),
    CSV("CSV (spreadsheet)", "csv", "text/csv"),
}

enum class ReportDetail(val label: String, val description: String) {
    FULL(
        "Full report",
        "Totals by category, deduction amounts, and every trip with times, addresses and notes. Good for an expense report or taxes.",
    ),
    TRIPS_ONLY(
        "Trip list only",
        "Just the list of trips: date, from, to, category and miles. Good for keeping a record.",
    ),
}

data class ReportTrip(
    val date: LocalDate,
    val dateLabel: String,
    val startTime: String,
    val endTime: String,
    val from: String,
    val fromAddress: String,
    val to: String,
    val toAddress: String,
    val miles: Double,
    val category: DriveCategory,
    val organization: String,
    val notes: String,
    /** Rate used for this trip (business or charitable), null when not deductible. */
    val ratePerMile: Double?,
    val deduction: Double,
)

data class ReportCategoryLine(
    val category: DriveCategory,
    val trips: Int,
    val miles: Double,
    val rateLabel: String,
    val deduction: Double?,
)

data class MileageReport(
    val periodLabel: String,
    val rangeLabel: String,
    val generatedLabel: String,
    val trips: List<ReportTrip>,
    val categories: List<ReportCategoryLine>,
    val totalMiles: Double,
    val businessDeduction: Double,
    val charitableDeduction: Double,
) {
    val tripCount: Int get() = trips.size
    val totalDeduction: Double get() = businessDeduction + charitableDeduction

    fun fileName(format: ReportFormat, detail: ReportDetail): String {
        val slug = periodLabel.replace(Regex("[^A-Za-z0-9]+"), "-").trim('-')
        val kind = if (detail == ReportDetail.FULL) "Report" else "Trips"
        return "MileTrack-$kind-$slug.${format.extension}"
    }
}

object MileageReportBuilder {
    private val categoryOrder = listOf(
        DriveCategory.BUSINESS,
        DriveCategory.VOLUNTEER,
        DriveCategory.PERSONAL,
        DriveCategory.UNCLASSIFIED,
    )

    fun build(
        periodLabel: String,
        fromMillis: Long,
        toMillisExclusive: Long,
        drives: List<DriveEntity>,
        places: List<PlaceLabelCandidate>,
        rates: MileageRateResolver,
        zone: ZoneId = ZoneId.systemDefault(),
        use24HourTime: Boolean = false,
        now: Instant = Instant.now(),
        locale: Locale = Locale.US,
    ): MileageReport {
        val dateFmt = DateTimeFormatter.ofPattern("EEE, MMM d, yyyy", locale)
        val rangeFmt = DateTimeFormatter.ofPattern("MMM d, yyyy", locale)
        val timeFmt = DateTimeFormatter.ofPattern(if (use24HourTime) "HH:mm" else "h:mm a", locale)

        val trips = drives.sortedBy { it.startTimeMillis }.map { d ->
            val start = Instant.ofEpochMilli(d.startTimeMillis).atZone(zone)
            val end = Instant.ofEpochMilli(d.endTimeMillis).atZone(zone)
            val fromName = SavedPlaceLabel.nameAt(d.startLatitude, d.startLongitude, places)
            val toName = SavedPlaceLabel.nameAt(d.endLatitude, d.endLongitude, places)
            val rate = when (d.category) {
                DriveCategory.BUSINESS -> rates.businessRate(d.startTimeMillis)
                DriveCategory.VOLUNTEER -> MileageRates.CHARITABLE_PER_MILE
                else -> null
            }
            ReportTrip(
                date = start.toLocalDate(),
                dateLabel = dateFmt.format(start),
                startTime = timeFmt.format(start),
                endTime = timeFmt.format(end),
                from = fromName ?: d.startAddress.ifBlank { "Unknown location" },
                fromAddress = d.startAddress,
                to = toName ?: d.endAddress.ifBlank { "Unknown location" },
                toAddress = d.endAddress,
                miles = d.distanceMiles,
                category = d.category,
                organization = d.organization,
                notes = d.purposeNotes,
                ratePerMile = rate,
                deduction = (rate ?: 0.0) * d.distanceMiles,
            )
        }

        val categories = categoryOrder.map { c ->
            val inCat = trips.filter { it.category == c }
            val ratesUsed = inCat.mapNotNull { it.ratePerMile }.toSortedSet()
            val rateLabel = when {
                c == DriveCategory.PERSONAL -> "Not deductible"
                c == DriveCategory.UNCLASSIFIED -> "Needs a category"
                c == DriveCategory.VOLUNTEER -> "$%.2f / mi".format(MileageRates.CHARITABLE_PER_MILE)
                ratesUsed.size == 1 -> "$%.3f / mi".format(ratesUsed.first())
                ratesUsed.isEmpty() -> "$%.3f / mi".format(rates.businessRate(fromMillis))
                else -> "IRS rate by date"
            }
            ReportCategoryLine(
                category = c,
                trips = inCat.size,
                miles = inCat.sumOf { it.miles },
                rateLabel = rateLabel,
                deduction = if (c == DriveCategory.BUSINESS || c == DriveCategory.VOLUNTEER) {
                    inCat.sumOf { it.deduction }
                } else {
                    null
                },
            )
        }.sortedByDescending { it.miles } // most miles first

        val firstDay = Instant.ofEpochMilli(fromMillis).atZone(zone).toLocalDate()
        val lastDay = Instant.ofEpochMilli(toMillisExclusive - 1).atZone(zone).toLocalDate()
        val range = if (firstDay == lastDay) {
            rangeFmt.format(firstDay)
        } else {
            "${rangeFmt.format(firstDay)} – ${rangeFmt.format(lastDay)}"
        }
        return MileageReport(
            periodLabel = periodLabel,
            rangeLabel = range,
            generatedLabel = "Created " + DateTimeFormatter.ofPattern("MMM d, yyyy 'at' h:mm a", locale)
                .format(now.atZone(zone)),
            trips = trips,
            categories = categories,
            totalMiles = trips.sumOf { it.miles },
            businessDeduction = trips.filter { it.category == DriveCategory.BUSINESS }.sumOf { it.deduction },
            charitableDeduction = trips.filter { it.category == DriveCategory.VOLUNTEER }.sumOf { it.deduction },
        )
    }
}

/** Spreadsheet version of a [MileageReport]. */
object MileageReportCsv {
    fun write(report: MileageReport, detail: ReportDetail): String = buildString {
        when (detail) {
            ReportDetail.TRIPS_ONLY -> {
                appendLine(row("Date", "Start Time", "End Time", "From", "To", "Category", "Miles"))
                report.trips.forEach { t ->
                    appendLine(row(t.date.toString(), t.startTime, t.endTime, t.from, t.to, t.category.label, miles(t.miles)))
                }
                appendLine(row("Total", "", "", "", "", "${report.tripCount} trips", miles(report.totalMiles)))
            }
            ReportDetail.FULL -> {
                appendLine(row("MileTrack mileage report", report.periodLabel))
                appendLine(row("Dates", report.rangeLabel))
                appendLine(row(report.generatedLabel))
                appendLine()
                appendLine(row("Category", "Trips", "Miles", "Rate", "Deduction"))
                report.categories.forEach { c ->
                    appendLine(row(c.category.label, c.trips.toString(), miles(c.miles), c.rateLabel, c.deduction?.let { money(it) } ?: ""))
                }
                appendLine(row("Total", report.tripCount.toString(), miles(report.totalMiles), "", money(report.totalDeduction)))
                appendLine()
                appendLine(
                    row(
                        "Date", "Start Time", "End Time", "From", "From Address", "To", "To Address",
                        "Category", "Organization/Client", "Purpose/Notes", "Miles", "Rate", "Deduction",
                    ),
                )
                report.trips.forEach { t ->
                    appendLine(
                        row(
                            t.date.toString(), t.startTime, t.endTime, t.from, t.fromAddress, t.to, t.toAddress,
                            t.category.label, t.organization, t.notes, miles(t.miles),
                            t.ratePerMile?.let { "%.3f".format(it) } ?: "",
                            if (t.ratePerMile != null) money(t.deduction) else "",
                        ),
                    )
                }
            }
        }
    }

    private fun miles(v: Double) = "%.1f".format(v)
    private fun money(v: Double) = "%.2f".format(v)

    private fun row(vararg cells: String) = cells.joinToString(",") { escape(it) }

    private fun escape(value: String): String =
        if (value.contains(',') || value.contains('"') || value.contains('\n')) {
            "\"${value.replace("\"", "\"\"")}\""
        } else {
            value
        }
}
