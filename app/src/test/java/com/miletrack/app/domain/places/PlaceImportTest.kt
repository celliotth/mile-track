package com.miletrack.app.domain.places

import com.miletrack.app.data.backup.BackupPlaces
import com.miletrack.app.data.backup.BackupPlacesFinder
import com.miletrack.app.data.local.PlaceEntity
import com.miletrack.app.data.settings.UserSettings
import com.miletrack.app.domain.backup.BackupCodec
import com.miletrack.app.domain.backup.MileTrackBackupFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class PlaceImportTest {
    private val office = PlaceEntity(id = 5, name = "Office", formattedAddress = "1 Main", latitude = 36.15, longitude = -95.99, organization = "Acme")
    private val warehouse = PlaceEntity(id = 9, name = "Warehouse", latitude = 36.10, longitude = -95.85, radiusMeters = 300.0)
    private val asImported = listOf(office.copy(id = 0), warehouse.copy(id = 0))

    @Test
    fun readsThePlacesInABackupOrASharedList() {
        val backup = MileTrackBackupFile(
            exportedAtMillis = 1, appVersion = "test", drives = emptyList(),
            places = listOf(office, warehouse, warehouse.copy(id = 10)), rules = emptyList(), settings = UserSettings(),
        )
        assertEquals(asImported, PlaceListShare.decode(BackupCodec.encode(backup)))
        assertEquals(asImported, PlaceListShare.decode(PlaceListShare.encode(listOf(office, warehouse), "Mine")))
    }

    @Test
    fun refusesOtherFiles() {
        listOf("not json", "{}", """{"places":[]}""").forEach {
            assertThrows(IllegalStateException::class.java) { PlaceListShare.decode(it) }
        }
    }

    @Test
    fun knowsWhichPlacesAreAlreadySaved() {
        assertTrue(PlaceImportMatcher.isSaved(listOf(office), office.copy(name = "HQ", formattedAddress = "")))
        assertTrue(PlaceImportMatcher.isSaved(listOf(office), office.copy(name = "OFFICE", latitude = 37.0)))
        assertFalse(PlaceImportMatcher.isSaved(listOf(office), warehouse))
    }

    @Test
    fun listsTheNewestBackupOfEachSetOfPlaces() {
        val old = BackupPlaces(1, true, asImported)
        val same = BackupPlaces(3, false, asImported.reversed())
        val fewer = BackupPlaces(2, false, asImported.take(1))
        assertEquals(listOf(same, fewer), BackupPlacesFinder.newestOfEach(listOf(old, fewer, same)))
    }

    @Test
    fun readsWhenABackupWasMadeFromItsName() {
        assertEquals(1_767_225_600_000, BackupPlacesFinder.takenAt("localmiles-backup-2026-01-01T00-00-00Z.json"))
        assertEquals(1_767_225_600_000, BackupPlacesFinder.takenAt("miletrack-backup-2026-01-01T00-00-00Z (1).json"))
        assertNull(BackupPlacesFinder.takenAt("notes.json"))
    }
}
