package com.miletrack.app.domain.export

import com.miletrack.app.domain.model.DriveCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CsvExporterTest {
    @Test
    fun exportsIrsColumnsAndSummary() {
        val exporter = CsvExporter(mileageRatePerMile = 0.70)
        val result = exporter.export(
            listOf(
                CsvDriveRow(1_700_000_000_000, 1_700_000_360_000, "Home", "Client", 12.5, DriveCategory.BUSINESS, "Site visit"),
                CsvDriveRow(1_700_001_000_000, 1_700_001_200_000, "Store", "Home", 3.2, DriveCategory.PERSONAL, ""),
            ),
        )
        assertTrue(result.csv.contains("Date,Start Time,End Time"))
        assertEquals(12.5, result.totalBusinessMiles, 0.001)
        assertEquals(3.2, result.totalPersonalMiles, 0.001)
        assertEquals(8.75, result.businessDeductionEstimate, 0.001)
        assertTrue(result.csv.contains("Business deduction estimate"))
    }
}