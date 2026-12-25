package dev.mirafit

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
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

/** From a typed calorie goal to one that follows a weight goal, and the days that met it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GoalsFlowTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private val today = LocalDate.now()

    @Before
    fun fill() {
        waitFor("Breakfast")
        // Every day burns 1,800 at rest and 300 active, and is eaten 1,500.
        val readings = (1L..45L).associate {
            today.minusDays(it).toString() to Reading(active = 300.0, burn = 2100.0, steps = 8000.0, sleepMinutes = 440.0)
        }
        val diary = (1L..5L).fold(seed().copy(health = readings).recordWeight(today, 85.0)) { d, ago ->
            d.quick(today.minusDays(ago), 0, "Meal $ago", 1500.0, 30.0)
        }
        runBlocking(Dispatchers.IO) { db().save(Snapshot(json = encode(diary))) }
        ui.activityRule.scenario.recreate()
        waitFor("Breakfast")
    }

    @After
    fun reset() {
        draftPrefs(RuntimeEnvironment.getApplication()).edit().clear().commit()
        runBlocking(Dispatchers.IO) { db().clearRows() }
    }

    private fun db() = LocalDb.open(RuntimeEnvironment.getApplication()).snapshots()

    private fun shown(s: String) = ui.onAllNodesWithText(s, substring = true).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(s: String) = ui.waitUntil(20000) { shown(s) }

    private fun tap(s: String) = ui.reveal(ui.onNodeWithText(s)).performClick()

    private fun field(label: String) = ui.reveal(ui.onNode(hasSetTextAction() and hasText(label)))

    private fun type(label: String, text: String) {
        field(label).performTextReplacement(text)
        field(label).performImeAction()
    }

    private fun saved() = decode(runBlocking(Dispatchers.IO) { db().get() }!!.json)

    /** The database can't tell the screen to go on, so this lets it finish first. */
    private fun waitSaved(check: (Diary) -> Boolean) = ui.waitUntil(20000) {
        ui.waitForIdle()
        check(saved())
    }

    private fun back() = ui.onNodeWithContentDescription("Back").performClick()

    @Test
    fun aWeightGoalSetsTheCaloriesOfEveryDayAfterIt() {
        tap("Settings")
        tap("Goals")
        waitFor("add up to 1,800 kcal.")
        tap("Follow what you burn")
        waitFor("Choose one, and your calorie goal follows")
        tap("Lose")
        waitFor("About 0.45 kg a week, and about 1,600 kcal to eat on a usual day.")
        type("Target weight", "80")
        waitSaved { it.weightGoal?.until == today.plusDays(77).toString() }
        type("Deficit a day", "700")
        waitSaved { it.weightGoal?.until == today.plusDays(55).toString() }
        // A target on the wrong side is refused, and says why.
        field("Target weight").performTextReplacement("90")
        waitFor("Below 85 kg")
        field("Target weight").performImeAction()
        assertEquals(80.0, saved().weightGoal!!.target, 0.0)
        type("Deficit a day", "1400")
        waitFor("That leaves less than 1,200 kcal to eat. Pick a later date or a smaller deficit.")
        type("Deficit a day", "700")
        waitSaved { it.planFor(today).deficit == 700.0 }

        back()
        waitFor("80 kg by ")
        waitFor("700 kcal deficit a day")
        waitFor("Rest, whole day")
        waitFor("− 700")
        // Carbs, fat and fiber follow. Protein can still be typed.
        for (name in listOf("Carbs (g)", "Fat (g)", "Fiber (g)")) ui.onNode(hasSetTextAction() and hasText(name)).assertDoesNotExist()
        field("Protein (g)").assertExists()
        type("Steps", "8000")
        waitSaved { it.planFor(today).steps == 8000.0 }
        type("Sleep hours", "7")
        type("Sleep minutes", "30")
        waitSaved { it.planFor(today).sleep == 450.0 }

        back()
        waitFor("700 kcal deficit, 80 kg by ")
        waitFor("8,000 steps, 7h 30m sleep")
        tap("Diary")
        // The Diary shows the goal, and its sum only after a tap. Where it is going stays in Goals.
        waitFor("1,100 kcal")
        assertFalse(shown("Rest"))
        val goal = ui.onNodeWithContentDescription("How the daily goal adds up")
        goal.assert(hasStateDescription("Closed")).performClick()
        waitFor("Rest, whole day")
        for (s in listOf("1,800", "Active so far", "+ 0", "Deficit", "− 700")) assertTrue(s, shown(s))
        for (s in listOf("Goal now", "by tonight")) assertFalse(s, shown(s))
        goal.assert(hasStateDescription("Open")).performClick()
        ui.waitUntil(20000) { !shown("Rest, whole day") }
        goal.performClick()
        waitFor("Rest, whole day")
        // The days before keep the goal they had. It was typed, so there is no sum and nothing to tap.
        ui.onNodeWithContentDescription(today.minusDays(1).toString()).performClick()
        waitFor("1,500 kcal eaten")
        waitFor("1,800 kcal")
        goal.assertDoesNotExist()
        assertFalse(shown("Rest"))
    }

    @Test
    fun theSumStaysOpenFromDayToDayUntilMiraFitIsLeft() {
        val plan = saved().withDirection(today.minusDays(3), 85.0, Direction.LOSE)
        runBlocking(Dispatchers.IO) { db().save(Snapshot(json = encode(plan))) }
        ui.activityRule.scenario.recreate()
        waitFor("Breakfast")
        ui.onNodeWithContentDescription("How the daily goal adds up").performClick()
        waitFor("Active so far")
        ui.onNodeWithContentDescription(today.minusDays(1).toString()).performClick()
        waitFor("1,500 kcal eaten")
        waitFor("+ 300")
        assertFalse(shown("Active so far"))
        ui.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        ui.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        waitFor("1,500 kcal eaten")
        assertFalse(shown("+ 300"))
    }

    @Test
    fun progressCountsTheDaysAndLetsOneBeLeftOut() {
        tap("Settings")
        tap("Goals")
        waitFor("add up to 1,800 kcal.")
        tap("Progress")
        waitFor("when you ate no more than that day’s goal")
        // Yesterday can lie in the month before.
        val yesterday = today.minusDays(1)
        if (yesterday.month != today.month) ui.reveal(ui.onNodeWithContentDescription("Previous month")).performClick()
        val label = yesterday.format(java.time.format.DateTimeFormatter.ofPattern("MMMM d"))
        ui.reveal(ui.onNodeWithContentDescription("$label, goal met")).performClick()
        waitFor("1,500 of 1,800 kcal")
        tap("Not all food logged? Leave this day out")
        waitSaved { yesterday.toString() in it.excludedReportDays.orEmpty() }
        waitFor("left out")
        ui.onNodeWithContentDescription("$label, no result").assertExists()
        tap("Count this day again")
        waitFor("1,500 of 1,800 kcal")
        tap("Steps")
        waitFor("Set a goal for steps in Goals")
    }

    @Test
    fun aTypedGoalComesBack() {
        val plan = saved().withDirection(today.minusDays(3), 85.0, Direction.LOSE)
        runBlocking(Dispatchers.IO) { db().save(Snapshot(json = encode(plan))) }
        ui.activityRule.scenario.recreate()
        waitFor("Breakfast")
        tap("Settings")
        waitFor("500 kcal deficit, 140 g protein")
        tap("Goals")
        waitFor("500 kcal deficit a day")
        ui.reveal(ui.onNodeWithTag("Plan")).performClick()
        tap("Use a fixed calorie goal")
        waitSaved { it.planFor(today).goal == 1800.0 }
        back()
        type("Calories", "1900")
        waitSaved { it.goal == 1900.0 }
        // Enter goes on to steps and sleep, which stand before the macros.
        field("Steps").assertIsFocused()
        // Yesterday still follows what it burned.
        assertNull(saved().planFor(today.minusDays(1)).goal)
    }
}
