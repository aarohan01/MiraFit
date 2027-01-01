package dev.mirafit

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

class BackupReminderTest {
    private val today = LocalDate.of(2026, 12, 23)

    private fun diary(vararg daysAgo: Long) =
        daysAgo.fold(seed()) { d, ago -> d.quick(today.minusDays(ago), 0, "Meal", 500.0, null) }

    private fun line(d: Diary, state: BackupState) = d.backupReminder(state, today)

    @Test
    fun aDiaryWithoutACopyIsNamed() {
        val none = BackupState()
        assertNull(line(seed(), none))
        assertNull(line(diary(0, 0, 1), none))
        assertEquals("Your diary is not backed up", line(diary(0, 1, 5), none))
        // Automatic backups that were just turned on get time for the first one.
        assertNull(line(diary(0, 1, 5), BackupState(automatic = true)))
        assertEquals("The last backup failed", line(diary(0, 1, 5), BackupState(automatic = true, failed = true)))
    }

    @Test
    fun anOldCopyIsNamedOnceAWeekOfMealsIsMissing() {
        val d = diary(0, 1, 9)
        assertNull(line(d, BackupState(last = today.minusDays(6))))
        assertEquals("No backup since Dec 16, 2026", line(d, BackupState(last = today.minusDays(7))))
        // Nothing was logged since that copy, so it is still complete.
        assertNull(line(diary(30, 31, 32), BackupState(last = today.minusDays(29))))
        val failed = BackupState(automatic = true, failed = true, last = today)
        assertEquals("The last backup failed", line(d, failed))
        assertNull(line(d, failed.copy(quietUntil = today.plusDays(1))))
        assertEquals("The last backup failed", line(d, failed.copy(quietUntil = today)))
        // A backup that was turned off after it failed says nothing about today.
        assertNull(line(d, BackupState(failed = true, last = today)))
    }
}

class ReportPlaceTest {
    @Test
    fun theWeightOpensBesideItsPlanWhenThereIsOne() {
        val place = ReportPlace()
        place.period = ReportPeriod.CUSTOM
        place.day = LocalDate.of(2026, 11, 1)
        place.openWeight(goal = true)
        assertEquals(2, place.section)
        assertEquals(ReportPeriod.THREE_MONTHS, place.period)
        assertNull(place.day)
        place.openWeight(goal = false)
        assertEquals(0, place.section)
    }
}

class TypedReadingsTest {
    private val day = LocalDate.of(2026, 12, 20)
    private val access = HealthAccess(true, HealthMetric.entries.toSet())

    private fun values(d: Diary, timeline: HealthTimeline, metric: HealthMetric): List<Pair<Double, String?>> {
        val diary = timeline.forDay(d, day, metric)?.let { it.value to it.source }
        val reports = reportHealthSeries(d, timeline, metric, day, day).singleOrNull()?.let { it.value to it.source }
        // The Diary and Reports always agree.
        assertEquals(diary, reports)
        return listOfNotNull(diary)
    }

    @Test
    fun whatIsTypedReplacesTheSyncedReadingOfThatDay() {
        val synced = HealthTimeline(
            access,
            HealthMetric.entries.associateWith { listOf(HealthSample(111.0, day, "Zepp")) },
        )
        val imported = seed().copy(health = mapOf(day.toString() to Reading(steps = 90.0, burn = 2000.0, source = "Zepp")))
        assertEquals(listOf(111.0 to "Zepp"), values(imported, synced, HealthMetric.STEPS))
        val saved = imported.health.getValue(day.toString())
        val typed = imported.withReadings(day, saved.typed(80.0, 9000.0, 300.0, 2500.0, 420.0))
        assertEquals(listOf(80.0 to "Manual"), values(typed, synced, HealthMetric.WEIGHT))
        assertEquals(listOf(9000.0 to "Manual"), values(typed, synced, HealthMetric.STEPS))
        assertEquals(listOf(300.0 to "Manual"), values(typed, synced, HealthMetric.ACTIVE))
        assertEquals(listOf(2500.0 to "Manual"), values(typed, synced, HealthMetric.TOTAL))
        assertEquals(listOf(420.0 to "Manual"), values(typed, synced, HealthMetric.SLEEP))
        // An empty field goes back to the synced reading.
        val emptied = typed.withReadings(day, typed.health.getValue(day.toString()).typed(80.0, null, 300.0, 2500.0, 420.0))
        assertEquals(listOf(111.0 to "Zepp"), values(emptied, synced, HealthMetric.STEPS))
        assertEquals(listOf(9000.0 to "Manual"), values(typed, HealthTimeline(access), HealthMetric.STEPS))
    }
}

