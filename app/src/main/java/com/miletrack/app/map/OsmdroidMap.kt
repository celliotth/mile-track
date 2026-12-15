package com.miletrack.app.map

import android.os.Build
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.background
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.miletrack.app.data.local.PlaceEntity
import java.util.concurrent.atomic.AtomicBoolean
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import org.maplibre.geojson.Polygon
import org.osmdroid.util.GeoPoint

data class RouteOverlay(
    val startLat: Double,
    val startLon: Double,
    val endLat: Double,
    val endLon: Double,
    /** Recorded GPS trail. When it has 2+ points the line follows it instead of a straight start→end line. */
    val path: List<GeoPoint> = emptyList(),
)

private val DEFAULT_MAP_CENTER = GeoPoint(39.5, -98.35)

/**
 * The app's map: OpenFreeMap's clean "Positron" (light) and "Dark" styles, free with no account or
 * limits, with shops, buildings, house numbers, rail, boundaries and land-use shading hidden.
 * Places, pins, radius circles and trip routes are drawn on top in the app color.
 *
 * Zoom levels passed in use the old street-map scale; this map's scale is one level lower for the
 * same view, so [toMapZoom] converts.
 */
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
    onLongPress: ((GeoPoint) -> Unit)? = null,
    onTap: ((GeoPoint) -> Unit)? = null,
    showOfflineHint: Boolean = true,
    clipMapToRoundedRect: Boolean = true,
) {
    val dark = com.miletrack.app.ui.theme.LocalIsDarkTheme.current
    val boxModifier = if (clipMapToRoundedRect) modifier.clip(RoundedCornerShape(12.dp)) else modifier
    if (Build.FINGERPRINT == "robolectric") {
        // UI screenshot tests can't run the map's graphics engine; show its background instead.
        Box(boxModifier.background(if (dark) Color(0xFF1B1D22) else Color(0xFFF2F3F0)))
        return
    }
    // Draw the rest of the page first and start the map a frame later: building the map's
    // graphics engine takes a moment, and doing it in the same frame made taps feel ignored.
    var mapReady by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        androidx.compose.runtime.withFrameNanos { }
        mapReady = true
    }
    if (!mapReady) {
        Box(boxModifier.background(if (dark) Color(0xFF1B1D22) else Color(0xFFF2F3F0)))
        return
    }
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val accent = MaterialTheme.colorScheme.primary.toArgb()
    var mapError by remember { mutableStateOf(false) }
    var loadedStyle by remember(mapInstanceKey) { mutableStateOf<Style?>(null) }
    var map by remember(mapInstanceKey) { mutableStateOf<MapLibreMap?>(null) }
    val tapState = rememberUpdatedState(onTap)
    val longPressState = rememberUpdatedState(onLongPress)

    val bootCenter = initialCenter ?: centerOn ?: route?.let { GeoPoint(it.startLat, it.startLon) }
        ?: userLocation ?: DEFAULT_MAP_CENTER
    val bootZoom = initialZoom ?: zoomLevel
    // Set once a real camera move (fit to route, center on a spot) has been asked for, so the
    // first-layout camera doesn't undo it (that once sent a trip's map to the middle of Kansas).
    val cameraClaimed = remember(mapInstanceKey) { AtomicBoolean(false) }

    val mapView = remember(mapInstanceKey) {
        MapLibre.getInstance(context)
        MapView(context).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            onCreate(null)
            addOnDidFailLoadingMapListener { mapError = true }
            addOnDidFinishLoadingStyleListener { mapError = false }
            getMapAsync { m ->
                m.uiSettings.setRotateGesturesEnabled(false)
                m.uiSettings.setTiltGesturesEnabled(false)
                m.uiSettings.setCompassEnabled(false)
                m.uiSettings.setLogoEnabled(false)
                // Keep the small "i" credit button: OpenStreetMap and OpenFreeMap ask for credit.
                m.uiSettings.setAttributionEnabled(true)
                m.moveCamera(CameraUpdateFactory.newLatLngZoom(bootCenter.toLatLng(), toMapZoom(bootZoom)))
                m.addOnMapClickListener { p -> tapState.value?.let { it(GeoPoint(p.latitude, p.longitude)); true } ?: false }
                m.addOnMapLongClickListener { p ->
                    longPressState.value?.let { it(GeoPoint(p.latitude, p.longitude)); true } ?: false
                }
                map = m
            }
            // In a bottom sheet the map starts at zero size; re-apply the camera once it is sized.
            whenSized {
                if (!cameraClaimed.get()) {
                    map?.moveCamera(CameraUpdateFactory.newLatLngZoom(bootCenter.toLatLng(), toMapZoom(bootZoom)))
                }
            }
        }
    }

    // Load the light or dark style; overlays are re-added each time a style finishes loading.
    val settingsFlow = com.miletrack.app.ui.LocalAppContainer.current.settingsRepository.settings
    val look by settingsFlow.collectAsState(initial = null)
    val darkLook = look?.darkMapLook ?: DarkMapLook.D
    LaunchedEffect(map, dark, darkLook) {
        val m = map ?: return@LaunchedEffect
        loadedStyle = null
        m.setStyle(Style.Builder().fromUri(if (dark) darkLook.styleUrl else STYLE_LIGHT)) { style ->
            simplify(style)
            if (dark) darkLook.palette?.let { recolor(style, it) }
            readableLabels(style, dark)
            loadedStyle = style
        }
    }

    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) mapView.onStart()
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) mapView.onResume()
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView.onPause()
            mapView.onStop()
            mapView.onDestroy()
        }
    }

    LaunchedEffect(loadedStyle, places, userLocation, pin, route, accent) {
        val style = loadedStyle ?: return@LaunchedEffect
        val m = map ?: return@LaunchedEffect
        drawOverlays(context, style, accent, places, userLocation, pin, route)
        route?.let { r ->
            cameraClaimed.set(true)
            val pts = (if (r.path.size >= 2) r.path.map { it.toLatLng() } else listOf(LatLng(r.startLat, r.startLon), LatLng(r.endLat, r.endLon)))
                .distinct()
            if (pts.size >= 2) {
                val bounds = LatLngBounds.Builder().includes(pts).build()
                mapView.whenSized { m.moveCamera(CameraUpdateFactory.newLatLngBounds(bounds, (40 * context.resources.displayMetrics.density).toInt())) }
            } else {
                mapView.whenSized { m.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(r.startLat, r.startLon), toMapZoom(15.0))) }
            }
        }
    }

    LaunchedEffect(map, centerOn, zoomLevel, fitPlacesBounds, places.size, userLocation, pin, route, followUserLocation) {
        val m = map ?: return@LaunchedEffect
        val zoom = toMapZoom(zoomLevel.coerceIn(3.0, 20.0))
        when {
            centerOn != null -> {
                cameraClaimed.set(true)
                mapView.applyCamera(m, centerOn.toLatLng(), zoom, animateCamera)
            }
            fitPlacesBounds && places.isNotEmpty() -> {
                cameraClaimed.set(true)
                val pad = 0.01
                val bounds = LatLngBounds.from(
                    places.maxOf { it.latitude } + pad,
                    places.maxOf { it.longitude } + pad,
                    places.minOf { it.latitude } - pad,
                    places.minOf { it.longitude } - pad,
                )
                mapView.whenSized { m.moveCamera(CameraUpdateFactory.newLatLngBounds(bounds, (50 * context.resources.displayMetrics.density).toInt())) }
            }
            followUserLocation && userLocation != null && pin == null && route == null && !fitPlacesBounds -> {
                cameraClaimed.set(true)
                mapView.applyCamera(m, userLocation.toLatLng(), zoom, animateCamera)
            }
        }
    }

    Box(modifier = boxModifier.background(if (dark) Color(0xFF1B1D22) else Color(0xFFF2F3F0))) {
        // AndroidView only calls factory once; callers swap in a fresh map by changing mapInstanceKey.
        key(mapInstanceKey) {
            AndroidView(modifier = Modifier.fillMaxSize(), factory = { mapView }, update = { })
        }
        if (mapError && showOfflineHint) {
            Surface(
                modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                shape = MaterialTheme.shapes.medium,
            ) {
                Text(
                    "Map unavailable. Check network.",
                    modifier = Modifier.padding(12.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
        }
    }
}

private const val STYLE_LIGHT = "https://tiles.openfreemap.org/styles/positron"

/** Old street-map zoom → this map's zoom for the same view. */
internal fun toMapZoom(streetMapZoom: Double): Double = (streetMapZoom - 1.0).coerceIn(1.0, 20.0)

/** Map layers hidden for a calmer map: shops/POIs, buildings, house numbers, rail, boundaries, land use. */
internal fun isHiddenLayer(id: String): Boolean {
    val l = id.lowercase()
    if ("park" in l || "water" in l) return false
    return HIDDEN.any { it in l }
}

private val HIDDEN = listOf(
    "poi", "building", "housenumber", "boundary", "rail", "transit", "aeroway", "aerialway",
    "landuse", "landcover", "ferry", "power", "pier", "mountain_peak", "airport",
)

private fun simplify(style: Style) {
    style.layers.forEach { layer ->
        if (isHiddenLayer(layer.id)) layer.setProperties(PropertyFactory.visibility(Property.NONE))
    }
}

/** Colors for a recolored dark map. */
data class DarkPalette(
    val background: Int,
    val water: Int,
    val park: Int,
    val otherFill: Int,
    val minorRoad: Int,
    val majorRoad: Int,
    val otherLine: Int,
)

/** Dark map looks people can pick in Settings › Appearance. */
enum class DarkMapLook(val label: String, val styleUrl: String, val palette: DarkPalette?) {
    D("Dark (default)", "https://tiles.openfreemap.org/styles/dark", null),
    A(
        "Slate",
        "https://tiles.openfreemap.org/styles/positron",
        DarkPalette(0xFF2E333B.toInt(), 0xFF22303D.toInt(), 0xFF2D3A31.toInt(), 0xFF343941.toInt(), 0xFF4A515C.toInt(), 0xFF6E7682.toInt(), 0xFF3C424B.toInt()),
    ),
    B("Fiord (blue-gray)", "https://tiles.openfreemap.org/styles/fiord", null),
    C(
        "Charcoal",
        "https://tiles.openfreemap.org/styles/positron",
        DarkPalette(0xFF26282C.toInt(), 0xFF1B2733.toInt(), 0xFF27302A.toInt(), 0xFF2C2F34.toInt(), 0xFF43474E.toInt(), 0xFF646A73.toInt(), 0xFF33363C.toInt()),
    ),
}

private fun isMajorRoad(id: String): Boolean {
    val l = id.lowercase()
    return listOf("motorway", "trunk", "primary", "major").any { it in l }
}

/** Paints a light style in [p]'s dark colors, road by road. */
private fun recolor(style: Style, p: DarkPalette) {
    style.layers.forEach { layer ->
        if (layer.id.startsWith("mt-")) return@forEach
        val id = layer.id.lowercase()
        runCatching {
            when (layer) {
                is org.maplibre.android.style.layers.BackgroundLayer ->
                    layer.setProperties(PropertyFactory.backgroundColor(p.background))
                is FillLayer -> layer.setProperties(
                    PropertyFactory.fillColor(
                        when {
                            "water" in id -> p.water
                            "park" in id -> p.park
                            else -> p.otherFill
                        },
                    ),
                    PropertyFactory.fillOutlineColor(p.background),
                )
                is LineLayer -> layer.setProperties(
                    PropertyFactory.lineColor(
                        when {
                            "water" in id -> p.water
                            "highway" in id || "road" in id || "street" in id || "bridge" in id ->
                                if (isMajorRoad(id)) p.majorRoad else p.minorRoad
                            else -> p.otherLine
                        },
                    ),
                )
                else -> Unit
            }
        }
    }
}

/**
 * Street and place names drawn in strong contrast: near-white with a dark outline on dark maps,
 * dark gray with a white outline on the light map.
 */
private fun readableLabels(style: Style, dark: Boolean) {
    if (!dark) return // the light map's labels already read well
    style.layers.forEach { layer ->
        if (layer is SymbolLayer && !layer.id.startsWith("mt-")) {
            runCatching {
                layer.setProperties(
                    PropertyFactory.textColor(0xFFEDEFF2.toInt()),
                    PropertyFactory.textHaloColor(0xE6181A1E.toInt()),
                    PropertyFactory.textHaloWidth(1.6f),
                )
            }
        }
    }
}

private fun org.maplibre.android.style.layers.PropertyValue<String>.colorOrNull(): Int? =
    if (isValue) runCatching { getColorInt() }.getOrNull() else null

/** Moves [color] [amount] of the way toward white, keeping its alpha. */
internal fun lift(color: Int, amount: Float): Int {
    fun ch(shift: Int): Int {
        val c = (color shr shift) and 0xFF
        return (c + (255 - c) * amount).toInt().coerceIn(0, 255)
    }
    return (color and 0xFF000000.toInt()) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
}

private const val SRC_AREAS = "mt-areas"
private const val SRC_ROUTE = "mt-route"
private const val SRC_SYMBOLS = "mt-symbols"
private const val SRC_USER = "mt-user"

private fun drawOverlays(
    context: android.content.Context,
    style: Style,
    accent: Int,
    places: List<PlaceEntity>,
    userLocation: GeoPoint?,
    pin: MapPinPreview?,
    route: RouteOverlay?,
) {
    if (!style.isFullyLoaded) return
    style.addImage("mt-pin", MapStyle.pin(context, accent))
    style.addImage("mt-pin-big", MapStyle.pin(context, accent, 46f))
    style.addImage("mt-dot", MapStyle.dot(context, accent))

    val areas = mutableListOf<Feature>()
    val symbols = mutableListOf<Feature>()
    val accentHex = rgba(accent, 1f)
    val accentSoft = rgba(accent, 0.18f)
    places.forEach { p ->
        areas += circleFeature(p.latitude, p.longitude, p.radiusMeters, accentSoft, accentHex)
        symbols += Feature.fromGeometry(Point.fromLngLat(p.longitude, p.latitude)).apply {
            addStringProperty("icon", "mt-pin")
            addStringProperty("anchor", "bottom")
        }
    }
    pin?.let { p ->
        p.radiusMeters?.let { r ->
            areas += if (p.isDraft) {
                circleFeature(p.latitude, p.longitude, r, rgba(0xFFFF6F00.toInt(), 0.2f), rgba(0xFFFF6F00.toInt(), 1f))
            } else {
                circleFeature(p.latitude, p.longitude, r, rgba(0xFF00897B.toInt(), 0.27f), rgba(0xFF00897B.toInt(), 1f))
            }
        }
        symbols += Feature.fromGeometry(Point.fromLngLat(p.longitude, p.latitude)).apply {
            addStringProperty("icon", "mt-pin-big")
            addStringProperty("anchor", "bottom")
        }
    }
    var line: LineString? = null
    route?.let { r ->
        val pts = if (r.path.size >= 2) {
            r.path.map { Point.fromLngLat(it.longitude, it.latitude) }
        } else {
            listOf(Point.fromLngLat(r.startLon, r.startLat), Point.fromLngLat(r.endLon, r.endLat))
        }
        if (pts.distinct().size >= 2) line = LineString.fromLngLats(pts)
        symbols += Feature.fromGeometry(Point.fromLngLat(r.startLon, r.startLat)).apply {
            addStringProperty("icon", "mt-dot")
            addStringProperty("anchor", "center")
        }
        symbols += Feature.fromGeometry(Point.fromLngLat(r.endLon, r.endLat)).apply {
            addStringProperty("icon", "mt-pin")
            addStringProperty("anchor", "bottom")
        }
    }

    upsertSource(style, SRC_AREAS, FeatureCollection.fromFeatures(areas))
    upsertSource(style, SRC_ROUTE, FeatureCollection.fromFeatures(listOfNotNull(line?.let { Feature.fromGeometry(it) })))
    upsertSource(
        style,
        SRC_USER,
        FeatureCollection.fromFeatures(listOfNotNull(userLocation?.let { Feature.fromGeometry(Point.fromLngLat(it.longitude, it.latitude)) })),
    )
    upsertSource(style, SRC_SYMBOLS, FeatureCollection.fromFeatures(symbols))

    if (style.getLayer("mt-areas-fill") == null) {
        style.addLayer(FillLayer("mt-areas-fill", SRC_AREAS).withProperties(PropertyFactory.fillColor(Expression.toColor(Expression.get("fill")))))
        style.addLayer(
            LineLayer("mt-areas-line", SRC_AREAS).withProperties(
                PropertyFactory.lineColor(Expression.toColor(Expression.get("line"))),
                PropertyFactory.lineWidth(1.5f),
            ),
        )
        style.addLayer(
            LineLayer("mt-route-line", SRC_ROUTE).withProperties(
                PropertyFactory.lineColor(accent),
                PropertyFactory.lineWidth(4.5f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
            ),
        )
        style.addLayer(
            CircleLayer("mt-user-dot", SRC_USER).withProperties(
                PropertyFactory.circleRadius(7f),
                PropertyFactory.circleColor(0xFF2196F3.toInt()),
                PropertyFactory.circleStrokeColor(0xFFFFFFFF.toInt()),
                PropertyFactory.circleStrokeWidth(2.5f),
            ),
        )
        style.addLayer(
            SymbolLayer("mt-symbols", SRC_SYMBOLS).withProperties(
                PropertyFactory.iconImage(Expression.get("icon")),
                PropertyFactory.iconAnchor(Expression.get("anchor")),
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.iconIgnorePlacement(true),
            ),
        )
    } else {
        style.getLayer("mt-route-line")?.setProperties(PropertyFactory.lineColor(accent))
    }
}

private fun upsertSource(style: Style, id: String, data: FeatureCollection) {
    val existing = style.getSourceAs<GeoJsonSource>(id)
    if (existing != null) existing.setGeoJson(data) else style.addSource(GeoJsonSource(id, data))
}

/** A circle of [radiusMeters] around a point, as a polygon. */
private fun circleFeature(lat: Double, lon: Double, radiusMeters: Double, fill: String, line: String): Feature {
    val steps = 64
    val earth = 6_371_000.0
    val latR = Math.toRadians(lat)
    val ring = (0..steps).map { i ->
        val a = 2 * Math.PI * i / steps
        val dLat = radiusMeters / earth * Math.cos(a)
        val dLon = radiusMeters / (earth * Math.cos(latR)) * Math.sin(a)
        Point.fromLngLat(lon + Math.toDegrees(dLon), lat + Math.toDegrees(dLat))
    }
    return Feature.fromGeometry(Polygon.fromLngLats(listOf(ring))).apply {
        addStringProperty("fill", fill)
        addStringProperty("line", line)
    }
}

private fun rgba(argb: Int, alpha: Float): String =
    "rgba(${(argb shr 16) and 0xFF}, ${(argb shr 8) and 0xFF}, ${argb and 0xFF}, $alpha)"

private fun GeoPoint.toLatLng() = LatLng(latitude, longitude)

private fun MapView.applyCamera(m: MapLibreMap, center: LatLng, zoom: Double, animate: Boolean) {
    val alreadySized = isSized()
    whenSized {
        val update = CameraUpdateFactory.newLatLngZoom(center, zoom)
        if (animate && alreadySized) m.animateCamera(update, 450) else m.moveCamera(update)
    }
}

private fun MapView.isSized(): Boolean = isLaidOut && width > 0 && height > 0

/** Runs [action] now if the map has been laid out with a real size, otherwise right after it is. */
private fun MapView.whenSized(action: () -> Unit) {
    if (isSized()) {
        action()
        return
    }
    addOnLayoutChangeListener(
        object : View.OnLayoutChangeListener {
            override fun onLayoutChange(v: View, l: Int, t: Int, r: Int, b: Int, ol: Int, ot: Int, or: Int, ob: Int) {
                if (v.width > 0 && v.height > 0) {
                    v.removeOnLayoutChangeListener(this)
                    v.post { action() }
                }
            }
        },
    )
}
