package com.miletrack.app.domain.export

import com.miletrack.app.data.local.DriveEntity
import com.miletrack.app.domain.miles.TripEdits
import com.miletrack.app.domain.model.AmountTally
import com.miletrack.app.domain.model.DriveCategory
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
        "Totals by category, and every trip with times, addresses and notes. Good for an expense report.",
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
    /** The user's rate for this trip, null when they have none that covers it. */
    val ratePerMile: Double?,
    val amount: Double,
    /** Changed by hand, and the user wants that marked. */
    val edited: Boolean = false,
)

data class ReportCategoryLine(
    val category: DriveCategory,
    val trips: Int,
    val miles: Double,
    val rateLabel: String,
    val amount: Double?,
)

/** Which trips go into a report: some categories, and optionally one organization or client. */
data class ReportFilter(
    val categories: Set<DriveCategory> = DriveCategory.entries.toSet(),
    /** Only trips for this organization/client (matched ignoring case); null means all. */
    val organization: String? = null,
) {
    val isEverything: Boolean get() = categories.size == DriveCategory.entries.size && organization == null

    fun matches(d: DriveEntity): Boolean =
        d.category in categories &&
            (organization == null || d.organization.trim().equals(organization.trim(), ignoreCase = true))

    /** e.g. "Business trips · Acme Corp", or null when the report has everything. */
    fun label(): String? {
        if (isEverything) return null
        val cats = if (categories.size == DriveCategory.entries.size) {
            "All trips"
        } else {
            DISPLAY.filter { it in categories }.joinToString(", ") { it.label } + " trips"
        }
        return listOfNotNull(cats, organization?.takeIf { it.isNotBlank() }).joinToString(" · ")
    }

    private companion object {
        val DISPLAY = listOf(DriveCategory.BUSINESS, DriveCategory.PERSONAL, DriveCategory.VOLUNTEER, DriveCategory.UNCLASSIFIED)
    }
}

data class MileageReport(
    /** What the report was limited to, shown under the dates; null when it has every trip. */
    val filterLabel: String? = null,
    val periodLabel: String,
    val rangeLabel: String,
    val generatedLabel: String,
    val trips: List<ReportTrip>,
    val categories: List<ReportCategoryLine>,
    val totalMiles: Double,
    /** Dollars per category, only for categories with a rate. */
    val amounts: Map<DriveCategory, Double>,
    /** False when there are no rates or the user wants total miles only; then rates and amounts are left out. */
    val showsAmounts: Boolean,
) {
    val tripCount: Int get() = trips.size
    val hasEditedTrips: Boolean get() = trips.any { it.edited }
    /** Null when no trip has a rate, so reports don't show a $0.00 nobody earned. */
    val totalAmount: Double? get() = if (amounts.isNotEmpty()) amounts.values.sum() else null

    fun fileName(format: ReportFormat, detail: ReportDetail): String {
        val slug = periodLabel.replace(Regex("[^A-Za-z0-9]+"), "-").trim('-')
        val kind = if (detail == ReportDetail.FULL) "Report" else "Trips"
        val extra = filterLabel?.let { "-" + it.replace(" trips", "").replace(Regex("[^A-Za-z0-9]+"), "-").trim('-') }.orEmpty()
        return "LocalMiles-$kind-$slug$extra.${format.extension}"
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
        rates: MileageRates,
        zone: ZoneId = ZoneId.systemDefault(),
        use24HourTime: Boolean = false,
        now: Instant = Instant.now(),
        locale: Locale = Locale.US,
        filter: ReportFilter = ReportFilter(),
        /** Put a * on trips changed by hand. */
        markEdited: Boolean = false,
    ): MileageReport {
        val dateFmt = DateTimeFormatter.ofPattern("EEE, MMM d, yyyy", locale)
        val rangeFmt = DateTimeFormatter.ofPattern("MMM d, yyyy", locale)
        val timeFmt = DateTimeFormatter.ofPattern(if (use24HourTime) "HH:mm" else "h:mm a", locale)

        val trips = drives.filter { filter.matches(it) }.sortedBy { it.startTimeMillis }.map { d ->
            val start = Instant.ofEpochMilli(d.startTimeMillis).atZone(zone)
            val end = Instant.ofEpochMilli(d.endTimeMillis).atZone(zone)
            val fromName = SavedPlaceLabel.nameAt(d.startLatitude, d.startLongitude, places)
            val toName = SavedPlaceLabel.nameAt(d.endLatitude, d.endLongitude, places)
            val rate = rates.perMile(d.category, d.startTimeMillis, zone)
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
                amount = (rate ?: 0.0) * d.distanceMiles,
                edited = markEdited && d.edited,
            )
        }

        val categories = categoryOrder.filter { it in filter.categories }.map { c ->
            val inCat = trips.filter { it.category == c }
            val rated = inCat.filter { it.ratePerMile != null }
            val ratesUsed = rated.mapNotNull { it.ratePerMile }.toSet()
            val rateLabel = when {
                c == DriveCategory.UNCLASSIFIED -> "Needs a category"
                ratesUsed.isEmpty() -> rates.perMile(c, fromMillis, zone)?.let { "${MileageRates.format(it)} / mi" } ?: "No rate set"
                ratesUsed.size > 1 || rated.size < inCat.size -> "Rate by date"
                else -> "${MileageRates.format(ratesUsed.first())} / mi"
            }
            ReportCategoryLine(
                category = c,
                trips = inCat.size,
                miles = inCat.sumOf { it.miles },
                rateLabel = rateLabel,
                amount = if (rated.isEmpty()) null else rated.sumOf { it.amount },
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
            filterLabel = filter.label(),
            periodLabel = periodLabel,
            rangeLabel = range,
            generatedLabel = "Created " + DateTimeFormatter.ofPattern("MMM d, yyyy 'at' h:mm a", locale)
                .format(now.atZone(zone)),
            trips = trips,
            categories = categories,
            totalMiles = trips.sumOf { it.miles },
            amounts = AmountTally().apply { trips.forEach { add(it.category, it.miles, it.ratePerMile) } }.toMap(),
            showsAmounts = !rates.isEmpty,
        )
    }
}

