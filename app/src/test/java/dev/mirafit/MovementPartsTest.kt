package dev.mirafit

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The parts that everything in MiraFit moves with. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MovementPartsTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    @After
    fun reset() {
        ui.activity.getSharedPreferences("appearance", 0).edit().clear().commit()
    }

    private fun shown(label: String) = ui.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty()

    private fun height(tag: String) = ui.onNodeWithTag(tag).getUnclippedBoundsInRoot().let { (it.bottom - it.top).value }

    /** While the clock is stopped, the screen has to be told that something changed. */
    private fun pass(millis: Long) {
        ui.runOnUiThread { Snapshot.sendApplyNotifications() }
        ui.mainClock.advanceTimeBy(millis)
        ui.waitForIdle()
    }

    @Test
    fun pagesComeFromTheSideThatTheyLieOn() {
        val place = AppPlace(LocalDate.of(2026, 1, 1))
        assertEquals(From.BELOW, place.came)
        place.open(FOOD_PAGE)
        assertEquals(From.DEEPER, place.came)
        place.open(FOOD_FORM)
        assertEquals(From.DEEPER, place.came)
        place.back()
        assertEquals(From.BACK, place.came)
        place.tab = Tabs.KITCHEN
        assertEquals(From.BELOW, place.came)
        place.open(FOOD_PAGE)
        place.close()
        assertEquals(From.BACK, place.came)
        place.over = Over.ADD_FOOD
        place.dismiss()
        assertEquals("The page below Add food comes back from above", From.UNDER, place.came)
        // A sheet or the calendar never covered the page.
        place.tab = Tabs.DIARY
        place.over = Over.CALENDAR
        place.dismiss()
        assertEquals(From.BELOW, place.came)
    }

    @Test
    fun thePagesInsideAddFoodKnowTheirWayToo() {
        var page by mutableStateOf("foods" to 0)
        var way: From? = null
        ui.setContent { way = rememberWay(page.first, page.second, From.WHOLE) }
        ui.runOnIdle { assertEquals(From.WHOLE, way) }
        for ((next, from) in listOf(("eggs" to 1) to From.DEEPER, ("unit" to 2) to From.DEEPER, ("eggs" to 1) to From.BACK, ("foods" to 0) to From.BACK)) {
            // It is read when the page changes, which is the first time that the page is drawn.
            ui.mainClock.autoAdvance = false
            page = next
            pass(16)
            ui.runOnUiThread { assertEquals("$next", from, way) }
            ui.mainClock.autoAdvance = true
            ui.waitForIdle()
        }
    }

    @Test
    fun whatOpensInPlaceUnfoldsAndFoldsAway() {
        var open by mutableStateOf(false)
        ui.setContent {
            Column(Modifier.testTag("page")) {
                Text("Title", Modifier.height(20.dp))
                Fold(open) { Box(Modifier.size(100.dp)) { Text("Body") } }
            }
        }
        assertEquals(20f, height("page"), 1f)
        assertFalse(shown("Body"))
        ui.mainClock.autoAdvance = false
        open = true
        pass(100)
        assertTrue("${height("page")}", height("page") in 30f..115f)
        pass(200)
        assertEquals(120f, height("page"), 1f)
        open = false
        pass(100)
        assertTrue("${height("page")}", height("page") in 25f..115f)
        ui.mainClock.autoAdvance = true
        ui.waitForIdle()
        assertEquals(20f, height("page"), 1f)
        assertFalse(shown("Body"))
    }

    @Test
    fun aSheetSlidesAwayAfterAChoiceAndLeavesThePageAlone() {
        var asked by mutableStateOf<String?>(null)
        var taps = 0
        ui.setContent {
            MiraTheme {
                Column {
                    Text("Saved: ${asked ?: "Dinner"}")
                    Action("Below") { taps++ }
                    Passing(asked) { meal -> BottomCard({ asked = null }) { Text("Move to $meal?") } }
                }
            }
        }
        ui.runOnIdle { asked = "Lunch" }
        ui.waitForIdle()
        ui.onNodeWithText("Move to Lunch?").assertIsDisplayed()
        val top = ui.onNodeWithText("Move to Lunch?").fetchSemanticsNode().positionOnScreen.y
        ui.mainClock.autoAdvance = false
        ui.runOnUiThread { asked = null }
        pass(100)
        // The page is up to date and can be used while the card is still on its way.
        assertTrue(shown("Saved: Dinner"))
        assertTrue("The card is still there", shown("Move to Lunch?"))
        val now = ui.onNodeWithText("Move to Lunch?").fetchSemanticsNode().positionOnScreen.y
        assertTrue("$top $now", now > top)
        ui.onNodeWithText("Below").performClick()
        pass(200)
        assertEquals(1, taps)
        assertFalse(shown("Move to Lunch?"))
        ui.mainClock.autoAdvance = true
        // It opens again as before.
        ui.runOnIdle { asked = "Lunch" }
        ui.waitForIdle()
        ui.onNodeWithText("Move to Lunch?").assertIsDisplayed()
    }

    @Test
    fun aQuickSaveShowsNoSpinner() {
        var busy by mutableStateOf(false)
        ui.setContent { Busy(busy) }
        fun spins() =
            ui.onAllNodes(SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.ProgressBarRangeInfo))
                .fetchSemanticsNodes().isNotEmpty()
        ui.mainClock.autoAdvance = false
        busy = true
        pass(300)
        assertFalse(spins())
        busy = false
        pass(300)
        busy = true
        pass(400)
        assertFalse("The time starts again with each save", spins())
        pass(200)
        assertTrue(spins())
        busy = false
        pass(50)
        assertFalse(spins())
    }

    @Test
    fun aBarGrowsFromWhereItWasLeft() {
        val fills = mutableMapOf("Calories" to .2f)
        var part = 0f
        ui.mainClock.autoAdvance = false
        ui.setContent { CompositionLocalProvider(LocalFills provides fills) { part = smoothProgress("Calories", .8f) } }
        pass(32)
        assertTrue("$part", part in .2f..(.4f))
        pass(130)
        assertTrue("$part", part in .3f..(.75f))
        pass(300)
        assertEquals(.8f, part, .001f)
        assertEquals(.8f, fills["Calories"])
    }

    @Test
    fun aThemeFadesInAndTheFirstOneIsThereAtOnce() {
        var background = 0
        lateinit var look: Look
        ui.setContent {
            MiraTheme {
                look = LocalLook.current
                background = MaterialTheme.colorScheme.background.let { (it.red * 255).toInt() }
            }
        }
        ui.waitForIdle()
        val dark = background
        assertTrue("$dark", dark < 60)
        ui.mainClock.autoAdvance = false
        ui.runOnUiThread { look.pick(6) }
        pass(100)
        val between = background
        pass(300)
        val light = background
        assertTrue("$dark $between $light", light > 200 && between > dark + 10 && between < light - 10)
    }

    @Test
    fun theTouchOfAFoodReachesTheEdgesOfItsCard() {
        val food = seed().catalogUpdate().foods.first { it.key == "apple" }
        ui.setContent {
            MiraTheme {
                Column(Modifier.testTag("page").fillMaxWidth().padding(horizontal = 16.dp)) {
                    RowCard(listOf(food), { it.key }) { FoodSearchRow(it, it.standard(), {}, {}) }
                }
            }
        }
        val row = ui.onNode(hasText("Apple.") and hasClickAction()).getUnclippedBoundsInRoot()
        assertEquals(16f, row.left.value, .6f)
        assertEquals(396f, row.right.value, .6f)
        val plus = ui.onNodeWithContentDescription("Add " + food.name).getUnclippedBoundsInRoot()
        assertTrue("The plus lies on the row", plus.left > row.left && plus.right <= row.right)
    }

    @Test
    fun aWheelTicksWithEveryValueThatItPasses() {
        var value by mutableIntStateOf(50)
        ui.setContent {
            MiraTheme { PortionWheel((1..100).toList(), 50, "Amount", format = { "$it" }) { value = it } }
        }
        fun ticks(): Int {
            fun views(view: android.view.View): List<android.view.View> = listOf(view) +
                ((view as? android.view.ViewGroup)?.let { g -> (0 until g.childCount).flatMap { views(g.getChildAt(it)) } } ?: emptyList())
            return ui.runOnIdle {
                views(ui.activity.window.decorView).count {
                    org.robolectric.Shadows.shadowOf(it).lastHapticFeedbackPerformed() ==
                        android.view.HapticFeedbackConstants.SEGMENT_TICK
                }
            }
        }
        ui.waitForIdle()
        assertEquals("Nothing is felt while it only opens", 0, ticks())
        ui.onNodeWithTag("Amount wheel").performTouchInput { swipe(center, topCenter, durationMillis = 400) }
        ui.waitForIdle()
        assertTrue("$value", value > 50)
        assertTrue(ticks() > 0)
    }

    @Test
    fun offChangesEverythingInOneFrame() {
        ui.activity.getSharedPreferences("appearance", 0).edit().putInt("motion", Motion.OFF.ordinal).commit()
        nothingMoves(ui) { ui.setContent { MiraTheme(content = it) } }
    }
}

