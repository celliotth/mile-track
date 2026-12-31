package com.miletrack.app.domain.reporting

import com.miletrack.app.data.local.DriveEntity
import com.miletrack.app.domain.model.DriveCategory
import com.miletrack.app.domain.model.MileageRates
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class DashboardAggregatorTest {
    @Test
    fun aggregatesTotalsAndComparison() {
        val zone = ZoneId.of("UTC")
        val period = PeriodRangeCalculator.period(SummaryPeriodKind.MONTH, LocalDate.of(2026, 11, 1), zone)
        val previous = PeriodRangeCalculator.previousPeriod(period)
        val drives = listOf(
            drive(1000, 2.0, DriveCategory.BUSINESS),
            drive(2000, 1.0, DriveCategory.PERSONAL),
        )
        val prevDrives = listOf(drive(500, 1.0, DriveCategory.BUSINESS))
        val data = DashboardAggregator.aggregate(period, drives, prevDrives, OWN)
        assertEquals(3.0, data.totals.totalMiles, 0.001)
        assertEquals(2.0, data.totals.businessMiles, 0.001)
        assertEquals(2, data.totals.driveCount)
        assertEquals(1.0, data.totals.amounts.getValue(DriveCategory.BUSINESS), 0.001)
        assertEquals(200.0, data.comparison?.totalMilesDeltaPercent!!, 0.1)
    }

    private fun drive(start: Long, miles: Double, category: DriveCategory) = DriveEntity(
        startTimeMillis = start,
        endTimeMillis = start + 60_000,
        startLatitude = 0.0,
        startLongitude = 0.0,
        endLatitude = 0.01,
        endLongitude = 0.01,
        startAddress = "A",
        endAddress = "B",
        distanceMiles = miles,
        category = category,
    )

    @Test
    fun volunteerMilesTrackedSeparatelyFromBusiness() {
        val zone = ZoneId.of("UTC")
        val period = PeriodRangeCalculator.period(SummaryPeriodKind.MONTH, LocalDate.of(2026, 11, 1), zone)
        val drives = listOf(
            drive(1000, 2.0, DriveCategory.BUSINESS),
            drive(2000, 5.0, DriveCategory.VOLUNTEER),
        )
        val data = DashboardAggregator.aggregate(period, drives, emptyList(), OWN)
        assertEquals(7.0, data.totals.totalMiles, 0.001)
        assertEquals(5.0, data.totals.volunteerMiles, 0.001)
        assertEquals(1.0, data.totals.amounts.getValue(DriveCategory.BUSINESS), 0.001)
        assertEquals(1.0, data.totals.amounts.getValue(DriveCategory.VOLUNTEER), 0.001)
        assertEquals(5.0, data.categorySlices.single { it.category == DriveCategory.VOLUNTEER }.miles, 0.001)
        assertEquals(7.0, data.bars.sumOf { it.totalMiles }, 0.001)
    }

    @Test
    fun monthHasOneBarPerDayInOrder() {
        val zone = ZoneId.of("UTC")
        val period = PeriodRangeCalculator.period(SummaryPeriodKind.MONTH, LocalDate.of(2026, 12, 1), zone)
        val day3 = LocalDate.of(2026, 12, 3).atStartOfDay(zone).toInstant().toEpochMilli() + 3_600_000
        val data = DashboardAggregator.aggregate(period, listOf(drive(day3, 20.0, DriveCategory.PERSONAL)), emptyList(), OWN)
        assertEquals(31, data.bars.size)
        assertEquals("1", data.bars.first().label)
        assertEquals("31", data.bars.last().label)
        assertEquals(20.0, data.bars[2].totalMiles, 0.001)
    }

    @Test
    fun topDestinationsUseSavedPlaceNames() {
        val zone = ZoneId.of("UTC")
        val period = PeriodRangeCalculator.period(SummaryPeriodKind.MONTH, LocalDate.of(2026, 11, 1), zone)
        val home = com.miletrack.app.domain.places.PlaceLabelCandidate("Home", 0.01, 0.01, 200.0)
        val data = DashboardAggregator.aggregate(
            period,
            listOf(drive(1000, 2.0, DriveCategory.PERSONAL)),
            emptyList(),
            MileageRates(),
            placeLabels = listOf(home),
        )
        assertEquals("Home", data.insights.topDestinations.single().first)
    }

    private companion object {
        val OWN = MileageRates.of(DriveCategory.BUSINESS to 0.50, DriveCategory.VOLUNTEER to 0.20)
    }
}
