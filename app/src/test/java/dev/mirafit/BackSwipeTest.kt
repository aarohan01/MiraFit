package dev.mirafit

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private fun event(progress: Float, edge: Int = BackEventCompat.EDGE_LEFT) = BackEventCompat(0f, 400f, progress, edge)

/** A finger swipes back from the edge and stays down. */
private fun <A : ComponentActivity> AndroidComposeTestRule<*, A>.pullBack(edge: Int = BackEventCompat.EDGE_LEFT) {
    runOnIdle { activity.onBackPressedDispatcher.dispatchOnBackStarted(event(0f, edge)) }
    for (part in listOf(.2f, .4f, .6f)) runOnIdle { activity.onBackPressedDispatcher.dispatchOnBackProgressed(event(part, edge)) }
    waitForIdle()
}

private fun <A : ComponentActivity> AndroidComposeTestRule<*, A>.letGo() {
    runOnIdle { activity.onBackPressedDispatcher.onBackPressed() }
    waitForIdle()
}

private fun <A : ComponentActivity> AndroidComposeTestRule<*, A>.pushAgain() {
    runOnIdle { activity.onBackPressedDispatcher.dispatchOnBackCancelled() }
    waitForIdle()
}

/** What a swipe back shows and does, on pages made for this test. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BackSwipeTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    private var motion by mutableStateOf(MotionLook(Motion.SUBTLE) {})
    private var page by mutableStateOf("second")
    private var asks by mutableStateOf(false)
    private var backs = 0

    /** Which pages are there, and whether they are only behind. */
    private val there = mutableStateMapOf<String, Boolean>()

    /** How often a page was built. */
    private val built = mutableListOf<String>()
    private var stolen = 0

    @Composable
    private fun Pages() =
        CompositionLocalProvider(LocalMotion provides motion) {
            Box(Modifier.fillMaxSize().background(Color.White)) {
                BackSwipes(
                    ::page,
                    { "first".takeIf { page != it && !asks } },
                    on = page != "first",
                    back = {
                        backs++
                        if (!asks) page = "first"
                    },
                ) { shown ->
                    val behind = LocalBehind.current
                    DisposableEffect(shown) {
                        built += shown
                        onDispose { there -= shown }
                    }
                    SideEffect { there[shown] = behind }
                    if (shown == "first") BackHandler { stolen++ }
                    Column(Modifier.fillMaxSize().background(if (shown == "first") Color.Red else Color.Blue)) {
                        var taps by rememberSaveable { mutableIntStateOf(0) }
                        Text("$shown $taps", Modifier.height(48.dp).clickable { taps++ })
                    }
                }
            }
        }

    /** The colors at the left edge and in the middle. */
    private fun colors() = ui.runOnIdle {
        val view = ui.activity.window.decorView
        val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(picture))
        Color(picture.getPixel(4, view.height / 2)) to Color(picture.getPixel(view.width / 2, view.height / 2))
    }

    @Test
    fun thePageBehindShowsThroughAndIsInFrontAfterwards() {
        ui.setContent { Pages() }
        assertEquals(mapOf("second" to false), there.toMap())
        ui.pullBack()
        assertEquals(mapOf("first" to true, "second" to false), there.toMap())
        val (edge, middle) = colors()
        assertTrue("The page behind is at the edge, a little darker: $edge", edge.red in .4f.. .9f && edge.blue < .1f)
        assertEquals("The page in view still covers the middle", Color.Blue, middle)
        assertEquals("Nothing happens before the finger lets go", 0, backs)
        ui.letGo()
        assertEquals("second is gone", mapOf("first" to false), there.toMap())
        assertEquals(1, backs)
        assertEquals("The page behind was built once and stayed", listOf("second", "first"), built)
        assertEquals(Color.Red to Color.Red, colors())
        assertEquals("It did not take the way back before it was in front", 0, stolen)
        ui.letGo()
        assertEquals("Now it does", 1, stolen)
        assertEquals(1, backs)
    }

    @Test
    fun aSwipeThatTurnsAroundLeavesEverythingAsItWas() {
        ui.setContent { Pages() }
        ui.onNodeWithText("second 0").performClick()
        repeat(2) {
            ui.pullBack(BackEventCompat.EDGE_RIGHT)
            assertEquals(Color.Blue, colors().second)
            assertEquals("From the right edge the page goes to the left", Color.Blue, colors().first)
            ui.pushAgain()
            assertEquals(mapOf("second" to false), there.toMap())
            assertEquals(Color.Blue to Color.Blue, colors())
        }
        assertEquals(0, backs)
        ui.onNodeWithText("second 1").performClick()
        ui.onNodeWithText("second 2").assertIsDisplayed()
    }

    @Test
    fun thePageBehindCanNeitherBeTappedNorRead() {
        ui.setContent { Pages() }
        ui.pullBack()
        ui.onNodeWithText("first 0").assertDoesNotExist()
        ui.onRoot().performTouchInput { click(Offset(6f, 20f)) }
        ui.onRoot().performTouchInput { click(Offset(width * .2f, height * .06f)) }
        ui.pushAgain()
        ui.onNodeWithText("second 0").assertIsDisplayed()
        ui.pullBack()
        ui.letGo()
        ui.onNodeWithText("first 0").assertIsDisplayed()
    }

    @Test
    fun withoutMovementTheWayBackIsAtOnce() {
        ui.setContent { Pages() }
        for (still in listOf(MotionLook(Motion.OFF) {}, MotionLook(Motion.REDUCED) {}, MotionLook(Motion.SUBTLE, still = true) {})) {
            page = "second"
            backs = 0
            motion = still
            ui.waitForIdle()
            ui.pullBack()
            assertEquals(mapOf("second" to false), there.toMap())
            assertEquals(Color.Blue to Color.Blue, colors())
            ui.letGo()
            assertEquals(1, backs)
            assertEquals(mapOf("first" to false), there.toMap())
        }
    }

    @Test
    fun aQuestionComesBeforeAnythingShowsThrough() {
        ui.setContent { Pages() }
        asks = true
        ui.waitForIdle()
        ui.pullBack()
        assertEquals(mapOf("second" to false), there.toMap())
        ui.letGo()
        assertEquals(1, backs)
        assertEquals("second", page)
    }

    @Test
    fun theButtonAndTheNextSwipeDontWaitForTheMovement() {
        ui.setContent { Pages() }
        // Without a swipe, as with the button in the navigation bar.
        ui.mainClock.autoAdvance = false
        ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
        assertEquals("first", page)
        page = "second"
        ui.mainClock.autoAdvance = true
        ui.waitForIdle()
        backs = 0
        ui.pullBack()
        ui.mainClock.autoAdvance = false
        ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
        ui.mainClock.advanceTimeBy(50)
        assertEquals("The page is on its way out", "second", page)
        ui.runOnUiThread { ui.activity.onBackPressedDispatcher.dispatchOnBackStarted(event(0f)) }
        assertEquals("The next swipe starts from the page that this one led to", "first", page)
        assertEquals(1, backs)
        ui.runOnUiThread { ui.activity.onBackPressedDispatcher.dispatchOnBackCancelled() }
        ui.mainClock.autoAdvance = true
        ui.waitForIdle()
        assertEquals(mapOf("first" to false), there.toMap())
    }

    @Test
    fun whatWasTypedAfterASwipeIsKeptWhenAndroidEndsTheApp() {
        val android = StateRestorationTester(ui)
        android.setContent { Pages() }
        ui.pullBack()
        ui.letGo()
        ui.onNodeWithText("first 0").performClick()
        ui.onNodeWithText("first 1").performClick()
        android.emulateSavedInstanceStateRestore()
        ui.onNodeWithText("first 2").assertIsDisplayed()
    }
}

