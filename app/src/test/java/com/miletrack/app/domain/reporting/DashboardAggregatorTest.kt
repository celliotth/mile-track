package com.miletrack.app.domain.reporting

import com.miletrack.app.data.local.DriveEntity
import com.miletrack.app.domain.model.DriveCategory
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
        val data = DashboardAggregator.aggregate(period, drives, prevDrives, 0.67)
        assertEquals(3.0, data.totals.totalMiles, 0.001)
        assertEquals(2.0, data.totals.businessMiles, 0.001)
        assertEquals(2, data.totals.driveCount)
        assertEquals(1.34, data.totals.deductionEstimate, 0.001)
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
    fun volunteerMilesTrackedSeparatelyFromBusinessDeduction() {
        val zone = ZoneId.of("UTC")
        val period = PeriodRangeCalculator.period(SummaryPeriodKind.MONTH, LocalDate.of(2026, 11, 1), zone)
        val drives = listOf(
            drive(1000, 2.0, DriveCategory.BUSINESS),
            drive(2000, 5.0, DriveCategory.VOLUNTEER),
        )
        val data = DashboardAggregator.aggregate(period, drives, emptyList(), 0.67)
        assertEquals(7.0, data.totals.totalMiles, 0.001)
        assertEquals(5.0, data.totals.volunteerMiles, 0.001)
        assertEquals(1.34, data.totals.deductionEstimate, 0.001)
        assertEquals(0.70, data.totals.volunteerDeductionEstimate, 0.001)
        assertEquals(5.0, data.categorySlices.single { it.category == DriveCategory.VOLUNTEER }.miles, 0.001)
        assertEquals(7.0, data.bars.sumOf { it.totalMiles }, 0.001)
    }
}
