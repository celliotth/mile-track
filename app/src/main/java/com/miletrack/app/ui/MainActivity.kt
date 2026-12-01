package com.miletrack.app.ui

import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.miletrack.app.MileTrackApplication
import com.miletrack.app.backup.AutoBackupWorker
import com.miletrack.app.data.settings.UserSettings
import com.miletrack.app.domain.backup.RestoreMode
import com.miletrack.app.domain.health.FixActionKind
import com.miletrack.app.domain.health.HealthCheckRow
import com.miletrack.app.health.PermissionHealthFixer
import com.miletrack.app.tracking.DriveTrackingService
import com.miletrack.app.ui.navigation.MileTrackNavHost
import com.miletrack.app.ui.theme.MileTrackTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val app get() = application as MileTrackApplication

    private var pendingRestoreMode: RestoreMode = RestoreMode.REPLACE

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        maybeStartTracking()
        lifecycleScope.launch { app.permissionHealthMonitor.refresh() }
    }

    private val backupTreeLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        app.safTreeStorage.persistTreePermission(uri)
        lifecycleScope.launch {
            app.backupSettingsRepository.update { it.copy(backupFolderUri = uri.toString()) }
            val cfg = app.backupSettingsRepository.settings.first()
            AutoBackupWorker.reschedule(
                this@MainActivity,
                cfg.autoBackupSchedule,
                cfg.requireCharging,
                cfg.requireUnmetered,
            )
            app.permissionHealthMonitor.refresh()
        }
    }

    private val restoreDocLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        val json = contentResolver.openInputStream(uri)?.use {
            it.readBytes().toString(Charsets.UTF_8)
        } ?: return@registerForActivityResult
        val mode = pendingRestoreMode
        lifecycleScope.launch {
            runCatching { app.backupManager.restore(json, mode) }
            app.permissionHealthMonitor.refresh()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        requestRuntimePermissions()
        lifecycleScope.launch { app.permissionHealthMonitor.refresh() }
        setContent {
            val settings by app.settingsRepository.settings.collectAsState(initial = UserSettings())
            MileTrackTheme(themeMode = settings.themeMode) {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    CompositionLocalProvider(
                        LocalAppContainer provides AppContainer(app),
                        LocalHealthActions provides HealthUiActions(
                            onFix = { row -> handleFix(row) },
                            onFixKind = { kind -> handleFixKind(kind) },
                            requestPermissions = {
                                permissionLauncher.launch(PermissionHealthFixer.runtimePermissionBatch())
                            },
                            chooseBackupFolder = { backupTreeLauncher.launch(null) },
                        ),
                        LocalBackupUiActions provides BackupUiActions(
                            pickBackupFolder = { backupTreeLauncher.launch(null) },
                            pickRestoreFile = { mode ->
                                pendingRestoreMode = mode
                                restoreDocLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                            },
                        ),
                    ) {
                        MileTrackNavHost()
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        lifecycleScope.launch { app.permissionHealthMonitor.refresh() }
    }

    private fun handleFix(row: HealthCheckRow) {
        when (row.fixAction) {
            FixActionKind.CHOOSE_BACKUP_FOLDER -> backupTreeLauncher.launch(null)
            FixActionKind.ENABLE_TRACKING_IN_APP -> {
                lifecycleScope.launch {
                    app.settingsRepository.update { it.copy(trackingEnabled = true) }
                    DriveTrackingService.start(this@MainActivity)
                    app.permissionHealthMonitor.refresh()
                }
            }
            FixActionKind.START_TRACKING_SERVICE -> {
                DriveTrackingService.start(this)
                lifecycleScope.launch { app.permissionHealthMonitor.refresh() }
            }
            else -> PermissionHealthFixer.apply(
                this,
                row.fixAction,
                requestPermissions = {
                    permissionLauncher.launch(PermissionHealthFixer.runtimePermissionBatch())
                },
            )
        }
    }

    private fun handleFixKind(kind: FixActionKind) {
        when (kind) {
            FixActionKind.CHOOSE_BACKUP_FOLDER -> backupTreeLauncher.launch(null)
            FixActionKind.ENABLE_TRACKING_IN_APP -> {
                lifecycleScope.launch {
                    app.settingsRepository.update { it.copy(trackingEnabled = true) }
                    DriveTrackingService.start(this@MainActivity)
                    app.permissionHealthMonitor.refresh()
                }
            }
            else -> PermissionHealthFixer.apply(
                this,
                kind,
                requestPermissions = {
                    permissionLauncher.launch(PermissionHealthFixer.runtimePermissionBatch())
                },
            )
        }
    }

    private fun requestRuntimePermissions() {
        permissionLauncher.launch(PermissionHealthFixer.runtimePermissionBatch())
    }

    private fun maybeStartTracking() {
        val fine = ContextCompat.checkSelfPermission(
            this,
            android.Manifest.permission.ACCESS_FINE_LOCATION,
        )
        if (fine == PackageManager.PERMISSION_GRANTED) {
            lifecycleScope.launch {
                if (app.settingsRepository.settings.first().trackingEnabled) {
                    DriveTrackingService.start(this@MainActivity)
                }
            }
        }
    }
}

data class HealthUiActions(
    val onFix: (HealthCheckRow) -> Unit,
    val onFixKind: (FixActionKind) -> Unit,
    val requestPermissions: () -> Unit,
    val chooseBackupFolder: () -> Unit,
)

val LocalHealthActions = androidx.compose.runtime.compositionLocalOf<HealthUiActions> {
    error("HealthUiActions not provided")
}