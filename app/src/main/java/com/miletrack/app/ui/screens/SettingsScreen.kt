package com.miletrack.app.ui.screens

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.KeyboardType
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
import com.miletrack.app.ui.components.MinutesField
import com.miletrack.app.ui.components.SettingsSectionCard
import com.miletrack.app.ui.components.SettingsSectionHeader
import com.miletrack.app.ui.components.CollapsibleSettingsSection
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
    var statusNote by remember { mutableStateOf<String?>(null) }
    var stopMin by remember(settings.stopTimeoutMinutes) { mutableStateOf(settings.stopTimeoutMinutes.toString()) }
    var rate by remember(settings.mileageRate) { mutableStateOf(settings.mileageRate.toString()) }
    var joinMin by remember(settings.joinStopsMinutes) { mutableStateOf(settings.joinStopsMinutes.toString()) }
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
                .padding(horizontal = 16.dp),
        ) {
            Text(
                "LocalMiles ${com.miletrack.app.BuildConfig.VERSION_NAME} " +
                    "(build ${com.miletrack.app.BuildConfig.VERSION_CODE})",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 0.dp, bottom = 4.dp),
            )
            PermissionHealthChecklist(
                report = health,
                onFix = { row -> healthActions.onFix(row) },
            )

            com.miletrack.app.ui.settings.EmergencySection()

            com.miletrack.app.ui.settings.ProSection()

            CollapsibleSettingsSection("Appearance", summary = "Theme: ${settings.themeMode.name.lowercase().replaceFirstChar { it.uppercase() }} · ${settings.accentColor.label}") {
                Text("Theme", style = MaterialTheme.typography.bodyMedium)
                com.miletrack.app.ui.components.ChipRow(modifier = Modifier.padding(top = 8.dp)) {
                    ThemeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.themeMode == mode,
                            onClick = { persist { it.copy(themeMode = mode) } },
                            label = { Text(mode.name.lowercase().replaceFirstChar { c -> c.uppercase() }) },
                        )
                    }
                }
                Text("Dark map look", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 16.dp))
                Text(
                    "The map's colors when the app is in dark mode.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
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
                com.miletrack.app.ui.settings.AccentColorPicker(
                    selected = settings.accentColor,
                    onSelect = { accent -> persist { it.copy(accentColor = accent) } },
                )
            }

            com.miletrack.app.ui.settings.CategoryColorsSection(settings) { transform -> persist(transform) }

            CollapsibleSettingsSection(
                "Tracking",
                summary = (if (settings.trackingEnabled) "On" else "Off") +
                    " · ${if (settings.useMetric) "Kilometers" else "Miles"} · trip ends after ${settings.stopTimeoutMinutes} min stopped",
            ) {
                SettingSwitchRow(
                    title = "Enable background tracking",
                    subtitle = "Records drives while you are not in the app",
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
                SettingSwitchRow(
                    title = "Use metric units",
                    subtitle = "Show distances in kilometers",
                    checked = settings.useMetric,
                    onCheckedChange = { useMetric -> persist { s -> s.copy(useMetric = useMetric) } },
                )
                MinutesField(
                    value = stopMin,
                    onValueChange = { stopMin = it },
                    label = "Stop timeout (minutes)",
                    help = "A trip ends after the car is stopped this long",
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
                MinutesField(
                    value = joinMin,
                    onValueChange = { joinMin = it },
                    label = "Join short stops (minutes)",
                    help = "Stops shorter than this don't split a trip. 0 turns it off",
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
                SettingSwitchRow(
                    title = "Keep road trips together",
                    subtitle = "On long drives, gas, food and snack stops up to 45 minutes don't split the trip",
                    checked = settings.joinRoadTrips,
                    onCheckedChange = { on -> persist { s -> s.copy(joinRoadTrips = on) } },
                )
            }

            CollapsibleSettingsSection(
                "Mileage rate",
                summary = if (settings.useIrsRates) {
                    "IRS rate ($%.3f/mi today)".format(com.miletrack.app.domain.model.IrsMileageRates.businessRateOn(java.time.LocalDate.now()))
                } else {
                    "Custom rate ($%.3f/mi)".format(settings.mileageRate)
                },
                subtitle = "Used for the business deduction estimate.",
            ) {
                com.miletrack.app.ui.settings.IrsRateRow(settings) { transform -> persist(transform) }
                OutlinedTextField(
                    value = rate,
                    onValueChange = { rate = it },
                    label = { Text("Custom business rate ($/mi)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    enabled = !settings.useIrsRates,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            CollapsibleSettingsSection("Reminders", summary = if (settings.weeklyReminderEnabled) "Weekly reminder on" else "Weekly reminder off") {
                SettingSwitchRow(
                    title = "Weekly reminder",
                    subtitle = "Sunday evening nudge if any trips are unclassified",
                    checked = settings.weeklyReminderEnabled,
                    onCheckedChange = { on -> persist { s -> s.copy(weeklyReminderEnabled = on) } },
                )
            }

            CollapsibleSettingsSection(
                "Work hours",
                summary = if (settings.workHoursEnabled) {
                    "On · ${AndroidMileTrackTimeFormat.formatLocalTime(context, settings.workHoursStart)} – ${AndroidMileTrackTimeFormat.formatLocalTime(context, settings.workHoursEnd)}"
                } else {
                    "Off"
                },
            ) {
                SettingSwitchRow(
                    title = "Work-hours business rule",
                    subtitle = "Unclassified trips during work hours count as Business",
                    checked = settings.workHoursEnabled,
                    onCheckedChange = { enabled -> persist { s -> s.copy(workHoursEnabled = enabled) } },
                )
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
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            CollapsibleSettingsSection(
                "Trip detection",
                summary = "Time zone and detection log, for troubleshooting",
                subtitle = "For troubleshooting when a drive isn't recorded.",
            ) {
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

            com.miletrack.app.ui.settings.CarBluetoothSection(settings) { transform -> persist(transform) }

            com.miletrack.app.ui.settings.SafetyCopiesSection()

            CollapsibleSettingsSection(
                "Backup & reports (Google Drive)",
                summary = if (backupSettings.backupFolderUri == null) {
                    "No backup folder chosen"
                } else {
                    lastBackupLine + if (backupSettings.nightlyBackupEnabled) " · nightly on" else ""
                },
                startExpanded = statusNote != null,
            ) {
                Text(
                    "Pick your Google Drive (My Drive) — LocalMiles makes its own folder.",
                    style = MaterialTheme.typography.bodySmall,
                )
                val pathLabel = backupSettings.backupFolderDisplayPath
                    ?: backupSettings.backupFolderUri?.let { BackupFolderLayout.displayPath("Google Drive") }
                if (pathLabel != null) {
                    Text(
                        pathLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                Button(
                    onClick = { backupActions.pickBackupFolder() },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                ) { Text("Choose backup folder") }
                Text(
                    lastBackupLine,
                    modifier = Modifier.padding(top = 8.dp),
                    style = MaterialTheme.typography.bodySmall,
                )
                Button(
                    onClick = {
                        scope.launch {
                            container.backupManager.backupNow(skipIfUnchanged = false)
                                .onSuccess { statusNote = if (it == "skipped-unchanged") "No changes" else "Backed up $it" }
                                .onFailure { statusNote = it.message }
                            container.permissionHealthMonitor.refresh()
                        }
                    },
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                ) { Text("Back up now") }
                Button(
                    onClick = { showRestoreDialog = true },
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                ) { Text("Restore from backup…") }
                SettingSwitchRow(
                    title = "Back up every night",
                    subtitle = "Keeps the last 10 in Daily Backups",
                    checked = backupSettings.nightlyBackupEnabled && backupSettings.backupFolderUri != null,
                    enabled = backupSettings.backupFolderUri != null,
                    onCheckedChange = { enabled ->
                        if (backupSettings.backupFolderUri != null) {
                            persistBackup { it.copy(nightlyBackupEnabled = enabled) }
                        } else {
                            statusNote = "Choose a backup folder first"
                        }
                    },
                )
                TimePickerField(
                    label = "Nightly backup time",
                    time = backupSettings.nightlyBackupTime,
                    onTimePicked = { picked ->
                        persistBackup {
                            it.copy(nightlyBackupMinutes = NightlyBackupSchedule.minutesSinceMidnight(picked))
                        }
                    },
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    enabled = backupSettings.backupFolderUri != null,
                )
                Text(
                    "Daily JSON backups go to $appFolder/Daily Backups (10 kept). Monthly and yearly CSVs are never deleted.",
                    style = MaterialTheme.typography.bodySmall,
                )
                SettingSwitchRow(
                    title = "Auto monthly report",
                    subtitle = "Saves last month's report on the 1st",
                    checked = backupSettings.autoMonthlyReport,
                    onCheckedChange = { on ->
                        persistBackup { it.copy(autoMonthlyReport = on) }
                    },
                )
                SettingSwitchRow(
                    title = "Auto yearly report",
                    subtitle = "Saves a yearly summary in January",
                    checked = backupSettings.autoYearlyReport,
                    onCheckedChange = { on ->
                        persistBackup { it.copy(autoYearlyReport = on) }
                    },
                )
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
            }

            if (showRestoreDialog) {
                AlertDialog(
                    onDismissRequest = { showRestoreDialog = false },
                    title = { Text("Restore backup") },
                    text = { Text("Replace erases local data before import. Merge keeps existing rows and adds backup content.") },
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

            CollapsibleSettingsSection("Export", summary = "Last 30 days as a spreadsheet. For any month or year, use Export report on Summary.") {
                androidx.compose.material3.Button(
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
            }

            com.miletrack.app.ui.settings.OdometerSection()
            com.miletrack.app.ui.settings.CombinedReportSection()
            com.miletrack.app.ui.settings.SupportSection()

            androidx.compose.material3.Button(
                onClick = {
                    persist { current ->
                        current.copy(
                            stopTimeoutMinutes = stopMin.toIntOrNull()?.coerceAtLeast(1) ?: current.stopTimeoutMinutes,
                            mileageRate = rate.toDoubleOrNull() ?: current.mileageRate,
                            joinStopsMinutes = joinMin.toIntOrNull()?.coerceIn(0, 120) ?: current.joinStopsMinutes,
                        )
                    }
                },
                modifier = Modifier.padding(vertical = 16.dp),
            ) { Text("Save settings") }
        }
    }
}