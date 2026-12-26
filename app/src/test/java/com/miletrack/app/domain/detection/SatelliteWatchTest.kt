package com.miletrack.app.domain.detection

import com.miletrack.app.domain.detection.SatelliteWatch.Action
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SatelliteWatchTest {
    private val watch = SatelliteWatch()
    private val minute = 60_000L

    @Test
    fun asksAgainWithGrowingPausesAndWarnsOnce() {
        watch.onRequested(0)
        val actions = (0L..40L).map { it to watch.check(it * minute, driving = true) }.filter { it.second != Action.NONE }
        assertEquals(listOf(1L, 3L, 7L, 15L, 30L), actions.map { it.first })
        assertEquals(1, actions.count { it.second == Action.ASK_AGAIN_AND_WARN })
        assertEquals(Action.ASK_AGAIN_AND_WARN, actions[1].second)
    }

    @Test
    fun gpsThatRunsWithoutSeeingTheSkyIsLeftAlone() {
        watch.onRequested(0)
        for (second in 1L..1_800L) {
            assertFalse(watch.onSign(second * 1_000))
            assertEquals(Action.NONE, watch.check(second * 1_000, driving = true))
        }
    }

    @Test
    fun noticesGpsThatStopsPartWay() {
        watch.onRequested(0)
        watch.onSign(10 * minute)
        assertEquals(Action.NONE, watch.check(10 * minute + 30_000, driving = true))
        assertEquals(Action.ASK_AGAIN, watch.check(11 * minute, driving = true))
        assertEquals(Action.ASK_AGAIN_AND_WARN, watch.check(13 * minute, driving = true))
        assertTrue(watch.onSign(14 * minute))
        assertFalse(watch.onSign(15 * minute))
    }

    @Test
    fun askingAgainKeepsCountingTheSilence() {
        watch.onRequested(0)
        watch.onRequested(5 * minute)
        assertEquals(6 * minute, watch.silentMillis(6 * minute))
    }

    @Test
    fun saysNothingWhenGpsIsNotNeededOrNotDriving() {
        assertEquals(Action.NONE, watch.check(minute, driving = true))
        watch.onRequested(0)
        assertEquals(Action.ASK_AGAIN, watch.check(5 * minute, driving = false))
        watch.onReleased()
        assertNull(watch.silentMillis(9 * minute))
        assertEquals(Action.NONE, watch.check(60 * minute, driving = true))
    }
}
