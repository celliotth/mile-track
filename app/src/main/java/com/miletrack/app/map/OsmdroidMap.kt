package com.miletrack.app.map

import android.graphics.Paint
import android.view.ViewGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.miletrack.app.data.local.PlaceEntity
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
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
    mapInstanceKey: String = "main",
    places: List<PlaceEntity> = emptyList(),
    route: RouteOverlay? = null,
    pin: MapPinPreview? = null,
    userLocation: GeoPoint? = null,
    centerOn: GeoPoint? = null,
    zoomLevel: Double = 14.5,
    fitPlacesBounds: Boolean = false,
    onMapReady: ((MapView) -> Unit)? = null,
    onLongPress: ((GeoPoint) -> Unit)? = null,
    onTap: ((GeoPoint) -> Unit)? = null,
    showOfflineHint: Boolean = true,
    clipMapToRoundedRect: Boolean = true,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var tileError by remember { mutableStateOf(false) }

    val mapView = remember(mapInstanceKey) {
        MapView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            isTilesScaledToDpi = true
            isHorizontalMapRepetitionEnabled = false
            isVerticalMapRepetitionEnabled = false
            controller.setZoom(zoomLevel)
            val start = centerOn ?: userLocation ?: GeoPoint(39.5, -98.35)
            controller.setCenter(start)
        }
    }

    fun resumeMap() {
        mapView.onResume()
        mapView.post {
            mapView.layoutParams?.height = mapView.height.coerceAtLeast(1)
            mapView.invalidate()
        }
    }

    DisposableEffect(lifecycleOwner, mapView, mapInstanceKey) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> resumeMap()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        resumeMap()
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView.onPause()
            mapView.onDetach()
        }
    }

    LaunchedEffect(centerOn, zoomLevel, pin, userLocation, places, fitPlacesBounds, route) {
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

        userLocation?.let { loc ->
            val dot = Polygon().apply {
                points = Polygon.pointsAsCircle(loc, 12.0)
                fillPaint.color = 0xCC2196F3.toInt()
                outlinePaint.color = 0xFFFFFFFF.toInt()
                outlinePaint.strokeWidth = 3f
                outlinePaint.style = Paint.Style.STROKE
            }
            mapView.overlays.add(dot)
        }

        places.forEach { place ->
            val point = GeoPoint(place.latitude, place.longitude)
            mapView.overlays.add(
                Marker(mapView).apply {
                    position = point
                    title = place.name
                    snippet = place.displayAddress()
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                },
            )
            mapView.overlays.add(
                Polygon().apply {
                    points = Polygon.pointsAsCircle(point, place.radiusMeters)
                    fillPaint.color = 0x331565C0
                    outlinePaint.color = 0xFF1565C0.toInt()
                    outlinePaint.strokeWidth = 2f
                    outlinePaint.style = Paint.Style.STROKE
                },
            )
        }

        pin?.let { p ->
            val point = GeoPoint(p.latitude, p.longitude)
            mapView.overlays.add(
                Marker(mapView).apply {
                    position = point
                    title = if (p.isDraft) "New place" else "Selected"
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                },
            )
            if (p.isDraft) {
                mapView.overlays.add(
                    Polygon().apply {
                        points = Polygon.pointsAsCircle(point, 18.0)
                        fillPaint.color = 0xE6FF6F00.toInt()
                        outlinePaint.color = 0xFFFFFFFF.toInt()
                        outlinePaint.strokeWidth = 4f
                        outlinePaint.style = Paint.Style.STROKE
                    },
                )
            }
            p.radiusMeters?.let { radius ->
                mapView.overlays.add(
                    Polygon().apply {
                        points = Polygon.pointsAsCircle(point, radius)
                        fillPaint.color = if (p.isDraft) 0x33FF6F00 else 0x4400897B
                        outlinePaint.color = if (p.isDraft) 0xFFFF6F00.toInt() else 0xFF00897B.toInt()
                        outlinePaint.strokeWidth = 3f
                        outlinePaint.style = Paint.Style.STROKE
                    },
                )
            }
            if (centerOn == null || centerOn.latitude == p.latitude && centerOn.longitude == p.longitude) {
                mapView.controller.animateTo(point)
                mapView.controller.setZoom(zoomLevel.coerceIn(3.0, 20.0))
            }
        }

        route?.let { r ->
            val start = GeoPoint(r.startLat, r.startLon)
            val end = GeoPoint(r.endLat, r.endLon)
            if (start.latitude != end.latitude || start.longitude != end.longitude) {
                val line = Polyline().apply {
                    setPoints(listOf(start, end))
                    outlinePaint.color = 0xFF00897B.toInt()
                    outlinePaint.strokeWidth = 8f
                }
                mapView.overlays.add(line)
                mapView.post { mapView.zoomToBoundingBox(line.bounds, true, 80) }
            }
            mapView.overlays.add(Marker(mapView).apply {
                position = start
                title = "Start"
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            })
            mapView.overlays.add(Marker(mapView).apply {
                position = end
                title = "End"
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            })
        }

        when {
            centerOn != null -> {
                mapView.controller.animateTo(centerOn)
                mapView.controller.setZoom(zoomLevel.coerceIn(3.0, 20.0))
            }
            fitPlacesBounds && places.isNotEmpty() -> {
                val box = placesBoundingBox(places)
                mapView.post { mapView.zoomToBoundingBox(box, true, 100) }
            }
            userLocation != null && pin == null && route == null && !fitPlacesBounds -> {
                mapView.controller.animateTo(userLocation)
                mapView.controller.setZoom(zoomLevel.coerceIn(3.0, 20.0))
            }
        }

        resumeMap()
        onMapReady?.invoke(mapView)
    }

    val boxModifier = if (clipMapToRoundedRect) {
        modifier.clip(RoundedCornerShape(12.dp))
    } else {
        modifier
    }
    Box(modifier = boxModifier) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { mapView },
            update = { map ->
                resumeMap()
            },
        )
        if (tileError && showOfflineHint) {
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(12.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                shape = MaterialTheme.shapes.medium,
            ) {
                Text(
                    "Map tiles unavailable. Check network.",
                    modifier = Modifier.padding(12.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
        }
    }
}

private fun placesBoundingBox(places: List<PlaceEntity>): BoundingBox {
    var minLat = places.first().latitude
    var maxLat = minLat
    var minLon = places.first().longitude
    var maxLon = minLon
    places.forEach { p ->
        minLat = minOf(minLat, p.latitude)
        maxLat = maxOf(maxLat, p.latitude)
        minLon = minOf(minLon, p.longitude)
        maxLon = maxOf(maxLon, p.longitude)
    }
    val pad = 0.01
    return BoundingBox(maxLat + pad, maxLon + pad, minLat - pad, minLon - pad)
}