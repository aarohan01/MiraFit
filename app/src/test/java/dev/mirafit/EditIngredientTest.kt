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

/** What an edited food takes along, and what stays as it was. */
class EditedFoodTest {
    private val yesterday = "2026-12-21"
    private val today = LocalDate.of(2026, 12, 22)
    private val own =
        Food("own", "Atta", Nutrition(360.0, 12.0, 72.0, 2.0, 10.0), mapOf("g" to 100.0), note = "Label").withPortions()
    private val d = seed().catalogUpdate().let { d ->
        val withOwn = d.copy(foods = d.foods + own)
        val roti = withOwn.recipe("Roti", listOf(Portion("own", 200.0, "g")), 1.0, "serving", 260.0, key = "roti")
        withOwn.copy(foods = withOwn.foods + roti, favorites = withOwn.favorites + "own" + "roti")
            .put(yesterday, 0, Portion("own", 50.0, "g"))
            .put(yesterday, 0, Portion("roti", 65.0, "g"))
    }

    private fun edited(kcal: Double = 400.0, name: String = own.name) =
        ServingForms(own).apply { first.fields[0] = kcal.shown() }.food(name, own.note, "wheat")

    @Test
    fun newNumbersCountFromNowOn() {
        val version = edited()
        val next = d.editIngredient(own, version)
        // Yesterday stays.
        assertEquals(d.log, next.log)
        assertEquals(own.n, next.food("own").n)
        assertTrue(next.food("own").deleted)
        // The recipe counts with the new ones, and its past portion keeps the old ones.
        val roti = next.foods.single { it.name == "Roti" && !it.deleted }
        assertEquals(800.0, roti.n.kcal, 1e-9)
        assertEquals(720.0, next.food("roti").n.kcal, 1e-9)
        assertEquals("Ingredient and 1 recipe updated", editMessage(d, next))
        // Both keep their heart, their place, and the last portion.
        assertTrue(version.key in next.favorites && roti.key in next.favorites)
        assertEquals(Portion(version.key, 50.0, "g"), next.suggestedPortion(next.food(version.key), 0))
        assertEquals(Portion(roti.key, 65.0, "g"), next.suggestedPortion(roti, 0))
        assertEquals(setOf(version.key, roti.key), next.suggestions(0, "", 0).take(2).map { it.key }.toSet())
        assertEquals(listOf(roti.key, version.key), next.suggestions(0, "", 1).map { it.key })
        assertEquals(1, next.foods.count { it.name == "Atta" && !it.deleted })
        assertEquals(next, decode(encode(next)))
    }

    @Test
    fun aMealIsRepeatedWithTheFoodAsItIsNow() {
        val next = d.editIngredient(own, edited())
        val repeated = next.repeat(today).log.filter { it.date == today.toString() }
        assertEquals(listOf(200.0, 200.0), repeated.map { it.n.kcal })
        assertTrue(repeated.none { next.food(it.portion.food).deleted })
        // Nothing changes for foods that were never edited.
        assertEquals(d.log.map { it.n }, d.repeat(today).log.drop(2).map { it.n })
    }

    @Test
    fun aNameOrPictureChangesTheIngredientItself() {
        val next = d.editIngredient(own, own.copy(key = "x", name = "Chapati flour", icon = "wheat", note = "Bag"))
        assertEquals(d.foods.size, next.foods.size)
        assertEquals(own.copy(name = "Chapati flour", icon = "wheat", note = "Bag"), next.food("own"))
        assertEquals("Ingredient saved", editMessage(d, next))
    }

    @Test
    fun aUsdaFoodBecomesOnesOwn() {
        val usda = fromUSDA("173627\tChicken thigh, raw\t121\t19.66\t0\t4.12\t0\t")
        val before = d.saveCatalogFood(usda)
        val saved = before.food(usda.key)
        val next = before.editIngredient(saved, saved.copy(key = "mine", name = "Thigh"))
        assertEquals("Thigh", next.food("mine").name)
        assertTrue(next.food(usda.key).catalogOnly)
        val offered = next.suggestions(0, "", 0).map { it.key }
        assertTrue("mine" in offered && usda.key !in offered)
        // An update doesn't bring MiraFit's own values back.
        val starter = d.food("atta")
        val mine = d.editIngredient(starter, starter.copy(key = "mine", name = "My Atta."))
        assertTrue(mine.catalogUpdate().foods.none { it.key == "atta" && !it.deleted })
        assertEquals("My Atta.", mine.catalogUpdate().food("mine").name)
    }

