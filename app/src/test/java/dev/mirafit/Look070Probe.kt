package dev.mirafit

// TESTING ONLY. Draws the screens that 0.7.0 changed. Never merge.

import androidx.compose.ui.semantics.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import java.time.LocalDate
import kotlinx.coroutines.*
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Look070Probe {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val today = LocalDate.now()

    @After fun reset() = runBlocking(Dispatchers.IO) { LocalDb.open(RuntimeEnvironment.getApplication()).snapshots().clearRows() }

    private fun shown(s: String) = ui.onAllNodesWithText(s, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(s: String) = ui.waitUntil(20000) { shown(s) }
    private fun press(s: String) { ui.onAllNodes(hasText(s) and hasClickAction()).onLast().performSemanticsAction(SemanticsActions.OnClick); ui.waitForIdle() }
    private fun icon(s: String) { ui.onAllNodesWithContentDescription(s).onFirst().performSemanticsAction(SemanticsActions.OnClick); ui.waitForIdle() }

    private fun snap(name: String, dialog: Boolean = false) {
        ui.waitForIdle()
        val image = ui.runOnUiThread {
            val view = (if (dialog) ShadowDialog.getLatestDialog()?.window else null)?.decorView ?: ui.activity.window.decorView
            android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888).also { view.draw(android.graphics.Canvas(it)) }
        }
        val out = java.io.ByteArrayOutputStream()
        image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
        println("\nPICTURE $name.png")
        java.util.Base64.getEncoder().encodeToString(out.toByteArray()).chunked(4000).forEach(::println)
        println("PICTURE end")
    }

    private fun load(d: Diary) {
        waitFor("Breakfast")
        runBlocking(Dispatchers.IO) { LocalDb.open(RuntimeEnvironment.getApplication()).snapshots().save(Snapshot(json = encode(d))) }
        ui.activityRule.scenario.recreate(); waitFor("Breakfast"); ui.waitForIdle()
    }

    private fun tour(n: String) {
        load(seed().catalogUpdate().quick(today.plusDays(2), 0, "Birthday party", 900.0, 10.0).put("${today.plusDays(3)}", 2, Portion("gravy", 150.0, "g")))
        icon("Select date"); snap("$n-day-calendar", true); press("Today")
        press("Show"); waitFor("Food can’t be logged ahead"); snap("$n-later")
        icon("Back")
        press("Kitchen"); icon("Add to Kitchen"); press("New ingredient"); snap("$n-ingredient"); icon("Back")
        press("Settings"); press("Goals"); waitFor("Protein, carbs"); snap("$n-goals"); icon("Back")
        press("Reports"); icon("Custom range"); snap("$n-range", true)
    }

    @Test fun normal() = tour("normal")
    @Test @Config(qualifiers = "w280dp-h653dp-xhdpi") fun narrow() = tour("narrow")
    @Test @Config(qualifiers = "w320dp-h653dp-xhdpi", fontScale = 1.5f) fun large() = tour("large")
}
