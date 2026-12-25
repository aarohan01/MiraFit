package dev.mirafit

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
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

    private fun waitSaved(check: (Diary) -> Boolean) =
        runCatching { ui.waitUntil(20000) { check(saved()) } }.getOrElse {
            val texts = ui.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text)).fetchSemanticsNodes()
                .joinToString("\n") { it.config[SemanticsProperties.Text].joinToString() + " " + it.boundsInRoot }
            throw AssertionError("Not saved. The screen has:\n$texts\nLeft out: ${saved().excludedReportDays}", it)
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
        waitFor("Rest, the whole day")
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
        tap("Diary")
        waitFor("Goal now")
        waitFor("1,800 rest + 0 active − 700 deficit")
        // The days before keep the goal they had.
        ui.onNodeWithContentDescription(today.minusDays(1).toString()).performClick()
        waitFor("Daily goal")
        waitFor("1,500 kcal eaten")
        assertTrue(shown("1,800 kcal"))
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
        waitFor("Goal now")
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
        // Yesterday still follows what it burned.
        assertNull(saved().planFor(today.minusDays(1)).goal)
    }
}
