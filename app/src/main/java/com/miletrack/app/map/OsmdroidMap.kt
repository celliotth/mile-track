package com.miletrack.app.map

import android.graphics.Paint
import android.view.MotionEvent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.miletrack.app.data.local.PlaceEntity
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon
import org.osmdroid.views.overlay.Polyline

data class RouteOverlay(
    val startLat: Double,
    val startLon: Double,
    val endLat: Double,
    val endLon: Double,
)

@Composable
fun OsmdroidMapView(
    modifier: Modifier = Modifier,
    places: List<PlaceEntity> = emptyList(),
    route: RouteOverlay? = null,
    centerOn: GeoPoint? = null,
    initialZoom: Double = 13.0,
    onMapReady: ((MapView) -> Unit)? = null,
    onLongPress: ((GeoPoint) -> Unit)? = null,
    onTap: ((GeoPoint) -> Unit)? = null,
    showOfflineHint: Boolean = true,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var tileError by remember { mutableStateOf(false) }

    val mapView = remember {
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            isTilesScaledToDpi = true
            controller.setZoom(initialZoom)
            val start = centerOn ?: GeoPoint(39.8283, -98.5795) // US centroid fallback
            controller.setCenter(start)
        }
    }

    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        mapView.onResume()
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView.onPause()
        }
    }

    DisposableEffect(places, route, centerOn, onLongPress, onTap) {
        mapView.overlays.clear()
        if (onLongPress != null || onTap != null) {
            val receiver = object : MapEventsReceiver {
                override fun singleTapConfirmedHelper(p: GeoPoint): Boolean {
                    onTap?.invoke(p)
                    return true
                }

                override fun longPressHelper(p: GeoPoint): Boolean {
                    onLongPress?.invoke(p)
                    return true
                }
            }
            mapView.overlays.add(MapEventsOverlay(receiver))
        }

        places.forEach { place ->
            val point = GeoPoint(place.latitude, place.longitude)
            val marker = Marker(mapView).apply {
                position = point
                title = place.name
                snippet = place.displayAddress()
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            }
            mapView.overlays.add(marker)

            val circle = Polygon().apply {
                points = Polygon.pointsAsCircle(point, place.radiusMeters)
                fillPaint.color = 0x331565C0
                outlinePaint.color = 0xFF1565C0.toInt()
                outlinePaint.strokeWidth = 2f
                outlinePaint.style = Paint.Style.STROKE
            }
            mapView.overlays.add(circle)
        }

        route?.let { r ->
            val line = Polyline().apply {
                setPoints(
                    listOf(
                        GeoPoint(r.startLat, r.startLon),
                        GeoPoint(r.endLat, r.endLon),
                    ),
                )
                outlinePaint.color = 0xFF00897B.toInt()
                outlinePaint.strokeWidth = 8f
            }
            mapView.overlays.add(line)
            val startMarker = Marker(mapView).apply {
                position = GeoPoint(r.startLat, r.startLon)
                title = "Start"
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            }
            val endMarker = Marker(mapView).apply {
                position = GeoPoint(r.endLat, r.endLon)
                title = "End"
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            }
            mapView.overlays.add(startMarker)
            mapView.overlays.add(endMarker)
            mapView.post {
                mapView.zoomToBoundingBox(line.bounds, true, 80)
            }
        }

        centerOn?.let { mapView.controller.animateTo(it) }
        mapView.invalidate()
        onMapReady?.invoke(mapView)
        onDispose { }
    }

    Box(modifier = modifier) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { mapView },
            update = { map ->
                map.setOnTouchListener { _, event ->
                    if (event.action == MotionEvent.ACTION_UP && map.tileProvider.tileSource == null) {
                        tileError = true
                    }
                    false
                }
            },
        )
        if (tileError && showOfflineHint) {
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(16.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                shape = MaterialTheme.shapes.medium,
            ) {
                Text(
                    "Map tiles unavailable. Check network — MileTrack uses OpenStreetMap (no API key).",
                    modifier = Modifier.padding(12.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
        }
    }
}