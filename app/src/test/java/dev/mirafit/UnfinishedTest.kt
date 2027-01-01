package dev.mirafit

import androidx.compose.ui.semantics.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Foods that were left before they were saved, and several foods selected at once, both in Kitchen. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h892dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UnfinishedTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private val context = RuntimeEnvironment.getApplication()

    @Before
    fun openKitchen() {
        waitFor("Breakfast")
        runBlocking(Dispatchers.IO) { LocalDb.open(context).snapshots().save(Snapshot(json = encode(seed()))) }
        ui.activityRule.scenario.recreate()
        waitFor("Breakfast")
        press("Kitchen")
        waitFor("Search your kitchen")
    }

    @After
    fun reset() {
        draftPrefs(context).edit().clear().commit()
        ingredientDrafts(context).edit().clear().commit()
        runBlocking(Dispatchers.IO) { LocalDb.open(context).snapshots().clearRows() }
    }

    private fun shown(s: String) = ui.onAllNodesWithText(s, substring = true).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(s: String) = ui.waitUntil(20000) { shown(s) }

    private fun waitGone(s: String) = ui.waitUntil(20000) { !shown(s) }

    private fun press(s: String) {
        ui.onAllNodes(hasText(s) and hasClickAction()).onLast().performSemanticsAction(SemanticsActions.OnClick)
        ui.waitForIdle()
    }

    private fun icon(s: String) {
        ui.onAllNodesWithContentDescription(s).onFirst().performSemanticsAction(SemanticsActions.OnClick)
        ui.waitForIdle()
    }

    private fun field(label: String) = ui.onNode(hasSetTextAction() and hasText(label))

    private fun saved(): Diary = runBlocking(Dispatchers.IO) { LocalDb.open(context).snapshots().get()!!.let { decode(it.json) } }

    private fun create(what: String, name: String) {
        icon("Add to Kitchen")
        press("New $what")
        val field = field(if (what == "recipe") "Recipe name" else "Ingredient name")
        // Each one starts empty.
        assertEquals("", field.fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
        if (name.isNotEmpty()) field.performTextInput(name)
        icon("Back")
        waitFor("Search your kitchen")
    }

    private fun row(s: String) = ui.reveal(ui.onNode(hasText(s) and hasClickAction()))

    private fun hold(s: String) = row(s).performTouchInput { longClick() }.also { ui.waitForIdle() }

    private fun tap(s: String) = row(s).performClick().also { ui.waitForIdle() }

    private fun bar(s: String) =
        ui.onNode(hasText(s) and hasClickAction() and hasAnyAncestor(hasTestTag("selected foods"))).performClick().also { ui.waitForIdle() }

    @Test
    fun severalRecipesWaitBehindOneLine() {
        create("recipe", "")
        assertFalse(shown("Not saved yet"))
        assertTrue(draftPrefs(context).all.isEmpty())
        create("recipe", "Poha")
        waitFor("Kept in Kitchen, not saved yet")
        waitFor("Not saved yet · 0 ingredients")
        ui.onNodeWithText("Poha").assertExists()
        create("recipe", "Upma")
        waitFor("2 recipes")
        ui.onNodeWithText("Poha").assertDoesNotExist()
        press("Not saved yet")
        // The newest one comes first.
        assertTrue(ui.onNodeWithText("Upma").fetchSemanticsNode().positionInRoot.y < ui.onNodeWithText("Poha").fetchSemanticsNode().positionInRoot.y)
        // They belong to Recipes, and neither the search nor the Diary knows them.
        press("Foods")
        assertFalse(shown("Not saved yet"))
        press("Recipes")
        field("Search your kitchen").performTextInput("poha")
        ui.waitForIdle()
        assertFalse(shown("Not saved yet"))
        assertTrue(saved().foods.none { it.name.startsWith("Poha") })
    }

    @Test
    fun theMessageTakesBackWhatWasLeft() {
        create("ingredient", "Jaggery")
        waitFor("Kept in Kitchen, not saved yet")
        press("Discard")
        waitGone("Kept in Kitchen")
        assertTrue(ingredientDrafts(context).all.isEmpty())
        press("Foods")
        assertFalse(shown("Not saved yet"))
    }

    @Test
    fun anIngredientIsFinishedLater() {
        create("ingredient", "Jaggery")
        create("ingredient", "Poha")
        press("Foods")
        waitFor("2 ingredients")
        press("Not saved yet")
        ui.onAllNodes(hasText("Continue") and hasClickAction()).onLast().performClick()
        waitFor("Draft, not saved yet")
        ui.onNode(hasSetTextAction() and hasText("Jaggery")).assertExists()
        // Discard asks, since it can't be undone there.
        press("Discard")
        waitFor("Discard draft?")
        ui.onAllNodesWithText("Discard").onLast().performClick()
        waitFor("Not saved yet · No unit yet")
        ui.onNodeWithText("Poha.").assertExists()
        ui.onNodeWithText("Jaggery.").assertDoesNotExist()
        assertEquals(1, ingredientDrafts(context).all.size)
        // A swipe deletes it, and Undo brings it back.
        ui.onNodeWithText("Poha.").pull()
        waitFor("Unsaved ingredient deleted")
        assertTrue(ingredientDrafts(context).all.isEmpty())
        press("Undo")
        waitFor("Not saved yet · No unit yet")
    }

    @Test
    fun foodsAreSelectedLikedAndDeletedTogether() {
        press("Foods")
        hold("Salt.")
        ui.onNodeWithText("1 selected").assertIsDisplayed()
        // The tabs make room, and a tap on another food selects it instead of opening it.
        ui.onNodeWithContentDescription("Add to Kitchen").assertDoesNotExist()
        tap("Sugar.")
        ui.onNodeWithText("2 selected").assertIsDisplayed()
        row("Sugar.").assertIsSelected()
        bar("Favorite")
        ui.waitForSave { saved().favorites.containsAll(listOf("salt", "sugar")) }
        waitGone("selected")
        hold("Salt.")
        tap("Sugar.")
        bar("Unfavorite")
        ui.waitForSave { saved().favorites.none { it == "salt" || it == "sugar" } }
        hold("Salt.")
        tap("Sugar.")
        bar("Delete")
        waitFor("Delete 2 foods?")
        ui.onAllNodesWithText("Delete").onLast().performClick()
        waitFor("2 foods deleted")
        ui.waitForSave { saved().foods.filter { it.key == "salt" || it.key == "sugar" }.all { it.deleted } }
        press("Undo")
        ui.waitForSave { saved().foods.filter { it.key == "salt" || it.key == "sugar" }.none { it.deleted } }
    }

    @Test
    fun selectingEndsWithBackAndInAnotherList() {
        press("Foods")
        hold("Salt.")
        ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
        waitGone("selected")
        ui.onNodeWithText("Search your kitchen").assertExists()
        hold("Salt.")
        press("Recipes")
        waitGone("selected")
        // Taking out the last one ends it too.
        hold("Protein oats")
        tap("Protein oats")
        waitGone("selected")
    }
}
