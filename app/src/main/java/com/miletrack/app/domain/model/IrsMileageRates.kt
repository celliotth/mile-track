package com.miletrack.app.domain.model

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * IRS standard business mileage rates by effective date (irs.gov "Standard mileage rates").
 * The IRS sometimes changes the rate mid-year (July 2022, July 2026), so the rate must be
 * picked per trip date. Add a row here when the IRS announces a new rate.
 */
object IrsMileageRates {
    private data class Period(val from: LocalDate, val businessPerMile: Double)

    private val business = listOf(
        Period(LocalDate.of(2022, 1, 1), 0.585),
        Period(LocalDate.of(2022, 7, 1), 0.625),
        Period(LocalDate.of(2023, 1, 1), 0.655),
        Period(LocalDate.of(2024, 1, 1), 0.67),
        Period(LocalDate.of(2025, 1, 1), 0.70),
        Period(LocalDate.of(2026, 1, 1), 0.725),
        Period(LocalDate.of(2026, 7, 1), 0.76),
    )

    /** Rate in effect on [date]; dates before the table use the oldest row, later dates the newest. */
    fun businessRateOn(date: LocalDate): Double =
        business.lastOrNull { !date.isBefore(it.from) }?.businessPerMile ?: business.first().businessPerMile

    /** When the rate returned by [businessRateOn] for [date] took effect. */
    fun effectiveFrom(date: LocalDate): LocalDate =
        business.lastOrNull { !date.isBefore(it.from) }?.from ?: business.first().from
}

/** Business $/mile for a trip starting at a given time. */
fun interface MileageRateResolver {
    fun businessRate(startTimeMillis: Long): Double

    /** True when the rate is the IRS's; false when it is one the user typed in. */
    val fromIrs: Boolean get() = false

    companion object {
        fun fixed(ratePerMile: Double) = MileageRateResolver { ratePerMile }

        fun irs(zone: ZoneId = ZoneId.systemDefault()): MileageRateResolver = object : MileageRateResolver {
            override val fromIrs = true

            override fun businessRate(startTimeMillis: Long): Double =
                IrsMileageRates.businessRateOn(Instant.ofEpochMilli(startTimeMillis).atZone(zone).toLocalDate())
        }

        fun from(useIrsRates: Boolean, customRate: Double, zone: ZoneId = ZoneId.systemDefault()) =
            if (useIrsRates) irs(zone) else fixed(customRate)
    }
}
