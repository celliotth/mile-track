package com.miletrack.app.ui.screens

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.Paid
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.runtime.saveable.rememberSaveable
import com.miletrack.app.ui.components.ExpandingSettingRow
import com.miletrack.app.ui.components.MinutesRow
import com.miletrack.app.ui.components.RateField
import com.miletrack.app.ui.components.SettingInfoRow
import com.miletrack.app.ui.components.SettingsGroup
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.miletrack.app.backup.AutoBackupWorker
import com.miletrack.app.data.settings.BackupSettings
import com.miletrack.app.data.settings.UserSettings
import com.miletrack.app.domain.backup.APP_ROOT_FOLDER
import com.miletrack.app.domain.backup.BackupFolderLayout
import com.miletrack.app.domain.backup.LEGACY_APP_ROOT_FOLDER
import com.miletrack.app.domain.backup.NightlyBackupSchedule
import com.miletrack.app.domain.backup.RestoreMode
import com.miletrack.app.tracking.DriveTrackingService
import com.miletrack.app.ui.LocalAppContainer
import com.miletrack.app.ui.LocalBackupUiActions
import com.miletrack.app.ui.LocalHealthActions
import kotlinx.coroutines.flow.first
import com.miletrack.app.domain.time.SystemTimeZone
import com.miletrack.app.ui.components.PermissionHealthChecklist
import com.miletrack.app.ui.components.MileTrackScaffold
import com.miletrack.app.ui.components.StopTimeoutSlider
import com.miletrack.app.domain.model.StopTimeout
import com.miletrack.app.ui.components.SettingSwitchRow
import com.miletrack.app.ui.components.TimePickerField
import com.miletrack.app.ui.time.AndroidMileTrackTimeFormat
import com.miletrack.app.ui.health.RefreshPermissionHealthOnResume
import com.miletrack.app.ui.theme.ThemeMode
import kotlinx.coroutines.launch
import java.time.Year
import java.time.YearMonth

