package com.miletrack.app.domain.passenger

import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** How long passenger mode lasts once it is turned on. */
enum class PassengerChoice(val label: String) {
    THIS_RIDE("Just this ride"),
    TWO_HOURS("For 2 hours"),
    UNTIL_NOON("Until noon"),
    REST_OF_DAY("Rest of today"),
}

/**
 * Passenger mode: while it is on, trips the phone detects are not saved. It can cover one ride
 * (the current one, or the next one if nothing is being tracked) or a stretch of time.
 */
data class PassengerState(
    /** When passenger mode was turned on (epoch millis); 0 when off. */
    val fromMillis: Long = 0L,
    /** When a timed passenger mode ends (epoch millis); 0 when not timed. */
    val untilMillis: Long = 0L,
    /** Only the current (or next) ride; turns itself off once that ride ends. */
    val oneRide: Boolean = false,
) {
    fun isOn(nowMillis: Long): Boolean = oneRide || nowMillis < untilMillis

    /** Whether a finished trip from [startMillis] to [endMillis] should be dropped. */
    fun shouldDiscard(startMillis: Long, endMillis: Long): Boolean =
        oneRide || (untilMillis > 0 && startMillis < untilMillis && endMillis > fromMillis)

    /** e.g. "this ride" or "until 12:00 PM"; null when off. */
    fun describe(nowMillis: Long, zone: ZoneId, use24h: Boolean, locale: Locale = Locale.getDefault()): String? {
        if (oneRide) return "this ride"
        if (!isOn(nowMillis)) return null
        val end = Instant.ofEpochMilli(untilMillis).atZone(zone)
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        if (end.toLocalDate().isAfter(today) && end.toLocalTime() == LocalTime.MIDNIGHT) return "the rest of today"
        val time = DateTimeFormatter.ofPattern(if (use24h) "HH:mm" else "h:mm a", locale).format(end)
        return if (end.toLocalDate() == today) "until $time" else "until tomorrow $time"
    }

    companion object {
        val OFF = PassengerState()

        fun start(choice: PassengerChoice, now: ZonedDateTime): PassengerState {
            val nowMillis = now.toInstant().toEpochMilli()
            return when (choice) {
                PassengerChoice.THIS_RIDE -> PassengerState(fromMillis = nowMillis, oneRide = true)
                PassengerChoice.TWO_HOURS -> PassengerState(nowMillis, nowMillis + 2 * 3_600_000L)
                PassengerChoice.UNTIL_NOON -> PassengerState(
                    nowMillis,
                    now.toLocalDate().atTime(12, 0).atZone(now.zone).toInstant().toEpochMilli(),
                )
                PassengerChoice.REST_OF_DAY -> PassengerState(
                    nowMillis,
                    now.toLocalDate().plusDays(1).atStartOfDay(now.zone).toInstant().toEpochMilli(),
                )
            }
        }

        /** The choices that make sense right now ("Until noon" only in the morning). */
        fun choicesAt(now: ZonedDateTime): List<PassengerChoice> =
            PassengerChoice.entries.filter { it != PassengerChoice.UNTIL_NOON || now.toLocalTime() < LocalTime.of(11, 30) }
    }
}
