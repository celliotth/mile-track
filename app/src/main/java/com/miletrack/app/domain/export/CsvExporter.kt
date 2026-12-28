package com.miletrack.app.domain.export

import com.miletrack.app.domain.miles.TripEdits
import com.miletrack.app.domain.model.DriveCategory
import com.miletrack.app.domain.model.IrsSource
import com.miletrack.app.domain.model.MileageRateResolver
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
    val businessDeductionEstimate: Double,
    val totalVolunteerMiles: Double = 0.0,
    val volunteerDeductionEstimate: Double = 0.0,
)

class CsvExporter(
    private val zoneId: ZoneId = ZoneId.systemDefault(),
    private val rates: MileageRateResolver = MileageRateResolver.fixed(0.67),
    private val use24HourTime: Boolean = true,
) {
    constructor(
        zoneId: ZoneId = ZoneId.systemDefault(),
        mileageRatePerMile: Double,
        use24HourTime: Boolean = true,
    ) : this(zoneId, MileageRateResolver.fixed(mileageRatePerMile), use24HourTime)

    private val dateFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    private val timeFmt = DateTimeFormatter.ofPattern(
        if (use24HourTime) "HH:mm" else "h:mm a",
    )

    fun export(rows: List<CsvDriveRow>): CsvExportResult {
        var personal = 0.0
        var business = 0.0
        var volunteer = 0.0
        var businessDeduction = 0.0
        val businessRatesUsed = sortedSetOf<Double>()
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
            when (row.category) {
                DriveCategory.PERSONAL -> personal += row.distanceMiles
                DriveCategory.BUSINESS -> {
                    business += row.distanceMiles
                    val rate = rates.businessRate(row.startTimeMillis)
                    businessRatesUsed += rate
                    businessDeduction += row.distanceMiles * rate
                }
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
        val rateLabel = when (businessRatesUsed.size) {
            0 -> "@ $${"%.3f".format(rates.businessRate(System.currentTimeMillis()))}/mi"
            1 -> "@ $${"%.3f".format(businessRatesUsed.first())}/mi"
            else -> "IRS rate on each trip's date"
        }
        sb.appendLine("Business deduction estimate ($rateLabel),${"%.2f".format(businessDeduction)}")
        val volunteerDeduction = volunteer * MileageRates.CHARITABLE_PER_MILE
        sb.appendLine(
            "Volunteer (charitable) deduction estimate (@ $${"%.2f".format(MileageRates.CHARITABLE_PER_MILE)}/mi)," +
                "%.2f".format(volunteerDeduction),
        )
        sb.appendLine(escape(IrsSource.reportNote(rates.fromIrs)))
        return CsvExportResult(
            sb.toString(),
            personal,
            business,
            businessDeduction,
            volunteer,
            volunteerDeduction,
        )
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