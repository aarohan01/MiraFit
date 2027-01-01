package dev.mirafit

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextRange
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

class SavedFilesTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun aFinishedFileTakesThePlaceOfAnOlderOne() {
        val saved = folder.newFile().apply { writeText("old") }
        val next = File(saved.path + ".new").apply { writeText("new") }
        next.takePlaceOf(saved)
        assertEquals("new", saved.readText())
        assertFalse(next.exists())
    }

    @Test
    fun aDayIsNamedTheSameWayEverywhere() {
        val today = LocalDate.of(2026, 12, 22)
        assertEquals("Today · Tue, Dec 22", today.named(today))
        assertEquals("Mon, Dec 21", today.minusDays(1).named(today))
        assertEquals("Wed, Dec 31, 2025", LocalDate.of(2025, 12, 31).named(today))
    }
}

/** Where the cursor goes in each form, and which edges line up. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ConsistencyTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @After
    fun reset() {
        val app = ui.activity.applicationContext
        draftPrefs(app).edit().clear().commit()
        ingredientDrafts(app).edit().clear().commit()
        runBlocking(Dispatchers.IO) { LocalDb.open(app).snapshots().clearRows() }
    }

    private fun shown(s: String) = ui.onAllNodesWithText(s, substring = true).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(s: String) = ui.waitUntil(20000) { shown(s) }

    private fun tap(s: String) = ui.reveal(ui.onNodeWithText(s)).performClick()

    private fun field(label: String) = ui.onNode(hasSetTextAction() and hasText(label))

    private fun typed(label: String) =
        field(label).fetchSemanticsNode().config[SemanticsProperties.EditableText].text

    private fun cursor(label: String) =
        field(label).fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange]

    private fun nothingFocused() =
        assertTrue(ui.onAllNodes(isFocused() and hasSetTextAction()).fetchSemanticsNodes().isEmpty())

    /** Presses Enter through [labels]. The first one has the cursor, and the last one closes the keyboard. */
    private fun enterThrough(vararg labels: String) {
        for (label in labels) field(label).assertIsFocused().performImeAction()
        nothingFocused()
    }

    /** Where these words stand. A page's title comes before the tab with the same name. */
    private fun words(s: String): Rect =
        ui.onAllNodesWithText(s, useUnmergedTree = true).fetchSemanticsNodes().map { it.boundsInRoot }.minBy { it.top }

    private fun dp(value: Int) = value * ui.activity.resources.displayMetrics.density

    private fun openNewIngredient() {
        ui.onNode(hasText("Kitchen") and hasClickAction()).performClick()
        ui.onNodeWithContentDescription("Add to Kitchen").performClick()
        ui.onNodeWithText("New ingredient").performClick()
        waitFor("Ingredient name")
    }

    @Test
    fun quickAddStartsInItsFirstField() {
        waitFor("Breakfast")
        tap("Quick add")
        enterThrough("Description", "Calories", "Protein in grams (optional)")
        // Add food is mostly for picking, so its search waits for a tap.
        ui.onNodeWithText("Foods").performClick()
        nothingFocused()
        ui.onNodeWithText("Quick add").performClick()
        field("Description").assertIsFocused()
    }

    @Test
    fun aNewIngredientMovesThroughItsFields() {
        waitFor("Breakfast")
        openNewIngredient()
        // No unit is open yet, so the name is the last field.
        enterThrough("Ingredient name")
        ui.onNodeWithTag("unit editor").assertDoesNotExist()
        ui.onNode(hasText("Weight") and hasClickAction()).performScrollTo().performClick()
        enterThrough("Calories (kcal)", "Protein (g)", "Carbs (g)", "Fiber (g, optional)", "Fat (g)")
        for (label in listOf("Calories (kcal)", "Protein (g)", "Carbs (g)", "Fat (g)"))
            field(label).performScrollTo().performTextInput("5")
        ui.onNodeWithText("Save").performClick()
        waitFor("Includes 100 g")
        nothingFocused()
        // The extras open with the cursor in the first one.
        tap("Add brand, other names or a picture")
        field("Brand (optional)").assertIsFocused()
        for (label in listOf("Brand (optional)", "Details, e.g. raw, skinless", "Other names, e.g. milk powder")) field(label).assertIsFocused().performImeAction()
        field("Source").assertIsFocused()
        // A unit of one's own starts with its name, which comes before its nutrition.
        ui.onNode(hasText("Your own") and hasClickAction()).performScrollTo().performClick()
        val unit = "Name of your unit, e.g. slice"
        field(unit).assertIsFocused().performTextInput("slice")
        field(unit).performImeAction()
        field("Calories (kcal)").assertIsFocused().performTextInput("80")
        // Its calories are enough, so Enter closes the keyboard there.
        field("Calories (kcal)").performImeAction()
        nothingFocused()
        ui.onNodeWithText("Save").assertIsEnabled()
    }

    @Test
    fun aSavedAmountIsReplacedByTyping() {
        waitFor("Breakfast")
        tap("Settings")
        tap("Goals")
        waitFor("What the colors mean")
        nothingFocused()
        field("Calories").performScrollTo().performClick()
        field("Calories").performImeAction()
        for (label in listOf("Steps", "Sleep hours", "Sleep minutes")) field(label).assertIsFocused().performImeAction()
        field("Protein (g)").assertIsFocused().performTextInput("155")
        assertEquals("155", typed("Protein (g)"))
        field("Protein (g)").performImeAction()
        enterThrough("Carbs (g)", "Fat (g)", "Fiber (g)")
        field("Calories").performScrollTo().performTouchInput { click(Offset(dp(18), centerY)) }
        assertEquals(TextRange(0), cursor("Calories"))
        field("Calories").performImeAction()
        assertEquals(TextRange(0), cursor("Calories"))
        for (label in listOf("Steps", "Sleep hours", "Sleep minutes")) field(label).assertIsFocused().performImeAction()
        assertEquals(TextRange(0, 3), cursor("Protein (g)"))
        enterThrough("Protein (g)", "Carbs (g)", "Fat (g)", "Fiber (g)")
        ui.onNodeWithContentDescription("Back").performClick()
        tap("Meals")
        nothingFocused()
        // A tap puts the cursor where it lands. Without the cursor, the field shows the beginning of its text.
        field("Meal 1").performTouchInput { click(Offset(dp(10), centerY)) }
        assertEquals(TextRange(0), cursor("Meal 1"))
        field("Meal 2").performTouchInput { click(Offset(dp(60), centerY)) }
        assertTrue(cursor("Meal 2").toString(), cursor("Meal 2").let { it.collapsed && it.start in 1..12 })
        assertEquals(TextRange(0), cursor("Meal 1"))
        // Every meal's field ends at the same place, whatever stands beside it.
        val ends = (1..6).map { field("Meal $it").fetchSemanticsNode().size.width }
        assertEquals(ends.toString(), 1, ends.toSet().size)
    }

    @Test
    fun enterAcceptsATypedAmount() {
        waitFor("Breakfast")
        ui.reveal(ui.onNodeWithContentDescription("Add to Breakfast")).performClick()
        ui.onNodeWithContentDescription("Change Egg. • Boiled.").performScrollTo().performClick()
        val amount = hasAnyAncestor(hasTestTag("Amount wheel")) and isSelected()
        ui.onNode(amount and hasClickAction()).performClick()
        val typing = ui.onNodeWithContentDescription("Amount (egg)")
        // The number stands level with the unit beside it, and typing replaces it.
        val unit = hasAnyAncestor(hasTestTag("Unit wheel")) and isSelected()
        assertEquals(
            ui.onNode(unit).fetchSemanticsNode().boundsInRoot.center.y,
            typing.fetchSemanticsNode().boundsInRoot.center.y,
            1f,
        )
        typing.assertIsFocused().performTextInput("7")
        typing.performImeAction()
        ui.onNode(amount and hasText("7")).assertExists()
        nothingFocused()
    }

    @Test
    fun wordsAndIconsShareTheSameEdges() {
        waitFor("Breakfast")
        val screen = ui.onRoot().fetchSemanticsNode().size.width.toFloat()
        val title = words("Today")
        assertEquals(dp(16), title.left, 2f)
        for (s in listOf("Calories remaining", "Activity", "Active calories")) assertEquals(s, dp(32), words(s).left, 2f)
        for (s in listOf("Daily goal", "1,800 kcal")) assertEquals(s, screen - dp(32), words(s).right, 2f)
        assertEquals(words("Calories remaining").top, words("Daily goal").top, 1f)
        val circle = ui.onNodeWithContentDescription("Change theme", useUnmergedTree = true)
        assertEquals(screen - dp(16), circle.fetchSemanticsNode().boundsInRoot.right, 2f)
        ui.reveal(ui.onNodeWithText("Quick add"))
        assertEquals(screen - dp(16), words("Quick add").right, 2f)

        // The title of every page stands at the same height.
        ui.onNodeWithText("Quick add").performClick()
        assertEquals(title.top, words("Quick add").top, 2f)
        ui.onNodeWithContentDescription("Close").performClick()
        for (page in listOf("Kitchen", "Reports", "Settings")) {
            ui.onNode(hasText(page) and hasClickAction()).performClick()
            assertEquals(page, title.top, words(page).top, 2f)
        }
        openNewIngredient()
        assertEquals(title.top, words("New ingredient").top, 2f)
        assertEquals(screen - dp(16), words("Scan label").right, 2f)
        for (s in listOf("Units and nutrition", "Weight", "Volume", "Count", "Your own")) assertEquals(s, dp(32), words(s).left, 2f)
        assertEquals(screen - dp(32), words("Add").right, 2f)
        ui.onNode(hasText("Weight") and hasClickAction()).performClick()
        for (s in listOf("Nutrition for", "Calories")) assertEquals(s, dp(32), words(s).left, 2f)
        assertEquals(screen - dp(32), words("Cancel").right, 2f)
        // The extras stand under the name of the ingredient, with their own names at the edge of the page.
        val name = field("Ingredient name").fetchSemanticsNode().boundsInRoot.left
        tap("Add brand, other names or a picture")
        for (label in listOf("Brand (optional)", "Source")) assertEquals(label, name, field(label).fetchSemanticsNode().boundsInRoot.left, 2f)
    }
}
