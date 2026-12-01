package com.miletrack.app.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.miletrack.app.data.local.MileTrackDatabase
import com.miletrack.app.data.local.PlaceEntity
import com.miletrack.app.ui.LocalAppContainer
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlacesScreen() {
    val container = LocalAppContainer.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val placeDao = remember { MileTrackDatabase.get(context.applicationContext).placeDao() }
    val places by container.repository.places.collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    var showDialog by remember { mutableStateOf(false) }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Saved places") }) },
        floatingActionButton = {
            FloatingActionButton(onClick = { showDialog = true }) {
                Icon(Icons.Default.Add, contentDescription = "Add place")
            }
        },
    ) { padding ->
        LazyColumn(modifier = Modifier.fillMaxSize().padding(padding)) {
            items(places) { place ->
                Text(
                    "${place.name} · ${place.latitude}, ${place.longitude} (${place.radiusMeters.toInt()} m)",
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
    }

    if (showDialog) {
        PlaceDialog(
            onDismiss = { showDialog = false },
            onSave = { name, lat, lng, radius ->
                scope.launch {
                    placeDao.insert(PlaceEntity(name = name, latitude = lat, longitude = lng, radiusMeters = radius))
                    showDialog = false
                }
            },
        )
    }
}

@Composable
private fun PlaceDialog(
    onDismiss: () -> Unit,
    onSave: (String, Double, Double, Double) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var lat by remember { mutableStateOf("") }
    var lng by remember { mutableStateOf("") }
    var radius by remember { mutableStateOf("150") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New place") },
        text = {
            Column {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(lat, { lat = it }, label = { Text("Latitude") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(lng, { lng = it }, label = { Text("Longitude") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(radius, { radius = it }, label = { Text("Radius (m)") }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(
                        name,
                        lat.toDoubleOrNull() ?: 0.0,
                        lng.toDoubleOrNull() ?: 0.0,
                        radius.toDoubleOrNull() ?: 150.0,
                    )
                },
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}