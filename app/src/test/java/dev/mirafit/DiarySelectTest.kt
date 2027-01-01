package dev.mirafit

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What happens to several logged foods at once, without a screen. */
class SelectedFoodsTest {
    private val day = LocalDate.of(2026, 12, 26)
    private val logged =
        seed().put("$day", 0, Portion("egg", 2.0, "egg"), "eggs")
            .put("$day", 2, Portion("rice", 180.0, "g"), "rice")
            .put("$day", 2, Portion("roast", 150.0, "g"), "roast")
            .put("$day", 2, Portion("egg", 50.0, "g"), "egg")

    @Test
    fun aFoodLoggedTwiceIsOneIngredientInTheUnitOfTheFirst() {
        val parts = logged.ingredientsOf(logged.log)
        assertEquals(listOf("egg", "rice", "roast"), parts.map { it.food })
        assertEquals("egg", parts[0].unit)
        assertEquals(3.0, parts[0].amount, 1e-9)
        assertEquals(logged.log.sumOf { it.n.kcal }, parts.sumOf { logged.calc(it).kcal }, 1e-6)
    }

    @Test
    fun theEdibleShareIsKeptWhenAmountsAreAddedUp() {
        val d = seed().put("$day", 0, Portion("apple", 100.0, "g", 80.0)).put("$day", 2, Portion("apple", 40.0, "g"))
        val part = d.ingredientsOf(d.log).single()
        assertEquals(80.0, part.edible, 0.0)
        assertEquals(d.log.sumOf { it.n.kcal }, d.calc(part).kcal, 1e-6)
    }

    @Test
    fun anEditedFoodCountsAsItIsNow() {
        val changed = logged.food("rice").let { it.copy(key = "rice2", n = it.n * 2.0) }
        val d = logged.editIngredient(logged.food("rice"), changed)
        val part = d.ingredientsOf(d.log).single { d.food(it.food).name == changed.name }
        assertEquals(d.latest("rice")!!.key, part.food)
        assertEquals(180.0, part.amount, 0.0)
    }

    @Test
    fun theRecipeTakesThePlaceOfItsFoodsInTheLargestMeal() {
        val keys = setOf("eggs", "rice", "roast")
        val recipe = logged.recipe("Bowl", logged.ingredientsOf(logged.log.filter { it.key in keys }), 1.0, "serving", 430.0)
        val d = logged.copy(foods = logged.foods + recipe)
        val after = d.replacedWith(recipe, keys)!!.validate()
        assertEquals(listOf(recipe.key, "egg"), after.log.map { it.portion.food })
        assertEquals(2, after.log[0].category)
        assertEquals("430 g", after.log[0].portion.label())
        assertEquals(logged.log.sumOf { it.n.kcal }, after.log.sumOf { it.n.kcal }, 1e-6)
        // Once they are gone, there is nothing to replace.
        assertNull(after.replacedWith(recipe, keys))
    }

    @Test
    fun quickCaloriesCanBeInARecipeWithoutAWeight() {
        val d = seed().quick(day, 3, "Samosa", 260.0, null).put("$day", 3, Portion("dahi", 100.0, "g"))
        val parts = d.ingredientsOf(d.log)
        assertNull(d.estimatedWeight(parts))
        val recipe = d.recipe("Snack", parts, 1.0, "serving", null)
        val after = d.copy(foods = d.foods + recipe).replacedWith(recipe, d.log.map { it.key }.toSet())!!
        assertEquals("1 recipe", after.log.single().portion.label())
        assertEquals(321.0, decode(encode(after.validate().withoutUnusedFoods())).log.single().n.kcal, 1e-6)
    }

    @Test
    fun foodsMoveCopyAndGoToTheTrashTogether() {
        val two = logged.log.filter { it.key == "eggs" || it.key == "rice" }
        val before = day.minusDays(1)
        val moved = logged.transferEntries(two, before, 4, false).validate()
        assertEquals(setOf("eggs", "rice"), moved.log.filter { it.date == "$before" && it.category == 4 }.map { it.key }.toSet())
        assertEquals(4, moved.log.size)
        assertEquals(6, logged.transferEntries(two, before, 4, true).validate().log.size)
        // One that was taken out meanwhile is left alone.
        assertEquals(3, logged.trashEntries(setOf("eggs"), day).transferEntries(two, before, 4, false).log.size)
        val gone = logged.trashEntries(setOf("eggs", "rice"), day).validate()
        assertEquals(listOf("roast", "egg"), gone.log.map { it.key })
        assertEquals(listOf("eggs", "rice"), gone.trash!!.map { it.entry!!.key })
    }

