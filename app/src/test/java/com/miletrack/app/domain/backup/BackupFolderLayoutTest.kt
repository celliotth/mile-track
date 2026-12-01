package com.miletrack.app.domain.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupFolderLayoutTest {
    @Test
    fun resolvePathsUseMileTrackSubfolders() {
        val paths = BackupFolderLayout.resolve(emptyList())
        assertEquals(listOf("MileTrack", "Monthly"), paths.monthly)
        assertEquals(listOf("MileTrack", "Yearly"), paths.yearly)
        assertEquals(listOf("MileTrack", "Daily Backups"), paths.dailyBackups)
        assertFalse(paths.hadLegacyLayoutAtRoot)
    }

    @Test
    fun resolveDetectsLegacyLayout() {
        val paths = BackupFolderLayout.resolve(listOf("Backups", "Photos"))
        assertTrue(paths.hadLegacyLayoutAtRoot)
        assertEquals(listOf("MileTrack", "Monthly"), paths.monthly)
    }

    @Test
    fun displayPathShowsProviderAndMileTrack() {
        assertEquals("Google Drive › MileTrack", BackupFolderLayout.displayPath("Google Drive"))
        assertEquals("My files › MileTrack", BackupFolderLayout.displayPath(" My files "))
    }
}