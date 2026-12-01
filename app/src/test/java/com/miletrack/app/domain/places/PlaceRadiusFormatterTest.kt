package com.miletrack.app.domain.places

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaceRadiusFormatterTest {
    @Test
    fun clampLimitsRadius() {
        assertEquals(25.0, PlaceRadiusFormatter.clampMeters(1.0), 0.001)
        assertEquals(2000.0, PlaceRadiusFormatter.clampMeters(5000.0), 0.001)
    }

    @Test
    fun imperialSliderShowsFeet() {
        val label = PlaceRadiusFormatter.sliderLabel(200.0, useMetric = false)
        assertTrue(label.contains("ft"))
        assertEquals(false, label.contains("m"))
    }

    @Test
    fun smallPresetShows330FeetWhenImperial() {
        val label = PlaceRadiusFormatter.presetChipLabel(PlaceRadiusPreset.SMALL, useMetric = false)
        assertEquals("Small (~330 ft)", label)
    }

    @Test
    fun customPresetChipIsPlainCustom() {
        assertEquals("Custom", PlaceRadiusFormatter.presetChipLabel(PlaceRadiusPreset.CUSTOM, false))
    }
}