/** Spreadsheet version of a [MileageReport]. */
object MileageReportCsv {
    fun write(report: MileageReport, detail: ReportDetail): String = buildString {
        // A column of its own, so the miles stay plain numbers a spreadsheet can add up.
        val editedHead = if (report.hasEditedTrips) arrayOf("Edited") else emptyArray()
        fun editedCell(t: ReportTrip) = if (report.hasEditedTrips) arrayOf(if (t.edited) "*" else "") else emptyArray()
        fun ifAmounts(vararg cells: String) = if (report.showsAmounts) cells else emptyArray()
        when (detail) {
            ReportDetail.TRIPS_ONLY -> {
                appendLine(row("Date", "Start Time", "End Time", "From", "To", "Category", "Miles", *editedHead))
                report.trips.forEach { t ->
                    appendLine(row(t.date.toString(), t.startTime, t.endTime, t.from, t.to, t.category.label, miles(t.miles), *editedCell(t)))
                }
                appendLine(row("Total", "", "", "", "", "${report.tripCount} trips", miles(report.totalMiles)))
            }
            ReportDetail.FULL -> {
                appendLine(row("LocalMiles mileage report", report.periodLabel))
                appendLine(row("Dates", report.rangeLabel))
                report.filterLabel?.let { appendLine(row("Includes", it)) }
                appendLine(row(report.generatedLabel))
                appendLine()
                appendLine(row("Category", "Trips", "Miles", *ifAmounts("Rate", "Amount")))
                report.categories.forEach { c ->
                    appendLine(row(c.category.label, c.trips.toString(), miles(c.miles), *ifAmounts(c.rateLabel, c.amount?.let { money(it) } ?: "")))
                }
                appendLine(row("Total", report.tripCount.toString(), miles(report.totalMiles), *ifAmounts("", report.totalAmount?.let { money(it) } ?: "")))
                appendLine()
                appendLine(
                    row(
                        "Date", "Start Time", "End Time", "From", "From Address", "To", "To Address",
                        "Category", "Organization/Client", "Purpose/Notes", "Miles", *ifAmounts("Rate", "Amount"),
                        *editedHead,
                    ),
                )
                report.trips.forEach { t ->
                    appendLine(
                        row(
                            t.date.toString(), t.startTime, t.endTime, t.from, t.fromAddress, t.to, t.toAddress,
                            t.category.label, t.organization, t.notes, miles(t.miles),
                            *ifAmounts(
                                t.ratePerMile?.let { "%.3f".format(it) } ?: "",
                                if (t.ratePerMile != null) money(t.amount) else "",
                            ),
                            *editedCell(t),
                        ),
                    )
                }
            }
        }
        if (report.hasEditedTrips) appendLine(row(TripEdits.REPORT_NOTE))
        if (detail == ReportDetail.FULL && report.showsAmounts) appendLine(row(MileageRates.REPORT_NOTE))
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