    @Test
    fun aRecipeInAUnitThatIsGoneKeepsTheOldValues() {
        val cup = own.withServing(Serving("cup", 1.0, Nutrition(455.0, 15.0, 90.0, 2.0)))
        val before = d.copy(foods = d.foods.map { if (it.key == "own") cup else it }).let {
            it.copy(foods = it.foods + it.recipe("Dough", listOf(Portion("own", 1.0, "cup")), 1.0, "serving", 200.0, key = "dough"))
        }
        val next = before.editIngredient(cup, edited())
        val dough = next.foods.single { it.name == "Dough" && !it.deleted }
        assertEquals(455.0, dough.n.kcal, 1e-9)
        assertEquals(800.0, next.foods.single { it.name == "Roti" && !it.deleted }.n.kcal, 1e-9)
    }

    @Test
    fun anEditedRecipeKeepsItsPlace() {
        val roti = d.food("roti")
        val version = d.recipe("Roti", listOf(Portion("own", 300.0, "g")), 1.0, "serving", 390.0)
        val next = d.reviseForFuture(roti, version)
        val again = next.reviseForFuture(
            next.food(version.key), next.recipe("Roti", listOf(Portion("own", 100.0, "g")), 1.0, "serving", 130.0, key = "third"))
        assertEquals(listOf("roti", version.key), again.food("third").former)
        assertEquals(Portion("third", 65.0, "g"), again.suggestedPortion(again.food("third"), 0))
        assertEquals("third", again.suggestions(0, "", 1).first().key)
        assertTrue("third" in again.suggestions(0, "", 0).take(2).map { it.key })
        assertEquals(d.log, again.log)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EditIngredientTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private val today = LocalDate.now()

    @After
    fun reset() {
        val c = RuntimeEnvironment.getApplication()
        draftPrefs(c).edit().clear().commit()
        ingredientDrafts(c).edit().clear().commit()
        runBlocking(Dispatchers.IO) { LocalDb.open(c).snapshots().clearRows() }
    }

    private fun shown(s: String) = ui.onAllNodesWithText(s, substring = true).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(s: String) = ui.waitUntil(20000) { shown(s) }

    private fun tap(s: String) = ui.reveal(ui.onNodeWithText(s)).performClick()

    private fun field(label: String) = ui.onNode(hasSetTextAction() and hasText(label))

    private fun icon(s: String) = ui.reveal(ui.onNodeWithContentDescription(s)).performClick()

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
    fun anIngredientIsEditedFromItsPageAndUndone() {
        val start = seed().catalogUpdate(ui.activity.applicationContext).put(today.toString(), 0, Portion("atta", 100.0, "g"))
        load(start)
        val before = saved()
        ui.onNodeWithText("Kitchen").performClick()
        ui.onNodeWithText("Foods").performClick()
        tap("Whole Wheat Atta.")
        tap("Edit")
        waitFor("Edit ingredient")
        field("Ingredient name").assertTextContains("Whole Wheat Atta")
        waitFor("Meals you already logged keep their numbers.")
        // Nothing changed yet, so going back asks nothing.
        icon("Back")
        waitFor("Log portion")
        tap("Edit")
        waitFor("Units and nutrition")
        ui.onNodeWithText("Save ingredient").assertIsNotEnabled()
        ui.onNode(hasText("100 g") and hasClickAction()).performScrollTo().performClick()
        field("Calories (kcal)").performScrollTo().performTextReplacement("400")
        // Changes that were left without saving are still there.
        icon("Back")
        waitFor("Kept in Kitchen, not saved yet")
        assertEquals(before.foods, saved().foods)
        tap("Edit")
        waitFor("Draft, not saved yet")
        field("Calories (kcal)").performScrollTo().assertTextContains("400")
        ui.onNodeWithText("Save").performClick()
        waitFor("400 kcal")
        ui.onNodeWithText("Save ingredient").performClick()
        waitFor("Undo")
        waitFor("Search your kitchen")
        val next = saved()
        assertEquals(before.log, next.log)
        val atta = next.foods.single { "atta" in it.former.orEmpty() }
        assertEquals(400.0, Portion(atta.key, 100.0, "g").of(atta).kcal, 1e-9)
        assertEquals(before.food("atta").n.knownProtein!!, atta.n.knownProtein!!, 1e-9)
        ui.onNodeWithText("Undo").performClick()
        ui.waitForSave { saved().foods == before.foods }
        // The three dots lead to the same page.
        icon("Actions for Whole Wheat Atta.")
        ui.onNodeWithText("Edit").performClick()
        waitFor("Edit ingredient")
    }

    @Test
    fun aRecipeIsEditedFromItsPageAndTheWayBackLeadsThere() {
        waitFor("Breakfast")
        ui.onNodeWithText("Kitchen").performClick()
        tap("Chicken gravy")
        tap("Edit")
        waitFor("Save recipe")
        icon("Back")
        waitFor("Makes 600 g")
        icon("Back")
        waitFor("Search your kitchen")
    }

    /** Presses long on [food] in the search of a recipe, or on its row among the ingredients there. */
    private fun hold(food: String) =
        ui.reveal(ui.onAllNodes(hasText(food, substring = true) and hasClickAction() and !hasSetTextAction()).onFirst())
            .performTouchInput { longClick() }

    private fun writeCalories(kcal: String) {
        waitFor("Edit ingredient")
        ui.onNode(hasText("100 g") and hasClickAction()).performScrollTo().performClick()
        field("Calories (kcal)").performScrollTo().performTextReplacement(kcal)
        ui.onNodeWithText("Save").performClick()
        waitFor(kcal + " kcal")
        ui.onNodeWithText("Save ingredient").performClick()
    }

    @Test
    fun aLongPressInARecipeEditsTheIngredientAndComesBack() {
        val roti = seed().catalogUpdate().let { d ->
            d.copy(foods = d.foods + d.recipe("Roti", listOf(Portion("atta", 200.0, "g")), 1.0, "serving", 260.0, key = "roti"))
        }
        load(roti)
        val oil = saved().food("oil")
        ui.onNodeWithText("Kitchen").performClick()
        ui.onNodeWithText("Recipes").performClick()
        tap("Roti")
        tap("Edit")
        waitFor("Save recipe")
        tap("Add ingredient")
        ui.onNode(hasSetTextAction() and hasText("Add ingredient")).performTextInput("atta")
        waitFor("Whole Wheat Atta.")
        hold("Whole Wheat Atta.")
        writeCalories("400")
        // The search is as it was, and the ingredient is still picked.
        ui.waitUntil(20000) {
            ui.onAllNodesWithContentDescription("Deselect Whole Wheat Atta.").fetchSemanticsNodes().isNotEmpty()
        }
        assertFalse(shown("Undo"))
        assertEquals(roti.food("atta").key, "atta")
        val edited = saved()
        val atta = edited.foods.single { "atta" in it.former.orEmpty() }
        assertEquals(800.0, edited.foods.single { it.name == "Roti" && !it.deleted }.n.kcal, 1e-9)
        // The page for its amount shows all nutrients right away and leads to the same place.
        ui.reveal(ui.onAllNodes(hasText("Whole Wheat Atta.", substring = true) and hasClickAction() and !hasSetTextAction()).onFirst())
            .performClick()
        waitFor("Set quantity")
        ui.onNodeWithText("Hide nutrients").assertExists()
        ui.onNodeWithText("Edit").performClick()
        writeCalories("450")
        waitFor("Set quantity")
        waitFor("900 kcal")
        ui.onNodeWithText("Apply amount").performClick()
        ui.onNodeWithText("Done").performClick()
        waitFor("Save recipe")
        ui.onNodeWithText("Save recipe").performClick()
        ui.waitForSave { saved().foods.single { it.name == "Roti" && !it.deleted }.n.kcal == 900.0 }
        val end = saved()
        val now = end.foods.single { atta.key in it.former.orEmpty() && !it.recipe && !it.deleted }
        assertEquals(listOf(Portion(now.key, 200.0, "g")), end.foods.single { it.name == "Roti" && !it.deleted }.parts)
        assertEquals(oil, end.food("oil"))
    }

    @Test
    fun anUnsavedRecipeFollowsAnEditedIngredient() {
        val c = RuntimeEnvironment.getApplication()
        val d = seed().catalogUpdate()
        writeDraft(c, "new", RecipeDraft("Roti", "1", "", listOf(Portion("atta", 200.0, "g")), emptyList()))
        val atta = d.food("atta")
        val next = d.editIngredient(atta, ServingForms(atta).apply { first.fields[0] = "400" }.food(atta.name, "Label", null))
        val key = next.foods.single { "atta" in it.former.orEmpty() }.key
        assertEquals(listOf(Portion(key, 200.0, "g")), unsavedRecipes(c, next).single().draft.parts)
        assertEquals(listOf(Portion("atta", 200.0, "g")), unsavedRecipes(c, d).single().draft.parts)
        waitFor("Breakfast")
    }
}
