package com.miletrack.app.domain.reporting

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

class PeriodRangeCalculatorTest {
    private val zone = ZoneId.of("America/Los_Angeles")

    @Test
    fun monthBoundsAreHalfOpen() {
        val anchor = LocalDate.of(2026, 11, 15)
        val period = PeriodRangeCalculator.period(SummaryPeriodKind.MONTH, anchor, zone)
        assertEquals("Nov 2026", period.label)
        val nov1 = LocalDate.of(2026, 11, 1).atStartOfDay(zone).toInstant().toEpochMilli()
        val dec1 = LocalDate.of(2026, 12, 1).atStartOfDay(zone).toInstant().toEpochMilli()
        assertEquals(nov1, period.fromMillis)
        assertEquals(dec1, period.toMillis)
    }

    @Test
    fun quarterLabelAndRange() {
        val anchor = LocalDate.of(2026, 11, 5)
        val period = PeriodRangeCalculator.period(SummaryPeriodKind.QUARTER, anchor, zone)
        assertEquals("Q4 2026", period.label)
        val qStart = LocalDate.of(2026, 10, 1).atStartOfDay(zone).toInstant().toEpochMilli()
        val qEnd = LocalDate.of(2027, 1, 1).atStartOfDay(zone).toInstant().toEpochMilli()
        assertEquals(qStart, period.fromMillis)
        assertEquals(qEnd, period.toMillis)
    }

    @Test
    fun weekStartsOnLocaleFirstDay() {
        val locale = Locale.US
        assertEquals(DayOfWeek.SUNDAY, PeriodRangeCalculator.weekStartDay(locale))
        val wednesday = LocalDate.of(2026, 11, 26)
        val period = PeriodRangeCalculator.period(SummaryPeriodKind.WEEK, wednesday, zone, locale)
        val expectedStart = wednesday.with(
            java.time.temporal.TemporalAdjusters.previousOrSame(PeriodRangeCalculator.weekStartDay(locale)),
        )
        assertTrue(period.label.startsWith("Week of "))
        assertEquals(expectedStart.atStartOfDay(zone).toInstant().toEpochMilli(), period.fromMillis)
    }
}