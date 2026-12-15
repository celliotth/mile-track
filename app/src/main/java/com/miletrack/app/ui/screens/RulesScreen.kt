package com.miletrack.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.miletrack.app.data.local.PlaceEntity
import com.miletrack.app.data.local.RuleEntity
import com.miletrack.app.domain.model.DriveCategory
import com.miletrack.app.domain.model.RuleAnchor
import com.miletrack.app.domain.rules.RuleSuggestion
import com.miletrack.app.ui.LocalAppContainer
import com.miletrack.app.ui.components.CategoryChip
import kotlinx.coroutines.launch

private val RULE_CATEGORIES = listOf(DriveCategory.BUSINESS, DriveCategory.PERSONAL, DriveCategory.VOLUNTEER)

/** "Trips to or from Scouts", "Trips that start at Scouts", ... */
private fun ruleText(anchor: RuleAnchor, placeName: String) = when (anchor) {
    RuleAnchor.START -> "Trips that start at $placeName"
    RuleAnchor.END -> "Trips that end at $placeName"
    RuleAnchor.EITHER -> "Trips to or from $placeName"
}

private enum class RuleSort(val label: String) {
    PLACE("Place"),
    CATEGORY("Category"),
    NEWEST("Newest"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RulesScreen(onBack: () -> Unit) {
    val container = LocalAppContainer.current
    val rules by container.repository.rules.collectAsState(initial = emptyList())
    val places by container.repository.places.collectAsState(initial = emptyList())
    val placeById = remember(places) { places.associateBy { it.id } }
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var suggestions by remember { mutableStateOf<List<RuleSuggestion>>(emptyList()) }
    var showAdd by remember { mutableStateOf(false) }
    var sort by remember { mutableStateOf(RuleSort.PLACE) }
    val isPro = com.miletrack.app.ui.settings.rememberIsPro()

    val activeRules = rules.filter { !it.suggested }.let { list ->
        val placeName = { r: RuleEntity -> placeById[r.placeId]?.name?.lowercase() ?: "~" }
        when (sort) {
            RuleSort.PLACE -> list.sortedWith(compareBy({ placeName(it) }, { it.anchor }))
            RuleSort.CATEGORY -> list.sortedWith(compareBy({ it.category.label }, { placeName(it) }, { it.anchor }))
            RuleSort.NEWEST -> list.sortedByDescending { it.id }
        }
    }
    val savedSuggestions = rules.filter { it.suggested }
    // Live suggestions that aren't already a rule (on, off or saved as a suggestion).
    val newSuggestions = suggestions.filter { s ->
        rules.none { it.placeId == s.place.id && it.category == s.category }
    }

    LaunchedEffect(Unit) { container.repository.mergeStartEndRules() }
    LaunchedEffect(rules.size) {
        suggestions = container.repository.pendingRuleSuggestions()
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            com.miletrack.app.ui.components.MileHeader(
                title = "Rules",
                subtitle = "Classify trips automatically by place",
                leading = { TextButton(onClick = onBack, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) { Text("‹ Back") } },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showAdd = true },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ) { Text("Add rule") }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp, 8.dp, 16.dp, 96.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (!isPro) {
                item {
                    com.miletrack.app.ui.settings.ProUpsellCard(
                        "Rules sort new trips for you automatically. You can set rules up now. " +
                            "They start working once Pro is unlocked.",
                    )
                }
            }
            item {
                Text(
                    "A rule sets the category of new trips that start or end at one of your saved places. " +
                        "For example: trips that end at the office are Business.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }

            item {
                Text("Active rules", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
            }
            if (activeRules.size > 1) {
                item {
                    com.miletrack.app.ui.components.ChipRow {
                        Text("Sort:", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 14.dp))
                        RuleSort.entries.forEach { option ->
                            FilterChip(
                                selected = sort == option,
                                onClick = { sort = option },
                                label = { Text(option.label) },
                            )
                        }
                    }
                }
            }
            if (activeRules.isEmpty()) {
                item {
                    Text(
                        if (places.isEmpty()) {
                            "No rules yet. Rules work from saved places, so save a place first: open a trip and " +
                                "tap \"Save end as place\", or add one on the Places tab. Then tap Add rule."
                        } else {
                            "No rules yet. Tap Add rule to make one."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(activeRules, key = { "rule-${it.id}" }) { rule ->
                RuleCard(
                    rule = rule,
                    place = placeById[rule.placeId],
                    onToggle = { on -> scope.launch { container.repository.setRuleEnabled(rule, on) } },
                    onDelete = { scope.launch { container.repository.deleteRule(rule) } },
                )
            }

            if (newSuggestions.isNotEmpty() || savedSuggestions.isNotEmpty()) {
                item {
                    Text("Suggested rules", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
                }
                items(newSuggestions, key = { "s-${it.place.id}-${it.anchor}-${it.category}" }) { s ->
                    SuggestionCard(
                        text = ruleText(s.anchor, s.place.name) + " " +
                            "(you did this on ${s.matchingDriveCount} trips)",
                        category = s.category,
                        onAccept = { scope.launch { container.repository.acceptSuggestion(s) } },
                        onDismiss = null,
                    )
                }
                items(savedSuggestions, key = { "ss-${it.id}" }) { rule ->
                    val name = placeById[rule.placeId]?.name ?: "a saved place"
                    SuggestionCard(
                        text = ruleText(rule.anchor, name),
                        category = rule.category,
                        onAccept = { scope.launch { container.repository.setRuleEnabled(rule, true) } },
                        onDismiss = { scope.launch { container.repository.deleteRule(rule) } },
                    )
                }
            }
        }
    }

    if (showAdd) {
        AddRuleDialog(
            places = places,
            onDismiss = { showAdd = false },
            onSave = { placeId, anchor, category, applyToPast ->
                showAdd = false
                scope.launch {
                    val count = container.repository.addRule(placeId, anchor, category, applyToPast)
                    val msg = if (applyToPast) {
                        "Rule added. Classified $count past trip${if (count == 1) "" else "s"}."
                    } else {
                        "Rule added."
                    }
                    snackbar.showSnackbar(msg)
                }
            },
        )
    }
}

@Composable
private fun RuleCard(
    rule: RuleEntity,
    place: PlaceEntity?,
    onToggle: (Boolean) -> Unit,
    onDelete: () -> Unit,
) {
    com.miletrack.app.ui.components.GlassCard(contentPadding = 14.dp) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        ruleText(rule.anchor, place?.name ?: "a deleted place"),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    CategoryChip(rule.category, modifier = Modifier.padding(vertical = 4.dp))
                    place?.displayAddress()?.takeIf { it != place.name }?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Switch(checked = rule.enabled, onCheckedChange = onToggle)
            }
            TextButton(onClick = onDelete) { Text("Delete") }
        }
    }
}

@Composable
private fun SuggestionCard(
    text: String,
    category: DriveCategory,
    onAccept: () -> Unit,
    onDismiss: (() -> Unit)?,
) {
    com.miletrack.app.ui.components.GlassCard(contentPadding = 14.dp) {
        Column {
            Text(text, style = MaterialTheme.typography.bodyLarge)
            CategoryChip(category, modifier = Modifier.padding(vertical = 4.dp))
            Row {
                Button(onClick = onAccept) { Text("Turn on") }
                if (onDismiss != null) {
                    androidx.compose.foundation.layout.Spacer(Modifier.width(8.dp))
                    TextButton(onClick = onDismiss) { Text("Dismiss") }
                }
            }
        }
    }
}

@Composable
private fun AddRuleDialog(
    places: List<PlaceEntity>,
    onDismiss: () -> Unit,
    onSave: (placeId: Long, anchor: RuleAnchor, category: DriveCategory, applyToPast: Boolean) -> Unit,
) {
    var placeId by remember { mutableStateOf(places.firstOrNull()?.id) }
    var anchor by remember { mutableStateOf(RuleAnchor.EITHER) }
    var category by remember { mutableStateOf(DriveCategory.BUSINESS) }
    var applyToPast by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add rule") },
        text = {
            if (places.isEmpty()) {
                Text(
                    "Rules work from saved places, and you don't have any yet. Open a trip and tap " +
                        "\"Save end as place\" (or add one on the Places tab), then come back here.",
                )
            } else {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text("When a trip", style = MaterialTheme.typography.labelLarge)
                    com.miletrack.app.ui.components.ChipRow {
                        listOf(RuleAnchor.EITHER, RuleAnchor.START, RuleAnchor.END).forEach { a ->
                            FilterChip(
                                selected = anchor == a,
                                onClick = { anchor = a },
                                label = {
                                    Text(
                                        when (a) {
                                            RuleAnchor.EITHER -> "Starts or ends at"
                                            RuleAnchor.START -> "Starts at"
                                            RuleAnchor.END -> "Ends at"
                                        },
                                    )
                                },
                            )
                        }
                    }
                    Text("this place", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                    Column(modifier = Modifier.heightIn(max = 240.dp).verticalScroll(rememberScrollState())) {
                        places.forEach { p ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth().clickable { placeId = p.id },
                            ) {
                                RadioButton(selected = placeId == p.id, onClick = { placeId = p.id })
                                Column {
                                    Text(p.name)
                                    p.displayAddress().takeIf { it != p.name }?.let {
                                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                    Text("mark it as", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                    com.miletrack.app.ui.components.ChipRow {
                        RULE_CATEGORIES.forEach { c ->
                            FilterChip(selected = category == c, onClick = { category = c }, label = { Text(c.label) })
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(top = 8.dp).clickable { applyToPast = !applyToPast },
                    ) {
                        Checkbox(checked = applyToPast, onCheckedChange = { applyToPast = it })
                        Text("Also classify my unclassified past trips that match")
                    }
                }
            }
        },
        confirmButton = {
            val id = placeId
            if (places.isNotEmpty()) {
                TextButton(enabled = id != null, onClick = { if (id != null) onSave(id, anchor, category, applyToPast) }) {
                    Text("Save rule")
                }
            } else {
                TextButton(onClick = onDismiss) { Text("OK") }
            }
        },
        dismissButton = {
            if (places.isNotEmpty()) TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
