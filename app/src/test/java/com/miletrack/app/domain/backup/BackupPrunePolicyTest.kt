package com.miletrack.app.domain.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupPrunePolicyTest {
    @Test
    fun pruneNeverTargetsReportsSubfolderOrReportNames() {
        val entries = listOf(
            MONTHLY_SUBFOLDER to "MileTrack-2026-11.csv",
            MONTHLY_SUBFOLDER to "MileTrack-2026-11-v2.csv",
            YEARLY_SUBFOLDER to "MileTrack-Year-2026.csv",
            DAILY_BACKUPS_SUBFOLDER to "${BACKUP_FILE_PREFIX}2026-01-01T12-00-00Z.json",
            DAILY_BACKUPS_SUBFOLDER to "${BACKUP_FILE_PREFIX}2026-01-02T12-00-00Z.json",
            DAILY_BACKUPS_SUBFOLDER to "notes.txt",
        )
        val deletable = BackupPrunePolicy.fileNamesEligibleForPrune(entries, keepCount = 1)
        assertEquals(
            listOf("${BACKUP_FILE_PREFIX}2026-01-01T12-00-00Z.json"),
            deletable,
        )
        assertFalse(deletable.any { ReportNaming.isAnyReportFile(it) })
    }

    @Test
    fun shouldPruneBackupFileRejectsReportsEvenInBackupsFolder() {
        assertFalse(
            BackupPrunePolicy.shouldPruneBackupFile(
                DAILY_BACKUPS_SUBFOLDER,
                "MileTrack-2026-11.csv",
            ),
        )
        assertTrue(
            BackupPrunePolicy.shouldPruneBackupFile(
                DAILY_BACKUPS_SUBFOLDER,
                "${BACKUP_FILE_PREFIX}test.json",
            ),
        )
        assertTrue(
            BackupPrunePolicy.shouldPruneBackupFile(
                LEGACY_BACKUPS_SUBFOLDER,
                "${BACKUP_FILE_PREFIX}test.json",
            ),
        )
        assertFalse(
            BackupPrunePolicy.shouldPruneBackupFile(
                MONTHLY_SUBFOLDER,
                "${BACKUP_FILE_PREFIX}test.json",
            ),
        )
    }

    @Test
    fun pruneKeepsNewestAcrossOldAndNewBackupNames() {
        val entries = listOf(
            DAILY_BACKUPS_SUBFOLDER to "miletrack-backup-2026-12-01T12-00-00Z.json",
            DAILY_BACKUPS_SUBFOLDER to "miletrack-backup-2026-12-02T12-00-00Z.json",
            DAILY_BACKUPS_SUBFOLDER to "localmiles-backup-2026-12-03T12-00-00Z.json",
            DAILY_BACKUPS_SUBFOLDER to "LocalMiles-2026-11.csv",
        )
        val deletable = BackupPrunePolicy.fileNamesEligibleForPrune(entries, keepCount = 2)
        assertEquals(listOf("miletrack-backup-2026-12-01T12-00-00Z.json"), deletable)
        assertTrue(ReportNaming.isAnyReportFile("LocalMiles-2026-11.csv"))
        assertTrue(ReportNaming.isAnyReportFile("MileTrack-Year-2026-v2.csv"))
    }
}
