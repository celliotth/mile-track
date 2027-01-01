package com.miletrack.app.screenshots

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performSemanticsAction
import com.miletrack.app.ui.components.DateTimePickerField
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.time.LocalDateTime
import java.time.ZoneId

/** Goes through the real date and time dialogs of a trip, in time zones on both sides of UTC. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = ScreenshotApp::class, qualifiers = "w393dp-h1100dp-xxhdpi")
class TripDatePickerTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val noon = LocalDateTime.of(2026, 12, 16, 12, 30)
    private val evening = LocalDateTime.of(2026, 12, 16, 20, 30)
    private val earlyMorning = LocalDateTime.of(2026, 12, 16, 6, 30)

    @Before
    fun onlyWithScreenshots() = assumeTrue(System.getProperty("miletrack.screenshots") == "true")

    @Test
    fun pickedDayIsSavedInChicago() =
        assertEquals(noon.withDayOfMonth(10), pick("America/Chicago", noon, "December 10, 2026"))

    @Test
    fun keepingTheDayKeepsItInChicago() = assertEquals(noon, pick("America/Chicago", noon))

    @Test
    fun eveningTripKeepsItsDayInChicago() = assertEquals(evening, pick("America/Chicago", evening))

    @Test
    fun earlyTripKeepsItsDayInTokyo() = assertEquals(earlyMorning, pick("Asia/Tokyo", earlyMorning))

    @Test
    fun pickedDayIsSavedInTokyo() =
        assertEquals(noon.withDayOfMonth(10), pick("Asia/Tokyo", noon, "December 10, 2026"))

    /** Opens the field, taps [day] if given, then Next and OK. */
    private fun pick(zone: String, from: LocalDateTime, day: String? = null): LocalDateTime? {
        var picked: LocalDateTime? = null
        compose.mainClock.autoAdvance = false
        compose.setContent { DateTimePickerField("Started", from, { picked = it }, zoneId = ZoneId.of(zone)) }
        tap(hasContentDescription("Started", substring = true), inDialog = false)
        if (day != null) tap(hasText(day, substring = true) and hasClickAction())
        tap(hasText("Next") and hasClickAction())
        tap(hasText("OK") and hasClickAction())
        return picked
    }

    private fun tap(what: SemanticsMatcher, inDialog: Boolean = true) {
        settle()
        if (inDialog) layOutDialog()
        compose.onNode(what).performSemanticsAction(SemanticsActions.OnClick)
        settle()
    }

    private fun settle() = repeat(5) {
        Thread.sleep(50)
        shadowOf(Looper.getMainLooper()).idle()
        compose.mainClock.advanceTimeBy(250)
    }

    /** Robolectric can leave a dialog waiting for a layout forever, so lay it out by hand. */
    private fun layOutDialog() {
        val view = ShadowDialog.getLatestDialog().window!!.decorView
        fun forceAll(v: View) {
            v.forceLayout()
            (v as? ViewGroup)?.let { g -> repeat(g.childCount) { forceAll(g.getChildAt(it)) } }
        }
        forceAll(view)
        view.measure(
            View.MeasureSpec.makeMeasureSpec(view.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(view.height, View.MeasureSpec.EXACTLY),
        )
        view.layout(view.left, view.top, view.right, view.bottom)
    }
}
