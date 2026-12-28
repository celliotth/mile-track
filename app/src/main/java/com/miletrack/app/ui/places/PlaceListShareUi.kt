package com.miletrack.app.ui.places

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.miletrack.app.data.backup.BackupPlaces
import com.miletrack.app.data.backup.BackupPlacesFinder
import com.miletrack.app.data.local.PlaceEntity
import com.miletrack.app.domain.places.PlaceListShare
import com.miletrack.app.ui.LocalAppContainer
import com.miletrack.app.ui.components.countOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * "N saved places" heading with Share list and Import list, so one person can set up a
 * company's locations and everyone else loads the same file. Import also takes places from backups.
 */
@Composable
fun PlacesListHeader(places: List<PlaceEntity>) {
    val container = LocalAppContainer.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showShare by remember { mutableStateOf(false) }
    var org by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf<String?>(null) }

    val orgs = remember(places) { places.map { it.organization.trim() }.filter { it.isNotBlank() }.distinct().sorted() }
    fun chosen() = places.filter { org == null || it.organization.trim() == org }
    fun fileName() = "LocalMiles-Places" + (org?.let { "-" + it.replace(Regex("[^A-Za-z0-9]+"), "-").trim('-') } ?: "") + ".json"

    val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(PlaceListShare.MIME)) { uri ->
        val body = pending
        pending = null
        if (uri == null || body == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openOutputStream(uri)?.use { it.write(body.toByteArray()) } != null }
                    .getOrDefault(false)
            }
            Toast.makeText(context, if (ok) "Places list saved" else "Couldn't save the list", Toast.LENGTH_SHORT).show()
            if (ok) showShare = false
        }
    }

    var choosing by remember { mutableStateOf(false) }
    var offered by remember { mutableStateOf<List<PlaceEntity>?>(null) }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val json = context.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() }
                    PlaceListShare.decode(json ?: error("Couldn't read that file."))
                }.ifEmpty { error("That file has no saved places in it.") }
            }.onSuccess { offered = it }
                .onFailure { Toast.makeText(context, it.message ?: "Couldn't import that file.", Toast.LENGTH_LONG).show() }
        }
    }

    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
        Text(
            if (places.isEmpty()) "Saved places" else "${places.size} saved place${if (places.size == 1) "" else "s"}",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f),
        )
        if (places.isNotEmpty()) TextButton(onClick = { org = null; showShare = true }) { Text("Share") }
        TextButton(onClick = { choosing = true }) { Text("Import") }
    }

    if (choosing) {
        var backups by remember { mutableStateOf(emptyList<BackupPlaces>()) }
        var searching by remember { mutableStateOf(true) }
        var folderUnreadable by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            val folder = container.backupSettingsRepository.settings.first().backupFolderUri
            folderUnreadable = !BackupPlacesFinder(container.safetyCopies, container.safTreeStorage).find(folder) { backups = it }
            searching = false
        }
        ChooseBackupDialog(
            backups, searching, folderUnreadable,
            onPick = { choosing = false; offered = it.places },
            onChooseFile = {
                choosing = false
                importLauncher.launch(arrayOf("application/json", "application/octet-stream", "text/plain", "*/*"))
            },
            onDismiss = { choosing = false },
        )
    }

    offered?.let { found ->
        PickPlacesDialog(
            found, places,
            onAdd = { chosen ->
                offered = null
                scope.launch(Dispatchers.Main) {
                    val message = runCatching { chosen.forEach { container.repository.savePlace(it) } }
                        .fold({ "Added ${countOf(chosen.size, "place")}" }, { "Couldn't add those places." })
                    Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                }
            },
            onDismiss = { offered = null },
        )
    }

    if (showShare) {
        AlertDialog(
            onDismissRequest = { showShare = false },
            title = { Text("Share places list") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        "Makes a small file others can load with Import on their Places screen. " +
                            "Only places are included, never trips.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (orgs.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        Text("Which places", style = MaterialTheme.typography.labelLarge)
                        OrgOption("All ${places.size} places", org == null) { org = null }
                        orgs.forEach { o ->
                            val n = places.count { it.organization.trim() == o }
                            OrgOption("$o ($n)", org == o) { org = o }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Button(
                        onClick = {
                            pending = PlaceListShare.encode(chosen(), org ?: "My places")
                            saveLauncher.launch(fileName())
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Icon(Icons.Default.Download, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Save to phone")
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                val dir = File(context.cacheDir, "places").apply { mkdirs() }
                                val file = File(dir, fileName())
                                val body = PlaceListShare.encode(chosen(), org ?: "My places")
                                withContext(Dispatchers.IO) { file.writeText(body) }
                                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                                val send = Intent(Intent.ACTION_SEND).apply {
                                    type = PlaceListShare.MIME
                                    putExtra(Intent.EXTRA_STREAM, uri)
                                    putExtra(Intent.EXTRA_SUBJECT, "LocalMiles places" + (org?.let { ": $it" } ?: ""))
                                    putExtra(
                                        Intent.EXTRA_TEXT,
                                        "Open LocalMiles → Places → Import, and pick this file to add these places.",
                                    )
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(Intent.createChooser(send, "Share places"))
                                showShare = false
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Icon(Icons.Default.Share, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Share or email")
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showShare = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun OrgOption(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Start) {
        RadioButton(selected = selected, onClick = onClick)
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}
