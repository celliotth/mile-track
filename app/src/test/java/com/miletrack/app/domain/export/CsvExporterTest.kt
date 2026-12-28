package com.miletrack.app.domain.export

import com.miletrack.app.domain.model.DriveCategory
import com.miletrack.app.domain.model.MileageRateResolver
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

    @Test
    fun rateSourceMatchesTheRateSetting() {
        val rows = listOf(
            CsvDriveRow(1_700_000_000_000, 1_700_000_360_000, "Home", "Client", 12.5, DriveCategory.BUSINESS, ""),
        )
        fun note(useIrsRates: Boolean) =
            CsvExporter(rates = MileageRateResolver.from(useIrsRates, 0.50)).export(rows).csv.trim().lines().last()
        assertTrue(note(useIrsRates = true).contains("Source of standard mileage rates: https://www.irs.gov/"))
        assertTrue(note(useIrsRates = false).contains("not an IRS rate"))
    }

    @Test
    fun volunteerMilesUseIrsCharitableRate() {
        val result = CsvExporter(mileageRatePerMile = 0.725).export(
            listOf(
                CsvDriveRow(1_700_000_000_000, 1_700_000_360_000, "Home", "Scout hall", 10.0, DriveCategory.VOLUNTEER, "Troop meeting"),
                CsvDriveRow(1_700_001_000_000, 1_700_001_200_000, "Home", "Client", 4.0, DriveCategory.BUSINESS, ""),
            ),
        )
        assertEquals(10.0, result.totalVolunteerMiles, 0.001)
        assertEquals(1.40, result.volunteerDeductionEstimate, 0.001)
        assertEquals(2.90, result.businessDeductionEstimate, 0.001) // volunteer miles not at business rate
        assertTrue(result.csv.contains(",Volunteer,,Troop meeting"))
        assertTrue(result.csv.contains("Volunteer miles,10.00"))
    }

    @Test
    fun editedTripsAreMarkedInTheirOwnColumn() {
        val row = CsvDriveRow(1_700_000_000_000, 1_700_000_360_000, "Home", "Client", 12.5, DriveCategory.BUSINESS, "Visit")
        val marked = CsvExporter(mileageRatePerMile = 0.70).export(listOf(row.copy(edited = true))).csv
        assertTrue(marked.lines().first().endsWith("Purpose/Notes,Edited"))
        assertTrue(marked.contains(",12.50,Business,,Visit,*"))
        assertTrue(marked.contains("* Edited"))
        assertTrue("Edited" !in CsvExporter(mileageRatePerMile = 0.70).export(listOf(row)).csv)
    }
}
