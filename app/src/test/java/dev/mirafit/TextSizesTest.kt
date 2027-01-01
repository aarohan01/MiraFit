package dev.mirafit

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.isSpecified
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Every text on the main pages has one of the sizes in [TextSize]. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TextSizesTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private val allowed = with(TextSize) { setOf(TINY, SMALL, NORMAL, TITLE, PAGE, LARGE, HUGE) }

    @After
    fun reset() {
        val app = ui.activity.applicationContext
        draftPrefs(app).edit().clear().commit()
        ingredientDrafts(app).edit().clear().commit()
        runBlocking(Dispatchers.IO) { LocalDb.open(app).snapshots().clearRows() }
    }

    private fun waitFor(s: String) =
        ui.waitUntil(20000) { ui.onAllNodesWithText(s, substring = true).fetchSemanticsNodes().isNotEmpty() }

    private fun tap(s: String) = ui.reveal(ui.onNode(hasText(s) and hasClickAction())).performClick()

    private fun icon(s: String) = ui.onNodeWithContentDescription(s).performClick()

    private fun SemanticsNode.layout(): TextLayoutResult? =
        mutableListOf<TextLayoutResult>()
            .also { config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(it) }
            .firstOrNull()

    /** The sizes in use on the page that is open, each with a text that has it. */
    private fun sizes(): Map<TextUnit, String> =
        ui.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true)
            .fetchSemanticsNodes()
            .mapNotNull { it.layout()?.layoutInput }
            .flatMap { input ->
                val parts = input.text.spanStyles.map { it.item.fontSize }.filter { it.isSpecified }
                (parts + input.style.fontSize).map { it to input.text.text }
            }
            .toMap()

    private fun check(page: String): Set<TextUnit> {
        ui.waitForIdle()
        val found = sizes()
        assertTrue("$page has texts", found.isNotEmpty())
        assertEquals(page, emptyMap<TextUnit, String>(), found - allowed)
        return found.keys
    }

    @Test
    fun allPagesShareSevenSizes() {
        waitFor("Breakfast")
        val today = LocalDate.now().toString()
        val app = ui.activity.applicationContext
        val diary = seed().put(today, 0, Portion("bowl", 1.0, "serving"))
        runBlocking(Dispatchers.IO) { LocalDb.open(app).snapshots().save(Snapshot(json = encode(diary))) }
        ui.activityRule.scenario.recreate()
        waitFor("Protein oats")

        val used = mutableSetOf<TextUnit>()
        used += check("Diary")
        icon("Add to Breakfast")
        waitFor("Search foods and recipes")
        used += check("Add food")
        icon("Close")
        tap("Kitchen")
        used += check("Kitchen")
        icon("Add to Kitchen")
        used += check("Add to Kitchen")
        tap("New ingredient")
        waitFor("Ingredient name")
        ui.onAllNodes(hasText("Weight") and hasClickAction()).onFirst().performScrollTo().performClick()
        used += check("New ingredient")
        icon("Back")
        waitFor("Search your kitchen")
        tap("Reports")
        for (page in listOf("Health", "Nutrition", "Goals")) {
            tap(page)
            used += check(page)
        }
        ui.onNode(hasText("Settings") and hasClickAction()).performClick()
        used += check("Settings")
        tap("Appearance")
        used += check("Appearance")
        assertEquals(allowed, used)
    }
}
