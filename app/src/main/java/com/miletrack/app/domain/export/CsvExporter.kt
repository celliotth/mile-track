package com.miletrack.app.domain.export

import com.miletrack.app.domain.model.DriveCategory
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
    private val mileageRatePerMile: Double = 0.67,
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
        val sb = StringBuilder()
        sb.appendLine("Date,Start Time,End Time,Start Address,End Address,Miles,Category,Purpose/Notes")
        for (row in rows.sortedBy { it.startTimeMillis }) {
            val start = Instant.ofEpochMilli(row.startTimeMillis).atZone(zoneId)
            val end = Instant.ofEpochMilli(row.endTimeMillis).atZone(zoneId)
            val catLabel = row.category.label
            when (row.category) {
                DriveCategory.PERSONAL -> personal += row.distanceMiles
                DriveCategory.BUSINESS -> business += row.distanceMiles
                DriveCategory.VOLUNTEER -> volunteer += row.distanceMiles
                DriveCategory.UNCLASSIFIED -> {}
            }
            sb.appendLine(
                listOf(
                    escape(dateFmt.format(start)),
                    escape(timeFmt.format(start)),
                    escape(timeFmt.format(end)),
                    escape(row.startAddress),
                    escape(row.endAddress),
                    "%.2f".format(row.distanceMiles),
                    escape(catLabel),
                    escape(row.purposeNotes),
                ).joinToString(","),
            )
        }
        sb.appendLine()
        sb.appendLine("Summary")
        sb.appendLine("Personal miles,${"%.2f".format(personal)}")
        sb.appendLine("Business miles,${"%.2f".format(business)}")
        sb.appendLine("Volunteer miles,${"%.2f".format(volunteer)}")
        sb.appendLine(
            "Business deduction estimate (@ $${"%.2f".format(mileageRatePerMile)}/mi)," +
                "${"%.2f".format(business * mileageRatePerMile)}",
        )
        val volunteerDeduction = volunteer * MileageRates.CHARITABLE_PER_MILE
        sb.appendLine(
            "Volunteer (charitable) deduction estimate (@ $${"%.2f".format(MileageRates.CHARITABLE_PER_MILE)}/mi)," +
                "%.2f".format(volunteerDeduction),
        )
        return CsvExportResult(
            sb.toString(),
            personal,
            business,
            business * mileageRatePerMile,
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