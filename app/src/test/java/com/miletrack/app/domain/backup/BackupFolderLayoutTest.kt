package com.miletrack.app.domain.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupFolderLayoutTest {
    @Test
    fun resolvePathsUseLocalMilesSubfolders() {
        val paths = BackupFolderLayout.resolve(emptyList())
        assertEquals(listOf("LocalMiles", "Monthly"), paths.monthly)
        assertEquals(listOf("LocalMiles", "Yearly"), paths.yearly)
        assertEquals(listOf("LocalMiles", "Daily Backups"), paths.dailyBackups)
        assertFalse(paths.hadLegacyLayoutAtRoot)
    }

    @Test
    fun resolveDetectsLegacyLayout() {
        val paths = BackupFolderLayout.resolve(listOf("Backups", "Photos"))
        assertTrue(paths.hadLegacyLayoutAtRoot)
        assertEquals(listOf("LocalMiles", "Monthly"), paths.monthly)
    }

    @Test
    fun existingMileTrackFolderKeepsBeingUsed() {
        val paths = BackupFolderLayout.resolve(listOf("MileTrack", "Photos"))
        assertEquals("MileTrack", paths.rootFolder)
        assertEquals(listOf("MileTrack", "Daily Backups"), paths.dailyBackups)
        assertEquals(
            listOf(listOf("MileTrack", "Monthly"), listOf("MileTrack", "Yearly"), listOf("MileTrack", "Daily Backups")),
            BackupFolderLayout.requiredSubfolders(paths.rootFolder),
        )
    }

    @Test
    fun localMilesFolderWinsWhenBothExist() {
        val paths = BackupFolderLayout.resolve(listOf("MileTrack", "LocalMiles"))
        assertEquals("LocalMiles", paths.rootFolder)
    }

    @Test
    fun displayPathShowsProviderAndFolder() {
        assertEquals("Google Drive › LocalMiles", BackupFolderLayout.displayPath("Google Drive"))
        assertEquals("My files › LocalMiles", BackupFolderLayout.displayPath(" My files "))
        assertEquals("Google Drive › MileTrack", BackupFolderLayout.displayPath("Google Drive", "MileTrack"))
    }
}
