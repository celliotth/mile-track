package com.miletrack.app.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.miletrack.app.data.settings.UserSettings
import com.miletrack.app.tracking.DriveTrackingService
import com.miletrack.app.ui.LocalAppContainer
import com.miletrack.app.ui.LocalHealthActions
import com.miletrack.app.ui.components.PermissionHealthChecklist
import com.miletrack.app.ui.components.MileTrackScaffold
import com.miletrack.app.ui.components.SettingsSectionCard
import com.miletrack.app.ui.components.SettingsSectionHeader
import com.miletrack.app.ui.health.RefreshPermissionHealthOnResume
import com.miletrack.app.ui.theme.ThemeMode
import kotlinx.coroutines.launch
import java.time.format.DateTimeFormatter

@Composable
fun SettingsScreen() {
    val container = LocalAppContainer.current
    val health by container.permissionHealthMonitor.report.collectAsState()
    val settings by container.settingsRepository.settings.collectAsState(initial = UserSettings())
    val healthActions = LocalHealthActions.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var stopMin by remember(settings.stopTimeoutMinutes) { mutableStateOf(settings.stopTimeoutMinutes.toString()) }
    var rate by remember(settings.mileageRate) { mutableStateOf(settings.mileageRate.toString()) }
    val timeFmt = DateTimeFormatter.ofPattern("HH:mm")
    var workStart by remember(settings.workHoursStart) { mutableStateOf(settings.workHoursStart.format(timeFmt)) }
    var workEnd by remember(settings.workHoursEnd) { mutableStateOf(settings.workHoursEnd.format(timeFmt)) }

    RefreshPermissionHealthOnResume(container.permissionHealthMonitor)

    fun persist(transform: (UserSettings) -> UserSettings) {
        scope.launch { container.settingsRepository.update(transform) }
    }

    MileTrackScaffold(title = "Settings") { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            PermissionHealthChecklist(
                report = health,
                onFix = { row -> healthActions.onFix(row) },
            )

            SettingsSectionHeader("Appearance")
            SettingsSectionCard {
                Text("Theme", style = MaterialTheme.typography.bodyMedium)
                androidx.compose.foundation.layout.Row(
                    modifier = Modifier.padding(top = 8.dp),
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
                ) {
                    ThemeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.themeMode == mode,
                            onClick = { persist { it.copy(themeMode = mode) } },
                            label = { Text(mode.name.lowercase().replaceFirstChar { c -> c.uppercase() }) },
                        )
                    }
                }
            }

            SettingsSectionHeader("Tracking")
            SettingsSectionCard {
                RowToggle("Enable background tracking", settings.trackingEnabled) {
                    val enabling = !settings.trackingEnabled
                    persist { s -> s.copy(trackingEnabled = enabling) }
                    if (enabling) DriveTrackingService.start(context)
                    scope.launch { container.permissionHealthMonitor.refresh() }
                }
                RowToggle("Use metric units", settings.useMetric) {
                    persist { s -> s.copy(useMetric = !s.useMetric) }
                }
                OutlinedTextField(
                    value = stopMin,
                    onValueChange = { stopMin = it },
                    label = { Text("Stop timeout (minutes)") },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
                OutlinedTextField(
                    value = rate,
                    onValueChange = { rate = it },
                    label = { Text("IRS mileage rate ($/mi)") },
                    modifier = Modifier.fillMaxWidth(),
                )
                RowToggle("Work-hours business rule", settings.workHoursEnabled) {
                    persist { s -> s.copy(workHoursEnabled = !s.workHoursEnabled) }
                }
                OutlinedTextField(workStart, { workStart = it }, label = { Text("Work start (HH:mm)") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(workEnd, { workEnd = it }, label = { Text("Work end (HH:mm)") }, modifier = Modifier.fillMaxWidth())
            }

            SettingsSectionHeader("Export")
            SettingsSectionCard {
                androidx.compose.material3.Button(
                    onClick = {
                        scope.launch {
                            val to = System.currentTimeMillis()
                            val from = to - 30L * 24 * 60 * 60 * 1000
                            val csv = container.repository.exportCsv(from, to)
                            val file = java.io.File(context.cacheDir, "miletrack-last-30-days.csv")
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
                ) { Text("Export last 30 days (CSV)") }
            }

            androidx.compose.material3.Button(
                onClick = {
                    persist { current ->
                        current.copy(
                            stopTimeoutMinutes = stopMin.toIntOrNull() ?: current.stopTimeoutMinutes,
                            mileageRate = rate.toDoubleOrNull() ?: current.mileageRate,
                            workHoursStart = runCatching { java.time.LocalTime.parse(workStart, timeFmt) }
                                .getOrDefault(current.workHoursStart),
                            workHoursEnd = runCatching { java.time.LocalTime.parse(workEnd, timeFmt) }
                                .getOrDefault(current.workHoursEnd),
                        )
                    }
                },
                modifier = Modifier.padding(vertical = 16.dp),
            ) { Text("Save settings") }
        }
    }
}

@Composable
private fun RowToggle(label: String, checked: Boolean, onToggle: () -> Unit) {
    androidx.compose.foundation.layout.Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
    ) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = { onToggle() })
    }
}