@Composable
fun SettingsScreen() {
    val container = LocalAppContainer.current
    val health by container.permissionHealthMonitor.report.collectAsState()
    val settings by container.settingsRepository.settings.collectAsState(initial = UserSettings())
    val healthActions = LocalHealthActions.current
    val backupActions = LocalBackupUiActions.current
    val backupSettings by container.backupSettingsRepository.settings.collectAsState(initial = BackupSettings())
    // Phones set up before the rename keep their "LocalMiles" folder; name the folder they actually use.
    val appFolder = if (backupSettings.backupFolderDisplayPath?.endsWith(" › $LEGACY_APP_ROOT_FOLDER") == true) {
        LEGACY_APP_ROOT_FOLDER
    } else {
        APP_ROOT_FOLDER
    }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var showRestoreDialog by remember { mutableStateOf(false) }
    var showDetectionLog by remember { mutableStateOf(false) }
    val detectionLog by container.detectionLogRepository.lines.collectAsState(initial = emptyList())
    var openGroup by rememberSaveable { mutableStateOf<String?>(null) }
    var statusNote by remember { mutableStateOf<String?>(null) }
    var tzRefresh by remember { mutableIntStateOf(0) }
    DisposableEffect(context) {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) {
                tzRefresh++
            }
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { context.unregisterReceiver(receiver) }
    }
    val timeZoneLabel = remember(tzRefresh) { SystemTimeZone.displayName() }

    RefreshPermissionHealthOnResume(container.permissionHealthMonitor)

    fun persist(transform: (UserSettings) -> UserSettings) {
        scope.launch { container.settingsRepository.update(transform) }
    }

    fun persistBackup(transform: (BackupSettings) -> BackupSettings) {
        scope.launch {
            container.backupSettingsRepository.update(transform)
            AutoBackupWorker.reschedule(context)
        }
    }

    val lastBackupLine = if (backupSettings.lastBackupTimeMillis > 0L) {
        val stamp = AndroidMileTrackTimeFormat.formatBackupTimestamp(context, backupSettings.lastBackupTimeMillis)
        "Last backup: $stamp"
    } else {
        "Last backup: Never"
    }

    MileTrackScaffold(title = "Settings") { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp),
        ) {
            PermissionHealthChecklist(
                report = health,
                onFix = { row -> healthActions.onFix(row) },
                modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
            )

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surface,
            ) {
                Column {
                    SettingsGroup(
                        key = "driving",
                        icon = Icons.Default.DirectionsCar,
                        title = "Driving",
                        summary = if (settings.trackingEnabled) {
                            "On, trips end after ${StopTimeout.label(settings.stopTimeoutMinutes)} stopped"
                        } else {
                            "Background tracking is off"
                        },
                        openKey = openGroup,
                        onOpenChange = { openGroup = it },
                        first = true,
                    ) {
                        SettingSwitchRow(
                            title = "Track drives in the background",
                            subtitle = "Records drives while the app is closed",
                            checked = settings.trackingEnabled,
                            onCheckedChange = { enabling ->
                                persist { s -> s.copy(trackingEnabled = enabling) }
                                if (enabling) {
                                    DriveTrackingService.start(context)
                                    DriveTrackingService.rereregisterActivityRecognition(context)
                                } else {
                                    DriveTrackingService.stop(context)
                                }
                                scope.launch { container.permissionHealthMonitor.refresh() }
                            },
                        )
                        StopTimeoutSlider(
                            minutes = settings.stopTimeoutMinutes,
                            onPicked = { picked -> persist { s -> s.copy(stopTimeoutMinutes = picked) } },
                            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        )
                        MinutesRow(
                            title = "Ignore stops shorter than",
                            help = "They stay part of the same trip. 0 turns it off",
                            minutes = settings.joinStopsMinutes,
                            onPicked = { picked -> persist { s -> s.copy(joinStopsMinutes = picked) } },
                        )
                        SettingSwitchRow(
                            title = "Keep road trips together",
                            subtitle = "Gas, food and snack stops up to 45 minutes",
                            checked = settings.joinRoadTrips,
                            onCheckedChange = { on -> persist { s -> s.copy(joinRoadTrips = on) } },
                        )
                        com.miletrack.app.ui.settings.CarBluetoothSection(settings) { transform -> persist(transform) }
                    }
                    SettingsGroup(
                        key = "mileage",
                        icon = Icons.Default.Paid,
                        title = "Mileage and work",
                        summary = (if (settings.useIrsRates) "IRS rate" else "Custom rate") + if (settings.useMetric) ", kilometers" else ", miles",
                        openKey = openGroup,
                        onOpenChange = { openGroup = it },
                    ) {
                        com.miletrack.app.ui.settings.IrsRateRow(settings) { transform -> persist(transform) }
                        ExpandingSettingRow(
                            "Custom rate",
                            summary = if (settings.useIrsRates) "Used when the IRS rate is off" else "$%.3f a mile".format(settings.mileageRate),
                            subtitle = "For the business deduction estimate",
                        ) {
                            RateField(
                                label = "Custom business rate ($/mi)",
                                rate = settings.mileageRate,
                                onPicked = { picked -> persist { s -> s.copy(mileageRate = picked) } },
                                enabled = !settings.useIrsRates,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        SettingSwitchRow(
                            title = "Use kilometers",
                            subtitle = "Off shows miles",
                            checked = settings.useMetric,
                            onCheckedChange = { useMetric -> persist { s -> s.copy(useMetric = useMetric) } },
                        )
                        SettingSwitchRow(
                            title = "Work hours count as Business",
                            subtitle = "Applies to trips you haven't sorted",
                            checked = settings.workHoursEnabled,
                            onCheckedChange = { enabled -> persist { s -> s.copy(workHoursEnabled = enabled) } },
                        )
                        ExpandingSettingRow(
                            "Work hours",
                            summary = "${AndroidMileTrackTimeFormat.formatLocalTime(context, settings.workHoursStart)} to " +
                                AndroidMileTrackTimeFormat.formatLocalTime(context, settings.workHoursEnd),
                        ) {
                            TimePickerField(
                                label = "Work start",
                                time = settings.workHoursStart,
                                onTimePicked = { picked -> persist { it.copy(workHoursStart = picked) } },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            TimePickerField(
                                label = "Work end",
                                time = settings.workHoursEnd,
                                onTimePicked = { picked -> persist { it.copy(workHoursEnd = picked) } },
                                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                            )
                        }
                        SettingSwitchRow(
                            title = "Weekly reminder",
                            subtitle = "Sunday evening, if trips need sorting",
                            checked = settings.weeklyReminderEnabled,
                            onCheckedChange = { on -> persist { s -> s.copy(weeklyReminderEnabled = on) } },
                        )
                        com.miletrack.app.ui.settings.OdometerSection()
                    }
                    SettingsGroup(
                        key = "help",
                        icon = Icons.Default.HealthAndSafety,
                        title = "I need help",
                        summary = com.miletrack.app.ui.settings.emergencySummary(),
                        openKey = openGroup,
                        onOpenChange = { openGroup = it },
                    ) {
                        com.miletrack.app.ui.settings.EmergencySection()
                    }
                    SettingsGroup(
                        key = "look",
                        icon = Icons.Default.Palette,
                        title = "Look and colors",
                        summary = "${themeName(settings.themeMode)}, ${settings.accentColor.label.lowercase()}",
                        openKey = openGroup,
                        onOpenChange = { openGroup = it },
                    ) {
                        ExpandingSettingRow("Theme", summary = themeName(settings.themeMode)) {
                            com.miletrack.app.ui.components.ChipRow {
                                ThemeMode.entries.forEach { mode ->
                                    FilterChip(
                                        selected = settings.themeMode == mode,
                                        onClick = { persist { it.copy(themeMode = mode) } },
                                        label = { Text(themeName(mode)) },
                                    )
                                }
                            }
                        }
                        ExpandingSettingRow("App color", summary = settings.accentColor.label) {
                            com.miletrack.app.ui.settings.AccentColorPicker(
                                selected = settings.accentColor,
                                onSelect = { accent -> persist { it.copy(accentColor = accent) } },
                            )
                        }
                        ExpandingSettingRow(
                            "Dark map look",
                            summary = settings.darkMapLook.label,
                            subtitle = "The map's colors when the app is dark",
                        ) {
                            com.miletrack.app.map.DarkMapLook.entries.forEach { look ->
                                androidx.compose.foundation.layout.Row(
                                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .selectable(
                                            selected = settings.darkMapLook == look,
                                            onClick = { persist { it.copy(darkMapLook = look) } },
                                        ),
                                ) {
                                    androidx.compose.material3.RadioButton(selected = settings.darkMapLook == look, onClick = null)
                                    Text(look.label, modifier = Modifier.padding(start = 8.dp))
                                }
                            }
                        }
                        com.miletrack.app.ui.settings.CategoryColorsSection(settings) { transform -> persist(transform) }
                    }
                    SettingsGroup(
                        key = "backup",
                        icon = Icons.Default.CloudUpload,
                        title = "Backup and reports",
                        summary = when {
                            backupSettings.backupFolderUri == null -> "No backup folder chosen"
                            backupSettings.nightlyBackupEnabled -> "Backs up every night"
                            else -> lastBackupLine
                        },
                        openKey = openGroup,
                        onOpenChange = { openGroup = it },
                    ) {
                        val pathLabel = backupSettings.backupFolderDisplayPath
                            ?: backupSettings.backupFolderUri?.let { BackupFolderLayout.displayPath("Google Drive") }
                        ExpandingSettingRow(
                            "Google Drive folder",
                            summary = pathLabel ?: "Not chosen yet",
                            subtitle = "Pick your Google Drive (My Drive). LocalMiles makes its own folder.",
                        ) {
                            if (pathLabel != null) Text(pathLabel, style = MaterialTheme.typography.bodyMedium)
                            Button(
                                onClick = { backupActions.pickBackupFolder() },
                                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                            ) { Text("Choose backup folder") }
                        }
                        com.miletrack.app.ui.components.ChipRow(modifier = Modifier.padding(top = 8.dp)) {
                            Button(
                                onClick = {
                                    scope.launch {
                                        container.backupManager.backupNow(skipIfUnchanged = false)
                                            .onSuccess { statusNote = if (it == "skipped-unchanged") "No changes" else "Backed up $it" }
                                            .onFailure { statusNote = it.message }
                                        container.permissionHealthMonitor.refresh()
                                    }
                                },
                            ) { Text("Back up now") }
                            OutlinedButton(onClick = { showRestoreDialog = true }) { Text("Restore") }
                        }
                        statusNote?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
                        }
                        Text(
                            lastBackupLine,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                        SettingSwitchRow(
                            title = "Back up every night",
                            subtitle = if (backupSettings.backupFolderUri == null) "Choose a folder first" else "Keeps the last 10",
                            checked = backupSettings.nightlyBackupEnabled && backupSettings.backupFolderUri != null,
                            enabled = backupSettings.backupFolderUri != null,
                            onCheckedChange = { enabled -> persistBackup { it.copy(nightlyBackupEnabled = enabled) } },
                        )
                        ExpandingSettingRow(
                            "Backup time",
                            summary = AndroidMileTrackTimeFormat.formatLocalTime(context, backupSettings.nightlyBackupTime),
                        ) {
                            TimePickerField(
                                label = "Nightly backup time",
                                time = backupSettings.nightlyBackupTime,
                                onTimePicked = { picked ->
                                    persistBackup {
                                        it.copy(nightlyBackupMinutes = NightlyBackupSchedule.minutesSinceMidnight(picked))
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                enabled = backupSettings.backupFolderUri != null,
                            )
                        }
                        SettingSwitchRow(
                            title = "Monthly report",
                            subtitle = "Last month's report, saved on the 1st",
                            checked = backupSettings.autoMonthlyReport,
                            onCheckedChange = { on -> persistBackup { it.copy(autoMonthlyReport = on) } },
                        )
                        SettingSwitchRow(
                            title = "Yearly report",
                            subtitle = "A yearly summary, saved in January",
                            checked = backupSettings.autoYearlyReport,
                            onCheckedChange = { on -> persistBackup { it.copy(autoYearlyReport = on) } },
                        )
                        SettingSwitchRow(
                            title = "Mark edited trips with *",
                            subtitle = "On reports, for trips whose address, times or miles you changed",
                            checked = settings.markEditedTrips,
                            onCheckedChange = { on -> persist { s -> s.copy(markEditedTrips = on) } },
                        )
                        ExpandingSettingRow("Save or share a report", summary = "Last 30 days, last month or last year") {
                            Button(
                                onClick = {
                                    scope.launch {
                                        val to = System.currentTimeMillis()
                                        val from = to - 30L * 24 * 60 * 60 * 1000
                                        val csv = container.repository.exportCsv(
                                            from,
                                            to,
                                            AndroidMileTrackTimeFormat.is24Hour(context),
                                        )
                                        val file = java.io.File(context.cacheDir, "localmiles-last-30-days.csv")
                                        file.writeText(csv)
                                        val uri = androidx.core.content.FileProvider.getUriForFile(
                                            context,
                                            "${context.packageName}.fileprovider",
                                            file,
                                        )
                                        val share = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                            type = "text/csv"
                                            putExtra(android.content.Intent.EXTRA_STREAM, uri)
                                            addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        context.startActivity(android.content.Intent.createChooser(share, "Export CSV"))
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text("Share last 30 days (CSV)") }
                            Button(
                                onClick = {
                                    scope.launch {
                                        val to = System.currentTimeMillis()
                                        val from = to - 30L * 24 * 60 * 60 * 1000
                                        container.backupManager.saveReportCsvToFolder(from, to, "last-30-days")
                                            .onSuccess { statusNote = "Saved $it to $appFolder/Monthly" }
                                            .onFailure { statusNote = it.message }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                            ) { Text("Save last 30 days to Monthly folder") }
                            Button(
                                onClick = {
                                    scope.launch {
                                        val month = YearMonth.now().minusMonths(1)
                                        container.backupManager.saveMonthlySummaryCsv(month)
                                            .onSuccess { statusNote = "Saved $it to $appFolder/Monthly" }
                                            .onFailure { statusNote = it.message }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                            ) { Text("Save prior month report now") }
                            Button(
                                onClick = {
                                    scope.launch {
                                        val year = Year.now().minusYears(1)
                                        container.backupManager.saveYearlySummaryCsv(year)
                                            .onSuccess { statusNote = "Saved $it to $appFolder/Monthly" }
                                            .onFailure { statusNote = it.message }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                            ) { Text("Save yearly summary report") }
                            statusNote?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                            }
                            Text(
                                "Saved reports go to $appFolder/Monthly and are never deleted. For any other month or year, use " +
                                    "Export report on Summary.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                        com.miletrack.app.ui.settings.SafetyCopiesSection()
                        com.miletrack.app.ui.settings.CombinedReportSection()
                    }
                    SettingsGroup(
                        key = "about",
                        icon = Icons.AutoMirrored.Filled.HelpOutline,
                        title = "Help and about",
                        summary = "LocalMiles Pro, support, version",
                        openKey = openGroup,
                        onOpenChange = { openGroup = it },
                    ) {
                        com.miletrack.app.ui.settings.ProSection()
                        com.miletrack.app.ui.settings.SupportSection()
                        com.miletrack.app.ui.settings.PrivacyPolicyRow()
                        ExpandingSettingRow("Trip detection log", summary = "For when a drive isn't recorded") {
                            Text(
                                "Time zone: $timeZoneLabel",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                            TextButton(onClick = { showDetectionLog = !showDetectionLog }) {
                                Text(if (showDetectionLog) "Hide detection log" else "Show detection log")
                            }
                            if (showDetectionLog) {
                                if (detectionLog.isEmpty()) {
                                    Text(
                                        "No activity yet. AR transitions and phase changes appear here.",
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.padding(bottom = 8.dp),
                                    )
                                } else {
                                    detectionLog.asReversed().forEach { line ->
                                        Text(
                                            line,
                                            fontSize = 11.sp,
                                            fontFamily = FontFamily.Monospace,
                                            modifier = Modifier.padding(vertical = 2.dp),
                                        )
                                    }
                                }
                            }
                        }
                        SettingInfoRow(
                            "Version",
                            "LocalMiles ${com.miletrack.app.BuildConfig.VERSION_NAME} (build ${com.miletrack.app.BuildConfig.VERSION_CODE})",
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))

            if (showRestoreDialog) {
                AlertDialog(
                    onDismissRequest = { showRestoreDialog = false },
                    title = { Text("Restore backup") },
                    text = { Text("Both bring back trips, saved places and rules. Merge adds what is missing and keeps what is on this phone. Replace erases what is on this phone first.") },
                    confirmButton = {
                        TextButton(onClick = {
                            showRestoreDialog = false
                            backupActions.pickRestoreFile(RestoreMode.REPLACE)
                        }) { Text("Replace") }
                    },
                    dismissButton = {
                        TextButton(onClick = {
                            showRestoreDialog = false
                            backupActions.pickRestoreFile(RestoreMode.MERGE)
                        }) { Text("Merge") }
                    },
                )
            }
        }
    }
}

private fun themeName(mode: ThemeMode) = mode.name.lowercase().replaceFirstChar { it.uppercase() }
