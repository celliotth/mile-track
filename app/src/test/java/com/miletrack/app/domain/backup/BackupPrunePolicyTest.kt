package com.miletrack.app.domain.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupPrunePolicyTest {
    @Test
    fun pruneNeverTargetsReportsSubfolderOrReportNames() {
        val entries = listOf(
            REPORTS_SUBFOLDER to "MileTrack-2026-11.csv",
            REPORTS_SUBFOLDER to "MileTrack-2026-11-v2.csv",
            REPORTS_SUBFOLDER to "MileTrack-Year-2026.csv",
            BACKUPS_SUBFOLDER to "${BACKUP_FILE_PREFIX}2026-01-01T12-00-00Z.json",
            BACKUPS_SUBFOLDER to "${BACKUP_FILE_PREFIX}2026-01-02T12-00-00Z.json",
            BACKUPS_SUBFOLDER to "notes.txt",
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
                BACKUPS_SUBFOLDER,
                "MileTrack-2026-11.csv",
            ),
        )
        assertTrue(
            BackupPrunePolicy.shouldPruneBackupFile(
                BACKUPS_SUBFOLDER,
                "${BACKUP_FILE_PREFIX}test.json",
            ),
        )
        assertFalse(
            BackupPrunePolicy.shouldPruneBackupFile(
                REPORTS_SUBFOLDER,
                "${BACKUP_FILE_PREFIX}test.json",
            ),
        )
    }
}