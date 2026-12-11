package com.miletrack.app.domain.split

import com.miletrack.app.domain.geocode.GeoDistance

data class RoutePoint(val latitude: Double, val longitude: Double, val timeMillis: Long)

/** How one trip divides at a recorded GPS point: the first part ends there, the second starts there. */
data class SplitPreview(
    val index: Int,
    val splitTimeMillis: Long,
    val firstMiles: Double,
    val secondMiles: Double,
)

object TripSplit {
    /** A trip needs a point between its start and end to split at. */
    fun canSplit(points: List<RoutePoint>): Boolean = points.size >= 3

    /** Valid split points are the inner ones (never the very first or last). */
    fun splitRange(points: List<RoutePoint>): IntRange = 1..(points.size - 2)

    /**
     * Best guess at where the user stopped: the point after the longest time gap between
     * breadcrumbs (a stop where tracking paused), falling back to the middle point.
     */
    fun suggestedIndex(points: List<RoutePoint>): Int {
        require(canSplit(points))
        var best = points.size / 2
        var bestGap = 0L
        for (i in splitRange(points)) {
            val gap = points[i].timeMillis - points[i - 1].timeMillis
            if (gap > bestGap) {
                bestGap = gap
                best = i
            }
        }
        // A gap before the last point means the stop is at the point before it.
        return best.coerceIn(splitRange(points))
    }

    /**
     * Splits [totalMiles] in proportion to the GPS distance on each side of [index], so the two
     * parts always add back up to the trip's recorded miles.
     */
    fun preview(points: List<RoutePoint>, index: Int, totalMiles: Double): SplitPreview {
        require(index in splitRange(points))
        var before = 0.0
        var after = 0.0
        for (i in 1 until points.size) {
            val d = GeoDistance.metersBetween(
                points[i - 1].latitude,
                points[i - 1].longitude,
                points[i].latitude,
                points[i].longitude,
            )
            if (i <= index) before += d else after += d
        }
        val sum = before + after
        val fraction = if (sum > 0) before / sum else index.toDouble() / (points.size - 1)
        val first = totalMiles * fraction
        return SplitPreview(index, points[index].timeMillis, first, totalMiles - first)
    }
}
