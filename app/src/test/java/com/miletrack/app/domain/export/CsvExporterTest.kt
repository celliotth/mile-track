package com.miletrack.app.domain.export

import com.miletrack.app.domain.model.DriveCategory
import com.miletrack.app.domain.model.MileageRates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CsvExporterTest {
    @Test
    fun exportsColumnsAndSummary() {
        val exporter = CsvExporter(rates = OWN)
        val result = exporter.export(
            listOf(
                CsvDriveRow(1_700_000_000_000, 1_700_000_360_000, "Home", "Client", 12.5, DriveCategory.BUSINESS, "Site visit"),
                CsvDriveRow(1_700_001_000_000, 1_700_001_200_000, "Store", "Home", 3.2, DriveCategory.PERSONAL, ""),
            ),
        )
        assertTrue(result.csv.contains("Date,Start Time,End Time"))
        assertEquals(12.5, result.totalBusinessMiles, 0.001)
        assertEquals(3.2, result.totalPersonalMiles, 0.001)
        assertEquals(6.25, result.amounts.getValue(DriveCategory.BUSINESS), 0.001)
        assertTrue(result.csv.contains("Business amount (@ $0.50/mi),6.25"))
    }

    @Test
    fun withoutRatesThereAreNoAmounts() {
        val csv = CsvExporter().export(
            listOf(CsvDriveRow(1_700_000_000_000, 1_700_000_360_000, "Home", "Client", 12.5, DriveCategory.BUSINESS, "")),
        ).csv
        assertTrue(csv.contains("Business miles,12.50"))
        assertTrue("amount" !in csv.lowercase())
    }

    @Test
    fun volunteerMilesUseTheirOwnRate() {
        val result = CsvExporter(rates = OWN).export(
            listOf(
                CsvDriveRow(1_700_000_000_000, 1_700_000_360_000, "Home", "Scout hall", 10.0, DriveCategory.VOLUNTEER, "Troop meeting"),
                CsvDriveRow(1_700_001_000_000, 1_700_001_200_000, "Home", "Client", 4.0, DriveCategory.BUSINESS, ""),
            ),
        )
        assertEquals(10.0, result.totalVolunteerMiles, 0.001)
        assertEquals(2.0, result.amounts.getValue(DriveCategory.VOLUNTEER), 0.001)
        assertEquals(2.0, result.amounts.getValue(DriveCategory.BUSINESS), 0.001) // volunteer miles not at business rate
        assertTrue(result.csv.contains(",Volunteer,,Troop meeting"))
        assertTrue(result.csv.contains("Volunteer miles,10.00"))
    }

    @Test
    fun editedTripsAreMarkedInTheirOwnColumn() {
        val row = CsvDriveRow(1_700_000_000_000, 1_700_000_360_000, "Home", "Client", 12.5, DriveCategory.BUSINESS, "Visit")
        val marked = CsvExporter(rates = OWN).export(listOf(row.copy(edited = true))).csv
        assertTrue(marked.lines().first().endsWith("Purpose/Notes,Edited"))
        assertTrue(marked.contains(",12.50,Business,,Visit,*"))
        assertTrue(marked.contains("* Edited"))
        assertTrue("Edited" !in CsvExporter(rates = OWN).export(listOf(row)).csv)
    }

    private companion object {
        val OWN = MileageRates.of(DriveCategory.BUSINESS to 0.50, DriveCategory.VOLUNTEER to 0.20)
    }
}
