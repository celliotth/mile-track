package com.miletrack.app.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.miletrack.app.data.local.DriveEntity
import com.miletrack.app.domain.model.DriveCategory
import com.miletrack.app.ui.LocalAppContainer
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DriveEditScreen(driveId: Long?, onDone: () -> Unit) {
    val container = LocalAppContainer.current
    val scope = rememberCoroutineScope()
    var miles by remember { mutableStateOf("0") }
    var notes by remember { mutableStateOf("") }
    var startAddress by remember { mutableStateOf("") }
    var endAddress by remember { mutableStateOf("") }
    var category by remember { mutableStateOf(DriveCategory.UNCLASSIFIED) }
  var expanded by remember { mutableStateOf(false) }
    val dtFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
    var startText by remember { mutableStateOf(dtFmt.format(LocalDateTime.now().minusHours(1))) }
    var endText by remember { mutableStateOf(dtFmt.format(LocalDateTime.now())) }

    LaunchedEffect(driveId) {
        if (driveId != null) {
            container.repository.getDrive(driveId)?.let { drive ->
                miles = drive.distanceMiles.toString()
                notes = drive.purposeNotes
                startAddress = drive.startAddress
                endAddress = drive.endAddress
                category = drive.category
                startText = dtFmt.format(
                    LocalDateTime.ofInstant(
                        java.time.Instant.ofEpochMilli(drive.startTimeMillis),
                        ZoneId.systemDefault(),
                    ),
                )
                endText = dtFmt.format(
                    LocalDateTime.ofInstant(
                        java.time.Instant.ofEpochMilli(drive.endTimeMillis),
                        ZoneId.systemDefault(),
                    ),
                )
            }
        }
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text(if (driveId == null) "Add drive" else "Edit drive") }) },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        ) {
            OutlinedTextField(miles, { miles = it }, label = { Text("Miles") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(startText, { startText = it }, label = { Text("Start (yyyy-MM-dd HH:mm)") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(endText, { endText = it }, label = { Text("End (yyyy-MM-dd HH:mm)") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(startAddress, { startAddress = it }, label = { Text("Start address") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(endAddress, { endAddress = it }, label = { Text("End address") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(notes, { notes = it }, label = { Text("Purpose / notes") }, modifier = Modifier.fillMaxWidth())
            ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = !expanded }) {
                OutlinedTextField(
                    value = category.name,
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("Category") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .menuAnchor(),
                )
                ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    DriveCategory.entries.forEach {
                        DropdownMenuItem(
                            text = { Text(it.name) },
                            onClick = {
                                category = it
                                expanded = false
                            },
                        )
                    }
                }
            }
            Button(
                onClick = {
                    scope.launch {
                        val start = LocalDateTime.parse(startText, dtFmt).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                        val end = LocalDateTime.parse(endText, dtFmt).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                        val entity = DriveEntity(
                            id = driveId ?: 0,
                            startTimeMillis = start,
                            endTimeMillis = end,
                            startLatitude = 0.0,
                            startLongitude = 0.0,
                            endLatitude = 0.0,
                            endLongitude = 0.0,
                            startAddress = startAddress,
                            endAddress = endAddress,
                            distanceMiles = miles.toDoubleOrNull() ?: 0.0,
                            category = category,
                            purposeNotes = notes,
                            isManual = true,
                        )
                        container.repository.upsertManual(entity)
                        onDone()
                    }
                },
                modifier = Modifier.padding(top = 16.dp),
            ) { Text("Save") }
        }
    }
}