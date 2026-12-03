package com.miletrack.app.domain.places

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SavedPlaceLabelTest {
    private val home = PlaceLabelCandidate("Home", 35.8730, -95.9300, 200.0)
    private val office = PlaceLabelCandidate("BOK Tower", 36.1560, -95.9910, 400.0)
    private val lobby = PlaceLabelCandidate("Lobby", 36.1561, -95.9911, 50.0)

    @Test
    fun namesTheSavedPlaceThePointIsInside() {
        assertEquals("Home", SavedPlaceLabel.nameAt(35.8731, -95.9301, listOf(home, office)))
    }

    @Test
    fun nullWhenNotAtAnySavedPlace() {
        assertNull(SavedPlaceLabel.nameAt(36.0000, -96.0000, listOf(home, office)))
    }

    @Test
    fun closestWinsWhenPlacesOverlap() {
        assertEquals("Lobby", SavedPlaceLabel.nameAt(36.1561, -95.9911, listOf(office, lobby)))
    }

    @Test
    fun noLocationMeansNoLabel() {
        assertNull(SavedPlaceLabel.nameAt(0.0, 0.0, listOf(PlaceLabelCandidate("Null Island", 0.0, 0.0, 500.0))))
    }
}
