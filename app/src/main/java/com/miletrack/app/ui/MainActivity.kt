package com.miletrack.app.ui

import android.content.pm.PackageManager
import android.os.Build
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.miletrack.app.MileTrackApplication
import com.miletrack.app.domain.health.FixActionKind
import com.miletrack.app.domain.health.HealthCheckRow
import com.miletrack.app.health.PermissionHealthFixer
import com.miletrack.app.tracking.DriveTrackingService
import com.miletrack.app.ui.navigation.MileTrackNavHost
import com.miletrack.app.ui.theme.MileTrackTheme
import com.miletrack.app.ui.theme.ThemeMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val app get() = application as MileTrackApplication

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        maybeStartTracking()
        lifecycleScope.launch { app.permissionHealthMonitor.refresh() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        requestRuntimePermissions()
        lifecycleScope.launch { app.permissionHealthMonitor.refresh() }
        setContent {
            val settings by app.settingsRepository.settings.collectAsState(
                initial = com.miletrack.app.data.settings.UserSettings(),
            )
            val scope = rememberCoroutineScope()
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
        if (kind == FixActionKind.ENABLE_TRACKING_IN_APP) {
            lifecycleScope.launch {
                app.settingsRepository.update { it.copy(trackingEnabled = true) }
                DriveTrackingService.start(this@MainActivity)
                app.permissionHealthMonitor.refresh()
            }
        } else {
            PermissionHealthFixer.apply(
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
)

val LocalHealthActions = androidx.compose.runtime.compositionLocalOf<HealthUiActions> {
    error("HealthUiActions not provided")
}