package com.miletrack.app.screenshots

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import com.miletrack.app.data.local.DriveEntity
import com.miletrack.app.data.local.DrivePointEntity
import com.miletrack.app.data.local.PlaceEntity
import com.miletrack.app.data.local.RuleEntity
import com.miletrack.app.domain.model.DriveCategory
import com.miletrack.app.domain.model.MileageRates
import com.miletrack.app.domain.model.RuleAnchor
import com.miletrack.app.ui.AppContainer
import com.miletrack.app.ui.BackupUiActions
import com.miletrack.app.ui.HealthUiActions
import com.miletrack.app.ui.LocalAppContainer
import com.miletrack.app.ui.LocalBackupUiActions
import com.miletrack.app.ui.LocalHealthActions
import com.miletrack.app.ui.navigation.MileTrackNavHost
import com.miletrack.app.ui.theme.MileTrackTheme
import com.miletrack.app.ui.theme.ThemeMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Renders the main tabs with sample trips, in light and dark, to build/screenshots.
 * Only runs with -Pscreenshots=true (the UI screenshots workflow); skipped in normal test runs.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = ScreenshotApp::class, qualifiers = "w393dp-h1100dp-xxhdpi")
class AppScreenshotsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<ScreenshotApp>()
    private val outDir = File(System.getProperty("miletrack.screenshotDir") ?: "build/screenshots")

    @Before
    fun seed() {
        assumeTrue(System.getProperty("miletrack.screenshots") == "true")
        outDir.mkdirs()
        // The tests share one database, and some change trips: start each from the same samples.
        runBlocking {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { app.database.clearAllTables() }
            SampleData.insert(app)
            app.settingsRepository.update { it.copy(mileageRates = SAMPLE_RATES, useMetric = false, amountsOnReports = true) }
        }
    }

    /** Before the user adds a rate the app shows no dollar amounts, and typing one in brings them up. */
    @Test
    fun addingARate() {
        fun rates() = runBlocking { app.settingsRepository.settings.first() }.mileageRates
        runBlocking { app.settingsRepository.update { it.copy(mileageRates = MileageRates()) } }
        renderAll(ThemeMode.LIGHT, "no_rates", listOf("summary"))
        check(compose.onAllNodes(androidx.compose.ui.test.hasText("$", substring = true)).fetchSemanticsNodes().isEmpty()) {
            "Dollar amounts without a rate"
        }
        compose.onNodeWithText("Add rates in Settings").performClick()
        settle()
        compose.onNodeWithTag("settings_group_mileage")
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        settle()
        compose.onNodeWithText("Business rate").performClick()
        settle()
        save("rates_empty_light")
        compose.onNodeWithText("Add business rate").performClick()
        settle()
        typeRate("0.50")
        settle()
        saveDialog("rate_dialog_light")
        tapInDialog("Save rate")
        settle()
        check(rates() == MileageRates.of(DriveCategory.BUSINESS to 0.5)) { "Not saved: ${rates()}" }
        // Changing it starts today unless the user says otherwise, so older trips keep their amounts.
        compose.onNodeWithText("Change business rate").performClick()
        settle()
        typeRate("0.60")
        settle()
        saveDialog("rate_change_dialog_light")
        tapInDialog("Save rate")
        settle()
        check(rates().ratesFor(DriveCategory.BUSINESS).map { it.perMile } == listOf(0.5, 0.6)) { "Not dated: ${rates()}" }
        save("rates_changed_light")
        compose.onNodeWithTag("nav_summary").performClick()
        settle()
        compose.onNodeWithText("Business amount").assertExists()
    }

    @Test
    fun lightTheme() = renderAll(ThemeMode.LIGHT, "light")

    @Test
    fun darkTheme() = renderAll(ThemeMode.DARK, "dark")

    /** A different app color picked in Settings. */
    @Test
    fun blueAccent() =
        renderAll(ThemeMode.LIGHT, "light_blue", listOf("drives", "summary"), com.miletrack.app.ui.theme.AccentColor.BLUE)

    @Test
    fun greenAccentDark() =
        renderAll(ThemeMode.DARK, "dark_green", listOf("drives", "settings"), com.miletrack.app.ui.theme.AccentColor.GREEN)

    /** Phones with bigger text: the tab bar labels must still fit. */
    @Test
    fun largeText() {
        org.robolectric.RuntimeEnvironment.setFontScale(1.3f)
        renderAll(ThemeMode.DARK, "dark_bigtext", listOf("drives", "summary"))
    }

    /**
     * A small phone (320dp wide) with large text: every tab and the Add rule dialog must lay out
     * without a word split across lines. Fails the build if one is.
     */
    @Test
    @Config(qualifiers = "w320dp-h1100dp-xhdpi")
    fun narrowPhoneLargeText() {
        org.robolectric.RuntimeEnvironment.setFontScale(1.3f)
        renderAll(ThemeMode.LIGHT, "narrow_bigtext")
        val broken = mutableListOf<String>()
        listOf("drives", "summary", "places", "settings").forEach { tab ->
            compose.onNodeWithTag("nav_$tab").performClick()
            settle()
            broken += brokenWords().map { "$tab: $it" }
        }
        eachSettingsGroup { group ->
            save("settings_${group}_narrow_bigtext")
            broken += brokenWords().map { "settings $group: $it" }
        }
        compose.onNodeWithTag("nav_drives").performClick()
        settle()
        fromTripsMenu("Rules")
        settle()
        save("rules_narrow_bigtext")
        broken += brokenWords().map { "rules: $it" }
        compose.onNodeWithText("Add rule").performClick()
        settle()
        save("add_rule_narrow_bigtext")
        broken += brokenWords().map { "add rule: $it" }
        if (broken.isNotEmpty()) throw AssertionError("Words split across lines:\n" + broken.distinct().joinToString("\n"))
    }

    /** Opens each drop-down on the Settings tab in turn; opening one closes the one before. */
    private fun eachSettingsGroup(check: (String) -> Unit) {
        listOf("driving", "mileage", "help", "look", "backup", "about").forEach { group ->
            // Not performScrollTo(): it loops forever while the test clock is paused.
            compose.onNodeWithTag("settings_group_$group")
                .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
            settle()
            // The page itself must bring the opened group's title on screen.
            compose.onNodeWithTag("settings_group_$group").assertIsDisplayed().assert(
                androidx.compose.ui.test.SemanticsMatcher.expectValue(
                    androidx.compose.ui.semantics.SemanticsProperties.StateDescription, "Open",
                ),
            )
            check(group)
        }
    }

    /** Settings in light mode with one group open. */
    @Test
    fun settingsGroupLight() {
        renderAll(ThemeMode.LIGHT, "light_groups", listOf("settings"))
        eachSettingsGroup { save("settings_${it}_light") }
    }

    /** Tapping a trip opens Trip detail, also after visiting another tab and coming back. */
    @Test
    fun tappingATripOpensIt() {
        renderAll(ThemeMode.LIGHT, "tap", listOf("drives"))
        compose.onNodeWithTag("nav_summary").performClick()
        settle()
        compose.onNodeWithTag("nav_drives").performClick()
        settle()
        compose.onAllNodesWithTag("trip_card")[0].performClick()
        settle()
        save("trip_detail_light")
        compose.onNodeWithText("Trip detail").assertExists()
    }

    /** Correcting the start to a saved place offers new miles; using and saving them marks the trip edited. */
    @Test
    @Config(qualifiers = "w393dp-h1500dp-xxhdpi")
    fun correctingAnAddressSuggestsMiles() {
        renderAll(ThemeMode.DARK, "fix_address", listOf("drives"))
        val dao = app.database.driveDao()
        // The newest sample trip: Home to Main St Office, 20.8 miles.
        val before = runBlocking { dao.getBetween(0, Long.MAX_VALUE) }.maxByOrNull { it.startTimeMillis }!!
        compose.onAllNodesWithTag("trip_card")[0].performClick()
        settle()
        compose.onNodeWithContentDescription("From · Home").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetText) {
            it(androidx.compose.ui.text.AnnotatedString("Food"))
        }
        settle()
        save("trip_address_typing_dark")
        compose.onNodeWithText("Food Bank").performClick()
        settle()
        save("trip_miles_suggestion_dark")
        compose.onNodeWithTag("miles_suggestion").assertExists()
        compose.onNodeWithText("Use ", substring = true).performClick()
        settle()
        compose.onNodeWithTag("miles_suggestion").assertDoesNotExist()
        compose.onNodeWithText("Recorded: 20.8").assertExists()
        save("trip_miles_used_dark")
        compose.onNodeWithText("Save trip").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        settle()
        val after = runBlocking { dao.getById(before.id) }!!
        check(after.edited) { "Trip should be marked edited" }
        check(after.recordedMiles == 20.8) { "Recorded miles: ${after.recordedMiles}" }
        check(after.distanceMiles != before.distanceMiles) { "Miles did not change" }
        check(after.startLatitude == 39.88) { "Start did not move: ${after.startLatitude}" }
        check(after.startTimeMillis == before.startTimeMillis && after.category == before.category) { "Something else changed" }
    }

    /** "Review" shows only trips without a category, also after opening one and coming back. */
    @Test
    fun toReviewShowsOnlyUncategorizedTrips() {
        renderAll(ThemeMode.DARK, "filter", listOf("drives"))
        fun cards() = compose.onAllNodesWithTag("trip_card").fetchSemanticsNodes().size
        check(cards() > 1) { "Expected several sample trips, got ${cards()}" }
        compose.onNodeWithText("Review 1").performClick()
        settle()
        save("drives_to_review_dark")
        check(cards() == 1) { "Expected only the uncategorized sample trip, got ${cards()}" }
        // Near the card's top: the middle of a card waiting for a category is its text box.
        compose.onAllNodesWithTag("trip_card")[0].performTouchInput { click(Offset(centerX, height * 0.08f)) }
        settle()
        compose.onNodeWithText("Trip detail").assertExists()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        settle()
        check(cards() == 1) { "Filter was lost after opening a trip, got ${cards()}" }
        compose.onNodeWithText("Show all").performClick()
        settle()
        check(cards() > 1) { "\"Show all\" should bring every trip back, got ${cards()}" }
        compose.onNodeWithText("Review 1").performClick()
        settle()
        compose.onNodeWithText("Business").performClick()
        settle()
        save("drives_review_done_dark")
        check(cards() > 1) { "Every trip should be back once none need review, got ${cards()}" }
        compose.onNodeWithTag("review_button").assertDoesNotExist()
    }

    /** Marking a place pre-marks its trips on Review; they count as sorted only once confirmed. */
    @Test
    fun markedPlacePreMarksTripsToReview() {
        fun place(name: String) = runBlocking { app.database.placeDao().getAll() }.single { it.name == name }
        fun toReview() = runBlocking { app.repository.unclassifiedCount() }
        renderAll(ThemeMode.DARK, "marked", listOf("places"))
        // The first place in the list; the others are below the fold.
        compose.onAllNodesWithContentDescription("Place actions")[0].performClick()
        settle()
        compose.onNodeWithText("Edit").performClick()
        settle()
        compose.onNodeWithText("Volunteer").performScrollTo().performClick()
        settle()
        saveDialog("place_marked_dark")
        compose.onNodeWithText("Save place").performScrollTo().performClick()
        repeat(50) { if (place("Food Bank").category != DriveCategory.VOLUNTEER) { settle(); Thread.sleep(50) } }
        check(place("Food Bank").category == DriveCategory.VOLUNTEER) { "The mark wasn't saved" }
        runBlocking { app.repository.updatePlace(place("Main St Office").copy(category = DriveCategory.BUSINESS)) }
        runBlocking { app.repository.updatePlace(place("Home").copy(category = DriveCategory.PERSONAL)) }
        settle()
        save("places_marked_dark")

        compose.onNodeWithTag("nav_drives").performClick()
        settle()
        check(toReview() == 1) { "Marking a place must not confirm a trip" }
        compose.onNodeWithText("Review 1").performClick()
        settle()
        compose.onNodeWithText("Business?").assertExists()
        compose.onNodeWithText("Main St Office is marked Business, Home is Personal").assertExists()
        save("drives_premarked_dark")
        compose.onNodeWithText("Confirm Business").performClick()
        settle()
        check(toReview() == 0) { "Confirm should sort the trip" }
    }

    /** The drive in progress can be sorted from its card; tapping the picked category again clears it. */
    @Test
    fun categorizesTheDriveInProgress() {
        val start = System.currentTimeMillis() - 9 * 60_000L
        fun picked() = com.miletrack.app.domain.model.LiveCategory.forDrive(
            runBlocking { app.settingsRepository.liveCategory.first() }, start,
        )
        com.miletrack.app.tracking.ActiveDriveMonitor.updateDistance(1.1, start)
        try {
            renderAll(ThemeMode.DARK, "live", listOf("drives"))
            compose.onNodeWithTag("live_volunteer").performClick()
            settle()
            save("drives_live_picked_dark")
            fun box(tag: String) = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
            check(box("live_help").top == box("live_end").top) { "Help and End drive should share a line" }
            compose.onNodeWithTag("live_volunteer").assertIsSelected()
            check(picked() == DriveCategory.VOLUNTEER) { "Not remembered: ${picked()}" }
            compose.onNodeWithTag("live_volunteer").performClick()
            settle()
            check(picked() == null) { "Not cleared: ${picked()}" }
        } finally {
            com.miletrack.app.tracking.ActiveDriveMonitor.clear()
        }
    }

    /** Small phone, large text: the drive card's buttons may stack but must stay whole. */
    @Test
    @Config(qualifiers = "w320dp-h1100dp-xhdpi")
    fun driveInProgressNarrowPhoneLargeText() {
        org.robolectric.RuntimeEnvironment.setFontScale(1.3f)
        com.miletrack.app.tracking.ActiveDriveMonitor.updateDistance(1.1, System.currentTimeMillis() - 9 * 60_000L)
        try {
            renderAll(ThemeMode.DARK, "live_narrow_bigtext", listOf("drives"))
        } finally {
            com.miletrack.app.tracking.ActiveDriveMonitor.clear()
        }
    }

    /** Merge takes any number of trips: three picked trips become one with all their miles. */
    @Test
    fun mergesThreeTripsAtOnce() {
        renderAll(ThemeMode.DARK, "merge", listOf("drives"))
        val dao = app.database.driveDao()
        val before = runBlocking { dao.getBetween(0, Long.MAX_VALUE) }
        val newestThree = before.sortedByDescending { it.startTimeMillis }.take(3)
        fromTripsMenu("Merge trips")
        settle()
        repeat(3) { compose.onAllNodesWithTag("trip_card")[it].performClick(); settle() }
        save("drives_merge_three_dark")
        compose.onNodeWithText("3 picked", substring = true).assertExists()
        compose.onNodeWithText("Merge").performClick()
        settle()
        val after = runBlocking { dao.getBetween(0, Long.MAX_VALUE) }
        check(after.size == before.size - 2) { "Expected ${before.size - 2} trips, got ${after.size}" }
        val merged = after.maxByOrNull { it.distanceMiles }!!
        check(kotlin.math.abs(merged.distanceMiles - newestThree.sumOf { it.distanceMiles }) < 0.01) { "Miles: ${merged.distanceMiles}" }
        check(merged.startTimeMillis == newestThree.minOf { it.startTimeMillis }) { "Wrong start" }
        check(merged.endTimeMillis == newestThree.maxOf { it.endTimeMillis }) { "Wrong end" }
    }

    /** The restore window at each stage, in dark and (while running) light. */
    @Test
    fun restoreProgress() {
        val state = androidx.compose.runtime.mutableStateOf<com.miletrack.app.data.backup.RestoreState>(
            com.miletrack.app.data.backup.RestoreState.Reading,
        )
        val mode = androidx.compose.runtime.mutableStateOf(ThemeMode.DARK)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            MileTrackTheme(themeMode = mode.value, accent = com.miletrack.app.ui.theme.AccentColor.ORANGE) {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    com.miletrack.app.ui.components.RestoreProgressDialog(state.value, onClose = {})
                }
            }
        }
        fun shot(name: String, next: com.miletrack.app.data.backup.RestoreState, text: String) {
            state.value = next
            settle()
            compose.onNodeWithText(text).assertExists()
            saveDialog(name)
        }
        shot("restore_1_reading_dark", com.miletrack.app.data.backup.RestoreState.Reading, "Reading your backup…")
        compose.onNodeWithText("Done").assertDoesNotExist()
        shot("restore_2_adding_dark", com.miletrack.app.data.backup.RestoreState.Adding(41, 64), "41 of 64 trips")
        compose.onNodeWithText("Done").assertDoesNotExist()
        shot("restore_3_finished_dark", com.miletrack.app.data.backup.RestoreState.Finished(64, 8), "Done")
        shot("restore_4_failed_dark", com.miletrack.app.data.backup.RestoreState.Failed, "Close")
        mode.value = ThemeMode.LIGHT
        shot("restore_2_adding_light", com.miletrack.app.data.backup.RestoreState.Adding(41, 64), "41 of 64 trips")
    }

    /** Import on the Places tab: a real safety copy is offered, and one place is brought back. */
    @Test
    fun importsPlacesFromABackup() {
        fun places() = runBlocking { app.database.placeDao().getAll() }
        val before = places()
        File(app.filesDir, "safety-copies").deleteRecursively()
        runBlocking { app.safetyCopies.takeNow() }
        val lost = before.first()
        runBlocking { app.repository.deletePlace(lost) }
        renderAll(ThemeMode.DARK, "import", listOf("places"))
        compose.onNodeWithText("Import").performClick()
        waitForText("Backups with the same places are listed once.")
        saveDialog("import_1_backups_dark")
        compose.onNodeWithText("${before.size} places", substring = true).performClick()
        waitForText("Add 1 place")
        saveDialog("import_2_places_dark")
        compose.onNodeWithText("Add 1 place").performClick()
        repeat(50) { if (places().size < before.size) { settle(); Thread.sleep(50) } }
        check(places().map { it.name }.sorted() == before.map { it.name }.sorted()) { "Place not brought back" }
    }

    /** Picks an action from the three-dot menu on Trips. */
    private fun fromTripsMenu(action: String) {
        compose.onNodeWithContentDescription("More trip actions").performClick()
        settle()
        compose.onNodeWithText(action).performClick()
    }

    /**
     * Robolectric doesn't always lay a tall dialog out again after it changes, and Compose waits
     * for that before it looks anything up, so do it here.
     */
    private fun layOutDialog() {
        val view = org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView
        fun forceAll(v: android.view.View) {
            v.forceLayout()
            (v as? android.view.ViewGroup)?.let { g -> (0 until g.childCount).forEach { forceAll(g.getChildAt(it)) } }
        }
        forceAll(view)
        val exactly = android.view.View.MeasureSpec.EXACTLY
        view.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(view.width, exactly),
            android.view.View.MeasureSpec.makeMeasureSpec(view.height, exactly),
        )
        view.layout(view.left, view.top, view.right, view.bottom)
    }

    private fun tapInDialog(text: String) {
        layOutDialog()
        compose.onNodeWithText(text).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
    }

    private fun typeRate(text: String) {
        layOutDialog()
        compose.onNodeWithContentDescription("Dollars per mile")
            .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetText) {
                it(androidx.compose.ui.text.AnnotatedString(text))
            }
    }

    private fun waitForText(text: String) {
        repeat(100) {
            settle()
            if (compose.onAllNodes(androidx.compose.ui.test.hasText(text)).fetchSemanticsNodes().isNotEmpty()) return
            Thread.sleep(50)
        }
        compose.onNodeWithText(text).assertExists()
    }

    private fun saveDialog(name: String) {
        val view = org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(android.graphics.Canvas(bitmap))
        File(outDir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Text on screen where a line ends in the middle of a word ("Volun|teer"). */
    private fun brokenWords(): List<String> {
        val bad = mutableListOf<String>()
        val key = androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult
        compose.onAllNodes(androidx.compose.ui.test.SemanticsMatcher.keyIsDefined(key), useUnmergedTree = true)
            .fetchSemanticsNodes()
            .forEach { node ->
                val results = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
                node.config[key].action?.invoke(results)
                results.forEach { r ->
                    val text = r.layoutInput.text.text
                    for (line in 0 until r.lineCount - 1) {
                        val end = r.getLineEnd(line)
                        if (end in 1 until text.length && text[end - 1].isLetterOrDigit() && text[end].isLetterOrDigit()) {
                            bad += "\"$text\" breaks after \"${text.substring(0, end).takeLast(12)}\""
                        }
                    }
                }
            }
        return bad
    }

    /** Tall window so the whole Summary and Settings pages fit in one picture. */
    @Test
    @Config(qualifiers = "w393dp-h2600dp-xxhdpi")
    fun fullPages() {
        renderAll(ThemeMode.DARK, "dark_full", listOf("summary", "settings"))
        eachSettingsGroup { save("settings_${it}_dark") }
        compose.onNodeWithTag("nav_summary").performClick()
        settle()
        compose.onNodeWithText("Export report").performClick()
        settle()
        save("export_dialog_dark")
        tapInDialog("Total miles only")
        settle()
        saveDialog("export_dialog_miles_only_dark")
        check(!runBlocking { app.settingsRepository.settings.first() }.amountsOnReports) { "Choice not remembered" }
    }

    /** The PDF report pages, drawn exactly as they go into the PDF (at 2x). */
    @Test
    fun pdfReports() {
        val repo = AppContainer(app).repository
        val zone = java.time.ZoneId.systemDefault()
        val month = java.time.YearMonth.now()
        val from = month.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val to = month.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val all = runBlocking { repo.drivesBetween(0, Long.MAX_VALUE) }
        // Repeat the sample trips across the month so the report runs onto a second page.
        val drives = (0 until 6).flatMap { week ->
            all.map { d ->
                val shift = week * 5L * 86_400_000L
                val start = from + ((d.startTimeMillis - from).mod(5L * 86_400_000L)) + shift
                d.copy(id = 0, startTimeMillis = start, endTimeMillis = start + (d.endTimeMillis - d.startTimeMillis))
            }
        }.filter { it.startTimeMillis < to }
        val places = runBlocking { repo.placeLabels() }
        val report = com.miletrack.app.domain.export.MileageReportBuilder.build(
            periodLabel = month.format(java.time.format.DateTimeFormatter.ofPattern("MMMM yyyy")),
            fromMillis = from,
            toMillisExclusive = to,
            drives = drives.mapIndexed { i, d ->
                d.copy(purposeNotes = if (d.category == DriveCategory.VOLUNTEER) "Volunteer shift" else "", edited = i % 5 == 1)
            },
            markEdited = true,
            places = places,
            rates = SAMPLE_RATES,
            zone = zone,
        )
        val milesOnly = com.miletrack.app.domain.export.MileageReportBuilder.build(
            periodLabel = report.periodLabel, fromMillis = from, toMillisExclusive = to, drives = drives,
            places = places, rates = MileageRates(), zone = zone,
        )
        com.miletrack.app.domain.export.ReportDetail.entries.map { report to it }
            .plus(milesOnly to com.miletrack.app.domain.export.ReportDetail.FULL).forEach { (shown, detail) ->
            val renderer = com.miletrack.app.data.export.PdfReportRenderer(shown, detail)
            (0 until minOf(renderer.pageCount, 2)).forEach { page ->
                val bmp = Bitmap.createBitmap(1224, 1584, Bitmap.Config.ARGB_8888)
                val canvas = android.graphics.Canvas(bmp)
                canvas.scale(2f, 2f)
                renderer.drawPage(canvas, page)
                File(outDir, "pdf_${detail.name.lowercase()}${if (shown === milesOnly) "_miles_only" else ""}_p${page + 1}.png").outputStream().use {
                    bmp.compress(Bitmap.CompressFormat.PNG, 100, it)
                }
            }
        }
    }

    private fun save(name: String) {
        val bitmap = captureWindow()
        File(outDir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Lets Room, flows and recomposition catch up without waiting for "idle" (maps never are). */
    private fun settle() {
        repeat(15) {
            Thread.sleep(100)
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            compose.mainClock.advanceTimeBy(250)
        }
    }

    /** Draws the whole window into a bitmap (PixelCopy-based capture isn't available here). */
    private fun captureWindow(): Bitmap {
        val view = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(android.graphics.Canvas(bitmap))
        return bitmap
    }

    private fun renderAll(
        mode: ThemeMode,
        suffix: String,
        tabs: List<String> = listOf("drives", "summary", "places", "settings"),
        accent: com.miletrack.app.ui.theme.AccentColor = com.miletrack.app.ui.theme.AccentColor.ORANGE,
    ) {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            MileTrackTheme(themeMode = mode, accent = accent) {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    CompositionLocalProvider(
                        LocalAppContainer provides AppContainer(app),
                        LocalHealthActions provides HealthUiActions({}, {}, {}, {}),
                        LocalBackupUiActions provides BackupUiActions({}, {}),
                    ) {
                        MileTrackNavHost()
                    }
                }
            }
        }
        settle()
        val failures = mutableListOf<String>()
        tabs.forEach { tab ->
            runCatching {
                if (tab != "drives") compose.onNodeWithTag("nav_$tab").performClick()
                settle()
                val bitmap = captureWindow()
                File(outDir, "${tab}_$suffix.png").outputStream().use {
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                }
            }.onFailure {
                it.printStackTrace()
                failures += "$tab: $it"
            }
        }
        if (failures.isNotEmpty()) throw AssertionError(failures.joinToString("\n"))
    }
}

/** Made-up rates, so pictures never look like advice on what to charge. */
private val SAMPLE_RATES = MileageRates.of(DriveCategory.BUSINESS to 0.50, DriveCategory.VOLUNTEER to 0.20)

/** Made-up places and trips (no real addresses), also used for the Play Store screenshots. */
private object SampleData {
    private const val HOUR = 3_600_000L

    suspend fun insert(app: ScreenshotApp) {
        val db = app.database
        if (db.driveDao().getBetween(0, Long.MAX_VALUE).isNotEmpty()) return
        val home = PlaceEntity(name = "Home", formattedAddress = "123 Sample Lane, Springfield", latitude = 39.7400, longitude = -89.7000, radiusMeters = 200.0)
        val office = PlaceEntity(name = "Main St Office", formattedAddress = "500 Main Street, Springfield", latitude = 39.9500, longitude = -89.6400, radiusMeters = 400.0, organization = "Work")
        val scouts = PlaceEntity(name = "Food Bank", formattedAddress = "75 Example Avenue, Springfield", latitude = 39.8800, longitude = -89.5200, radiusMeters = 100.0, organization = "Food Bank")
        val homeId = db.placeDao().insert(home)
        val officeId = db.placeDao().insert(office)
        val scoutsId = db.placeDao().insert(scouts)
        db.ruleDao().insert(RuleEntity(placeId = officeId, anchor = RuleAnchor.END, category = DriveCategory.BUSINESS, radiusMeters = 400.0))
        db.ruleDao().insert(RuleEntity(placeId = scoutsId, anchor = RuleAnchor.END, category = DriveCategory.VOLUNTEER, radiusMeters = 100.0))

        val now = System.currentTimeMillis()
        val trips = listOf(
            Triple(home, office, DriveCategory.BUSINESS),
            Triple(office, home, DriveCategory.UNCLASSIFIED),
            Triple(home, scouts, DriveCategory.VOLUNTEER),
            Triple(scouts, home, DriveCategory.PERSONAL),
            Triple(home, office, DriveCategory.BUSINESS),
            Triple(office, home, DriveCategory.BUSINESS),
            Triple(home, scouts, DriveCategory.VOLUNTEER),
            Triple(home, office, DriveCategory.PERSONAL),
        )
        val miles = listOf(20.8, 21.6, 14.2, 13.9, 20.5, 21.1, 14.4, 20.9)
        trips.forEachIndexed { i, (from, to, category) ->
            val start = now - (i * 26 + 3) * HOUR
            val end = start + 35 * 60_000L
            val id = db.driveDao().insert(
                DriveEntity(
                    startTimeMillis = start,
                    endTimeMillis = end,
                    startLatitude = from.latitude,
                    startLongitude = from.longitude,
                    endLatitude = to.latitude,
                    endLongitude = to.longitude,
                    startAddress = from.formattedAddress,
                    endAddress = to.formattedAddress,
                    distanceMiles = miles[i],
                    category = category,
                    organization = to.organization,
                ),
            )
            val steps = 12
            db.drivePointDao().insertAll(
                (0..steps).map { s ->
                    val f = s.toDouble() / steps
                    DrivePointEntity(
                        driveId = id,
                        timestampMillis = start + (end - start) * s / steps,
                        latitude = from.latitude + (to.latitude - from.latitude) * f,
                        longitude = from.longitude + (to.longitude - from.longitude) * f,
                    )
                },
            )
        }
    }
}
