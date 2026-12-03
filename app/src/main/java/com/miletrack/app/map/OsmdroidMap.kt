package com.miletrack.app.map

import android.graphics.Paint
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.toArgb
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import java.util.concurrent.atomic.AtomicBoolean

data class RouteOverlay(
    val startLat: Double,
    val startLon: Double,
    val endLat: Double,
    val endLon: Double,
    /** Recorded GPS trail. When it has 2+ points the line follows it instead of a straight start→end line. */
    val path: List<GeoPoint> = emptyList(),
)

private val DEFAULT_MAP_CENTER = GeoPoint(39.5, -98.35)
private const val MAP_LOADING_BACKGROUND = 0xFF1C1C1E.toInt()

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
    initialCenter: GeoPoint? = null,
    initialZoom: Double? = null,
    animateCamera: Boolean = true,
    followUserLocation: Boolean = true,
    fitPlacesBounds: Boolean = false,
    onMapReady: ((MapView) -> Unit)? = null,
    onLongPress: ((GeoPoint) -> Unit)? = null,
    onTap: ((GeoPoint) -> Unit)? = null,
    showOfflineHint: Boolean = true,
    clipMapToRoundedRect: Boolean = true,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val dark = com.miletrack.app.ui.theme.LocalIsDarkTheme.current
    val accent = androidx.compose.material3.MaterialTheme.colorScheme.primary.toArgb()
    val accentSoft = (accent and 0x00FFFFFF) or 0x2E000000
    var tileError by remember { mutableStateOf(false) }

    val bootCenter = initialCenter ?: centerOn ?: route?.let { GeoPoint(it.startLat, it.startLon) }
        ?: userLocation ?: DEFAULT_MAP_CENTER
    val bootZoom = initialZoom ?: zoomLevel
    // Set once a real camera move (fit to route, center on a spot) has been asked for. The boot
    // re-apply below runs after layout and must not undo it: when the route fit ran first, the
    // late boot step jumped a trip's map back to the middle of the US (Solomon River, Kansas).
    val cameraClaimed = remember(mapInstanceKey) { AtomicBoolean(false) }

    val mapView = remember(mapInstanceKey) {
        MapView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            setBackgroundColor(MAP_LOADING_BACKGROUND)
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            isTilesScaledToDpi = true
            isHorizontalMapRepetitionEnabled = false
            isVerticalMapRepetitionEnabled = false
            setUseDataConnection(true)
            controller.setZoom(bootZoom.coerceIn(3.0, 20.0))
            controller.setCenter(bootCenter)
            // In a bottom sheet the map starts at zero size; camera moves made then are lost and
            // osmdroid shows 0,0 (ocean off Africa). Re-apply once it has real dimensions.
            whenSized {
                if (!cameraClaimed.get()) {
                    controller.setZoom(bootZoom.coerceIn(3.0, 20.0))
                    controller.setCenter(bootCenter)
                }
            }
        }
    }

    LaunchedEffect(mapView, dark) {
        mapView.overlayManager.tilesOverlay.setColorFilter(if (dark) MapStyle.darkTiles else null)
        // The dark filter also applies to the "loading" placeholder, so give it light colors in
        // both modes; in dark mode the filter turns them dark.
        mapView.overlayManager.tilesOverlay.setLoadingBackgroundColor(0xFFF2EFE9.toInt())
        mapView.overlayManager.tilesOverlay.setLoadingLineColor(0xFFE6E2DA.toInt())
        mapView.setBackgroundColor(if (dark) MAP_LOADING_BACKGROUND else 0xFFF2EFE9.toInt())
        mapView.invalidate()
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
        }
    }

    LaunchedEffect(places, userLocation, pin, route, onLongPress, onTap, accent) {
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
                    icon = MapStyle.pin(context, accent)
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                },
            )
            mapView.overlays.add(
                Polygon().apply {
                    points = Polygon.pointsAsCircle(point, place.radiusMeters)
                    fillPaint.color = accentSoft
                    outlinePaint.color = accent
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
                    icon = MapStyle.pin(context, accent, 46f)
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
        }

        route?.let { r ->
            val start = GeoPoint(r.startLat, r.startLon)
            val end = GeoPoint(r.endLat, r.endLon)
            val linePoints = if (r.path.size >= 2) r.path else listOf(start, end)
            val hasLine = r.path.size >= 2 ||
                start.latitude != end.latitude || start.longitude != end.longitude
            if (hasLine) {
                val line = Polyline().apply {
                    setPoints(linePoints)
                    outlinePaint.color = accent
                    outlinePaint.strokeWidth = 8f
                    outlinePaint.strokeCap = Paint.Cap.ROUND
                    outlinePaint.strokeJoin = Paint.Join.ROUND
                }
                mapView.overlays.add(line)
                cameraClaimed.set(true)
                val bounds = line.bounds
                mapView.whenSized { mapView.zoomToBoundingBox(bounds, false, 80) }
            } else {
                cameraClaimed.set(true)
                applyCamera(mapView, start, 15.0, animate = false)
            }
            mapView.overlays.add(Marker(mapView).apply {
                position = start
                title = "Start"
                icon = MapStyle.dot(context, accent)
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            })
            mapView.overlays.add(Marker(mapView).apply {
                position = end
                title = "End"
                icon = MapStyle.pin(context, accent)
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            })
        }

        mapView.invalidate()
    }

    LaunchedEffect(centerOn, zoomLevel, fitPlacesBounds, places.size, userLocation, pin, route, followUserLocation) {
        val zoom = zoomLevel.coerceIn(3.0, 20.0)
        val animate = animateCamera
        when {
            centerOn != null -> {
                cameraClaimed.set(true)
                applyCamera(mapView, centerOn, zoom, animate)
            }
            fitPlacesBounds && places.isNotEmpty() -> {
                val box = placesBoundingBox(places)
                cameraClaimed.set(true)
                mapView.whenSized { mapView.zoomToBoundingBox(box, false, 100) }
            }
            followUserLocation &&
                userLocation != null &&
                pin == null &&
                route == null &&
                !fitPlacesBounds -> {
                cameraClaimed.set(true)
                applyCamera(mapView, userLocation, zoom, animate)
            }
        }
        onMapReady?.invoke(mapView)
    }

    val boxModifier = if (clipMapToRoundedRect) {
        modifier.clip(RoundedCornerShape(12.dp))
    } else {
        modifier
    }
    Box(modifier = boxModifier) {
        // AndroidView only calls factory once. Callers swap in a fresh MapView by changing
        // mapInstanceKey (e.g. after picking an address in Add place); without key() the old
        // MapView stayed on screen at its starting spot while camera moves went to the new one.
        key(mapInstanceKey) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { mapView },
                update = { },
            )
        }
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

private fun applyCamera(mapView: MapView, center: GeoPoint, zoom: Double, animate: Boolean) {
    val alreadySized = mapView.isSized()
    mapView.whenSized {
        mapView.controller.setZoom(zoom)
        // Animating from an unsized map's bogus 0,0 position goes wrong; jump instead.
        if (animate && alreadySized) {
            mapView.controller.animateTo(center)
        } else {
            mapView.controller.setCenter(center)
        }
    }
}

private fun MapView.isSized(): Boolean = isLayoutOccurred && width > 0 && height > 0

/** Runs [action] now if the map has been laid out with a real size, otherwise right after it is. */
private fun MapView.whenSized(action: () -> Unit) {
    if (isSized()) {
        action()
        return
    }
    addOnLayoutChangeListener(
        object : View.OnLayoutChangeListener {
            override fun onLayoutChange(
                v: View,
                left: Int,
                top: Int,
                right: Int,
                bottom: Int,
                oldLeft: Int,
                oldTop: Int,
                oldRight: Int,
                oldBottom: Int,
            ) {
                if (v.width > 0 && v.height > 0) {
                    v.removeOnLayoutChangeListener(this)
                    v.post { action() }
                }
            }
        },
    )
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