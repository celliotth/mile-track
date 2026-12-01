package com.miletrack.app.domain.map

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MapRecenterPolicyTest {
  private val baseLat = 37.7749
  private val baseLon = -122.4194

  @Test
  fun noRecenterWhenWithinThreshold() {
    val closeLat = baseLat + 0.0005 // ~55 m north
    assertFalse(
      MapRecenterPolicy.shouldRecenter(baseLat, baseLon, closeLat, baseLon),
    )
  }

  @Test
  fun recenterWhenBeyondThreshold() {
    val farLat = baseLat + 0.003 // ~330 m north
    assertTrue(
      MapRecenterPolicy.shouldRecenter(baseLat, baseLon, farLat, baseLon),
    )
  }

  @Test
  fun noRecenterAtExactlyThreshold() {
    val barelyLat = baseLat + (MapRecenterPolicy.DEFAULT_THRESHOLD_METERS / 111_320.0)
    assertFalse(
      MapRecenterPolicy.shouldRecenter(baseLat, baseLon, barelyLat, baseLon),
    )
  }
}