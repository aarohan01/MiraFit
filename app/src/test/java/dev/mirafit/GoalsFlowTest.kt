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
        ingredientDrafts(RuntimeEnvironment.getApplication()).edit().clear().commit()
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
        // One choice, and only what belongs to it stands below.
        ui.onNodeWithText("Fixed").assertIsSelected()
        waitFor("The same number every day.")
        tap("By weight")
        waitFor("Until you choose, your goal stays at 1,800 kcal.")
        ui.onNode(hasSetTextAction() and hasText("Calories")).assertDoesNotExist()
        assertNull(saved().plans)
        tap("Lose")
        waitFor("500 kcal deficit a day")
        ui.onNodeWithText("By weight").assertIsSelected()
        ui.reveal(ui.onNodeWithTag("Plan")).performClick()
        waitFor("About 0.45 kg a week, and about 1,600 kcal to eat on a usual day.")
        waitFor("Type a target weight first")
        type("Target weight", "80")
        waitSaved { it.weightGoal?.until == today.plusDays(77).toString() }
        // The lines stand in the order they are filled in.
        val lines = listOf("Target weight", "Reach it by", "Deficit a day").map { s ->
            ui.onAllNodesWithText(s).fetchSemanticsNodes().minOf { it.positionInRoot.y }
        }
        assertEquals(lines.sorted(), lines)
        // The deficit moves the target, and the date stays.
        type("Deficit a day", "700")
        waitSaved { it.weightGoal?.target == 78.0 }
        assertEquals(today.plusDays(77).toString(), saved().weightGoal!!.until)
        waitFor("Change it, and the target follows.")
        // A target on the wrong side is refused, and says why.
        field("Target weight").performTextReplacement("90")
        waitFor("Below 85 kg")
        field("Target weight").performImeAction()
        assertEquals(78.0, saved().weightGoal!!.target, 0.0)
        type("Deficit a day", "1400")
        waitFor("That leaves less than 1,200 kcal to eat. Pick a later date or a smaller deficit.")
        type("Deficit a day", "700")
        waitSaved { it.planFor(today).deficit == 700.0 }

        // And the target moves the deficit.
        type("Target weight", "79")
        waitSaved { it.planFor(today).deficit == 600.0 }
        type("Target weight", "78")
        waitSaved { it.planFor(today).deficit == 700.0 }

        back()
        waitFor("78 kg by ")
        waitFor("700 kcal deficit a day")
        // The sum behind the goal is only in the Diary.
        for (s in listOf("Today’s calories", "Goal now", "Rest, whole day")) assertFalse(s, shown(s))
        // Carbs, fat and fiber follow. Protein can still be typed.
        for (name in listOf("Carbs (g)", "Fat (g)", "Fiber (g)")) ui.onNode(hasSetTextAction() and hasText(name)).assertDoesNotExist()
        field("Protein (g)").assertExists()
        type("Steps", "8000")
        waitSaved { it.planFor(today).steps == 8000.0 }
        type("Sleep hours", "7")
        type("Sleep minutes", "30")
        waitSaved { it.planFor(today).sleep == 450.0 }

        back()
        waitFor("700 kcal deficit, 78 kg by ")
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
    fun anotherDirectionCanBeTakenBackWithItsTarget() {
        val plan = saved().withDirection(today, 85.0, Direction.LOSE).withTarget(today, 85.0, 78.0)
        runBlocking(Dispatchers.IO) { db().save(Snapshot(json = encode(plan))) }
        ui.activityRule.scenario.recreate()
        waitFor("Breakfast")
        tap("Settings")
        tap("Goals")
        ui.reveal(ui.onNodeWithTag("Plan")).performClick()
        waitFor("Reach it by")
        // What was typed just before stays, also after Undo.
        field("Deficit a day").performClick().performTextReplacement("600")
        val before = saved()
        tap("Keep")
        waitFor("Target weight removed")
        waitSaved { it.weightGoal == null && it.planFor(today).direction == Direction.KEEP }
        tap("Undo")
        waitSaved { it.weightGoal != null }
        assertEquals(600.0, saved().planFor(today).deficit, 0.0)
        assertNotEquals(before.weightGoal, saved().weightGoal)
        // Without a target there is nothing to lose.
        field("Target weight").performTextReplacement("")
        field("Target weight").performImeAction()
        waitSaved { it.weightGoal == null }
        ui.waitUntil(20000) { !shown("Undo") }
        tap("Gain")
        waitSaved { it.planFor(today).direction == Direction.GAIN }
        assertFalse(shown("Target weight removed"))
    }

    @Test
    fun theWeightIsNotSavedBeforeItIsTypedWhole() {
        val plan = saved().withDirection(today, 85.0, Direction.LOSE).copy(health = emptyMap())
        runBlocking(Dispatchers.IO) { db().save(Snapshot(json = encode(plan))) }
        ui.activityRule.scenario.recreate()
        waitFor("Breakfast")
        tap("Settings")
        tap("Goals")
        ui.reveal(ui.onNodeWithTag("Plan")).performClick()
        waitFor("Weight now")
        field("Weight now").performClick().performTextReplacement("72")
        ui.mainClock.advanceTimeBy(3000)
        ui.waitForIdle()
        assertTrue(saved().health.isEmpty())
        field("Weight now").performTextReplacement("72.5")
        field("Weight now").performImeAction()
        // The field gives way to the weight, and the page still says so.
        waitFor("Saved")
        waitFor("72.5 kg")
        waitSaved { it.health[today.toString()]?.kg == 72.5 }
    }

    @Test
    fun aDeficitThatIsTooMuchForTheDateIsRefused() {
        val plan = saved().withDirection(today, 85.0, Direction.LOSE).withTarget(today, 85.0, 75.0).withUntil(today, 85.0, today.plusDays(400))
        runBlocking(Dispatchers.IO) { db().save(Snapshot(json = encode(plan))) }
        ui.activityRule.scenario.recreate()
        waitFor("Breakfast")
        tap("Settings")
        tap("Goals")
        ui.reveal(ui.onNodeWithTag("Plan")).performClick()
        waitFor("Reach it by")
        field("Deficit a day").performTextReplacement("1400")
        waitFor("Too much until this date")
        field("Deficit a day").performImeAction()
        assertEquals(plan.weightGoal, saved().weightGoal)
        type("Deficit a day", "900")
        waitSaved { it.weightGoal?.target == 38.2 }
        waitFor("Below 40 kg is underweight for almost every adult.")
    }

    @Test
    fun missingReadingsLeadToHealth() {
        val plan = saved().withDirection(today, 85.0, Direction.LOSE).copy(health = mapOf(today.toString() to Reading(kg = 85.0)))
        runBlocking(Dispatchers.IO) { db().save(Snapshot(json = encode(plan))) }
        ui.activityRule.scenario.recreate()
        waitFor("Breakfast")
        tap("Settings")
        tap("Goals")
        waitFor("Until they arrive, the goal stays at 1,800 kcal")
        tap("No burned calories yet")
        waitFor("Manual entries")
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
        tap("Reports")
        assertFalse(shown("Days met"))
        tap("Goals")
        waitFor("Your calorie goal is fixed.")
        // Yesterday can lie in the month before. The new month has no finished day then.
        val yesterday = today.minusDays(1)
        if (yesterday.month != today.month) ui.reveal(ui.onNodeWithContentDescription("Previous month")).performClick()
        waitFor("when you ate no more than that day’s goal")
        val label = yesterday.format(java.time.format.DateTimeFormatter.ofPattern("MMMM d"))
        ui.reveal(ui.onNodeWithContentDescription("$label, goal met")).performClick()
        waitFor("1,500 of 1,800 kcal")
        tap("Not all food logged? Leave this day out")
        waitSaved { yesterday.toString() in it.excludedReportDays.orEmpty() }
        waitFor("left out")
        ui.onNodeWithContentDescription("$label, no result").assertExists()
        tap("Count this day again")
        waitFor("1,500 of 1,800 kcal")
        ui.reveal(ui.onNode(hasText("Steps") and hasClickAction())).performClick()
        // The calendar goes back in time with the rest of the page.
        fun noGoal(day: LocalDate) =
            "No goal for steps in " +
                day.format(java.time.format.DateTimeFormatter.ofPattern(if (day.year == today.year) "MMMM" else "MMMM yyyy")) + "."
        waitFor(noGoal(yesterday))
        ui.onNodeWithContentDescription("Earlier").performClick()
        waitFor(noGoal(today.minusDays(90)))
        assertFalse(shown(noGoal(yesterday)))
        tap("Open Goals")
        waitFor("Macros follow the calories")
        ui.onNodeWithContentDescription("Back").performClick()
        waitFor(noGoal(today.minusDays(90)))
    }

    @Test
    fun theWeightChartShowsThePlanAndAsksForACorrection() {
        // Meals and watch say 600 a day, the weight says 450.
        val start = today.minusDays(28)
        val plan = (1L..28L).fold(
            seed().copy(health = saved().health - today.toString()).withDirection(start, 86.0, Direction.LOSE).withTarget(start, 86.0, 80.0)
        ) { d, ago ->
            d.quick(today.minusDays(ago), 0, "Meal $ago", 1500.0, 30.0).recordWeight(today.minusDays(ago), 84 + ago * 450 / 7700.0)
        }
        runBlocking(Dispatchers.IO) { db().save(Snapshot(json = encode(plan))) }
        ui.activityRule.scenario.recreate()
        waitFor("Breakfast")
        tap("Reports")
        waitFor("Latest in this period")
        assertFalse(shown("Weight progress"))
        tap("Goals")
        // 450 a day instead of the 500 of the plan, from a little less than planned.
        waitFor("On the plan")
        waitFor(", 7 days late.")
        val graph = ui.onNodeWithContentDescription("Weight progress graph, from 86 kg to 80 kg")
        graph.assertExists()
        // A finger on the days to come reads the plan.
        graph.performTouchInput { click(centerRight) }
        waitFor("planned")
        waitFor(start.plusDays(93).named(today))
        waitFor(" kg in 4 weeks")
        // The question speaks of today, and the way is always the whole one.
        ui.onNodeWithContentDescription("Earlier").performClick()
        ui.waitUntil(20000) { !shown(" kg in 4 weeks") }
        graph.assertExists()
        ui.onNodeWithContentDescription("Later").performClick()
        waitFor(" kg in 4 weeks")
        ui.reveal(ui.onNodeWithText("Correct by", substring = true)).performClick()
        waitSaved { it.planFor(today).correction > 0 }
        waitFor("Remove the correction")
    }

    /** 35 days on the way from 90 to 84 kg with a deficit of 500, of which 300 a day arrive. */
    private fun fallBehind() {
        val start = today.minusDays(35)
        val d = saved().withDirection(start, 90.0, Direction.LOSE).withTarget(start, 90.0, 84.0)
        val behind = (0L..35L).fold(d) { all, i -> all.recordWeight(start.plusDays(i), 90 - i * 300 / KCAL_PER_KG) }
        runBlocking(Dispatchers.IO) { db().save(Snapshot(json = encode(behind))) }
        ui.activityRule.scenario.recreate()
    }

    @Test
    fun aWeightOffItsPlanIsAskedAbout() {
        fallBehind()
        val until = today.plusDays(58)
        waitFor("You’re 1.1 kg behind your plan")
        tap("Look")
        waitFor("With a deficit of 637 kcal a day instead of 500, you still reach 84 kg by " + until.ahead(today))
        waitFor("If you stay at 500 kcal, you get there around " + today.plusDays(74).ahead(today))
        tap("Move to " + today.plusDays(74).ahead(today))
        waitFor("Target date moved to " + today.plusDays(74).ahead(today))
        tap("Undo")
        waitSaved { it.weightGoal!!.until == until.toString() && it.planAnswer == null }
        tap("Move to " + today.plusDays(74).ahead(today))
        waitSaved { it.weightGoal!!.until == today.plusDays(74).toString() }
        assertEquals(500.0, saved().planFor(today).deficit, 0.0)
        assertEquals(today.toString(), saved().planAnswer)
        ui.waitUntil(20000) { !shown("behind your plan") }
        ui.onNode(hasText("Diary") and hasClickAction()).performClick()
        waitFor("Breakfast")
        assertFalse(shown("behind your plan"))
    }

    @Test
    fun aWeightOffItsPlanCanChangeItByItself() {
        fallBehind()
        waitFor("You’re 1.1 kg behind your plan")
        tap("Settings")
        tap("Goals")
        ui.reveal(ui.onNodeWithTag("Plan")).performClick()
        tap("Adjust by itself")
        waitSaved { it.planChange != null }
        assertEquals(637.0, saved().planFor(today).deficit, 0.0)
        assertEquals(today.plusDays(58).toString(), saved().weightGoal!!.until)
        back()
        back()
        ui.onNode(hasText("Diary") and hasClickAction()).performClick()
        waitFor("Your deficit is now 637 kcal a day")
        tap("Look")
        waitFor("Changed today from 500, because your weight was behind the plan. You still reach 84 kg by ")
        tap("Undo")
        waitSaved { it.planChange == null }
        assertEquals(500.0, saved().planFor(today).deficit, 0.0)
        assertEquals(true, saved().planSelf)
        ui.waitUntil(20000) { !shown("Your deficit is now") }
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
        waitFor("Deficit a day")
        assertFalse(shown("fixed"))
        back()
        tap("Fixed")
        waitSaved { it.planFor(today).goal == 1800.0 }
        ui.onNodeWithTag("Plan").assertDoesNotExist()
        type("Calories", "1900")
        waitSaved { it.goal == 1900.0 }
        // Enter goes on to steps and sleep, which stand before the macros.
        field("Steps").assertIsFocused()
        // Yesterday still follows what it burned.
        assertNull(saved().planFor(today.minusDays(1)).goal)
        // Trying the other one loses nothing, in either direction.
        tap("By weight")
        waitSaved { it.planFor(today).goal == null }
        waitFor("500 kcal deficit a day")
        assertEquals(500.0, saved().planFor(today).deficit, 0.0)
        tap("Fixed")
        waitSaved { it.planFor(today).goal == 1900.0 }
    }

    @Test
    fun aFixedGoalPutsTheWeightGoalToRest() {
        fallBehind()
        waitFor("You’re 1.1 kg behind your plan")
        val before = saved()
        tap("Settings")
        tap("Goals")
        tap("Fixed")
        waitSaved { it.planFor(today).goal == 1800.0 }
        assertEquals(before.weightGoal, saved().weightGoal)
        back()
        tap("Diary")
        waitFor("Breakfast")
        ui.waitUntil(20000) { !shown("behind your plan") }
        tap("Reports")
        ui.onAllNodesWithText("Goals").onFirst().performClick()
        waitFor("Your calorie goal is fixed.")
        assertFalse(shown("behind the plan"))
    }
}
