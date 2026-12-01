package com.miletrack.app.domain.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class NightlyBackupScheduleTest {
    private val zone = ZoneId.of("America/Los_Angeles")

    @Test
    fun initialDelayTargetsLaterTodayWhenBeforeScheduledTime() {
        val now = ZonedDateTime.of(LocalDate.of(2026, 6, 15), LocalTime.of(1, 0), zone)
        val delay = NightlyBackupSchedule.initialDelayMinutes(LocalTime.of(2, 0), zone, now)
        assertEquals(60L, delay)
    }

    @Test
    fun initialDelayRollsToNextDayAfterScheduledTime() {
        val now = ZonedDateTime.of(LocalDate.of(2026, 6, 15), LocalTime.of(3, 0), zone)
        val delay = NightlyBackupSchedule.initialDelayMinutes(LocalTime.of(2, 0), zone, now)
        assertEquals(23 * 60L, delay)
    }

    @Test
    fun minutesSinceMidnightRoundTrip() {
        val t = LocalTime.of(2, 30)
        assertEquals(150, NightlyBackupSchedule.minutesSinceMidnight(t))
        assertEquals(t, NightlyBackupSchedule.localTimeFromMinutes(150))
    }

    @Test
    fun defaultNightlyTimeIsTwoAm() {
        assertEquals(LocalTime.of(2, 0), NightlyBackupSchedule.localTimeFromMinutes(DEFAULT_NIGHTLY_BACKUP_MINUTES))
    }

    @Test
    fun initialDelayNeverNegative() {
        val now = ZonedDateTime.of(LocalDate.of(2026, 6, 15), LocalTime.of(2, 0), zone)
        val delay = NightlyBackupSchedule.initialDelayMinutes(LocalTime.of(2, 0), zone, now)
        assertTrue(delay >= 0)
    }
}