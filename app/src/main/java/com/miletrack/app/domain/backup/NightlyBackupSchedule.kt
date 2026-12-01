package com.miletrack.app.domain.backup

import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** Minutes since local midnight (0–1439). Default 2:00 AM = 120. */
const val DEFAULT_NIGHTLY_BACKUP_MINUTES = 2 * 60

object NightlyBackupSchedule {
    fun localTimeFromMinutes(minutesSinceMidnight: Int): LocalTime {
        val clamped = minutesSinceMidnight.coerceIn(0, 23 * 60 + 59)
        return LocalTime.of(clamped / 60, clamped % 60)
    }

    fun minutesSinceMidnight(time: LocalTime): Int = time.hour * 60 + time.minute

    /**
     * Delay until the next occurrence of [scheduledTime] in [zone] (strictly in the future unless [now] is exactly on time).
     */
    fun initialDelayUntil(
        scheduledTime: LocalTime,
        zone: ZoneId = ZoneId.systemDefault(),
        now: ZonedDateTime = ZonedDateTime.now(zone),
    ): Duration {
        var target = ZonedDateTime.of(LocalDate.from(now), scheduledTime, zone)
        if (!target.isAfter(now)) {
            target = target.plusDays(1)
        }
        return Duration.between(now, target)
    }

    fun initialDelayMinutes(
        scheduledTime: LocalTime,
        zone: ZoneId = ZoneId.systemDefault(),
        now: ZonedDateTime = ZonedDateTime.now(zone),
    ): Long = initialDelayUntil(scheduledTime, zone, now).toMinutes().coerceAtLeast(0L)
}