/** The same while the phone removes all animations. MiraFit itself is set to Subtle. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StillPhoneTest {
    private val still = object : MotionDurationScale { override val scaleFactor = 0f }

    @OptIn(ExperimentalTestApi::class)
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>(still)

    @Test
    fun nothingMovesWhenThePhoneRemovesAnimations() = nothingMoves(ui) { ui.setContent { MiraTheme(content = it) } }

    @Test
    fun theSettingsSayWhy() {
        ui.setContent { MiraTheme { Column { MotionSettings() } } }
        ui.onNodeWithText("Your phone removes all animations", substring = true).assertIsDisplayed()
        ui.onNodeWithText("Subtle").assertIsSelected()
    }
}

/** Opens and closes one of each, and allows them two frames. */
private fun nothingMoves(
    ui: androidx.compose.ui.test.junit4.AndroidComposeTestRule<*, ComponentActivity>,
    show: (@Composable () -> Unit) -> Unit,
) {
    var open by mutableStateOf(false)
    var bar = 0f
    var moves = true
    show {
        moves = moves()
        bar = smoothProgress("Calories", if (open) .8f else .2f)
        Box {
            Column(Modifier.testTag("page")) {
                Text("Title", Modifier.height(20.dp))
                Fold(open) { Box(Modifier.size(100.dp)) }
            }
        }
        Passing(true.takeIf { open }) { BottomCard({ open = false }) { Text("Card") } }
    }
    ui.waitForIdle()
    assertFalse(moves)
    ui.mainClock.autoAdvance = false
    fun height() = ui.onAllNodesWithTag("page").onFirst().getUnclippedBoundsInRoot().let { (it.bottom - it.top).value }
    ui.runOnUiThread { open = true; Snapshot.sendApplyNotifications() }
    repeat(3) { ui.mainClock.advanceTimeByFrame(); ui.waitForIdle() }
    assertEquals(120f, height(), 1f)
    assertEquals(.8f, bar, .001f)
    val card = ui.onNodeWithText("Card").fetchSemanticsNode().positionOnScreen.y
    ui.mainClock.advanceTimeBy(500)
    ui.waitForIdle()
    assertEquals("The card doesn't travel", card, ui.onNodeWithText("Card").fetchSemanticsNode().positionOnScreen.y, 1f)
    ui.runOnUiThread { open = false; Snapshot.sendApplyNotifications() }
    repeat(3) { ui.mainClock.advanceTimeByFrame(); ui.waitForIdle() }
    assertEquals(20f, height(), 1f)
    assertEquals(.2f, bar, .001f)
    assertTrue(ui.onAllNodesWithText("Card").fetchSemanticsNodes().isEmpty())
}
