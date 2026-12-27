package com.miletrack.app.data.export

import com.miletrack.app.data.DriveRepository
import com.miletrack.app.domain.export.MileageReport
import com.miletrack.app.domain.export.MileageReportBuilder
import com.miletrack.app.domain.export.MileageReportCsv
import com.miletrack.app.domain.export.ReportDetail
import com.miletrack.app.domain.export.ReportFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.time.ZoneId

/** Builds report files (PDF or CSV, full or trips only) for a date range. */
class ReportExporter(private val repository: DriveRepository) {

    suspend fun build(
        periodLabel: String,
        fromMillis: Long,
        toMillisExclusive: Long,
        use24HourTime: Boolean,
        zone: ZoneId = ZoneId.systemDefault(),
        filter: com.miletrack.app.domain.export.ReportFilter = com.miletrack.app.domain.export.ReportFilter(),
    ): MileageReport = MileageReportBuilder.build(
        filter = filter,
        periodLabel = periodLabel,
        fromMillis = fromMillis,
        toMillisExclusive = toMillisExclusive,
        drives = repository.drivesBetween(fromMillis, toMillisExclusive),
        places = repository.placeLabels(),
        rates = repository.rateResolver(),
        zone = zone,
        use24HourTime = use24HourTime,
        markEdited = repository.marksEditedTrips(),
    )

    /** Organizations and clients used on trips or saved places, for the report filter. */
    suspend fun organizations(): List<String> = repository.distinctOrganizations()

    suspend fun bytes(
        report: MileageReport,
        format: ReportFormat,
        detail: ReportDetail,
        colorOf: (com.miletrack.app.domain.model.DriveCategory) -> Int = ::defaultCategoryColor,
        accentArgb: Int = PdfReportRenderer.DEFAULT_ACCENT,
    ): ByteArray =
        withContext(Dispatchers.Default) {
            when (format) {
                ReportFormat.CSV -> MileageReportCsv.write(report, detail).toByteArray(Charsets.UTF_8)
                ReportFormat.PDF -> ByteArrayOutputStream().use { out ->
                    PdfReportRenderer(report, detail, colorOf, accentArgb).writePdf(out)
                    out.toByteArray()
                }
            }
        }
}
