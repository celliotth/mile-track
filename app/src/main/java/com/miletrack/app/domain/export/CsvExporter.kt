package com.miletrack.app.domain.export

import com.miletrack.app.domain.miles.TripEdits
import com.miletrack.app.domain.model.DriveCategory
import com.miletrack.app.domain.model.AmountTally
import com.miletrack.app.domain.model.MileageRates
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class CsvDriveRow(
    val startTimeMillis: Long,
    val endTimeMillis: Long,
    val startAddress: String,
    val endAddress: String,
    val distanceMiles: Double,
    val category: DriveCategory,
    val purposeNotes: String,
    val organization: String = "",
    /** Which phone the trip came from; only shown in combined two-phone reports. */
    val source: String = "",
    /** Changed by hand, and the user wants that marked. */
    val edited: Boolean = false,
)

data class CsvExportResult(
    val csv: String,
    val totalPersonalMiles: Double,
    val totalBusinessMiles: Double,
    val totalVolunteerMiles: Double = 0.0,
    /** Dollars per category, only for categories with a rate. */
    val amounts: Map<DriveCategory, Double> = emptyMap(),
)

class CsvExporter(
    private val zoneId: ZoneId = ZoneId.systemDefault(),
    private val rates: MileageRates = MileageRates(),
    private val use24HourTime: Boolean = true,
) {
    private val dateFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    private val timeFmt = DateTimeFormatter.ofPattern(
        if (use24HourTime) "HH:mm" else "h:mm a",
    )

    fun export(rows: List<CsvDriveRow>): CsvExportResult {
        var personal = 0.0
        var business = 0.0
        var volunteer = 0.0
        val amounts = AmountTally()
        val ratesUsed = mutableMapOf<DriveCategory, MutableSet<Double>>()
        val includePhone = rows.any { it.source.isNotBlank() }
        // A column of its own, so the miles stay plain numbers a spreadsheet can add up.
        val includeEdited = rows.any { it.edited }
        val sb = StringBuilder()
        sb.appendLine(
            "Date,Start Time,End Time,Start Address,End Address,Miles,Category,Organization/Client,Purpose/Notes" +
                (if (includePhone) ",Phone" else "") + (if (includeEdited) ",Edited" else ""),
        )
        for (row in rows.sortedBy { it.startTimeMillis }) {
            val start = Instant.ofEpochMilli(row.startTimeMillis).atZone(zoneId)
            val end = Instant.ofEpochMilli(row.endTimeMillis).atZone(zoneId)
            val catLabel = row.category.label
            val rate = rates.perMile(row.category, row.startTimeMillis, zoneId)
            amounts.add(row.category, row.distanceMiles, rate)
            if (rate != null) ratesUsed.getOrPut(row.category) { mutableSetOf() } += rate
            when (row.category) {
                DriveCategory.PERSONAL -> personal += row.distanceMiles
                DriveCategory.BUSINESS -> business += row.distanceMiles
                DriveCategory.VOLUNTEER -> volunteer += row.distanceMiles
                DriveCategory.UNCLASSIFIED -> {}
            }
            val cells = mutableListOf(
                escape(dateFmt.format(start)),
                escape(timeFmt.format(start)),
                escape(timeFmt.format(end)),
                escape(row.startAddress),
                escape(row.endAddress),
                "%.2f".format(row.distanceMiles),
                escape(catLabel),
                escape(row.organization),
                escape(row.purposeNotes),
            )
            if (includePhone) cells += escape(row.source)
            if (includeEdited) cells += if (row.edited) "*" else ""
            sb.appendLine(cells.joinToString(","))
        }
        if (includeEdited) sb.appendLine(escape(TripEdits.REPORT_NOTE))
        sb.appendLine()
        sb.appendLine("Summary")
        sb.appendLine("Personal miles,${"%.2f".format(personal)}")
        sb.appendLine("Business miles,${"%.2f".format(business)}")
        sb.appendLine("Volunteer miles,${"%.2f".format(volunteer)}")
        val dollars = amounts.toMap()
        dollars.forEach { (category, amount) ->
            val used = ratesUsed.getValue(category)
            val rateLabel = if (used.size == 1) "@ ${MileageRates.format(used.first())}/mi" else "rate on each trip's date"
            sb.appendLine("${category.label} amount ($rateLabel),${"%.2f".format(amount)}")
        }
        if (dollars.isNotEmpty()) sb.appendLine(escape(MileageRates.REPORT_NOTE))
        return CsvExportResult(sb.toString(), personal, business, volunteer, dollars)
    }

    private fun escape(value: String): String {
        val needsQuotes = value.contains(',') || value.contains('"') || value.contains('\n')
        return if (needsQuotes) {
            "\"${value.replace("\"", "\"\"")}\""
        } else {
            value
        }
    }
}