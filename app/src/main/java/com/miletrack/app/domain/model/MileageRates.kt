package com.miletrack.app.domain.model

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/** What the user wants a mile to be worth, for trips from [from] on; null [from] means every trip. */
data class MileageRate(val perMile: Double, val from: LocalDate? = null)

/**
 * The rates the user typed in, one list per category. LocalMiles has no rates of its own: a
 * category without one simply has no dollar amounts. A category can hold several rates with
 * different start dates, so changing a rate doesn't rewrite the amounts of older trips.
 */
data class MileageRates(private val byCategory: Map<DriveCategory, List<MileageRate>> = emptyMap()) {
    val isEmpty: Boolean get() = byCategory.values.all { it.isEmpty() }

    /** Categories with at least one rate, in the order they are shown. */
    val categories: List<DriveCategory> get() = CATEGORIES.filter { ratesFor(it).isNotEmpty() }

    /** Oldest first. */
    fun ratesFor(category: DriveCategory): List<MileageRate> = byCategory[category].orEmpty()

    /** Rate for a trip on [date], or null when the user hasn't set one that covers it. */
    fun perMileOn(category: DriveCategory, date: LocalDate): Double? =
        ratesFor(category).lastOrNull { it.from == null || !date.isBefore(it.from) }?.perMile

    /** Rate for a trip that started at [startTimeMillis], by the date it was in [zone]. */
    fun perMile(category: DriveCategory, startTimeMillis: Long, zone: ZoneId = ZoneId.systemDefault()): Double? =
        if (ratesFor(category).isEmpty()) {
            null
        } else {
            perMileOn(category, Instant.ofEpochMilli(startTimeMillis).atZone(zone).toLocalDate())
        }

    /** Adds a rate from a date on, replacing one with the same start. A null [from] replaces them all. */
    fun with(category: DriveCategory, perMile: Double, from: LocalDate? = null): MileageRates {
        if (category !in CATEGORIES || !isValid(perMile)) return this
        val kept = if (from == null) emptyList() else ratesFor(category).filter { it.from != from }
        return MileageRates(byCategory + (category to sorted(kept + MileageRate(perMile, from))))
    }

    fun without(category: DriveCategory, rate: MileageRate): MileageRates =
        MileageRates((byCategory + (category to ratesFor(category) - rate)).filterValues { it.isNotEmpty() })

    /** For settings and backups: "BUSINESS=0.5;BUSINESS=0.6@2026-07-01". */
    fun encode(): String = CATEGORIES.flatMap { c ->
        ratesFor(c).map { r -> "${c.name}=${r.perMile}" + (r.from?.let { "@$it" } ?: "") }
    }.joinToString(";")

    companion object {
        /** Categories that can have a rate: all but trips that aren't sorted yet. */
        val CATEGORIES = listOf(DriveCategory.BUSINESS, DriveCategory.PERSONAL, DriveCategory.VOLUNTEER)

        const val KM_PER_MILE = 1.609344

        /** Shown wherever a rate is typed in. LocalMiles deliberately never names or suggests a rate. */
        const val ADVICE = "LocalMiles doesn't set or suggest rates. Check your local rules and laws for the rate that applies to you."

        /** One line for reports that have dollar amounts. */
        const val REPORT_NOTE = "Amounts are estimates that use the rates entered in LocalMiles. " +
            "Check your local rules and laws for the rate that applies to you."

        /** Bigger than any real rate, so it catches a missed decimal point. */
        private const val MAX_PER_MILE = 100.0

        fun isValid(perMile: Double) = perMile > 0 && perMile < MAX_PER_MILE

        fun of(vararg rates: Pair<DriveCategory, Double>) =
            rates.fold(MileageRates()) { all, (category, perMile) -> all.with(category, perMile) }

        /** Reads [encode]; anything unreadable is skipped. */
        fun parse(raw: String?): MileageRates = MileageRates(
            raw.orEmpty().split(';').mapNotNull { part ->
                val category = CATEGORIES.firstOrNull { it.name == part.substringBefore('=') } ?: return@mapNotNull null
                val value = part.substringAfter('=', "")
                val perMile = value.substringBefore('@').toDoubleOrNull()?.takeIf(::isValid) ?: return@mapNotNull null
                val from = if ('@' in value) {
                    runCatching { LocalDate.parse(value.substringAfter('@')) }.getOrNull() ?: return@mapNotNull null
                } else {
                    null
                }
                category to MileageRate(perMile, from)
            }.groupBy({ it.first }, { it.second }).mapValues { sorted(it.value) },
        )

        /**
         * Rates from a version that had a built-in rate table and one custom business rate. Only the
         * rate the user chose themselves carries over.
         */
        fun fromOlderVersion(usedBuiltInRates: Boolean, customBusinessRate: Double?): MileageRates =
            if (usedBuiltInRates || customBusinessRate == null) {
                MileageRates()
            } else {
                MileageRates().with(DriveCategory.BUSINESS, customBusinessRate)
            }

        /** "$0.50" or "$0.505": cents, and tenths of a cent only when there are any. */
        fun format(rate: Double): String {
            val text = String.format(Locale.US, "%.3f", rate)
            return "$" + if (text.endsWith("0")) text.dropLast(1) else text
        }

        private fun sorted(rates: List<MileageRate>) = rates.sortedBy { it.from ?: LocalDate.MIN }
    }
}

/** Dollar amount for each category that has trips with a rate; categories without one are left out. */
class AmountTally {
    private val sums = linkedMapOf<DriveCategory, Double>()

    fun add(category: DriveCategory, miles: Double, perMile: Double?) {
        if (perMile != null) sums[category] = (sums[category] ?: 0.0) + miles * perMile
    }

    fun toMap(): Map<DriveCategory, Double> = MileageRates.CATEGORIES.mapNotNull { c -> sums[c]?.let { c to it } }.toMap()
}
