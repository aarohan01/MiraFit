package dev.mirafit

import android.app.Activity
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private fun views(view: View): List<View> =
    listOf(view) + ((view as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { views(g.getChildAt(it)) } } ?: emptyList())

/** Whether [feel] was the last thing that this screen passed on to the phone. */
internal fun Activity.lastFelt(feel: Feel) =
    views(window.decorView).any { shadowOf(it).lastHapticFeedbackPerformed() == feel.constant }

/** So that the next [lastFelt] is about something new. */
internal fun Activity.forgetFelt() =
    views(window.decorView).forEach { it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) }

/** What can be felt, and that everything else is silent. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HapticsTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    private val played = mutableListOf<Feel>()
    private val haptics = Haptics { played += it }

    private fun show(content: @Composable () -> Unit) {
        ui.setContent { MiraTheme { CompositionLocalProvider(LocalHaptics provides haptics, content = content) } }
        ui.waitForIdle()
    }

    /** Everything since the last call. */
    private fun felt(): List<Feel> = ui.runOnIdle { played.toList().also { played.clear() } }

    @After
    fun reset() {
        ui.activity.getSharedPreferences("appearance", 0).edit().clear().commit()
    }

    @Test
    fun fastStepsDoNotRunTogether() {
        repeat(5) { haptics.play(Feel.STEP) }
        assertEquals(listOf(Feel.STEP), played)
        // Only steps wait for each other.
        haptics.play(Feel.DONE)
        haptics.play(Feel.FAILED)
        assertEquals(listOf(Feel.STEP, Feel.DONE, Feel.FAILED), played)
        SystemClock.setCurrentTimeMillis(SystemClock.uptimeMillis() + 80)
        haptics.play(Feel.STEP)
        assertEquals(4, played.size)
    }

    @Test
    fun switchedOffNothingIsFelt() {
        val kept = mutableListOf<Boolean>()
        val some = Haptics(true, { kept += it }) { played += it }
        some.switch(false)
        Feel.entries.forEach(some::play)
        assertTrue(played.isEmpty())
        some.switch(true)
        some.play(Feel.DONE)
        assertEquals(listOf(Feel.DONE), played)
        assertEquals(listOf(false, true), kept)
    }

    @Test
    fun theSwitchForVibrationCanBeFeltAndIsKept() {
        ui.setContent { MiraTheme { Column { VibrationSettings() } } }
        val row = ui.onNode(hasText("Vibration") and isToggleable())
        row.assertIsOn().performClick()
        row.assertIsOff()
        val saved = ui.activity.getSharedPreferences("appearance", 0)
        ui.runOnIdle {
            assertFalse(ui.activity.lastFelt(Feel.OFF))
            assertFalse(saved.getBoolean("vibration", true))
        }
        row.performClick()
        row.assertIsOn()
        ui.runOnIdle {
            assertTrue(ui.activity.lastFelt(Feel.ON))
            assertTrue(saved.getBoolean("vibration", false))
        }
    }

    @Test
    fun aListTicksUnderTheFingerButNotWhenMiraFitScrollsIt() {
        val state = LazyListState(50)
        lateinit var scope: CoroutineScope
        show {
            scope = rememberCoroutineScope()
            FeelScroll(state)
            LazyRow(Modifier.fillMaxWidth().testTag("days"), state) { items(100) { Text("$it", Modifier.width(60.dp).height(60.dp)) } }
        }
        assertTrue(felt().isEmpty())
        ui.runOnIdle { scope.launch { state.animateScrollToItem(70) } }
        ui.waitForIdle()
        assertEquals(70, state.firstVisibleItemIndex)
        assertTrue(felt().isEmpty())
        ui.onNodeWithTag("days").performTouchInput { swipe(centerLeft + Offset(20f, 0f), centerRight - Offset(20f, 0f), 400) }
        ui.waitForIdle()
        assertTrue(state.firstVisibleItemIndex < 70)
        assertTrue(felt().let { it.isNotEmpty() && it.all { feel -> feel == Feel.STEP } })
        ui.mainClock.advanceTimeBy(500)
        ui.runOnIdle { scope.launch { state.animateScrollToItem(20) } }
        ui.waitForIdle()
        assertEquals(20, state.firstVisibleItemIndex)
        assertTrue(felt().isEmpty())
    }

    @Test
    fun theBinIsFeltOnTheWayThereAndBack() {
        var removed = false
        show { SwipeRow({ removed = true }) { Text("Rice", Modifier.fillMaxWidth().height(60.dp).testTag("row")) } }
        val row = ui.onNodeWithTag("row")
        row.performTouchInput {
            down(centerRight - Offset(20f, 0f))
            repeat(7) { moveBy(Offset(-width * .1f, 0f)) }
        }
        ui.mainClock.advanceTimeBy(1000)
        assertEquals(listOf(Feel.ARMED), felt())
        // The row has moved, so the finger is found from the page.
        ui.onRoot().performTouchInput { repeat(4) { moveBy(Offset(width * .1f, 0f)) } }
        ui.mainClock.advanceTimeBy(200)
        assertEquals(listOf(Feel.DISARMED), felt())
        ui.onRoot().performTouchInput { up() }
        ui.waitForIdle()
        assertTrue(felt().isEmpty())
        assertFalse(removed)
    }

    @Test
    fun switchesAreFeltBothWays() {
        var on by mutableStateOf(false)
        show { Column { SwitchRow("Fiber", "Below the bars", on) { on = it } } }
        ui.onNodeWithText("Fiber").performClick()
        assertTrue(on)
        assertEquals(listOf(Feel.ON), felt())
        ui.onNodeWithText("Fiber").performClick()
        assertEquals(listOf(Feel.OFF), felt())
    }

    @Test
    fun thePlusIsFeltWhereItSelects() {
        val food = seed().catalogUpdate().foods.first { it.key == "apple" }
        var selected by mutableStateOf(false)
        var selects by mutableStateOf(true)
        show { FoodSearchRow(food, food.standard(), {}, { selected = !selected }, selected, selects = selects) }
        ui.onNodeWithContentDescription("Add " + food.name).performClick()
        assertEquals(listOf(Feel.ON), felt())
        ui.onNodeWithContentDescription("Deselect " + food.name).performClick()
        assertEquals(listOf(Feel.OFF), felt())
        // Where the plus leads to another page, it is a button like any other. The row always is.
        selects = false
        ui.onNodeWithContentDescription("Add " + food.name).performClick()
        ui.onNode(hasText("Apple.") and hasClickAction()).performClick()
        assertTrue(felt().isEmpty())
    }

    @Test
    fun theCalendarTicksWithEveryMonth() {
        show { DayCalendar(LocalDate.of(2026, 6, 15), close = {}) {} }
        assertTrue(felt().isEmpty())
        ui.onNodeWithContentDescription("previous month", substring = true, ignoreCase = true).performClick()
        ui.waitForIdle()
        assertEquals(listOf(Feel.STEP), felt())
    }
}
