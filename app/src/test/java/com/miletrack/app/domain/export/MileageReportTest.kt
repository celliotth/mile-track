package com.miletrack.app.domain.export

import com.miletrack.app.data.local.DriveEntity
import com.miletrack.app.domain.model.DriveCategory
import com.miletrack.app.domain.model.MileageRateResolver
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

    private fun report(rates: MileageRateResolver = MileageRateResolver.fixed(0.70)) = MileageReportBuilder.build(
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
    fun totalsAndDeductions() {
        val r = report()
        assertEquals(35.0, r.totalMiles, 0.001)
        assertEquals(14.0, r.businessDeduction, 0.001)
        assertEquals(1.4, r.charitableDeduction, 0.001)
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
        assertTrue(csv.contains("Business,1,20.0,$0.700 / mi,14.00"))
        assertTrue(csv.contains("Volunteer,1,10.0,$0.14 / mi,1.40"))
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
            rates = MileageRateResolver.fixed(0.70),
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
        rates = MileageRateResolver.fixed(0.70),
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
        assertTrue(MileageReportCsv.write(withOneEdited(true), ReportDetail.FULL).contains("0.700,14.00,*"))
    }

    @Test
    fun noStarWhenTurnedOff() {
        ReportDetail.entries.forEach {
            val csv = MileageReportCsv.write(withOneEdited(false), it)
            assertTrue("*" !in csv && "Edited" !in csv)
        }
    }

    /** Google Play rejected 1.9.97 for IRS rates without a .gov source and a "not a government app" note. */
    @Test
    fun reportsWithRatesNameTheirIrsSource() {
        val note = MileageReportCsv.write(report(MileageRateResolver.irs(zone)), ReportDetail.FULL).trim().lines().last()
        assertTrue(note.contains("Source of standard mileage rates: https://www.irs.gov/tax-professionals/standard-mileage-rates"))
        assertTrue(note.contains("not a government app"))
    }

    @Test
    fun reportsWithTheUsersOwnRateDoNotCreditItToTheIrs() {
        val note = MileageReportCsv.write(report(), ReportDetail.FULL).trim().lines().last()
        assertTrue(note.contains("not an IRS rate"))
        assertFalse(note.contains("Source of standard mileage rates"))
        assertTrue(note.contains("Source of the charitable rate: https://www.irs.gov/tax-professionals/standard-mileage-rates"))
        assertTrue(note.contains("not a government app"))
    }
}