    @Test
    fun aMealIsSelectedAsAWholeOrNotAtAll() {
        var keys = setOf("eggs")
        fun picks() = Picks(keys) { keys = it }
        val lunch = logged.log.filter { it.category == 2 }
        picks().toggle(lunch.first().key)
        assertEquals(1, picks().count(lunch))
        picks().toggle(lunch)
        assertEquals(3, picks().count(lunch))
        picks().toggle(lunch)
        assertEquals(setOf("eggs"), keys)
    }

    @Test
    fun leavingTheDayEndsTheSelection() {
        fun place(leave: AppPlace.() -> Unit) = AppPlace(day).apply { picks = setOf("eggs"); leave() }.picks
        assertEquals(emptySet<String>(), place { selectDate(day.minusDays(1)) })
        assertEquals(emptySet<String>(), place { tab = Tabs.REPORTS })
        assertEquals(emptySet<String>(), place { open(HEALTH) })
        // At midnight the day stays until the selection is over.
        val late = AppPlace(day).apply { picks = setOf("eggs"); newDay(day.plusDays(1)) }
        assertEquals(day, late.date)
        late.picks = emptySet()
        late.newDay(day.plusDays(1))
        assertEquals(day.plusDays(1), late.date)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h892dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DiarySelectTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private val today = LocalDate.now()
    private val context = org.robolectric.RuntimeEnvironment.getApplication()

    @Before
    fun aDayWithFood() {
        waitFor("Breakfast")
        val d = seed().put("$today", 0, Portion("egg", 2.0, "egg"), "eggs")
            .put("$today", 2, Portion("roast", 150.0, "g"), "roast")
            .put("$today", 2, Portion("rice", 180.0, "g"), "rice")
            .quick(today, 2, "Samosa", 260.0, 5.0)
        runBlocking(Dispatchers.IO) { LocalDb.open(context).snapshots().save(Snapshot(json = encode(d))) }
        ui.activityRule.scenario.recreate()
        waitFor("Samosa")
    }

    @After
    fun reset() {
        draftPrefs(context).edit().clear().commit()
        ingredientDrafts(context).edit().clear().commit()
        runBlocking(Dispatchers.IO) { LocalDb.open(context).snapshots().clearRows() }
    }

    private fun waitFor(label: String) = ui.waitForSave { ui.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }

    private fun waitGone(label: String) = ui.waitForSave { ui.onAllNodesWithText(label).fetchSemanticsNodes().isEmpty() }

    private fun saved(): Diary = runBlocking(Dispatchers.IO) { LocalDb.open(context).snapshots().get()!!.let { decode(it.json) } }

    private fun row(label: String) = ui.reveal(ui.onNode(hasText(label) and hasClickAction()))

    private fun hold(label: String) = row(label).performTouchInput { longClick() }.also { ui.waitForIdle() }

    private fun tap(label: String) = row(label).performClick().also { ui.waitForIdle() }

    private fun bar(label: String) =
        ui.onNode(hasText(label) and hasClickAction() and hasAnyAncestor(hasTestTag("selected foods"))).performClick().also { ui.waitForIdle() }

    private fun back() = ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }.also { ui.waitForIdle() }

    @Test
    fun aLongPressSelectsAndTapsAddOthersFromAnyMeal() {
        hold("Samosa")
        ui.onNodeWithText("1 selected").assertIsDisplayed()
        // The tabs make room, so that nobody leaves by accident.
        ui.onNodeWithText("Kitchen").assertDoesNotExist()
        row("Samosa").assertIsSelected()
        tap("Egg.")
        ui.onNodeWithText("2 selected").assertIsDisplayed()
        ui.onNodeWithText("1 of 3").assertExists()
        // A swipe neither deletes a food nor turns the day.
        row("Samosa").pull()
        row("Samosa").performTouchInput { swipe(Offset(100.dp.toPx(), centerY), Offset(350.dp.toPx(), centerY), 200) }
        ui.waitForIdle()
        ui.onNodeWithText("2 selected").assertIsDisplayed()
        ui.onNodeWithText("Today").assertIsDisplayed()
        // Taking out the last one ends it.
        tap("Egg.")
        tap("Samosa")
        ui.onNodeWithText("Kitchen").assertIsDisplayed()
        assertEquals(4, saved().log.size)
    }

    @Test
    fun aMealIsHeldToSelectItAndTappedToCloseIt() {
        tap("Lunch")
        ui.onNodeWithText("Samosa").assertDoesNotExist()
        hold("Lunch")
        ui.onNodeWithText("3 selected").assertIsDisplayed()
        row("Samosa").assertIsSelected()
        tap("Lunch")
        ui.onNodeWithText("Samosa").assertDoesNotExist()
        ui.onNodeWithText("3 selected").assertIsDisplayed()
        hold("Lunch")
        ui.onNodeWithText("3 selected").assertDoesNotExist()
        hold("Lunch")
        back()
        ui.onNodeWithText("3 selected").assertDoesNotExist()
        ui.onNodeWithText("Kitchen").assertIsDisplayed()
    }

