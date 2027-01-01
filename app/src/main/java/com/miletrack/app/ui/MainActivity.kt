package com.miletrack.app.ui

import android.content.Intent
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.miletrack.app.MileTrackApplication
import com.miletrack.app.backup.AutoBackupWorker
import com.miletrack.app.data.backup.BackupFolderPicker
import com.miletrack.app.data.settings.UserSettings
import com.miletrack.app.domain.backup.BackupFolderLayout
import com.miletrack.app.domain.backup.RestoreMode
import com.miletrack.app.domain.health.FixActionKind
import com.miletrack.app.domain.health.HealthCheckRow
import com.miletrack.app.health.PermissionHealthFixer
import com.miletrack.app.tracking.DriveTrackingService
import com.miletrack.app.ui.components.RestoreProgressDialog
import com.miletrack.app.ui.navigation.DriveListFilterState
import com.miletrack.app.ui.navigation.MileTrackNavHost
import com.miletrack.app.ui.theme.MileTrackTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    companion object {
        const val EXTRA_OPEN_BACKUP_PICKER = "open_backup_picker"
        const val EXTRA_SHOW_UNCLASSIFIED = "show_unclassified"
        const val EXTRA_OPEN_SETTINGS = "open_settings"
        private const val STATE_RESTORE_MODE = "restore_mode"
    }

    private val app get() = application as MileTrackApplication

    private var pendingRestoreMode: RestoreMode = RestoreMode.REPLACE

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        maybeStartTracking()
        if (grants[android.Manifest.permission.ACTIVITY_RECOGNITION] == true) {
            DriveTrackingService.rereregisterActivityRecognition(this)
        }
        lifecycleScope.launch { app.permissionHealthMonitor.refresh() }
        // Background location is its own step, after its own disclosure.
        if (PermissionHealthFixer.needsBackgroundLocation(this)) {
            disclosure = LocationDisclosure.BACKGROUND
        }
    }

    // On Android 11+ this opens the app's location settings page ("Allow all the time").
    private val backgroundLocationLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {
        maybeStartTracking()
        lifecycleScope.launch { app.permissionHealthMonitor.refresh() }
    }

    /** The location disclosure dialog on screen, if any. */
    private var disclosure by mutableStateOf<LocationDisclosure?>(null)

    private val backupTreeLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        app.safTreeStorage.persistTreePermission(uri)
        lifecycleScope.launch {
            val uriString = uri.toString()
            val layout = app.safTreeStorage.prepareMileTrackFolderTree(uriString)
            val providerName = app.safTreeStorage.pickerDisplayName(uriString)
            val displayPath = BackupFolderLayout.displayPath(providerName, layout.rootFolder)
            val current = app.backupSettingsRepository.settings.first()
            app.backupSettingsRepository.update {
                it.copy(
                    backupFolderUri = uriString,
                    backupFolderDisplayPath = displayPath,
                    nightlyBackupEnabled = if (current.backupFolderUri == null) {
                        true
                    } else {
                        current.nightlyBackupEnabled
                    },
                )
            }
            AutoBackupWorker.reschedule(app)
            app.permissionHealthMonitor.refresh()
        }
    }

    private val restoreDocLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        val mode = pendingRestoreMode
        val resolver = applicationContext.contentResolver
        app.restoreRunner.start { onProgress ->
            val json = checkNotNull(resolver.openInputStream(uri)) { "Can't open the backup file" }.use {
                it.readBytes().toString(Charsets.UTF_8)
            }
            // Replace erases what is here, so keep a copy that Safety copies can bring back.
            if (mode == RestoreMode.REPLACE) app.safetyCopies.takeNow()
            app.backupManager.restore(json, mode, onProgress)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        savedInstanceState?.getString(STATE_RESTORE_MODE)?.let { pendingRestoreMode = RestoreMode.valueOf(it) }
        if (savedInstanceState == null) requestRuntimePermissions()
        lifecycleScope.launch { app.permissionHealthMonitor.refresh() }
        setContent {
            val settings by app.settingsRepository.settings.collectAsState(initial = UserSettings())
            androidx.compose.runtime.LaunchedEffect(settings.categoryColors) {
                com.miletrack.app.ui.theme.CategoryPalette.overrides = settings.categoryColors
            }
            MileTrackTheme(themeMode = settings.themeMode, accent = settings.accentColor) {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    CompositionLocalProvider(
                        LocalAppContainer provides AppContainer(app),
                        LocalHealthActions provides HealthUiActions(
                            onFix = { row -> handleFix(row) },
                            onFixKind = { kind -> handleFixKind(kind) },
                            requestPermissions = {
                                requestRuntimePermissions()
                            },
                            chooseBackupFolder = { launchBackupFolderPicker() },
                        ),
                        LocalBackupUiActions provides BackupUiActions(
                            pickBackupFolder = { launchBackupFolderPicker() },
                            pickRestoreFile = { mode ->
                                pendingRestoreMode = mode
                                restoreDocLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                            },
                        ),
                    ) {
                        MileTrackNavHost()
                    }
                    val restore by app.restoreRunner.state.collectAsState()
                    restore?.let { RestoreProgressDialog(it, onClose = app.restoreRunner::dismiss) }
                    disclosure?.let { kind ->
                        LocationDisclosureDialog(
                            kind = kind,
                            onContinue = {
                                disclosure = null
                                when (kind) {
                                    LocationDisclosure.FOREGROUND, LocationDisclosure.ACTIVITY ->
                                        permissionLauncher.launch(PermissionHealthFixer.runtimePermissionBatch())
                                    LocationDisclosure.BACKGROUND ->
                                        backgroundLocationLauncher.launch(
                                            android.Manifest.permission.ACCESS_BACKGROUND_LOCATION,
                                        )
                                }
                            },
                            onNotNow = { disclosure = null },
                        )
                    }
                }
            }
        }
        if (intent?.getBooleanExtra(EXTRA_OPEN_BACKUP_PICKER, false) == true) {
            launchBackupFolderPicker()
        }
        handleShowUnclassified(intent)
    }

    /** Android may close the app behind the file picker; a Merge must not come back as a Replace. */
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_RESTORE_MODE, pendingRestoreMode.name)
    }

    private fun handleShowUnclassified(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_OPEN_SETTINGS, false) == true) {
            DriveListFilterState.pendingOpenSettings = true
        }
        if (intent?.getBooleanExtra(EXTRA_SHOW_UNCLASSIFIED, false) == true) {
            DriveListFilterState.pendingCategory = com.miletrack.app.domain.model.DriveCategory.UNCLASSIFIED
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(EXTRA_OPEN_BACKUP_PICKER, false)) {
            launchBackupFolderPicker()
        }
        handleShowUnclassified(intent)
    }

    override fun onResume() {
        super.onResume()
        lifecycleScope.launch { app.permissionHealthMonitor.refresh() }
    }

    private fun launchBackupFolderPicker() {
        backupTreeLauncher.launch(BackupFolderPicker.initialTreeUri())
    }

    private fun handleFix(row: HealthCheckRow) {
        when (row.fixAction) {
            FixActionKind.CHOOSE_BACKUP_FOLDER -> launchBackupFolderPicker()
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
                requestPermissions = { requestRuntimePermissions() },
            )
        }
    }

    private fun handleFixKind(kind: FixActionKind) {
        when (kind) {
            FixActionKind.CHOOSE_BACKUP_FOLDER -> launchBackupFolderPicker()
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
                requestPermissions = { requestRuntimePermissions() },
            )
        }
    }

    /**
     * Shows the location disclosure before Android's location prompt the first time; once location
     * is granted, asks for the rest (activity, notifications) and then background location.
     */
    private fun requestRuntimePermissions() {
        if (PermissionHealthFixer.hasForegroundLocation(this)) {
            if (PermissionHealthFixer.needsActivityRecognition(this)) {
                // Its own disclosure, since the location one was shown (and answered) earlier.
                disclosure = LocationDisclosure.ACTIVITY
            } else {
                permissionLauncher.launch(PermissionHealthFixer.runtimePermissionBatch())
            }
        } else {
            disclosure = LocationDisclosure.FOREGROUND
        }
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