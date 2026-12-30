package com.miletrack.app.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.miletrack.app.data.local.PlaceEntity
import com.miletrack.app.domain.geocode.GeoDistance
import com.miletrack.app.domain.geocode.GeocodeResult
import com.miletrack.app.domain.geocode.GeocodeSource
import com.miletrack.app.domain.miles.TripPoint
import com.miletrack.app.ui.LocalAppContainer
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * A trip's start or end address. Typing offers saved places right away, and "Find this address"
 * looks it up; picking either also moves that end of the trip to the right spot, so its miles can
 * be worked out again. Just typing changes only the words, as before.
 */
@Composable
fun TripAddressField(
    value: String,
    label: String,
    places: List<PlaceEntity>,
    /** Where the trip is, so nearby addresses come first; null when it has no location yet. */
    near: TripPoint?,
    useMetric: Boolean,
    onTextChange: (String) -> Unit,
    onPick: (address: String, point: TripPoint) -> Unit,
    modifier: Modifier = Modifier,
) {
    val container = LocalAppContainer.current
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    var typing by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    /** Null until a lookup was made for the text as it is now. */
    var found by remember { mutableStateOf<List<GeocodeResult>?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }

    fun search() {
        if (value.trim().length < 3) return
        job?.cancel()
        job = scope.launch {
            searching = true
            try {
                found = container.addressSearchService.search(value, near?.latitude, near?.longitude, maxResults = 5)
            } finally {
                searching = false
            }
        }
    }

    fun pick(address: String, latitude: Double, longitude: Double) {
        job?.cancel()
        typing = false
        found = null
        focus.clearFocus()
        onPick(address, TripPoint(latitude, longitude))
    }

    Column(modifier) {
        LabeledField(label) { OutlinedTextField(
            value,
            {
                job?.cancel()
                typing = true
                found = null
                onTextChange(it)
            },
            shape = FIELD_SHAPE,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { search() }),
            modifier = Modifier.fillMaxWidth(),
        ) }
        if (typing && value.isNotBlank()) {
            val hits = matchingPlaces(value, places).map { it.toResult(near) } + found.orEmpty()
            if (hits.isNotEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                ) {
                    GeocodeSuggestionList(
                        suggestions = hits,
                        useMetric = useMetric,
                        onPick = { pick(it.label, it.latitude, it.longitude) },
                        modifier = Modifier.padding(8.dp),
                    )
                }
            }
            when {
                searching -> Hint("Looking it up…")
                found == null -> TextButton(onClick = { search() }, enabled = value.trim().length >= 3) {
                    Icon(Icons.Default.Search, contentDescription = null)
                    Text("Find this address", modifier = Modifier.padding(start = 8.dp))
                }
                found.isNullOrEmpty() -> Hint("Not found. Try adding the city, or check your internet connection.")
                else -> Hint("Pick the right one to update the miles.")
            }
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
    )
}

private fun matchingPlaces(text: String, places: List<PlaceEntity>): List<PlaceEntity> {
    val typed = text.trim()
    return places
        .filter { it.name.contains(typed, ignoreCase = true) || it.formattedAddress.contains(typed, ignoreCase = true) }
        .take(3)
}

private fun PlaceEntity.toResult(near: TripPoint?) = GeocodeResult(
    label = displayAddress(),
    latitude = latitude,
    longitude = longitude,
    source = GeocodeSource.DEVICE_GEOCODER,
    title = name,
    addressLine = formattedAddress,
    distanceMeters = near?.let { GeoDistance.metersBetween(it.latitude, it.longitude, latitude, longitude) },
)