    @Test
    fun aMealIsMovedAndBroughtBackWithOneUndo() {
        hold("Lunch")
        bar("Move")
        ui.onNodeWithText("3 foods").assertIsDisplayed()
        ui.onNodeWithText("They are here now").assertExists()
        ui.onNode(hasText("Dinner") and hasClickAction() and hasAnyAncestor(hasTestTag("entry destination"))).performClick()
        waitFor("3 foods moved")
        assertEquals(3, saved().log.count { it.category == 4 })
        ui.onNodeWithText("3 selected").assertDoesNotExist()
        ui.onNodeWithText("Undo").performClick()
        ui.waitForSave { saved().log.count { it.category == 2 } == 3 }
    }

    @Test
    fun selectedFoodsGoToTheTrashTogether() {
        hold("Lunch")
        tap("Samosa")
        bar("Delete")
        waitFor("2 foods deleted")
        assertEquals(setOf("rice", "roast"), saved().trash!!.map { it.entry!!.key }.toSet())
        ui.onNodeWithText("Undo").performClick()
        ui.waitForSave { saved().log.size == 4 }
        assertTrue(saved().trash.isNullOrEmpty())
    }

    @Test
    fun aRecipeIsMadeOfThemAndTakesTheirPlace() {
        // Another new recipe that was begun before stays as it is.
        writeDraft(context, "new", startingDraft(null, false).copy(name = "Begun before"))
        hold("Lunch")
        tap("Samosa")
        tap("Egg.")
        bar("Make recipe")
        ui.onNodeWithText("3 ingredients").assertIsDisplayed()
        ui.onNode(hasSetTextAction() and hasText("Recipe name")).performTextInput("Rice bowl")
        ui.onNodeWithText("Save recipe").performClick()
        waitFor("Replace in diary")
        ui.onNodeWithText("Today").assertIsDisplayed()
        assertEquals(4, saved().log.size)
        assertEquals(setOf("new"), draftPrefs(context).all.keys)
        ui.onNodeWithText("Replace in diary").performClick()
        waitFor("3 foods replaced")
        val d = saved()
        assertEquals(setOf("Samosa", "Rice bowl"), d.log.map { d.food(it.portion.food).name }.toSet())
        assertEquals(setOf(2), d.log.map { it.category }.toSet())
        ui.onNodeWithText("Undo").performClick()
        ui.waitForSave { saved().log.size == 4 }
        // The recipe itself stays in Kitchen.
        assertTrue(saved().foods.any { it.name == "Rice bowl" && !it.deleted })
    }

    @Test
    fun aRecipeThatWasLeftWaitsInKitchen() {
        hold("Lunch")
        bar("Make recipe")
        ui.onNodeWithText("3 ingredients").assertIsDisplayed()
        back()
        ui.onNodeWithText("Kitchen").performClick()
        waitFor("Not saved yet · 3 ingredients")
        ui.onNodeWithText("Continue").performClick()
        waitFor("3 ingredients")
        ui.onNode(hasSetTextAction() and hasText("Recipe name")).performTextInput("Later")
        ui.onNodeWithText("Save recipe").performClick()
        // It was not made from the Diary this time, so nothing is offered there.
        waitFor("Recipe saved")
        ui.onNodeWithText("Replace in diary").assertDoesNotExist()
        assertTrue(draftPrefs(context).all.isEmpty())
    }

    @Test
    fun nothingInARowMovesWhenTheTickTakesThePlaceOfTheDots() {
        val d = saved()
        val bowl = d.recipe("Rice bowl", listOf(Portion("rice", 180.0, "g")), 1.0, "serving", 180.0, key = "ricebowl")
        val next = d.copy(foods = d.foods + bowl).put("$today", 2, Portion("ricebowl", 1.0, "serving"), "ricebowl")
        runBlocking(Dispatchers.IO) { LocalDb.open(context).snapshots().save(Snapshot(json = encode(next))) }
        ui.activityRule.scenario.recreate()
        waitFor("Rice bowl")
        fun place() = row("Rice bowl").fetchSemanticsNode().boundsInRoot.size to
            listOf("Rice bowl", "Recipe").map { ui.onNodeWithText(it, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.left }
        val before = place()
        hold("Rice bowl")
        assertEquals(before, place())
        tap("Samosa")
        tap("Rice bowl")
        assertEquals(before, place())
    }

    @Test
    fun theSelectionIsStillThereAfterTheScreenTurned() {
        hold("Samosa")
        ui.activityRule.scenario.recreate()
        waitFor("1 selected")
        row("Samosa").assertIsSelected()
    }
}
