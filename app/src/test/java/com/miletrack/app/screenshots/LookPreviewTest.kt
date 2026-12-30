package com.miletrack.app.screenshots

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import com.miletrack.app.data.local.*
import com.miletrack.app.domain.health.*
import com.miletrack.app.domain.model.*
import com.miletrack.app.ui.*
import com.miletrack.app.ui.navigation.MileTrackNavHost
import com.miletrack.app.ui.theme.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
import java.io.File

/** Pictures of the main screens on an ordinary phone, with tracking set up and sample trips. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = ScreenshotApp::class, qualifiers = "w393dp-h873dp-xxhdpi")
class LookPreviewTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<ScreenshotApp>()
    private val outDir = File(System.getProperty("miletrack.screenshotDir") ?: "build/screenshots")
    private lateinit var container: AppContainer

    @Before fun seed() {
        Assume.assumeTrue(System.getProperty("miletrack.screenshots") == "true")
        outDir.mkdirs()
        val db = app.database
        runBlocking {
            withContext(Dispatchers.IO) { db.clearAllTables() }
            val home = PlaceEntity(name = "Home", formattedAddress = "123 Sample Lane, Springfield", latitude = 39.74, longitude = -89.70, radiusMeters = 200.0, category = DriveCategory.PERSONAL)
            val office = PlaceEntity(name = "Main St Office", formattedAddress = "500 Main Street, Springfield", latitude = 39.95, longitude = -89.64, radiusMeters = 400.0, organization = "Work", category = DriveCategory.BUSINESS)
            val center = PlaceEntity(name = "Riverside Community Center", formattedAddress = "75 Example Avenue, Springfield", latitude = 39.88, longitude = -89.52, radiusMeters = 100.0, organization = "Food Bank", category = DriveCategory.VOLUNTEER)
            val street = PlaceEntity(name = "", formattedAddress = "11400 North Example Parkway, Springfield", latitude = 39.80, longitude = -89.80, radiusMeters = 100.0)
            db.placeDao().insert(home)
            val o = db.placeDao().insert(office); val c = db.placeDao().insert(center)
            db.ruleDao().insert(RuleEntity(placeId = o, anchor = RuleAnchor.END, category = DriveCategory.BUSINESS, radiusMeters = 400.0))
            db.ruleDao().insert(RuleEntity(placeId = c, anchor = RuleAnchor.EITHER, category = DriveCategory.VOLUNTEER, radiusMeters = 100.0))
            val zone = java.time.ZoneId.systemDefault()
            val today = java.time.LocalDate.now()
            fun at(d: Long, h: Int, m: Int) = today.minusDays(d).atTime(h, m).atZone(zone).toInstant().toEpochMilli()
            class T(val a: PlaceEntity, val b: PlaceEntity, val mi: Double, val cat: DriveCategory, val start: Long, val min: Int, val org: String)
            listOf(
                T(center, street, 59.4, DriveCategory.VOLUNTEER, at(0, 10, 22), 72, "Food Bank"),
                T(home, center, 14.2, DriveCategory.VOLUNTEER, at(0, 9, 31), 29, "Food Bank"),
                T(office, home, 21.6, DriveCategory.UNCLASSIFIED, at(1, 17, 5), 35, ""),
                T(home, office, 20.8, DriveCategory.BUSINESS, at(1, 8, 12), 34, "Work"),
                T(street, home, 9.3, DriveCategory.PERSONAL, at(3, 18, 40), 18, ""),
                T(home, office, 20.5, DriveCategory.BUSINESS, at(4, 8, 9), 36, "Work"),
                T(office, home, 21.1, DriveCategory.BUSINESS, at(5, 17, 2), 33, "Work"),
                T(home, street, 9.2, DriveCategory.PERSONAL, at(7, 12, 10), 17, ""),
            ).forEach { t ->
                val end = t.start + t.min * 60_000L
                val id = db.driveDao().insert(DriveEntity(startTimeMillis = t.start, endTimeMillis = end, startLatitude = t.a.latitude, startLongitude = t.a.longitude, endLatitude = t.b.latitude, endLongitude = t.b.longitude, startAddress = t.a.formattedAddress, endAddress = t.b.formattedAddress, distanceMiles = t.mi, category = t.cat, organization = t.org))
                db.drivePointDao().insertAll((0..12).map { s -> val f = s / 12.0
                    DrivePointEntity(driveId = id, timestampMillis = t.start + (end - t.start) * s / 12, latitude = t.a.latitude + (t.b.latitude - t.a.latitude) * f, longitude = t.a.longitude + (t.b.longitude - t.a.longitude) * f) })
            }
        }
        container = AppContainer(app)
    }

    private fun settle() = repeat(12) {
        Thread.sleep(100); org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); compose.mainClock.advanceTimeBy(250)
    }

    /** As on a phone where everything is allowed: no warning card. */
    private fun healthy() {
        val f = container.permissionHealthMonitor.javaClass.getDeclaredField("_report").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        (f.get(container.permissionHealthMonitor) as MutableStateFlow<PermissionHealthReport>).value = PermissionHealthEvaluator.evaluate(
            PermissionHealthSnapshot(true, true, true, true, true, true, true, true, true),
        )
        settle()
    }

    private fun shot(name: String) {
        healthy()
        val v = compose.activity.window.decorView
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(android.graphics.Canvas(b))
        File(outDir, "look_$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun show(mode: ThemeMode) {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            MileTrackTheme(themeMode = mode, accent = AccentColor.ORANGE) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    CompositionLocalProvider(LocalAppContainer provides container, LocalHealthActions provides HealthUiActions({}, {}, {}, {}), LocalBackupUiActions provides BackupUiActions({}, {})) { MileTrackNavHost() }
                }
            }
        }
        settle(); healthy()
    }

    private fun tap(m: SemanticsMatcher) { compose.onAllNodes(m)[0].performSemanticsAction(SemanticsActions.OnClick); settle() }
    private fun has(m: SemanticsMatcher) = compose.onAllNodes(m).fetchSemanticsNodes().isNotEmpty()
    private fun dialog(name: String) {
        val view = org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView
        val b = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(android.graphics.Canvas(b))
        File(outDir, "look_$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun walk(mode: ThemeMode, s: String) {
        com.miletrack.app.tracking.ActiveDriveMonitor.updateDistance(6.4, System.currentTimeMillis() - 11 * 60_000L)
        show(mode)
        shot("trips_live_$s")
        com.miletrack.app.tracking.ActiveDriveMonitor.clear(); settle()
        shot("trips_$s")
        tap(hasText("Review 1")); shot("review_$s"); tap(hasText("Show all"))
        compose.onAllNodes(hasTestTag("trip_card"))[0].performTouchInput { click(androidx.compose.ui.geometry.Offset(centerX, height * 0.15f)) }; settle(); shot("trip_detail_$s")
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }; settle()
        if (has(hasContentDescription("More trip actions"))) {
            tap(hasContentDescription("More trip actions")); tap(hasText("Rules"))
        } else tap(hasText("Rules"))
        shot("rules_$s")
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }; settle()
        tap(hasTestTag("nav_summary")); shot("summary_$s")
        tap(hasTestTag("nav_settings")); shot("settings_$s")
        tap(hasTestTag("nav_places")); shot("places_$s")
        tap(hasContentDescription("Place actions")); tap(hasText("Edit")); dialog("edit_place_$s")
    }

    @Test fun light() = walk(ThemeMode.LIGHT, "light")
    @Test fun dark() = walk(ThemeMode.DARK, "dark")

    /** The whole Summary page in one picture. */
    @Test @Config(qualifiers = "w393dp-h1500dp-xxhdpi")
    fun tall() { show(ThemeMode.DARK); tap(hasTestTag("nav_summary")); shot("summary_tall_dark"); tap(hasTestTag("nav_settings")); tap(hasTestTag("settings_group_driving")); shot("settings_tall_dark") }

    /** A narrow phone with large text. */
    @Test @Config(qualifiers = "w320dp-h1100dp-xhdpi")
    fun narrow() { org.robolectric.RuntimeEnvironment.setFontScale(1.3f); walk(ThemeMode.LIGHT, "narrow") }
}
