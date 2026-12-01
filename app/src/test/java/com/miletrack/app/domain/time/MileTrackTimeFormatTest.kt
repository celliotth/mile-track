package com.miletrack.app.domain.time

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

class MileTrackTimeFormatTest {
    @Test
    fun localTime12HourShowsAmPm() {
        assertEquals("9:00 AM", MileTrackTimeFormat.formatLocalTime(LocalTime.of(9, 0), use24Hour = false))
        assertEquals("5:00 PM", MileTrackTimeFormat.formatLocalTime(LocalTime.of(17, 0), use24Hour = false))
        assertEquals("2:00 AM", MileTrackTimeFormat.formatLocalTime(LocalTime.of(2, 0), use24Hour = false))
    }

    @Test
    fun localTime24HourUses24Clock() {
        assertEquals("9:00", MileTrackTimeFormat.formatLocalTime(LocalTime.of(9, 0), use24Hour = true))
        assertEquals("17:00", MileTrackTimeFormat.formatLocalTime(LocalTime.of(17, 0), use24Hour = true))
    }

    @Test
    fun tripTimestampCombinesDateAndTime12h() {
        val zdt = ZonedDateTime.of(2026, 3, 4, 17, 30, 0, 0, ZoneId.of("America/Chicago"))
        val line = MileTrackTimeFormat.formatTripTimestamp(
            zdt.toInstant().toEpochMilli(),
            ZoneId.of("America/Chicago"),
            use24Hour = false,
            locale = Locale.US,
        )
        assertTrue(line.contains("Mar 4"))
        assertTrue(line.contains("5:30 PM"))
    }
}