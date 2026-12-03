package com.miletrack.app.domain.reporting

import com.miletrack.app.data.local.DriveEntity
import com.miletrack.app.domain.model.DriveCategory
import com.miletrack.app.domain.model.MileageRateResolver
import com.miletrack.app.domain.model.MileageRates
import com.miletrack.app.domain.places.PlaceLabelCandidate
import com.miletrack.app.domain.places.SavedPlaceLabel
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale
data class MileageTotals(
    val totalMiles: Double,
    val businessMiles: Double,
    val personalMiles: Double,
    val unclassifiedMiles: Double,
    val driveCount: Int,
    /** Business miles × the user's business rate. */
    val deductionEstimate: Double,
    val volunteerMiles: Double = 0.0,
    /** Volunteer miles × the IRS charitable rate. */
    val volunteerDeductionEstimate: Double = 0.0,
)

data class PeriodComparison(
    val current: MileageTotals,
    val previous: MileageTotals,
    val totalMilesDeltaPercent: Double?,
)

data class SubPeriodBar(
    val label: String,
    val businessMiles: Double,
    val personalMiles: Double,
    val unclassifiedMiles: Double,
    val volunteerMiles: Double = 0.0,
) {
    val totalMiles: Double get() = businessMiles + personalMiles + unclassifiedMiles + volunteerMiles
}

data class CategorySlice(
    val category: DriveCategory,
    val miles: Double,
)

data class DashboardInsights(
    val topDestinations: List<Pair<String, Double>>,
    val longestDriveMiles: Double?,
    val averageDriveMiles: Double?,
    val busiestDayLabel: String?,
)

data class DashboardData(
    val totals: MileageTotals,
    val comparison: PeriodComparison?,
    val bars: List<SubPeriodBar>,
    val categorySlices: List<CategorySlice>,
    val insights: DashboardInsights,
)

object DashboardAggregator {
    fun aggregate(
        period: ReportingPeriod,
        drives: List<DriveEntity>,
        previousDrives: List<DriveEntity>,
        mileageRate: Double,
        locale: Locale = Locale.getDefault(),
    ): DashboardData = aggregate(period, drives, previousDrives, MileageRateResolver.fixed(mileageRate), locale)

    fun aggregate(
        period: ReportingPeriod,
        drives: List<DriveEntity>,
        previousDrives: List<DriveEntity>,
        rates: MileageRateResolver,
        locale: Locale = Locale.getDefault(),
        placeLabels: List<PlaceLabelCandidate> = emptyList(),
    ): DashboardData {
        val totals = totalsFor(drives, rates)
        val previousTotals = totalsFor(previousDrives, rates)
        val comparison = PeriodComparison(
            current = totals,
            previous = previousTotals,
            totalMilesDeltaPercent = percentDelta(previousTotals.totalMiles, totals.totalMiles),
        )
        return DashboardData(
            totals = totals,
            comparison = comparison,
            bars = subPeriodBars(period, drives, locale),
            categorySlices = categorySlices(totals),
            insights = insights(period, drives, locale, placeLabels),
        )
    }

    private fun totalsFor(drives: List<DriveEntity>, rates: MileageRateResolver): MileageTotals {
        var businessDeduction = 0.0
        var personal = 0.0
        var business = 0.0
        var unclassified = 0.0
        var volunteer = 0.0
        for (d in drives) {
            when (d.category) {
                DriveCategory.PERSONAL -> personal += d.distanceMiles
                DriveCategory.BUSINESS -> {
                    business += d.distanceMiles
                    businessDeduction += d.distanceMiles * rates.businessRate(d.startTimeMillis)
                }
                DriveCategory.VOLUNTEER -> volunteer += d.distanceMiles
                DriveCategory.UNCLASSIFIED -> unclassified += d.distanceMiles
            }
        }
        val total = personal + business + unclassified + volunteer
        return MileageTotals(
            totalMiles = total,
            businessMiles = business,
            personalMiles = personal,
            unclassifiedMiles = unclassified,
            driveCount = drives.size,
            deductionEstimate = businessDeduction,
            volunteerMiles = volunteer,
            volunteerDeductionEstimate = volunteer * MileageRates.CHARITABLE_PER_MILE,
        )
    }

    private fun percentDelta(previous: Double, current: Double): Double? {
        if (previous <= 0.0) return null
        return ((current - previous) / previous) * 100.0
    }

