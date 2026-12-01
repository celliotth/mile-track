package com.miletrack.app.health

import android.content.Context
import com.miletrack.app.data.backup.SafTreeStorage
import com.miletrack.app.data.settings.BackupSettingsRepository
import com.miletrack.app.data.settings.UserSettingsRepository
import com.miletrack.app.domain.health.PermissionHealthEvaluator
import com.miletrack.app.domain.health.PermissionHealthReport
import com.miletrack.app.domain.health.PermissionHealthSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first

class PermissionHealthMonitor(
    context: Context,
    private val settingsRepository: UserSettingsRepository,
    private val backupSettingsRepository: BackupSettingsRepository,
    private val safTreeStorage: SafTreeStorage,
    private val probe: PermissionHealthProbe = PermissionHealthProbe(context),
) {
    private val _report = MutableStateFlow(
        PermissionHealthEvaluator.evaluate(
            PermissionHealthSnapshot(
                backgroundLocationGranted = false,
                preciseLocationGranted = false,
                activityRecognitionGranted = false,
                notificationsGranted = false,
                notificationsApplicable = true,
                batteryOptimizationIgnored = false,
                trackingEnabledInSettings = false,
                trackingServiceRunning = false,
                deviceLocationEnabled = false,
            ),
        ),
    )
    val report: StateFlow<PermissionHealthReport> = _report.asStateFlow()

    private var lastSnapshot: PermissionHealthSnapshot? = null

    suspend fun refresh(): PermissionHealthReport {
        val trackingEnabled = settingsRepository.settings.first().trackingEnabled
        val backupCfg = backupSettingsRepository.settings.first()
        val folderUri = backupCfg.backupFolderUri
        val snapshot = probe.snapshot(trackingEnabled).copy(
            backupFolderConfigured = !folderUri.isNullOrBlank(),
            backupFolderWritable = folderUri?.let { safTreeStorage.treeWritable(it) } ?: true,
        )
        val report = PermissionHealthEvaluator.evaluate(snapshot)
        _report.value = report
        lastSnapshot = snapshot
        return report
    }

    suspend fun refreshAndDetectRegression(): Pair<List<com.miletrack.app.domain.health.HealthCheckId>, List<String>> {
        val trackingEnabled = settingsRepository.settings.first().trackingEnabled
        val backupCfg = backupSettingsRepository.settings.first()
        val folderUri = backupCfg.backupFolderUri
        val snapshot = probe.snapshot(trackingEnabled).copy(
            backupFolderConfigured = !folderUri.isNullOrBlank(),
            backupFolderWritable = folderUri?.let { safTreeStorage.treeWritable(it) } ?: true,
        )
        val regressed = PermissionHealthEvaluator.regressions(lastSnapshot, snapshot)
        val report = PermissionHealthEvaluator.evaluate(snapshot)
        _report.value = report
        lastSnapshot = snapshot
        val titles = regressed.map { id -> report.rows.first { it.id == id }.title }
        return regressed to titles
    }
}