/** The way back through MiraFit itself. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BackThroughTheAppTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @After
    fun reset() {
        val c = ui.activity.applicationContext
        draftPrefs(c).edit().clear().commit()
        ingredientDrafts(c).edit().clear().commit()
        runBlocking(Dispatchers.IO) { LocalDb.open(c).snapshots().clearRows() }
        c.getSharedPreferences("appearance", 0).edit().clear().commit()
    }

    private fun shown(s: String) = ui.onAllNodesWithText(s).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(s: String) = ui.waitUntil(20000) { shown(s) }

    private fun press(s: String) {
        ui.onAllNodes(hasText(s) and hasClickAction()).onLast().performSemanticsAction(SemanticsActions.OnClick)
        ui.waitForIdle()
    }

    private fun icon(s: String) {
        ui.onAllNodesWithContentDescription(s).onFirst().performSemanticsAction(SemanticsActions.OnClick)
        ui.waitForIdle()
    }

    private fun field(label: String) = ui.onNode(hasSetTextAction() and hasText(label))

    /** Swipes back twice, and turns around the first time. Both pages are there meanwhile, but only one can be read. */
    private fun back(from: String, to: String) {
        ui.pullBack()
        assertTrue("$from is still in view", shown(from))
        assertFalse("$to is out of reach", shown(to))
        ui.pushAgain()
        assertTrue(shown(from))
        assertFalse(shown(to))
        ui.pullBack()
        ui.letGo()
        assertTrue("$to is in front", shown(to))
        assertFalse("$from is gone", shown(from))
    }

    @Test
    fun fromPagesAndTabsToTheDiary() {
        waitFor("Breakfast")
        press("Settings")
        press(APPEARANCE)
        back("Motion", GOALS)
        back(GOALS, "Breakfast")
        press("Reports")
        ui.pullBack()
        ui.letGo()
        assertTrue(shown("Breakfast"))
        icon("Change theme")
        back("Themes", "Breakfast")
        assertFalse("The way out of MiraFit belongs to Android", ui.activity.onBackPressedDispatcher.hasEnabledCallbacks())
    }

    @Test
    fun aTabIsStillWhereItWasScrolled() {
        waitFor("Breakfast")
        press("Settings")
        val row = ui.onNodeWithText(VERSION).performScrollTo()
        ui.waitForIdle()
        val top = row.getUnclippedBoundsInRoot().top
        press(VERSION)
        ui.pullBack()
        ui.letGo()
        assertEquals(top.value, ui.onNodeWithText(VERSION).getUnclippedBoundsInRoot().top.value, 1f)
    }

    @Test
    fun insideAddFoodAndOutOfIt() {
        waitFor("Breakfast")
        icon("Add food")
        waitFor("Frequent")
        field("Search foods and recipes").performTextInput("rice")
        val amount = ui.onAllNodes(hasContentDescription("Change ", substring = true))
        ui.waitUntil(20000) { amount.fetchSemanticsNodes().isNotEmpty() }
        amount.onFirst().performSemanticsAction(SemanticsActions.OnClick)
        waitFor("Set quantity")
        back("Set quantity", "Add food")
        field("Search foods and recipes").assert(hasText("rice"))
        // Nothing is selected, so nothing has to be asked.
        back("Add food", "Reports")
    }

    @Test
    fun aSelectionIsAskedAboutFirst() {
        waitFor("Breakfast")
        icon("Add food")
        waitFor("Frequent")
        press("Quick add")
        field("Calories").performTextInput("300")
        ui.pullBack()
        assertTrue(shown("Quick add"))
        ui.letGo()
        assertTrue(shown("Leave without saving?"))
        press("Keep editing")
        assertTrue(shown("Quick add"))
        ui.letGo()
        press("Discard")
        assertTrue(shown("Breakfast"))
    }

    @Test
    fun insideTheRecipeEditorTheSearchComesFirst() {
        waitFor("Breakfast")
        press("Kitchen")
        icon("Add to Kitchen")
        press("New recipe")
        waitFor("Build recipe")
        field("Recipe name").performTextInput("Soup")
        press("Add ingredient")
        waitFor("Done")
        back("Done", "Build recipe")
        field("Recipe name").assert(hasText("Soup"))
        ui.pullBack()
        ui.letGo()
        assertFalse(shown("Build recipe"))
        assertTrue(shown("Kitchen"))
    }
}
