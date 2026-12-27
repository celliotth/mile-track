package com.miletrack.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.miletrack.app.domain.health.FixActionKind
import com.miletrack.app.domain.health.HealthCheckRow
import com.miletrack.app.domain.health.PermissionHealthReport

@Composable
fun PermissionHealthBanner(
    report: PermissionHealthReport,
    onFix: (FixActionKind) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (report.allOk) return
    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.Warning,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                )
                Text(
                    "${report.failingCount} issue(s) blocking reliable tracking",
                    modifier = Modifier.padding(start = 8.dp),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
            Text(
                "Review permissions below or open the full checklist in Settings.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
            )
            report.rows.filter { !it.ok }.take(3).forEach { row ->
                PermissionHealthRowCompact(row, onFix)
            }
            if (report.failingCount > 3) {
                Text(
                    "+ ${report.failingCount - 3} more…",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
            Button(
                onClick = onOpenSettings,
                modifier = Modifier.padding(top = 8.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.onErrorContainer,
                    contentColor = MaterialTheme.colorScheme.errorContainer,
                ),
            ) { Text("Open Settings checklist") }
        }
    }
}

/**
 * Top of Settings: one line when tracking is ready (tap for the full list). When something blocks
 * tracking, the things to fix are always shown.
 */
@Composable
fun PermissionHealthChecklist(
    report: PermissionHealthReport,
    onFix: (HealthCheckRow) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showAll by remember { mutableStateOf(false) }
    val ready = report.allOk
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClickLabel = if (showAll) "Show less" else "Show all checks") { showAll = !showAll }
                    .heightIn(min = 56.dp)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Icon(
                    if (ready) Icons.Default.CheckCircle else Icons.Default.Warning,
                    contentDescription = null,
                    tint = if (ready) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error,
                )
                Text(
                    when {
                        ready -> "Ready to track your drives"
                        report.failingCount == 1 -> "1 thing to fix so drives are recorded"
                        else -> "${report.failingCount} things to fix so drives are recorded"
                    },
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f).padding(horizontal = 14.dp),
                )
                Icon(
                    if (showAll) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (showAll || !ready) {
                Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
                    report.rows.sortedBy { it.ok }.filter { showAll || !it.ok }.forEach { row ->
                        PermissionHealthRowFull(row, onFix)
                    }
                    Text(
                        "Tip: In app info, turn off “Pause app activity if unused” so Android doesn't take " +
                            "permissions away when LocalMiles is idle.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                    OutlinedButton(
                        onClick = {
                            onFix(
                                report.rows.first {
                                    it.id == com.miletrack.app.domain.health.HealthCheckId.BACKGROUND_LOCATION
                                },
                            )
                        },
                        modifier = Modifier.padding(top = 8.dp),
                    ) { Text("Open app info") }
                }
            }
        }
    }
}

@Composable
private fun PermissionHealthRowFull(row: HealthCheckRow, onFix: (HealthCheckRow) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = if (row.ok) Icons.Default.CheckCircle else Icons.Default.Warning,
            contentDescription = null,
            tint = if (row.ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 12.dp),
        ) {
            Text(row.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(
                row.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (!row.ok && row.fixAction != FixActionKind.NONE) {
            TextButton(onClick = { onFix(row) }) { Text(row.fixLabel) }
        }
    }
}

@Composable
private fun PermissionHealthRowCompact(row: HealthCheckRow, onFix: (FixActionKind) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            row.title,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onErrorContainer,
        )
        if (row.fixAction != FixActionKind.NONE) {
            TextButton(onClick = { onFix(row.fixAction) }) { Text(row.fixLabel) }
        }
    }
}