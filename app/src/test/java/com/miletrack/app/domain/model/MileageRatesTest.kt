package com.miletrack.app.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class MileageRatesTest {
    private val july1 = LocalDate.of(2026, 7, 1)

    @Test
    fun nothingIsSetUntilTheUserAddsARate() {
        val none = MileageRates()
        assertTrue(none.isEmpty)
        DriveCategory.entries.forEach { assertNull(none.perMileOn(it, july1)) }
    }

    @Test
    fun eachCategoryHasItsOwnRate() {
        val rates = MileageRates.of(DriveCategory.BUSINESS to 0.5, DriveCategory.PERSONAL to 0.1, DriveCategory.VOLUNTEER to 0.2)
        assertEquals(0.5, rates.perMileOn(DriveCategory.BUSINESS, july1)!!, 0.0)
        assertEquals(0.1, rates.perMileOn(DriveCategory.PERSONAL, july1)!!, 0.0)
        assertEquals(0.2, rates.perMileOn(DriveCategory.VOLUNTEER, july1)!!, 0.0)
        assertNull(rates.perMileOn(DriveCategory.UNCLASSIFIED, july1))
    }

    @Test
    fun aRateFromADateOnLeavesOlderTripsAlone() {
        val rates = MileageRates.of(DriveCategory.BUSINESS to 0.5).with(DriveCategory.BUSINESS, 0.6, july1)
        assertEquals(0.5, rates.perMileOn(DriveCategory.BUSINESS, july1.minusDays(1))!!, 0.0)
        assertEquals(0.6, rates.perMileOn(DriveCategory.BUSINESS, july1)!!, 0.0)
        // Setting one for all trips starts over.
        assertEquals(listOf(MileageRate(0.7)), rates.with(DriveCategory.BUSINESS, 0.7).ratesFor(DriveCategory.BUSINESS))
        // A second one with the same start replaces the first.
        assertEquals(2, rates.with(DriveCategory.BUSINESS, 0.65, july1).ratesFor(DriveCategory.BUSINESS).size)
    }

    @Test
    fun tripsBeforeTheFirstDatedRateHaveNone() {
        val rates = MileageRates().with(DriveCategory.BUSINESS, 0.6, july1)
        assertNull(rates.perMileOn(DriveCategory.BUSINESS, july1.minusDays(1)))
        assertTrue(rates.without(DriveCategory.BUSINESS, MileageRate(0.6, july1)).isEmpty)
    }

    @Test
    fun usesTheLocalDateNotUtc() {
        val chicago = ZoneId.of("America/Chicago")
        val rates = MileageRates.of(DriveCategory.BUSINESS to 0.5).with(DriveCategory.BUSINESS, 0.6, july1)
        // 9 PM June 30 in Chicago is already July 1 in UTC; the trip happened on June 30.
        val evening = ZonedDateTime.of(2026, 6, 30, 21, 0, 0, 0, chicago).toInstant().toEpochMilli()
        assertEquals(0.5, rates.perMile(DriveCategory.BUSINESS, evening, chicago)!!, 0.0)
    }

    @Test
    fun savesAndReadsBack() {
        val rates = MileageRates.of(DriveCategory.BUSINESS to 0.505, DriveCategory.VOLUNTEER to 0.2)
            .with(DriveCategory.BUSINESS, 0.6, july1)
        assertEquals(rates, MileageRates.parse(rates.encode()))
        assertEquals(MileageRates(), MileageRates.parse(MileageRates().encode()))
        assertTrue(MileageRates.parse("BUSINESS=abc;OTHER=0.5;PERSONAL=0;BUSINESS=0.5@nope;;UNCLASSIFIED=0.5").isEmpty)
    }

    @Test
    fun onlyAnOwnRateCarriesOverFromOlderVersions() {
        assertTrue(MileageRates.fromOlderVersion(usedBuiltInRates = true, customBusinessRate = 0.67).isEmpty)
        assertEquals(MileageRates.of(DriveCategory.BUSINESS to 0.5), MileageRates.fromOlderVersion(false, 0.5))
    }

    @Test
    fun formatsCentsAndTenths() {
        assertEquals("$0.50", MileageRates.format(0.5))
        assertEquals("$0.505", MileageRates.format(0.505))
    }

    /** Google Play rejected LocalMiles twice over government rates, so the app must not bring any up. */
    @Test
    fun wordingNamesNoAgencyOrTaxRule() {
        listOf(MileageRates.ADVICE, MileageRates.REPORT_NOTE).forEach {
            assertFalse(it, Regex("irs|tax|deduct|gov", RegexOption.IGNORE_CASE).containsMatchIn(it))
        }
    }
}