    private fun subPeriodBars(
        period: ReportingPeriod,
        drives: List<DriveEntity>,
        locale: Locale,
    ): List<SubPeriodBar> {
        val zone = period.zone
        val start = Instant.ofEpochMilli(period.fromMillis).atZone(zone).toLocalDate()
        val endExclusive = Instant.ofEpochMilli(period.toMillis).atZone(zone).toLocalDate()

        // Every slot in the period gets a bar, even empty ones, so the x-axis is a real timeline.
        val buckets = linkedMapOf<String, SubPeriodBar>()
        when (period.kind) {
            SummaryPeriodKind.DAY -> for (h in 0 until 24) {
                val label = PeriodRangeCalculator.subPeriodBucketLabel(period.kind, start, h, locale)
                buckets[label] = SubPeriodBar(label, 0.0, 0.0, 0.0)
            }
            SummaryPeriodKind.WEEK, SummaryPeriodKind.MONTH -> {
                var d = start
                while (d.isBefore(endExclusive)) {
                    val label = PeriodRangeCalculator.subPeriodBucketLabel(period.kind, d, locale = locale)
                    buckets.getOrPut(label) { SubPeriodBar(label, 0.0, 0.0, 0.0) }
                    d = d.plusDays(1)
                }
            }
            SummaryPeriodKind.QUARTER, SummaryPeriodKind.YEAR -> {
                var d = start.withDayOfMonth(1)
                while (d.isBefore(endExclusive)) {
                    val label = PeriodRangeCalculator.subPeriodBucketLabel(period.kind, d, locale = locale)
                    buckets.getOrPut(label) { SubPeriodBar(label, 0.0, 0.0, 0.0) }
                    d = d.plusMonths(1)
                }
            }
        }

        fun add(label: String, category: DriveCategory, miles: Double) {
            val bar = buckets.getOrDefault(label, SubPeriodBar(label, 0.0, 0.0, 0.0))
            buckets[label] = when (category) {
                DriveCategory.BUSINESS -> bar.copy(businessMiles = bar.businessMiles + miles)
                DriveCategory.PERSONAL -> bar.copy(personalMiles = bar.personalMiles + miles)
                DriveCategory.VOLUNTEER -> bar.copy(volunteerMiles = bar.volunteerMiles + miles)
                DriveCategory.UNCLASSIFIED -> bar.copy(unclassifiedMiles = bar.unclassifiedMiles + miles)
            }
        }

        for (d in drives) {
            val zdt = Instant.ofEpochMilli(d.startTimeMillis).atZone(zone)
            val label = PeriodRangeCalculator.subPeriodBucketLabel(period.kind, zdt.toLocalDate(), zdt.hour, locale)
            add(label, d.category, d.distanceMiles)
        }
        return buckets.values.toList()
    }

    private fun categorySlices(totals: MileageTotals): List<CategorySlice> = listOf(
        CategorySlice(DriveCategory.BUSINESS, totals.businessMiles),
        CategorySlice(DriveCategory.PERSONAL, totals.personalMiles),
        CategorySlice(DriveCategory.VOLUNTEER, totals.volunteerMiles),
        CategorySlice(DriveCategory.UNCLASSIFIED, totals.unclassifiedMiles),
    ).filter { it.miles > 0.0 }

    private fun insights(
        period: ReportingPeriod,
        drives: List<DriveEntity>,
        locale: Locale,
        placeLabels: List<PlaceLabelCandidate>,
    ): DashboardInsights {
        if (drives.isEmpty()) {
            return DashboardInsights(emptyList(), null, null, null)
        }
        val destinations = drives
            .mapNotNull { drive ->
                val address = SavedPlaceLabel.nameAt(drive.endLatitude, drive.endLongitude, placeLabels)
                    ?: drive.endAddress.takeIf { it.isNotBlank() }
                    ?: drive.startAddress.takeIf { it.isNotBlank() }
                address?.let { it to drive.distanceMiles }
            }
            .groupBy({ it.first }, { it.second })
            .map { (name, miles) -> name to miles.sum() }
            .sortedByDescending { it.second }
            .take(5)
        val longest = drives.maxOfOrNull { it.distanceMiles }
        val average = drives.sumOf { it.distanceMiles } / drives.size
        val busiest = drives
            .groupBy {
                PeriodRangeCalculator.instantToLocalDate(it.startTimeMillis, period.zone)
            }
            .maxByOrNull { it.value.sumOf { d -> d.distanceMiles } }
        val busiestLabel = busiest?.key?.dayOfWeek?.getDisplayName(TextStyle.FULL, locale)
        return DashboardInsights(destinations, longest, average, busiestLabel)
    }
}