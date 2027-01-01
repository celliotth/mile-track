package com.miletrack.app.domain.export

import com.miletrack.app.data.local.DriveEntity
import com.miletrack.app.domain.model.DriveCategory
import com.miletrack.app.domain.model.MileageRates
import com.miletrack.app.domain.places.PlaceLabelCandidate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class MileageReportTest {
    private val zone = ZoneId.of("America/Chicago")
    private val dec1 = java.time.LocalDate.of(2026, 12, 1).atStartOfDay(zone).toInstant().toEpochMilli()
    private val jan1 = java.time.LocalDate.of(2027, 1, 1).atStartOfDay(zone).toInstant().toEpochMilli()
    private val home = PlaceLabelCandidate("Home", 35.0, -95.0, 200.0)

    private fun drive(hoursIn: Long, miles: Double, cat: DriveCategory, notes: String = "") = DriveEntity(
        startTimeMillis = dec1 + hoursIn * 3_600_000,
        endTimeMillis = dec1 + hoursIn * 3_600_000 + 1_800_000,
        startLatitude = 35.0,
        startLongitude = -95.0,
        endLatitude = 36.0,
        endLongitude = -96.0,
        startAddress = "1 Home St",
        endAddress = "2 Office, Tulsa",
        distanceMiles = miles,
        category = cat,
        purposeNotes = notes,
    )

    private fun report(rates: MileageRates = OWN) = MileageReportBuilder.build(
        periodLabel = "December 2026",
        fromMillis = dec1,
        toMillisExclusive = jan1,
        drives = listOf(
            drive(30, 10.0, DriveCategory.VOLUNTEER, "Troop meeting"),
            drive(8, 20.0, DriveCategory.BUSINESS),
            drive(50, 5.0, DriveCategory.PERSONAL),
        ),
        places = listOf(home),
        rates = rates,
        zone = zone,
        now = Instant.ofEpochMilli(jan1),
    )

    @Test
    fun totalsAndAmounts() {
        val r = report()
        assertEquals(35.0, r.totalMiles, 0.001)
        assertEquals(10.0, r.amounts.getValue(DriveCategory.BUSINESS), 0.001)
        assertEquals(2.0, r.amounts.getValue(DriveCategory.VOLUNTEER), 0.001)
        assertFalse(DriveCategory.PERSONAL in r.amounts) // no rate set
        assertEquals(12.0, r.totalAmount!!, 0.001)
        assertEquals("Dec 1, 2026 – Dec 31, 2026", r.rangeLabel)
        assertEquals(DriveCategory.BUSINESS, r.trips.first().category) // sorted by time
        assertEquals("Home", r.trips.first().from)
        assertEquals("2 Office, Tulsa", r.trips.first().to)
    }

    @Test
    fun tripsOnlyCsvIsJustTheList() {
        val csv = MileageReportCsv.write(report(), ReportDetail.TRIPS_ONLY)
        val lines = csv.trim().lines()
        assertEquals("Date,Start Time,End Time,From,To,Category,Miles", lines.first())
        assertEquals(5, lines.size)
        assertTrue(lines.last().startsWith("Total"))
        assertTrue(lines[1].contains("\"2 Office, Tulsa\""))
    }

    @Test
    fun fullCsvHasCategoryTotalsAndNotes() {
        val csv = MileageReportCsv.write(report(), ReportDetail.FULL)
        assertTrue(csv.contains("Business,1,20.0,$0.50 / mi,10.00"))
        assertTrue(csv.contains("Volunteer,1,10.0,$0.20 / mi,2.00"))
        assertTrue(csv.contains("Personal,1,5.0,No rate set,"))
        assertTrue(csv.contains("Troop meeting"))
    }

    @Test
    fun fileNameIsReadable() {
        assertEquals("LocalMiles-Report-December-2026.pdf", report().fileName(ReportFormat.PDF, ReportDetail.FULL))
    }

    @Test
    fun businessOnlyFilterLeavesOutOtherTrips() {
        val r = MileageReportBuilder.build(
            periodLabel = "December 2026",
            fromMillis = dec1,
            toMillisExclusive = jan1,
            drives = listOf(
                drive(8, 20.0, DriveCategory.BUSINESS).copy(organization = "Acme"),
                drive(9, 7.0, DriveCategory.BUSINESS).copy(organization = "Other Co"),
                drive(30, 10.0, DriveCategory.VOLUNTEER),
            ),
            places = listOf(home),
            rates = OWN,
            zone = zone,
            filter = ReportFilter(setOf(DriveCategory.BUSINESS), organization = "acme"),
        )
        assertEquals(1, r.tripCount)
        assertEquals(20.0, r.totalMiles, 0.001)
        assertEquals(listOf(DriveCategory.BUSINESS), r.categories.map { it.category })
        assertEquals("Business trips · acme", r.filterLabel)
        assertEquals("LocalMiles-Trips-December-2026-Business-acme.csv", r.fileName(ReportFormat.CSV, ReportDetail.TRIPS_ONLY))
    }

    private fun withOneEdited(markEdited: Boolean) = MileageReportBuilder.build(
        periodLabel = "December 2026",
        fromMillis = dec1,
        toMillisExclusive = jan1,
        drives = listOf(
            drive(8, 20.0, DriveCategory.BUSINESS).copy(edited = true),
            drive(50, 5.0, DriveCategory.PERSONAL),
        ),
        places = listOf(home),
        rates = OWN,
        zone = zone,
        markEdited = markEdited,
    )

    @Test
    fun editedTripsGetAStarAndANote() {
        val lines = MileageReportCsv.write(withOneEdited(true), ReportDetail.TRIPS_ONLY).trim().lines()
        assertEquals("Date,Start Time,End Time,From,To,Category,Miles,Edited", lines.first())
        assertTrue(lines[1].endsWith(",20.0,*"))
        assertTrue(lines[2].endsWith(",5.0,"))
        assertTrue(lines.last().startsWith("\"* Edited"))
        assertTrue(MileageReportCsv.write(withOneEdited(true), ReportDetail.FULL).contains("0.500,10.00,*"))
    }

    @Test
    fun noStarWhenTurnedOff() {
        ReportDetail.entries.forEach {
            val csv = MileageReportCsv.write(withOneEdited(false), it)
            assertTrue("*" !in csv && "Edited" !in csv)
        }
    }

    @Test
    fun personalMilesCanHaveARateToo() {
        val r = report(OWN.with(DriveCategory.PERSONAL, 0.10))
        assertEquals(0.5, r.amounts.getValue(DriveCategory.PERSONAL), 0.001)
        assertEquals(12.5, r.totalAmount!!, 0.001)
    }

    @Test
    fun aRateChangeInsideThePeriodIsPricedByDate() {
        // The business trip is on December 1; the new rate starts the day after.
        val r = report(OWN.with(DriveCategory.BUSINESS, 0.90, java.time.LocalDate.of(2026, 12, 2)))
        assertEquals(10.0, r.amounts.getValue(DriveCategory.BUSINESS), 0.001)
    }

    @Test
    fun withoutRatesThereAreNoAmountsAndNoNote() {
        val r = report(MileageRates())
        assertEquals(null, r.totalAmount)
        val csv = MileageReportCsv.write(r, ReportDetail.FULL)
        assertTrue(csv.contains("Category,Trips,Miles\n"))
        assertTrue(csv.contains("Business,1,20.0\n"))
        assertTrue(csv.contains("Total,3,35.0\n"))
        assertTrue(csv.lines().any { it.endsWith("Purpose/Notes,Miles") })
        assertFalse(csv.contains(MileageRates.REPORT_NOTE))
    }

    /** Google Play rejected LocalMiles twice over government rates, so reports must not bring any up. */
    @Test
    fun reportsCreditTheRatesToTheUserAndNameNoAgency() {
        val csv = MileageReportCsv.write(report(), ReportDetail.FULL)
        assertTrue(csv.trim().lines().last().contains("Check your local rules and laws"))
        listOf("IRS", "irs.gov", "deduct", "tax").forEach { assertFalse(it, csv.contains(it, ignoreCase = true)) }
    }

    private companion object {
        val OWN = MileageRates.of(DriveCategory.BUSINESS to 0.50, DriveCategory.VOLUNTEER to 0.20)
    }
}
