package dev.mirafit

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The same kind of change gets the same sign on every page. The rules are in docs/DESIGN.md. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h892dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SavedEverywhereTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private val app = RuntimeEnvironment.getApplication()
    private val today: LocalDate = LocalDate.now()
    private val watch = "com.huami.watch.hmwatchmanager"
    private val fit = "com.google.android.apps.fitness"

    @After
    fun reset() = runBlocking(Dispatchers.IO) { LocalDb.open(app).snapshots().clearRows() }

    private fun shown(s: String) = ui.onAllNodesWithText(s, substring = true).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(s: String) = ui.waitUntil("\"$s\" is shown", 20000) { shown(s) }

    private fun tap(s: String) {
        ui.onAllNodes(hasText(s) and hasClickAction()).onFirst().run { runCatching { performScrollTo() }; performClick() }
        ui.waitForIdle()
    }

    private fun saved(): Diary = decode(runBlocking(Dispatchers.IO) { LocalDb.open(app).snapshots().get() }!!.json)

    private fun waitSaved(check: (Diary) -> Boolean) = ui.waitForSave { check(saved()) }

    private fun start(change: Diary.() -> Diary = { this }) {
        waitFor("Breakfast")
        HealthPages.of(app).sharing = { _, _, _ -> mapOf(watch to Instant.now(), fit to Instant.now()) }
        val d = seed().catalogUpdate().copy(body = Body(172.0, "1988-05-14", FEMALE)).change().validate()
        runBlocking(Dispatchers.IO) { LocalDb.open(app).snapshots().save(Snapshot(json = encode(d))) }
        ui.activityRule.scenario.recreate()
        waitFor("Breakfast")
    }

    private fun settings(vararg pages: String) {
        ui.onNode(hasText("Settings") and hasClickAction()).performClick()
        waitFor("Tracking")
        pages.forEach(::tap)
    }

    private fun goBack() {
        ui.onNodeWithContentDescription("Back").performClick()
        ui.waitForIdle()
    }

    /** Does [act], and waits until the page has said so and is quiet again. */
    private fun says(what: String, act: () -> Unit) {
        assertEquals("before $what", 0, ui.onAllNodesWithText("Saved").fetchSemanticsNodes().size)
        act()
        ui.waitUntil("Saved after $what", 20000) { ui.onAllNodesWithText("Saved").fetchSemanticsNodes().isNotEmpty() }
        ui.waitUntil("quiet after $what", 20000) { ui.onAllNodesWithText("Saved").fetchSemanticsNodes().isEmpty() }
    }

    /** Gives a sign the time to come, and fails when it does. */
    private fun staysQuiet(what: String) = repeat(20) {
        ui.mainClock.advanceTimeBy(50)
        ui.waitForIdle()
        assertEquals(what, 0, ui.onAllNodesWithText("Saved").fetchSemanticsNodes().size)
    }

    @Test
    fun choicesAndDatesSaySaved() {
        start()
        settings(ACTIVITY, RESTING)
        waitFor("Work it out with")
        says("the formula") { tap("Harris-Benedict (revised)") }
        tap(ABOUT_ME)
        waitFor("Birth date")
        says("the sex") { tap("Male") }
        says("the birth date") {
            tap(LocalDate.parse("1988-05-14").shown())
            ui.onNode(hasText("May 20, 1988", substring = true) and hasClickAction()).performClick()
            ui.onNodeWithText("Select").performClick()
        }
        val d = saved()
        assertEquals(listOf(MALE, "1988-05-20"), listOf(d.body?.sex, d.body?.born))
        // What is chosen already changes nothing.
        tap("Male")
        staysQuiet("the same choice again")
    }

    @Test
    fun aSwitchSaysSavedAndIsFeltOnlyOnce() {
        start()
        settings(GOALS)
        waitFor("Macros follow the calories")
        ui.activity.forgetFelt()
        says("the switch") { tap("Macros follow the calories") }
        assertEquals(true, saved().macrosFollow)
        assertTrue("its own vibration is the last one", ui.activity.lastFelt(Feel.ON))
        assertFalse(ui.activity.lastFelt(Feel.DONE))
        // The next change is felt again.
        ui.activity.forgetFelt()
        val protein = ui.onNode(hasSetTextAction() and hasText("Protein (g)"))
        protein.performScrollTo().performClick().performTextReplacement("150")
        says("a number after it") { protein.performImeAction() }
        assertTrue(ui.activity.lastFelt(Feel.DONE))
    }

    @Test
    fun whatTheDiaryAndReportsShowSaysSaved() {
        start()
        settings(DISPLAY)
        says("the dates") { tap("Calendar") }
        says("the week strip") { tap("Week strip") }
        says("the layout") { tap("Row") }
    }

    @Test
    fun mealsSaySavedButTheirIconsShowItThemselves() {
        start()
        settings(MEALS)
        says("the switch") { ui.onNodeWithContentDescription("Show Lunch in the Diary").performClick() }
        val name = ui.onNode(hasSetTextAction() and hasText("Add a meal"))
        name.performScrollTo().performTextInput("Supper")
        says("a new meal") { name.performImeAction() }
        ui.onNodeWithContentDescription("Change icon of Dinner").performScrollTo().performClick()
        waitFor("Icon for Dinner")
        tap(mealColors.first { it !== saved().mealColor(4) }.label)
        waitSaved { it.mealLooks?.get(4) != null }
        staysQuiet("the color of a meal")
    }

    @Test
    fun anOrderOfAppsSaysSavedAndComesBackWithUndo() {
        start()
        settings(HEALTH)
        waitFor("Where readings come from")
        tap(HealthMetric.STEPS.title)
        waitFor("My own order")
        says("the choice") { tap("My own order") }
        // Nothing was put in order yet, so nothing is lost.
        says("the default") { tap("Same as Health Connect") }
        says("the choice again") { tap("My own order") }
        ui.waitUntil(20000) { ui.onAllNodes(hasContentDescription("Move ", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        says("an arrow") { ui.onAllNodes(hasContentDescription("Move ", substring = true)).onFirst().performScrollTo().performClick() }
        val mine = saved().sources.order(today, HealthMetric.STEPS)
        assertNotNull(mine?.apps)
        for (way in listOf("Reset to default", "Same as Health Connect")) {
            tap(way)
            waitFor("Your own order removed")
            waitSaved { it.sources.order(today, HealthMetric.STEPS) == null }
            ui.onNodeWithText("Undo").performClick()
            waitSaved { it.sources.order(today, HealthMetric.STEPS) == mine }
            ui.waitForIdle()
        }
    }

    private fun openEntry() {
        ui.onAllNodesWithContentDescription("Actions for", substring = true).onFirst().performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        ui.waitForIdle()
        ui.onNodeWithText("Edit").performClick()
        waitFor("Save entry")
    }

    @Test
    fun aChangedFoodComesBackWithUndo() {
        start { put(today.toString(), 0, Portion("egg", 100.0, "g")) }
        openEntry()
        ui.onNodeWithText("105").performClick()
        ui.waitForIdle()
        tap("Save entry")
        waitFor("Food changed")
        waitSaved { it.log.single().portion.amount == 105.0 }
        ui.onNodeWithText("Undo").performClick()
        waitSaved { it.log.single().portion.amount == 100.0 }
        // Saved as it was, there is nothing to take back.
        ui.waitForIdle()
        openEntry()
        tap("Save entry")
        waitFor("Breakfast")
        repeat(20) { ui.mainClock.advanceTimeBy(50); ui.waitForIdle(); assertFalse(shown("Food changed")) }
    }

    @Test
    fun nobodyIsToldWhileMiraFitIsInTheBackground() {
        start()
        settings(GOALS)
        ui.onNode(hasSetTextAction() and hasText("Calories")).performScrollTo().performClick().performTextReplacement("2600")
        ui.activity.forgetFelt()
        ui.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        ui.waitUntil(20000) { saved().goal == 2600.0 }
        ui.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        waitFor("Calorie goal")
        staysQuiet("a number that was saved on leaving")
        assertFalse(ui.activity.lastFelt(Feel.DONE))
    }
}
