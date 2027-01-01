package com.miletrack.app.domain.backup

import com.miletrack.app.data.local.DriveEntity
import com.miletrack.app.data.local.PlaceEntity
import com.miletrack.app.data.local.RuleEntity
import com.miletrack.app.data.settings.UserSettings
import com.miletrack.app.domain.model.DriveCategory
import com.miletrack.app.domain.model.RuleAnchor
import com.miletrack.app.ui.theme.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BackupCodecTest {
    @Test
    fun roundTripPreservesData() {
        val backup = MileTrackBackupFile(
            exportedAtMillis = 1_700_000_000_000,
            appVersion = "1.2.0",
            drives = listOf(
                DriveEntity(
                    id = 1,
                    startTimeMillis = 1000,
                    endTimeMillis = 2000,
                    startLatitude = 1.0,
                    startLongitude = 2.0,
                    endLatitude = 3.0,
                    endLongitude = 4.0,
                    startAddress = "A",
                    endAddress = "B",
                    distanceMiles = 12.5,
                    category = DriveCategory.BUSINESS,
                    purposeNotes = "client",
                    isManual = false,
                    appliedRuleId = 9,
                    edited = true,
                    recordedMiles = 10.1,
                ),
            ),
            places = listOf(
                PlaceEntity(2, "Office", "123 Main", 40.0, -75.0, 150.0),
            ),
            rules = listOf(
                RuleEntity(3, 2, RuleAnchor.START, DriveCategory.BUSINESS, 200.0, true, false),
            ),
            settings = UserSettings(
                themeMode = ThemeMode.DARK,
                mileageRates = rates,
                stopTimeoutMinutes = 3.5,
                markEditedTrips = false,
            ),
        )
        val decoded = BackupCodec.decode(BackupCodec.encode(backup))
        assertEquals(backup.drives, decoded.drives)
        assertEquals(backup.places, decoded.places)
        assertEquals(backup.rules, decoded.rules)
        assertEquals(backup.settings.themeMode, decoded.settings.themeMode)
        assertEquals(rates, decoded.settings.mileageRates)
        assertEquals(3.5, decoded.settings.stopTimeoutMinutes, 0.0)
        assertEquals(false, decoded.settings.markEditedTrips)
    }

    @Test
    fun roundTripPreservesRoutesOdometerAndOrganization() {
        val drive = DriveEntity(
            id = 7,
            startTimeMillis = 1000,
            endTimeMillis = 2000,
            startLatitude = 1.0,
            startLongitude = 2.0,
            endLatitude = 3.0,
            endLongitude = 4.0,
            startAddress = "A",
            endAddress = "B",
            distanceMiles = 3.0,
            category = DriveCategory.VOLUNTEER,
            organization = "Troop 123",
        )
        val backup = MileTrackBackupFile(
            exportedAtMillis = 1,
            appVersion = "test",
            drives = listOf(drive),
            places = listOf(PlaceEntity(2, "Scout hall", "1 Main", 40.0, -75.0, 150.0, organization = "Troop 123", category = DriveCategory.VOLUNTEER)),
            rules = emptyList(),
            settings = UserSettings(joinStopsMinutes = 7, carBluetoothAddresses = setOf("AA:BB")),
            routePoints = listOf(
                com.miletrack.app.data.local.DrivePointEntity(driveId = 7, timestampMillis = 1000, latitude = 1.0, longitude = 2.0),
                com.miletrack.app.data.local.DrivePointEntity(driveId = 7, timestampMillis = 1500, latitude = 2.0, longitude = 3.0),
            ),
            odometerReadings = listOf(
                com.miletrack.app.data.local.OdometerReadingEntity(timestampMillis = 5, reading = 41_234.0, note = "Jan 1"),
            ),
        )
        val decoded = BackupCodec.decode(BackupCodec.encode(backup))
        assertEquals(listOf(drive), decoded.drives)
        assertEquals(backup.places, decoded.places)
        assertEquals(backup.routePoints, decoded.routePoints)
        assertEquals(backup.odometerReadings, decoded.odometerReadings)
        assertEquals(7, decoded.settings.joinStopsMinutes)
        // Car Bluetooth pairing is per-phone and must not travel in backups.
        assertEquals(emptySet<String>(), decoded.settings.carBluetoothAddresses)
    }

    /** Older backups held one custom business rate and a switch for built-in rates. */
    @Test
    fun olderBackupsKeepOnlyTheUsersOwnRate() {
        fun ratesFrom(builtIn: Boolean): com.miletrack.app.domain.model.MileageRates {
            val json = org.json.JSONObject(
                BackupCodec.encode(
                    MileTrackBackupFile(
                        exportedAtMillis = 1, appVersion = "test", drives = emptyList(),
                        places = emptyList(), rules = emptyList(), settings = UserSettings(),
                    ),
                ),
            )
            json.getJSONObject("settings").apply {
                remove("mileageRates")
                put("mileageRate", 0.5)
                put("useIrsRates", builtIn)
            }
            return BackupCodec.decode(json.toString()).settings.mileageRates
        }
        assertEquals(true, ratesFrom(builtIn = true).isEmpty)
        assertEquals(com.miletrack.app.domain.model.MileageRates.of(DriveCategory.BUSINESS to 0.5), ratesFrom(builtIn = false))
    }

    private val rates = com.miletrack.app.domain.model.MileageRates.of(DriveCategory.BUSINESS to 0.5, DriveCategory.VOLUNTEER to 0.2)
        .with(DriveCategory.BUSINESS, 0.6, java.time.LocalDate.of(2026, 7, 1))
}
