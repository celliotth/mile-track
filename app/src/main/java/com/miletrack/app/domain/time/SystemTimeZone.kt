package com.miletrack.app.domain.time

import java.time.ZoneId
import java.util.Locale
import java.util.TimeZone

object SystemTimeZone {
    fun currentZoneId(): ZoneId = ZoneId.systemDefault()

    fun displayName(locale: Locale = Locale.getDefault()): String {
        val tz = TimeZone.getTimeZone(currentZoneId())
        return tz.getDisplayName(tz.inDaylightTime(java.util.Date()), TimeZone.LONG, locale)
    }
}