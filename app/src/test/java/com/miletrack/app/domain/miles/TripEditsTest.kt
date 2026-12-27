package com.miletrack.app.domain.miles

import com.miletrack.app.data.local.DriveEntity
import com.miletrack.app.domain.model.DriveCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TripEditsTest {
    private val trip = DriveEntity(
        id = 1,
        startTimeMillis = 1_000,
        endTimeMillis = 2_000,
        startLatitude = 35.0,
        startLongitude = -95.0,
        endLatitude = 35.1,
        endLongitude = -95.0,
        startAddress = "1 Wrong St",
        endAddress = "2 Main St",
        distanceMiles = 8.0,
        category = DriveCategory.UNCLASSIFIED,
    )

    @Test
    fun sortingATripIsNotAnEdit() {
        val sorted = trip.copy(category = DriveCategory.BUSINESS, purposeNotes = "Visit", organization = "Acme")
        val saved = TripEdits.mark(trip, sorted)
        assertFalse(saved.edited)
        assertNull(saved.recordedMiles)
    }

    @Test
    fun addressTimeAndMilesAreEdits() {
        assertTrue(TripEdits.mark(trip, trip.copy(startAddress = "3 Right St")).edited)
        assertTrue(TripEdits.mark(trip, trip.copy(endTimeMillis = 3_000)).edited)
        assertTrue(TripEdits.mark(trip, trip.copy(distanceMiles = 12.0)).edited)
    }

    @Test
    fun theFirstRecordedMilesSurviveLaterEdits() {
        val once = TripEdits.mark(trip, trip.copy(distanceMiles = 12.0))
        // The edit screen builds the trip fresh, without the mark or the recorded miles.
        val twice = TripEdits.mark(once, trip.copy(distanceMiles = 13.0))
        assertEquals(8.0, twice.recordedMiles!!, 0.0)
        // Sorting an edited trip later keeps the mark.
        assertTrue(TripEdits.mark(once, once.copy(edited = false, category = DriveCategory.PERSONAL)).edited)
    }
}
