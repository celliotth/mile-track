package com.miletrack.app.domain.time

import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

object MileTrackTimeFormat {
    fun formatLocalTime(time: LocalTime, use24Hour: Boolean, locale: Locale = Locale.US): String {
        return if (use24Hour) {
            time.format(DateTimeFormatter.ofPattern("H:mm", locale))
        } else {
            time.format(DateTimeFormatter.ofPattern("h:mm a", locale))
        }
    }

    fun formatTripTimestamp(
        epochMillis: Long,
        zoneId: ZoneId,
        use24Hour: Boolean,
        locale: Locale = Locale.US,
    ): String {
        val zdt = Instant.ofEpochMilli(epochMillis).atZone(zoneId)
        val date = zdt.format(DateTimeFormatter.ofPattern("MMM d", locale))
        val time = formatLocalTime(zdt.toLocalTime(), use24Hour, locale)
        return "$date · $time"
    }

    fun formatDateTime(
        epochMillis: Long,
        zoneId: ZoneId,
        use24Hour: Boolean,
        locale: Locale = Locale.US,
    ): String {
        val zdt = Instant.ofEpochMilli(epochMillis).atZone(zoneId)
        val date = zdt.format(DateTimeFormatter.ofPattern("yyyy-MM-dd", locale))
        val time = formatLocalTime(zdt.toLocalTime(), use24Hour, locale)
        return "$date $time"
    }
}