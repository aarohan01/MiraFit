package dev.mirafit

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CornersTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val app = RuntimeEnvironment.getApplication()
    private val prefs = app.getSharedPreferences("appearance", 0)

    @After
    fun reset() {
        chooseCorners(app, Corners())
        prefs.edit().clear().commit()
        runBlocking(Dispatchers.IO) { LocalDb.open(app).snapshots().clearRows() }
    }

    private fun waitFor(s: String) =
        ui.waitUntil(20000) { ui.onAllNodesWithText(s).fetchSemanticsNodes().isNotEmpty() }

    private fun slider(name: String) = ui.reveal(ui.onNodeWithContentDescription("Corners of $name"))

    private fun slide(name: String, to: Int) {
        slider(name).performSemanticsAction(SemanticsActions.SetProgress) { it(to.toFloat()) }
        slider(name).assertRangeInfoEquals(ProgressBarRangeInfo(to.toFloat(), 1f..12f, 10))
    }

    private fun belowTitle() =
        slider("buttons").fetchSemanticsNode().positionInRoot.y -
            ui.onNodeWithText("Corners").fetchSemanticsNode().positionInRoot.y

    private fun openAppearance() {
        ui.onNode(hasText("Settings") and hasClickAction()).performClick()
        ui.reveal(ui.onNodeWithText("Appearance")).performClick()
        waitFor("Corners")
    }

    /** Corners of 12 dp leave out the point 2.75 dp from both edges. Corners up to 9 dp cover it. */
    private fun assertPlusIsRound() {
        val at = ui.onNodeWithContentDescription("Add food").fetchSemanticsNode().boundsInRoot
        val image =
            ui.runOnIdle {
                val view = ui.activity.window.decorView
                Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
            }
        assertEquals(96f, at.width, .5f)
        val c = palettes[0].colors
        assertEquals(c.background.toArgb(), image.getPixel(at.left.toInt() + 5, at.top.toInt() + 5))
        assertEquals(c.primary.toArgb(), image.getPixel(at.left.toInt() + 10, at.top.toInt() + 10))
    }

    @Test
    fun theSlidersChangeEverythingButThePlusButton() {
        waitFor("Breakfast")
        assertEquals(Corners(3, 6), corners)
        assertPlusIsRound()
        openAppearance()
        ui.onNodeWithText("Reset").assertDoesNotExist()
        val below = belowTitle()

        slide("buttons", 8)
        assertEquals(Corners(8, 6), corners)
        assertEquals(RoundedCornerShape(8.dp), ControlShape)
        assertEquals(RoundedCornerShape(6.dp), CardShape)
        slide("cards", 12)
        assertEquals(RoundedCornerShape(12.dp), CardShape)
        assertEquals(RoundedCornerShape(12.dp, 12.dp, 0.dp, 0.dp), BottomSheetShape)
        assertEquals(Corners(8, 12), savedCorners(app))
        // Reset doesn't push the sliders down.
        ui.onNodeWithText("Reset").assertExists()
        assertEquals(below, belowTitle(), .5f)
        // A tap on the line goes there, and a finger takes the size along. The slider sees the press before the release.
        slider("buttons").performTouchInput { down(Offset(1f, centerY)) }
        ui.waitForIdle()
        slider("buttons").performTouchInput { up() }
        ui.runOnIdle { assertEquals(Corners(1, 12), corners) }
        slider("cards").performTouchInput { swipe(Offset(right - 20f, centerY), Offset(1f, centerY)) }
        ui.runOnIdle { assertEquals(Corners(1, 1), corners) }
        // Moving up or down scrolls the page and leaves the size alone.
        slider("cards").performTouchInput { swipe(center, Offset(centerX, centerY - 200f)) }
        ui.runOnIdle { assertEquals(Corners(1, 1), corners) }

        ui.onNodeWithContentDescription("Back").performClick()
        ui.onNode(hasText("Diary") and hasClickAction()).performClick()
        waitFor("Breakfast")
        assertPlusIsRound()

        openAppearance()
        ui.reveal(ui.onNodeWithText("Reset")).performClick()
        ui.onNodeWithText("Reset").assertDoesNotExist()
        assertEquals(Corners(), corners)
        assertEquals(Corners(), savedCorners(app))
    }

    @Test
    fun theSavedCornersAreThereAtTheNextStart() {
        waitFor("Breakfast")
        // Sizes that the sliders don't have become the nearest ones.
        prefs.edit().putInt("buttonCorners", 40).putInt("cardCorners", 2).commit()
        ui.activityRule.scenario.recreate()
        waitFor("Breakfast")
        assertEquals(Corners(12, 2), corners)
    }
}
