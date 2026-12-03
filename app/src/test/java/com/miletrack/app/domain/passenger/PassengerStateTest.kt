package com.miletrack.app.domain.passenger

import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PassengerStateTest {
    private val zone = ZoneId.of("America/Chicago")
    private val nineAm = ZonedDateTime.of(2026, 12, 3, 9, 0, 0, 0, zone)
    private val ms = { z: ZonedDateTime -> z.toInstant().toEpochMilli() }

    @Test
    fun thisRideDropsTheNextFinishedTrip() {
        val s = PassengerState.start(PassengerChoice.THIS_RIDE, nineAm)
        assertTrue(s.isOn(ms(nineAm.plusHours(5))))
        assertTrue(s.shouldDiscard(ms(nineAm.minusMinutes(10)), ms(nineAm.plusMinutes(20))))
        assertEquals("this ride", s.describe(ms(nineAm), zone, false, Locale.US))
    }

    @Test
    fun untilNoonCoversTripsInTheWindowOnly() {
        val s = PassengerState.start(PassengerChoice.UNTIL_NOON, nineAm)
        assertTrue(s.shouldDiscard(ms(nineAm.plusHours(1)), ms(nineAm.plusHours(2))))
        assertFalse(s.shouldDiscard(ms(nineAm.minusHours(2)), ms(nineAm.minusHours(1))))
        assertFalse(s.shouldDiscard(ms(nineAm.plusHours(4)), ms(nineAm.plusHours(5))))
        assertFalse(s.isOn(ms(nineAm.plusHours(3).plusMinutes(1))))
        assertEquals("until 12:00 PM", s.describe(ms(nineAm), zone, false, Locale.US))
    }

    @Test
    fun restOfDayEndsAtMidnight() {
        val s = PassengerState.start(PassengerChoice.REST_OF_DAY, nineAm)
        assertTrue(s.shouldDiscard(ms(nineAm.withHour(22)), ms(nineAm.withHour(23))))
        assertFalse(s.isOn(ms(nineAm.plusDays(1).withHour(0).plusMinutes(1))))
        assertEquals("the rest of today", s.describe(ms(nineAm), zone, false, Locale.US))
    }

    @Test
    fun offDropsNothing() {
        assertFalse(PassengerState.OFF.isOn(ms(nineAm)))
        assertFalse(PassengerState.OFF.shouldDiscard(ms(nineAm), ms(nineAm.plusHours(1))))
    }

    @Test
    fun noonOnlyOfferedInTheMorning() {
        assertTrue(PassengerChoice.UNTIL_NOON in PassengerState.choicesAt(nineAm))
        assertFalse(PassengerChoice.UNTIL_NOON in PassengerState.choicesAt(nineAm.withHour(14)))
    }
}
