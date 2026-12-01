package com.miletrack.app.ui

import androidx.compose.runtime.compositionLocalOf
import com.miletrack.app.domain.backup.RestoreMode

data class BackupUiActions(
    val pickBackupFolder: () -> Unit,
    val pickRestoreFile: (RestoreMode) -> Unit,
)

val LocalBackupUiActions = compositionLocalOf<BackupUiActions> {
    error("BackupUiActions not provided")
}