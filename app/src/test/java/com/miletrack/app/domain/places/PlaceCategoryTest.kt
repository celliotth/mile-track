package com.miletrack.app.domain.places

import com.miletrack.app.data.local.PlaceEntity
import com.miletrack.app.domain.model.DriveCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaceCategoryTest {
    private val home = PlaceEntity(1, "Home", latitude = 40.0, longitude = -90.0, category = DriveCategory.PERSONAL)
    private val camp = PlaceEntity(2, "Camp", latitude = 41.0, longitude = -90.0, category = DriveCategory.VOLUNTEER)
    private val office = PlaceEntity(3, "Office", latitude = 42.0, longitude = -90.0, category = DriveCategory.BUSINESS)
    private val unmarked = PlaceEntity(4, "Shop", latitude = 43.0, longitude = -90.0)
    private val all = listOf(home, camp, office, unmarked)

    private fun suggest(from: PlaceEntity, to: PlaceEntity, places: List<PlaceEntity> = all) =
        PlaceCategory.suggest(from.latitude, from.longitude, to.latitude, to.longitude, places)

    @Test
    fun eitherEndCounts() {
        assertEquals(CategorySuggestion(DriveCategory.VOLUNTEER, "Camp"), suggest(unmarked, camp))
        assertEquals(CategorySuggestion(DriveCategory.VOLUNTEER, "Camp"), suggest(camp, unmarked))
        assertEquals("Camp is marked Volunteer", suggest(camp, unmarked)!!.reason)
    }

    @Test
    fun personalGivesWayBothWays() {
        val expected = CategorySuggestion(DriveCategory.VOLUNTEER, "Camp", "Home", DriveCategory.PERSONAL)
        assertEquals(expected, suggest(home, camp))
        assertEquals(expected, suggest(camp, home))
        assertEquals("Camp is marked Volunteer, Home is Personal", expected.reason)
    }

    @Test
    fun otherwiseTheDestinationDecides() {
        assertEquals(DriveCategory.BUSINESS, suggest(camp, office)!!.category)
        assertEquals(DriveCategory.VOLUNTEER, suggest(office, camp)!!.category)
        assertEquals(CategorySuggestion(DriveCategory.PERSONAL, "Home"), suggest(home, home))
    }

    @Test
    fun nothingWithoutAMarkedPlaceInReach() {
        assertNull(suggest(unmarked, unmarked))
        assertNull(suggest(home, camp, emptyList()))
        // About 1.1 km away, outside the 200 m radius.
        assertNull(PlaceCategory.suggest(41.01, -90.0, 43.0, -90.0, all))
        // 0,0 means the trip has no recorded location.
        val zero = camp.copy(latitude = 0.0, longitude = 0.0)
        assertNull(suggest(zero, zero, listOf(zero)))
    }

    @Test
    fun theClosestMarkedPlaceWins() {
        val near = office.copy(id = 9, latitude = 41.0005, radiusMeters = 500.0)
        assertEquals("Camp", suggest(unmarked, camp, listOf(near, camp))!!.placeName)
    }
}