/** Where the app was left, the way back from each page, and the one page that logs food. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PlacesTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private val today = LocalDate.now()

    @After
    fun reset() {
        val c = RuntimeEnvironment.getApplication()
        draftPrefs(c).edit().clear().commit()
        ingredientDrafts(c).edit().clear().commit()
        c.getSharedPreferences("BackupReminder", 0).edit().clear().commit()
        runBlocking(Dispatchers.IO) { LocalDb.open(c).snapshots().clearRows() }
    }

    private fun shown(s: String) = ui.onAllNodesWithText(s, substring = true).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(s: String) = ui.waitUntil(20000) { shown(s) }

    private fun tap(s: String) = ui.reveal(ui.onNodeWithText(s)).performClick()

    private fun tab(s: String) = ui.onNode(hasText(s) and hasClickAction()).performClick()

    private fun icon(s: String) = ui.reveal(ui.onNodeWithContentDescription(s)).performClick()

    private fun field(label: String) = ui.onNode(hasSetTextAction() and hasText(label))

    private fun load(d: Diary) {
        waitFor("Breakfast")
        val c = ui.activity.applicationContext
        runBlocking(Dispatchers.IO) { LocalDb.open(c).snapshots().save(Snapshot(json = encode(d))) }
        ui.activityRule.scenario.recreate()
        waitFor("Breakfast")
        ui.waitForIdle()
    }

    private fun saved(): Diary {
        val c = ui.activity.applicationContext
        return decode(runBlocking(Dispatchers.IO) { LocalDb.open(c).snapshots().get()!!.json })
    }

    @Test
    fun kitchenIsFoundAsItWasLeft() {
        val many = (1..40).map { Food("f$it", "Food $it.", Nutrition(100.0 + it), mapOf("g" to 100.0), note = "Label") }
        load(seed().catalogUpdate().let { d -> d.copy(foods = d.foods + many) })
        tab("Kitchen")
        ui.onNodeWithText("Foods").performClick()
        ui.onNodeWithText("Food 12.").performScrollTo()
        val top = ui.onNodeWithText("Food 12.").getUnclippedBoundsInRoot().top
        ui.onNodeWithText("Food 12.").performClick()
        waitFor("Log portion")
        icon("Back")
        ui.onNodeWithText("Foods").assertIsSelected()
        assertEquals(top.value, ui.onNodeWithText("Food 12.").getUnclippedBoundsInRoot().top.value, 1f)
        tab("Diary")
        tab("Kitchen")
        assertEquals(top.value, ui.onNodeWithText("Food 12.").getUnclippedBoundsInRoot().top.value, 1f)
        // A tap on the tab in view goes to the top.
        tab("Kitchen")
        ui.waitForIdle()
        ui.onNodeWithText("Food 40.").assertIsDisplayed()
        // A search stays too, until another list is chosen.
        field("Search your kitchen").performTextInput("food 7")
        tap("Food 7.")
        waitFor("Log portion")
        icon("Back")
        field("Search your kitchen").assertTextContains("food 7")
        tab("Diary")
        tab("Kitchen")
        field("Search your kitchen").assertTextContains("food 7")
        ui.onNodeWithText("Recipes").performClick()
        field("Search your kitchen").assert(!hasText("food 7"))
        waitFor("Chicken gravy")
    }

    @Test
    fun reportsAreFoundAsTheyWereLeft() {
        load(seed().quick(today.minusDays(1), 0, "Meal", 500.0, 20.0))
        tab("Reports")
        ui.onNodeWithText("3 mo").assertIsSelected()
        tap("Month")
        ui.onNodeWithContentDescription("Earlier").performClick()
        tap("Nutrition")
        tab("Diary")
        tab("Reports")
        ui.onNodeWithText("Nutrition").assertIsSelected()
        ui.onNodeWithText("Month").assertIsSelected()
        ui.onNodeWithText(reportLabel(ReportPeriod.MONTH, pages = -1)).assertExists()
        // The Diary's Activity always opens the week of its day.
        tab("Diary")
        tap("Activity")
        ui.onNodeWithText("Health").assertIsSelected()
        ui.onNodeWithText("Week").assertIsSelected()
        ui.onNodeWithText(reportLabel(ReportPeriod.WEEK)).assertExists()
    }

    @Test
    fun healthHasAWayBackToWhereItWasOpened() {
        waitFor("Breakfast")
        icon("Open Health Connect")
        ui.onNodeWithText("Health Connect").assertExists()
        ui.onNodeWithText("Connection").assertExists()
        ui.onNodeWithText("Kitchen").assertDoesNotExist()
        icon("Back")
        waitFor("Calories remaining")
        tab("Settings")
        tap("Health Connect")
        waitFor("Manual entries")
        icon("Back")
        waitFor("Your data")
        tab("Reports")
        tap("Open Health Connect")
        waitFor("Manual entries")
        icon("Back")
        ui.onNodeWithText("3 mo").assertIsSelected()
    }

    @Test
    fun aLoggedFoodIsReplacedWithTheListsOfAddFood() {
        load(seed().catalogUpdate().put(today.toString(), 0, Portion("egg", 2.0, "egg")))
        val key = saved().log.single().key
        tap("Egg.")
        waitFor("Save entry")
        tap("Replace food")
        waitFor("Instead of Egg")
        for (list in listOf("Frequent", "Recent", "Recipes", "Favorites")) ui.onNodeWithText(list).assertExists()
        icon("Back")
        waitFor("Save entry")
        ui.onNodeWithText("Egg.").assertExists()
        // Without a change there is nothing to ask about.
        icon("Back")
        waitFor("Breakfast")
        tap("Egg.")
        waitFor("Save entry")
        tap("Replace food")
        ui.onNodeWithText("Recipes").performClick()
        icon("Add Chicken gravy • example")
        waitFor("Save entry")
        ui.onNodeWithText("Recipe").assertExists()
        // Going back would drop the other food.
        icon("Back")
        waitFor("The changes have not been saved.")
        ui.onNodeWithText("Keep editing").performClick()
        tap("Save entry")
        ui.waitForSave { saved().log.single().portion.food == "gravy" }
        assertEquals(key, saved().log.single().key)
        assertEquals(0, saved().log.single().category)
        waitFor("Meals")
    }

    @Test
    fun recipesAreMarkedInTheDiaryAndWhileAdding() {
        load(seed().catalogUpdate()
            .put(today.toString(), 0, Portion("egg", 2.0, "egg"))
            .put(today.toString(), 0, Portion("gravy", 100.0, "g")))
        ui.onAllNodesWithText("Recipe").assertCountEquals(1)
        ui.reveal(ui.onNodeWithText("Recipe"))
        fun place(s: String) = ui.onNodeWithText(s, useUnmergedTree = true).getUnclippedBoundsInRoot()
        val mark = place("Recipe")
        val row = place("Chicken gravy")
        val egg = place("Egg.")
        assertTrue(mark.left >= row.right && mark.top > egg.bottom)
        icon("Add to Lunch")
        ui.onNodeWithText("Favorites").performClick()
        ui.onNodeWithText("Recipes").performClick()
        val recipes = saved().foods.count { it.recipe && !it.deleted }
        ui.onAllNodesWithText("Recipe").assertCountEquals(recipes)
    }

    @Test
    fun theDiarySaysWhenItIsNotBackedUp() {
        waitFor("Breakfast")
        assertFalse(shown("not backed up"))
        load((0L..3L).fold(seed()) { d, ago -> d.quick(today.minusDays(ago), 0, "Meal $ago", 500.0, null) })
        waitFor("Your diary is not backed up")
        ui.onNodeWithText("Back up").performClick()
        waitFor("Not backing up")
        ui.onNodeWithText("Turn on automatic backups").assertIsDisplayed()
        // It goes back to where it was opened.
        icon("Back")
        waitFor("Your diary is not backed up")
        ui.onNodeWithContentDescription("Remind me in a week").performClick()
        ui.waitForIdle()
        assertFalse(shown("not backed up"))
        ui.activityRule.scenario.recreate()
        waitFor("Breakfast")
        ui.waitForIdle()
        assertFalse(shown("not backed up"))
    }
}
