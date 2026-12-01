package com.miletrack.app.domain.backup

import com.miletrack.app.data.settings.UserSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BackupContentFingerprintTest {
  @Test
    fun fingerprintIgnoresExportedAtMillis() {
        val settings = UserSettings()
        val a = MileTrackBackupFile(
            exportedAtMillis = 1L,
            appVersion = "1.0",
            drives = emptyList(),
            places = emptyList(),
            rules = emptyList(),
            settings = settings,
        )
        val b = a.copy(exportedAtMillis = 99L, appVersion = "2.0")
        assertEquals(BackupContentFingerprint.compute(a), BackupContentFingerprint.compute(b))
    }

    @Test
    fun fingerprintChangesWhenDrivesChange() {
        val settings = UserSettings()
        val base = MileTrackBackupFile(
            exportedAtMillis = 1L,
            appVersion = "1.0",
            drives = emptyList(),
            places = emptyList(),
            rules = emptyList(),
            settings = settings,
        )
        val withDrive = base.copy(
            drives = listOf(
                com.miletrack.app.data.local.DriveEntity(
                    id = 1,
                    startTimeMillis = 0,
                    endTimeMillis = 1,
                    startLatitude = 0.0,
                    startLongitude = 0.0,
                    endLatitude = 0.0,
                    endLongitude = 0.0,
                    startAddress = "a",
                    endAddress = "b",
                    distanceMiles = 1.0,
                    category = com.miletrack.app.domain.model.DriveCategory.PERSONAL,
                    purposeNotes = "",
                    isManual = false,
                    appliedRuleId = null,
                ),
            ),
        )
        assertNotEquals(BackupContentFingerprint.compute(base), BackupContentFingerprint.compute(withDrive))
    }
}