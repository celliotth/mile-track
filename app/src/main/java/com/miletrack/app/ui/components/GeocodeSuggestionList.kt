package com.miletrack.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Store
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.miletrack.app.domain.geocode.GeoDistance
import com.miletrack.app.domain.geocode.GeocodeKind
import com.miletrack.app.domain.geocode.GeocodeResult

@Composable
fun GeocodeSuggestionList(
    suggestions: List<GeocodeResult>,
    useMetric: Boolean,
    onPick: (GeocodeResult) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        suggestions.forEach { hit ->
            GeocodeSuggestionRow(
                hit = hit,
                useMetric = useMetric,
                onClick = { onPick(hit) },
            )
        }
    }
}

@Composable
fun GeocodeSuggestionRow(
    hit: GeocodeResult,
    useMetric: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val icon = if (hit.kind == GeocodeKind.BUSINESS) Icons.Default.Store else Icons.Default.LocationOn
    val subtitle = hit.addressLine.ifBlank { hit.label }
    val distance = hit.distanceMeters?.let { GeoDistance.formatDistance(it, useMetric) }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            icon,
            contentDescription = null,
            modifier = Modifier.padding(end = 12.dp, top = 2.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                hit.primaryTitle,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                buildString {
                    append(subtitle)
                    distance?.let { append(" · $it away") }
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}