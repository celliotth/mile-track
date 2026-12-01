package com.miletrack.app.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.miletrack.app.data.local.MileTrackDatabase
import com.miletrack.app.data.local.RuleEntity
import com.miletrack.app.domain.rules.RuleSuggestion
import com.miletrack.app.ui.LocalAppContainer
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RulesScreen(onBack: () -> Unit) {
    val container = LocalAppContainer.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val rules by container.repository.rules.collectAsState(initial = emptyList())
    val places by container.repository.places.collectAsState(initial = emptyList())
    val placeById = remember(places) { places.associateBy { it.id } }
    val scope = rememberCoroutineScope()
    var suggestions by remember { mutableStateOf<List<RuleSuggestion>>(emptyList()) }
    val ruleDao = remember(context) {
        MileTrackDatabase.get(context.applicationContext).ruleDao()
    }
    val premium = container.entitlements.has(com.miletrack.app.domain.entitlements.PremiumFeature.CLASSIFICATION_RULES)

    LaunchedEffect(Unit) {
        suggestions = container.repository.pendingRuleSuggestions()
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = { Text("Classification rules") },
                navigationIcon = { TextButton(onClick = onBack) { Text("Back") } },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp)) {
            if (!premium) {
                Text("Rules are a premium feature in the Play release. Premium is enabled in this sideload build.")
            }
            Text("Suggested rules", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
            suggestions.forEach { s ->
                val address = placeById[s.place.id]?.displayAddress() ?: s.place.name
                Text("$address · ${s.anchor} → ${s.category} (${s.matchingDriveCount} trips)")
                Button(onClick = {
                    scope.launch { container.repository.acceptSuggestion(s) }
                }) { Text("Enable rule") }
            }
            Text("Active rules", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(vertical = 8.dp))
            LazyColumn {
                items(rules) { rule ->
                    RuleRow(rule, placeById[rule.placeId], ruleDao, scope)
                }
            }
        }
    }
}

@Composable
private fun RuleRow(
    rule: RuleEntity,
    place: com.miletrack.app.data.local.PlaceEntity?,
    ruleDao: com.miletrack.app.data.local.RuleDao,
    scope: kotlinx.coroutines.CoroutineScope,
) {
    val placeLabel = place?.let { "${it.name} — ${it.displayAddress()}" } ?: "Place #${rule.placeId}"
    Text(
        buildString {
            append(if (rule.suggested) "[Suggested] " else "")
            append("${rule.anchor} near $placeLabel → ${rule.category}")
            append(if (rule.enabled) " (on)" else " (off)")
        },
        modifier = Modifier.padding(vertical = 6.dp),
    )
    if (rule.suggested) {
        TextButton(onClick = {
            scope.launch {
                ruleDao.update(rule.copy(enabled = true, suggested = false))
            }
        }) { Text("Accept") }
    }
}