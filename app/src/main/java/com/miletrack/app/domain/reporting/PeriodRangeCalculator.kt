package com.miletrack.app.domain.reporting

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.Year
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.IsoFields
import java.time.temporal.TemporalAdjusters
import java.time.temporal.WeekFields
import java.util.Locale

enum class SummaryPeriodKind {
    DAY,
    WEEK,
    MONTH,
    QUARTER,
    YEAR,
}

data class ReportingPeriod(
    val kind: SummaryPeriodKind,
    val anchor: LocalDate,
    val zone: ZoneId,
    val fromMillis: Long,
    val toMillis: Long,
    val label: String,
)

object PeriodRangeCalculator {
    fun period(
        kind: SummaryPeriodKind,
        anchor: LocalDate,
        zone: ZoneId = ZoneId.systemDefault(),
        locale: Locale = Locale.getDefault(),
    ): ReportingPeriod {
        val (from, toExclusive, label) = when (kind) {
            SummaryPeriodKind.DAY -> dayRange(anchor, zone)
            SummaryPeriodKind.WEEK -> weekRange(anchor, zone, locale)
            SummaryPeriodKind.MONTH -> monthRange(YearMonth.from(anchor), zone)
            SummaryPeriodKind.QUARTER -> quarterRange(anchor, zone)
            SummaryPeriodKind.YEAR -> yearRange(Year.from(anchor), zone)
        }
        return ReportingPeriod(
            kind = kind,
            anchor = anchor,
            zone = zone,
            fromMillis = from,
            toMillis = toExclusive,
            label = label,
        )
    }

    fun shiftAnchor(kind: SummaryPeriodKind, anchor: LocalDate, delta: Int): LocalDate =
        when (kind) {
            SummaryPeriodKind.DAY -> anchor.plusDays(delta.toLong())
            SummaryPeriodKind.WEEK -> anchor.plusWeeks(delta.toLong())
            SummaryPeriodKind.MONTH -> anchor.plusMonths(delta.toLong())
            SummaryPeriodKind.QUARTER -> anchor.plusMonths((3L * delta))
            SummaryPeriodKind.YEAR -> anchor.plusYears(delta.toLong())
        }

    fun previousPeriod(period: ReportingPeriod, locale: Locale = Locale.getDefault()): ReportingPeriod =
        period(
            period.kind,
            shiftAnchor(period.kind, period.anchor, -1),
            period.zone,
            locale,
        )

    fun subPeriodBucketLabel(
        kind: SummaryPeriodKind,
        bucketStart: LocalDate,
        hourOfDay: Int = 0,
        locale: Locale = Locale.getDefault(),
    ): String = when (kind) {
        SummaryPeriodKind.DAY -> "%02d:00".format(hourOfDay)
        SummaryPeriodKind.WEEK -> bucketStart.dayOfWeek.getDisplayName(
            java.time.format.TextStyle.SHORT,
            locale,
        )
        SummaryPeriodKind.MONTH -> bucketStart.dayOfMonth.toString()
        SummaryPeriodKind.QUARTER, SummaryPeriodKind.YEAR ->
            bucketStart.month.getDisplayName(java.time.format.TextStyle.SHORT, locale)
    }

    private fun dayRange(day: LocalDate, zone: ZoneId): Triple<Long, Long, String> {
        val from = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val to = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val label = day.format(java.time.format.DateTimeFormatter.ofPattern("MMM d, yyyy"))
        return Triple(from, to, label)
    }

    private fun weekRange(anchor: LocalDate, zone: ZoneId, locale: Locale): Triple<Long, Long, String> {
        val firstDow = WeekFields.of(locale).firstDayOfWeek
        val start = anchor.with(TemporalAdjusters.previousOrSame(firstDow))
        val end = start.plusWeeks(1)
        val from = start.atStartOfDay(zone).toInstant().toEpochMilli()
        val to = end.atStartOfDay(zone).toInstant().toEpochMilli()
        val label = "Week of ${start.format(java.time.format.DateTimeFormatter.ofPattern("MMM d, yyyy"))}"
        return Triple(from, to, label)
    }

    private fun monthRange(month: YearMonth, zone: ZoneId): Triple<Long, Long, String> {
        val from = month.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val to = month.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
        return Triple(from, to, month.format(java.time.format.DateTimeFormatter.ofPattern("MMM yyyy")))
    }

    private fun quarterRange(anchor: LocalDate, zone: ZoneId): Triple<Long, Long, String> {
        val quarter = anchor.get(IsoFields.QUARTER_OF_YEAR)
        val year = anchor.year
        val startMonth = ((quarter - 1) * 3) + 1
        val start = LocalDate.of(year, startMonth, 1)
        val end = start.plusMonths(3)
        val from = start.atStartOfDay(zone).toInstant().toEpochMilli()
        val to = end.atStartOfDay(zone).toInstant().toEpochMilli()
        return Triple(from, to, "Q$quarter $year")
    }

    private fun yearRange(year: Year, zone: ZoneId): Triple<Long, Long, String> {
        val from = year.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val to = year.plusYears(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
        return Triple(from, to, year.toString())
    }

    fun weekStartDay(locale: Locale = Locale.getDefault()): DayOfWeek =
        WeekFields.of(locale).firstDayOfWeek

    fun instantToLocalDate(millis: Long, zone: ZoneId): LocalDate =
        Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
}