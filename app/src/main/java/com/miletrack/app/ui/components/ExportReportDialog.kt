package com.miletrack.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clip
import com.miletrack.app.domain.model.DriveCategory
import com.miletrack.app.ui.theme.CategoryDisplayOrder
import com.miletrack.app.ui.theme.color
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.miletrack.app.domain.export.ReportDetail
import com.miletrack.app.domain.export.ReportFormat

/**
 * Asks what kind of report to make (PDF or CSV, full or trip list) and whether to save it
 * to the phone or share it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExportReportDialog(
    periodLabel: String,
    format: ReportFormat,
    detail: ReportDetail,
    busy: Boolean,
    categories: Set<DriveCategory>,
    onCategories: (Set<DriveCategory>) -> Unit,
    organizations: List<String>,
    organization: String?,
    onOrganization: (String?) -> Unit,
    onFormat: (ReportFormat) -> Unit,
    onDetail: (ReportDetail) -> Unit,
    amounts: Boolean,
    hasRates: Boolean,
    onAmounts: (Boolean) -> Unit,
    onSave: () -> Unit,
    onShare: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("Export report")
                Text(
                    periodLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                SectionLabel("File type")
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChoiceCard(
                        selected = format == ReportFormat.PDF,
                        title = "PDF",
                        body = "A clean, printable report.",
                        onClick = { onFormat(ReportFormat.PDF) },
                    )
                    ChoiceCard(
                        selected = format == ReportFormat.CSV,
                        title = "CSV spreadsheet",
                        body = "Opens in Excel or Google Sheets.",
                        onClick = { onFormat(ReportFormat.CSV) },
                    )
                }
                Spacer(Modifier.height(18.dp))
                SectionLabel("What to include")
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ReportDetail.entries.forEach { d ->
                        ChoiceCard(
                            selected = detail == d,
                            title = d.label,
                            body = d.description,
                            onClick = { onDetail(d) },
                        )
                    }
                }
                // The trip list never has amounts, so there is nothing to choose.
                if (detail == ReportDetail.FULL) {
                    Spacer(Modifier.height(18.dp))
                    SectionLabel("Miles or amounts")
                    Spacer(Modifier.height(8.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ChoiceCard(
                            selected = !amounts,
                            title = "Total miles only",
                            body = "No rates or dollar amounts.",
                            onClick = { onAmounts(false) },
                        )
                        ChoiceCard(
                            selected = amounts,
                            title = "Miles with your rate",
                            body = if (hasRates) "Adds your rate and the dollar amount." else "Add your rates in Settings first, or only miles will show.",
                            onClick = { onAmounts(true) },
                        )
                    }
                }
                Spacer(Modifier.height(18.dp))
                SectionLabel("Trips to include")
                Text(
                    "Sending it to an employer? Pick Business only.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 6.dp),
                ) {
                    CategoryDisplayOrder.forEach { c ->
                        val on = c in categories
                        FilterChip(
                            selected = on,
                            onClick = {
                                val next = if (on) categories - c else categories + c
                                if (next.isNotEmpty()) onCategories(next)
                            },
                            label = { Text(c.label) },
                            leadingIcon = {
                                Box(Modifier.size(10.dp).clip(CircleShape).background(c.color()))
                            },
                        )
                    }
                }
                if (organizations.isNotEmpty()) {
                    Spacer(Modifier.height(14.dp))
                    SectionLabel("Organization or client")
                    OrganizationPicker(organizations, organization, onOrganization)
                }
                Spacer(Modifier.height(20.dp))
                Button(
                    onClick = onSave,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Icon(Icons.Default.Download, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Save to phone")
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onShare,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Icon(Icons.Default.Share, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Share or email")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OrganizationPicker(options: List<String>, selected: String?, onSelect: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = open, onExpandedChange = { open = it }, modifier = Modifier.padding(top = 6.dp)) {
        OutlinedTextField(
            value = selected ?: "All organizations and clients",
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = open) },
            modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable),
        )
        ExposedDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("All organizations and clients") }, onClick = { onSelect(null); open = false })
            options.forEach { org ->
                DropdownMenuItem(text = { Text(org) }, onClick = { onSelect(org); open = false })
            }
        }
    }
    if (selected != null) {
        Text(
            "Only trips tagged $selected. The report shows how many trips and miles.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@Composable
private fun ChoiceCard(selected: Boolean, title: String, body: String, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (selected) scheme.primary.copy(alpha = 0.10f) else scheme.surfaceVariant.copy(alpha = 0.4f),
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, if (selected) scheme.primary else scheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.RadioButton, onClick = onClick),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 12.dp, top = 8.dp, bottom = 8.dp)) {
            RadioButton(selected = selected, onClick = onClick)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(body, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
        }
    }
}
