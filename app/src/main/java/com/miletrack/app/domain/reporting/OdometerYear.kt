package com.miletrack.app.domain.reporting

/** Year-start and year-end odometer values for a tax year, from whatever readings were logged. */
data class OdometerYear(val start: Double?, val end: Double?) {
    val milesDriven: Double? get() = if (start != null && end != null && end >= start) end - start else null

    companion object {
        /**
         * [readings] are (timestampMillis, reading). Start = last reading on/before the year began,
         * else the first reading inside the year. End = last reading inside the year.
         */
        fun from(readings: List<Pair<Long, Double>>, yearStartMillis: Long, yearEndMillis: Long): OdometerYear {
            val sorted = readings.sortedBy { it.first }
            val inYear = sorted.filter { it.first in yearStartMillis until yearEndMillis }
            val start = sorted.lastOrNull { it.first <= yearStartMillis }?.second ?: inYear.firstOrNull()?.second
            val end = inYear.lastOrNull()?.second
            return OdometerYear(start, end)
        }
    }
}
