package dev.mirafit

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.ZonedDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private val today = LocalDate.now()

/** The six built-in meals, and Tea, Gym, and Party behind them, each with one food of its own. */
private fun withMeals(): Diary =
    (0..8).fold(seed().let { it.copy(categories = it.categories + listOf("Tea", "Gym", "Party")) }) { d, meal ->
        d.quick(today, meal, "Food $meal", 100.0 + meal, 5.0)
    }

/** What happens to everything that knows a meal by its place. */
class DeleteMealRulesTest {
    private val d = withMeals()

    /** The meal of each food, by its name. */
    private fun Diary.eaten() = log.associate { food(it.portion.food).name to categories[it.category] }

    private fun Diary.look(meal: String) = categories.indexOf(meal).let { mealIcon(it).name to mealColor(it).name }

    @Test
    fun onlyMealsThatWereAddedCanGo() {
        assertEquals(BUILT_IN_MEALS, seed().categories.size)
        for (meal in 0..5) {
            assertFalse(d.canDeleteMeal(meal))
            assertSame(d, d.deleteMeal(meal, 6))
        }
        for (wrong in listOf(-1, 9)) assertSame(d, d.deleteMeal(wrong))
        assertSame(d, d.deleteMeal(6, 6))
        assertSame(d, d.deleteMeal(6, 9))
        // The last one in sight stays, and a hidden one can go.
        val onlyTea = d.copy(hidden = (d.categories.indices - 6).toSet())
        assertFalse(onlyTea.canDeleteMeal(6))
        assertSame(onlyTea, onlyTea.deleteMeal(6))
        assertEquals(setOf(0, 1, 2, 3, 4, 5, 7), onlyTea.deleteMeal(7, 6).validate().hidden)
    }

    @Test
    fun foodMovesAndTheMealsBehindKeepTheirs() {
        val next = d.deleteMeal(6, 3).validate()
        assertEquals(seed().categories + listOf("Gym", "Party"), next.categories)
        assertEquals(d.eaten() + ("Food 6" to "Evening snack"), next.eaten())
        assertEquals(d.log.map { it.key to it.n }, next.log.map { it.key to it.n })
        // Also to a meal that stands behind it.
        assertEquals(d.eaten() + ("Food 6" to "Party"), d.deleteMeal(6, 8).validate().eaten())
        assertEquals(d.eaten() + ("Food 8" to "Tea"), d.deleteMeal(8, 6).validate().eaten())
    }

    @Test
    fun trashMovesToo() {
        val foods = listOf(6, 7).fold(d) { all, meal -> all.trashEntry(all.log.first { it.category == meal }, today) }
        val next = foods.deleteMeal(6)
        assertEquals(listOf("Late snack", "Gym"), next.trash!!.map { next.categories[it.entry!!.category] })
        val back = next.trashed(today).fold(next) { all, item -> all.restore(item) }.validate()
        assertEquals(d.eaten() + ("Food 6" to "Late snack"), back.eaten())
        // A deleted food has no meal, and a hidden meal is no place for anything.
        val hidden = foods.copy(hidden = setOf(5)).trashFood("egg", today).deleteMeal(6)
        assertEquals(listOf("Dinner", "Gym", null), hidden.trash!!.map { item -> item.entry?.let { hidden.categories[it.category] } })
    }

    @Test
    fun iconsAndHiddenMealsStayWithTheirMeal() {
        val chosen = d.withMealLook(1, icon = "pizza").withMealLook(6, color = "red").withMealLook(8, "star", "gold").withMealToggled(7)
        val next = chosen.deleteMeal(6)
        for (meal in next.categories) assertEquals(meal, chosen.look(meal), next.look(meal))
        assertEquals(setOf(6), next.hidden)
        assertEquals(MealLook(icon = "pizza"), next.mealLooks!!.getValue(1))
        // Nothing is left for a meal that is added later.
        val last = d.withMealLook(8, icon = "star").deleteMeal(8)
        assertNull(last.mealLooks)
        assertEquals(d.look("Tea"), last.look("Tea"))
        // An icon of a later version stays saved.
        val later = d.copy(mealLooks = mapOf(7 to MealLook("spaceship"))).deleteMeal(6)
        assertEquals("spaceship", later.mealLooks!!.getValue(6).icon)
    }

    @Test
    fun aWaitingChangeFindsItsMeal() {
        val next = d.deleteMeal(6)
        assertEquals(6, next.placeOf(7, d))
        assertNull(next.placeOf(6, d))
        assertEquals(2, next.placeOf(2, d))
        assertEquals(7, d.withMealName(7, "Pool").placeOf(7, d))
        assertEquals(listOf("Party"), next.deleteMeal(next.placeOf(7, d)!!).categories.drop(BUILT_IN_MEALS))
    }

    @Test
    fun aMiraRequestForItIsRefusedInsteadOfLandingInAnother() {
        val tea = d.log.first { it.category == 6 }
        val gym = d.log.first { it.category == 7 }
        val next = d.deleteMeal(6, 2)
        val log = Request(id = "request-1", op = "log", date = "$today", category = "Tea", parts = listOf(seed().food("egg").standard()))
        assertEquals("Tea", d.applyRequest(log).let { it.categories[it.log.last().category] })
        assertTrue(runCatching { next.applyRequest(log) }.isFailure)
        assertEquals("Gym", next.applyRequest(log.copy(category = "Gym")).let { it.categories[it.log.last().category] })
        for (entry in listOf(tea, gym))
            assertTrue(runCatching { next.applyRequest(Request(id = "request-2", op = "remove", target = entry.key, expected = entry)) }.isFailure)
    }

