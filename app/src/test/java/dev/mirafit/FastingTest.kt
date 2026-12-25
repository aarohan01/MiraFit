package dev.mirafit

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Days without food: the empty meals of the Diary, and what a recorded fast changes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FastingTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private val today = LocalDate.now()

    /** Breakfast yesterday, nothing today, and goals for the calories, steps, and sleep. */
    private fun diary() =
        seed().quick(today.minusDays(1), 0, "Porridge", 400.0, 12.0)
            .withPlan(today.minusDays(9)) { copy(goal = null, deficit = 500.0, steps = 10000.0, sleep = 450.0) }
            .copy(
                health = (0L..9L).associate {
                    today.minusDays(it).toString() to
                        Reading(active = 320.0, burn = 2100.0, steps = 5200.0, sleepMinutes = 370.0)
                }
            )

    private fun load(d: Diary) {
        waitFor("Breakfast")
        runBlocking(Dispatchers.IO) { db().save(Snapshot(json = encode(d))) }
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

    /** What a screen reader says about a meal, which has no arrow. */
    private fun meal(name: String, state: String) {
        ui.onNode(hasText(name) and hasStateDescription(state)).assertExists()
    }

    private fun waitSaved(check: (Diary) -> Boolean) = ui.waitUntil(20000) {
        ui.waitForIdle()
        check(decode(runBlocking(Dispatchers.IO) { db().get() }!!.json))
    }

    @Test
    fun anEmptyMealOpensInThePage() {
        load(diary())
        assertFalse(shown("Nothing logged"))
        meal("Lunch", "Closed")
        tap("Lunch")
        waitFor("Nothing logged yet")
        meal("Lunch", "Open")
        // There was no lunch yesterday.
        assertFalse(shown("Repeat yesterday"))
        tap("Lunch")
        assertFalse(shown("Nothing logged"))
        tap("Breakfast")
        tap("Repeat yesterday’s breakfast")
        waitFor("Repeat yesterday?")
        ui.onNodeWithText("Repeat").performClick()
        waitSaved { d -> d.log.count { it.date == today.toString() } == 1 }
        waitFor("Porridge")
        assertFalse(shown("Nothing logged"))
        // Only the plus leads to Add food.
        ui.reveal(ui.onNodeWithContentDescription("Add to Lunch")).performClick()
        waitFor("Frequent")
    }

    @Test
    fun aFastIsRecordedTakenBackAndEndedByFood() {
        load(diary())
        tap("Record fast")
        waitFor("Fasted today")
        waitSaved { it.fasts == setOf(today.toString()) }
        assertFalse(shown("Record fast"))
        tap("Undo")
        waitFor("Record fast")
        waitSaved { it.fasts == null }
        tap("Record fast")
        waitFor("Fasted today")
        tap("Breakfast")
        tap("Repeat yesterday’s breakfast")
        waitFor("Repeat yesterday?")
        ui.onNodeWithText("Repeat").performClick()
        waitFor("Porridge")
        waitSaved { it.fasts == null }
        assertFalse(shown("Fasted today"))
        assertFalse(shown("Record fast"))
    }

    @Test
    fun anEarlierDayCanBeFastedUnlessItHasFood() {
        load(diary())
        ui.onNodeWithContentDescription(today.minusDays(1).toString()).performClick()
        waitFor("400 kcal eaten")
        assertFalse(shown("Record fast"))
        ui.onNodeWithContentDescription(today.minusDays(2).toString()).performClick()
        waitFor("Record fast")
        tap("Record fast")
        waitSaved { it.fasts == setOf(today.minusDays(2).toString()) }
        waitFor("Fasted")
    }

    @Test
    fun theCardsNameTheGoals() {
        load(diary())
        // The goal is smaller, and moves to a line of its own in one piece.
        waitFor("5,200 /\u00A010,000")
        waitFor("6h 10m /\u00A07h\u00A030m")
        waitFor(" rest + 320 active − 500 deficit")
        assertFalse(shown("by tonight"))
        // Without a reading there is nothing to compare, and without goals the readings stand alone.
        load(diary().copy(health = emptyMap()))
        assertFalse(shown("10,000"))
        load(diary().copy(plans = null))
        waitFor("5,200")
        assertFalse(shown("10,000"))
        assertFalse(shown(" rest + "))
    }

    @Test
    fun fourReadingsInARowHaveTheGoalBelow() {
        load(diary().copy(diaryHealthLayout = DiaryHealthLayout.COMPACT.name))
        ui.onNodeWithText("5,200").assertExists()
        ui.onNodeWithText("/ 10,000").assertExists()
        ui.onNodeWithText("/ 7h 30m").assertExists()
    }

    @Test
    fun aFastedDayCountsAsNothingEaten() {
        val day = today.minusDays(3)
        val d = diary().withFast(day, true)
        assertEquals(setOf(day.toString()), decode(encode(d.validate())).fasts)
        assertEquals(setOf(day.toString(), today.minusDays(1).toString()), d.reportableDays(today))

        val report = Report(d, today.minusDays(6), today, today)
        assertEquals(200.0, report.average!!.kcal, 0.0)
        assertEquals(6.0, report.completeDays(Nutrient.PROTEIN).values.average(), 0.0)

        fun result(d: Diary) =
            GoalDays(d, NO_HEALTH, today.atTime(13, 0).atZone(ZoneId.of("UTC"))).result(GoalKind.CALORIES, day)
        assertEquals(DayResult(0.0, 1600.0, true), result(d))
        // Without it, an empty day is neither met nor missed.
        assertNull(result(d.withFast(day, false)))
        assertNull(d.withFast(day, false).fasts)
    }

    @Test
    fun foodEndsAFastForGood() {
        val d = diary().withFast(today, true)
        val eaten = d.quick(today, 1, "Toast", 200.0, 5.0)
        assertTrue(eaten.fastedDays().isEmpty())
        val saved = eaten.endBrokenFasts()
        assertNull(saved.fasts)
        assertTrue(saved.copy(log = d.log).fastedDays().isEmpty())
        assertEquals(d, d.endBrokenFasts())
    }
}