    @Test
    fun theDiaryAndItsBackupOpenAsBefore() {
        val next = d.withMealLook(8, "star").trashEntry(d.log[7], today).deleteMeal(6, 0)
        assertEquals(next, decode(encode(next)))
        assertFalse(openDiary(encode(next)).repaired)
        assertEquals(next, openBackup(backup(next, "fixture-only"), "fixture-only").diary)
        assertTrue(rows(next).getValue("Diary").any { "Gym" !in it && "Party" in it })
        val facts = WidgetFacts(next, widgetSample(today).health, ZonedDateTime.now())
        assertEquals(next.categories.indices.toList() - 6, facts.meals.filter { it.second != null }.map { it.first })
    }
}

/** Deleting on the page Meals. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h1100dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DeleteMealTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private val c get() = RuntimeEnvironment.getApplication()
    private val start = withMeals().let { d -> d.copy(log = d.log.filter { it.category != 7 }) }

    /** Everything but the foods, because the app brings those of its lists up to date. */
    private fun assertSaved(expected: Diary) = assertEquals(expected.copy(foods = emptyList()), saved().copy(foods = emptyList()))

    @Before
    fun openMeals() {
        waitFor("Breakfast")
        runBlocking(Dispatchers.IO) { LocalDb.open(c).snapshots().save(Snapshot(json = encode(start))) }
        ui.activityRule.scenario.recreate()
        waitFor("Food 0")
        ui.onNodeWithText("Settings").performClick()
        ui.reveal(ui.onNodeWithText("Meals")).performClick()
        waitFor("Gym")
    }

    @After
    fun reset() {
        runBlocking(Dispatchers.IO) { LocalDb.open(c).snapshots().clearRows() }
        c.getSharedPreferences("widgets", 0).edit().clear().commit()
    }

    private fun shown(s: String) = ui.onAllNodesWithText(s).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(s: String) = ui.waitUntil(20000) { shown(s) }

    private fun saved(): Diary = runBlocking(Dispatchers.IO) { decode(LocalDb.open(c).snapshots().get()!!.json) }

    private fun waitSaved(check: (Diary) -> Boolean) = ui.waitForSave { check(saved()) }

    private fun swipeAway(meal: String) =
        ui.onNodeWithContentDescription("Change icon of $meal").performScrollTo().performTouchInput {
            swipe(Offset(300.dp.toPx(), centerY), Offset(20.dp.toPx(), centerY), durationMillis = 600)
        }

    /** A picture of the page, or of the sheet that shows [words]. */
    private fun capture(name: String, words: String? = null) = ui.runOnUiThread {
        val view = words?.let { (ui.onNodeWithText(it).fetchSemanticsNode().root as ViewRootForTest).view.rootView } ?: ui.activity.window.decorView
        val image = android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888)
        view.draw(android.graphics.Canvas(image))
        java.io.File("build/previews/$name.png").let { file ->
            file.parentFile!!.mkdirs()
            file.outputStream().use { image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test
    fun anEmptyMealGoesWithASwipeAndUndoBringsItBack() {
        c.getSharedPreferences("widgets", 0).edit().putString("added-7", "{}").commit()
        capture("meals-page")
        swipeAway("Gym")
        waitSaved { "Gym" !in it.categories }
        waitFor("Gym deleted")
        capture("meal-deleted")
        assertSaved(start.deleteMeal(7))
        assertFalse(c.getSharedPreferences("widgets", 0).contains("added-7"))
        // The one behind it has moved up, with its own name, icon, and switch.
        ui.onNodeWithContentDescription("Show Party in the Diary").performScrollTo().performClick()
        waitSaved { it.hidden == setOf(7) }
        ui.onNodeWithContentDescription("Show Party in the Diary").performClick()
        waitSaved { it.hidden.isEmpty() }
        swipeAway("Party")
        waitFor("Delete Party?")
        assertTrue("Party" in saved().categories)
    }

    @Test
    fun undoRestoresEverything() {
        swipeAway("Tea")
        waitFor("Delete Tea?")
        waitFor("1 food is logged in it. Choose the meal it moves to. Your calories stay the same.")
        capture("meal-with-food", "Delete Tea?")
        ui.onAllNodes(hasText("Lunch") and hasClickAction() and !hasSetTextAction()).onFirst().performClick()
        waitSaved { "Tea" !in it.categories }
        assertSaved(start.deleteMeal(6, 2))
        waitFor("Tea deleted, food moved to Lunch")
        capture("meal-moved")
        ui.onNodeWithText("Undo").performClick()
        waitSaved { "Tea" in it.categories }
        assertSaved(start)
        waitFor("Tea")
    }

    @Test
    fun aBuiltInMealCanNotBeDeleted() {
        swipeAway("Late snack")
        ui.onNodeWithContentDescription("Change icon of Lunch").performClick()
        waitFor("Icon for Lunch")
        assertFalse(shown("Delete meal"))
        assertSaved(start)
    }

    @Test
    fun theSheetOfTheIconDeletesToo() {
        ui.onNodeWithContentDescription("Change icon of Gym").performScrollTo().performClick()
        waitFor("Icon for Gym")
        ui.onNodeWithText("Delete meal").performScrollTo()
        ui.waitForIdle()
        capture("meal-sheet", "Delete meal")
        ui.onNodeWithText("Delete meal").performClick()
        waitSaved { "Gym" !in it.categories }
        waitFor("Gym deleted")
    }

    @Test
    fun whatIsTypedBesideItStaysWithItsMeal() {
        ui.onNode(hasSetTextAction() and hasText("Party")).performScrollTo().performTextReplacement("Birthday")
        swipeAway("Gym")
        waitSaved { it.categories.drop(BUILT_IN_MEALS) == listOf("Tea", "Birthday") }
        assertEquals("Birthday", saved().let { d -> d.categories[d.log.first { d.food(it.portion.food).name == "Food 8" }.category] })
    }
}
