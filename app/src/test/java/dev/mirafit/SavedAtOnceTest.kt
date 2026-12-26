package dev.mirafit

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

class SettingsValuesTest {
    @Test
    fun aTargetIsANumberAboveZero() {
        assertEquals("2200", targetText("2200"))
        assertEquals("72.5", targetText("72.50"))
        for (typed in listOf("", "0", "-5", "0.001", "NaN", "Infinity", "abc")) assertNull(typed, targetText(typed))
    }

    @Test
    fun mealNamesStayFilledAndDifferent() {
        val d = seed()
        val (first, second) = d.categories
        assertEquals("Morning", d.withMealName(0, "Morning").categories.first())
        assertSame(d, d.withMealName(0, second))
        assertSame(d, d.withMealName(0, first))
        assertSame(d, d.withMealName(0, " "))
        assertSame(d, d.withMealName(d.categories.size, "Late"))
    }

    @Test
    fun oneMealAlwaysStaysInSight() {
        val one = seed().categories.indices.drop(1).fold(seed().copy(hidden = emptySet())) { d, i -> d.withMealToggled(i) }
        assertEquals(one.categories.size - 1, one.hidden.size)
        assertSame(one, one.withMealToggled(0))
        assertFalse(1 in one.withMealToggled(1).hidden)
    }
}

/** Settings without a save button, and the calendar behind every date. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SavedAtOnceTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @After
    fun reset() {
        val c = RuntimeEnvironment.getApplication()
        draftPrefs(c).edit().clear().commit()
        runBlocking(Dispatchers.IO) { LocalDb.open(c).snapshots().clearRows() }
    }

    private fun shown(s: String) = ui.onAllNodesWithText(s, substring = true).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(s: String) = ui.waitUntil(20000) { shown(s) }

    private fun tap(s: String) = ui.reveal(ui.onNodeWithText(s)).performClick()

    private fun field(label: String) = ui.onNode(hasSetTextAction() and hasText(label))

    private fun typed(label: String) =
        field(label).fetchSemanticsNode().config[SemanticsProperties.EditableText].text

    private fun saved(): Diary? {
        val c = ui.activity.applicationContext
        return runBlocking(Dispatchers.IO) { LocalDb.open(c).snapshots().get() }?.let { decode(it.json) }
    }

    private fun waitSaved(check: (Diary) -> Boolean) = ui.waitUntil(20000) { saved()?.let(check) == true }

    private fun openSettings(page: String) {
        waitFor("Breakfast")
        tap("Settings")
        tap(page)
    }

    private fun goBack() = ui.onNodeWithContentDescription("Back").performClick()

    @Test
    fun targetsSaveWithoutAButton() {
        openSettings("Goals")
        waitFor("Protein, carbs and fat add up to 1,800 kcal.")
        // While the cursor is still there.
        field("Calories").performScrollTo().performTextReplacement("2200")
        waitSaved { it.goal == 2200.0 }
        waitFor("Protein, carbs and fat add up to 1,800 kcal, 400 under your calorie goal.")
        field("Calories").performClick().assertIsFocused()
        field("Calories").performTextReplacement("2200.")
        ui.mainClock.advanceTimeBy(2000)
        assertEquals("2,200.", typed("Calories"))
        // On Enter, before the pause.
        field("Calories").performImeAction()
        assertEquals("2,200", typed("Calories"))
        field("Protein (g)").performTextReplacement("150")
        field("Protein (g)").performImeAction()
        waitSaved { it.protein == 150.0 }
        // What can't be a target gives way to the saved one.
        field("Carbs (g)").performTextReplacement("0")
        ui.mainClock.advanceTimeBy(2000)
        assertEquals("0", typed("Carbs (g)"))
        val carbs = checkNotNull(saved()).carbTarget
        field("Carbs (g)").performImeAction()
        assertEquals(carbs.f(), typed("Carbs (g)"))
        // Leaving the page in the middle of typing.
        field("Fat (g)").performTextReplacement("64")
        goBack()
        waitSaved { it.fatTarget == 64.0 }
        waitFor("2,200 kcal, 150 g protein")
        ui.onNodeWithText("Diary").performClick()
        assertEquals(listOf(2200.0, 150.0, carbs), checkNotNull(saved()).let { listOf(it.goal, it.protein, it.carbTarget) })
        waitFor("2,200")
        ui.onNodeWithText("Undo").assertDoesNotExist()
    }

    @Test
    fun mealNamesSaveWithoutAButton() {
        openSettings("Meals")
        val names = seed().categories
        field("Meal 1").performScrollTo().performTextReplacement(names[1])
        waitFor("Another meal already has this name.")
        ui.mainClock.advanceTimeBy(2000)
        field("Meal 1").performImeAction()
        assertEquals(names[0], typed("Meal 1"))
        assertFalse(shown("Another meal already has this name."))
        field("Meal 1").performTextReplacement("First meal ")
        // Hiding a meal at the same moment keeps both changes.
        ui.onNodeWithContentDescription("Show ${names[1]} in the Diary").performScrollTo().performClick()
        waitSaved { it.categories.first() == "First meal" && 1 in it.hidden }
        assertEquals(names.drop(1), checkNotNull(saved()).categories.drop(1))
        // A name that is taken already is not added.
        field("Add a meal").performScrollTo().performTextInput(names[2])
        ui.onNodeWithText("Add").assertIsNotEnabled()
        field("Add a meal").performTextReplacement("Supper ")
        field("Add a meal").performImeAction()
        waitSaved { it.categories.last() == "Supper" }
        waitFor("Meal ${names.size + 1}")
        assertEquals("", typed("Add a meal"))
        goBack()
        waitFor("${names.size} meals, 1 hidden")
        ui.onNodeWithText("Diary").performClick()
        waitFor("First meal")
    }

    /** Opens the calendar behind the date that is shown now, and picks [day] in the same month. */
    private fun pick(from: LocalDate, day: LocalDate, shown: (LocalDate) -> String = { it.named() }) {
        tap(shown(from))
        val name = day.format(DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", Locale.US))
        ui.onNode(hasText(name, substring = true) and hasClickAction()).performClick()
        ui.onNodeWithText("Select").performClick()
        ui.onNodeWithText(shown(day)).assertExists()
    }

    @Test
    fun aTapOnTheDateOpensTheCalendar() {
        val today = LocalDate.now()
        val other = today.withDayOfMonth(1)
        // The first of the month has no earlier day in the same calendar page.
        if (other == today) return
        waitFor("Breakfast")
        // Add food, here from a page in Kitchen. Days that are still to come can't be picked.
        tap("Kitchen")
        tap("Chicken gravy • example")
        tap("Log portion")
        fun short(day: LocalDate) = day.format(DateTimeFormatter.ofPattern("MMM d"))
        pick(today, other, ::short)
        ui.onNodeWithText(short(other)).performClick()
        ui.onNode(hasText("Today") and hasClickAction()).performClick()
        ui.onNodeWithText(short(today)).assertExists()
        ui.onNodeWithText("Log portion").performClick()
        waitSaved { it.log.singleOrNull()?.date == today.toString() }
        waitFor("Meals")
        // Move to
        ui.reveal(ui.onNodeWithContentDescription("Actions for Chicken gravy", substring = true)).performClick()
        ui.onNodeWithText("Move to").performClick()
        pick(today, other)
        ui.onNode(hasText(seed().categories[2]) and hasAnyAncestor(hasTestTag("entry destination"))).performClick()
        waitSaved { it.log.single().let { e -> e.date == other.toString() && e.category == 2 } }
    }

    @Test
    fun manualEntriesNeverReachTheFuture() {
        val today = LocalDate.now()
        waitFor("Breakfast")
        ui.reveal(ui.onNodeWithContentDescription("Open Health Connect")).performClick()
        ui.onNodeWithContentDescription("Previous day").performScrollTo().performClick()
        ui.onNodeWithText(today.minusDays(1).named()).performClick()
        ui.onNode(hasText("Today") and hasClickAction()).performClick()
        ui.onNodeWithText(today.named()).assertExists()
        ui.onNodeWithContentDescription("Next day").assertIsNotEnabled()
        val tomorrow = today.plusDays(1)
        if (tomorrow.month != today.month) return
        ui.onNodeWithText(today.named()).performClick()
        val name = tomorrow.format(DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", Locale.US))
        ui.onNode(hasText(name, substring = true)).assertIsNotEnabled()
    }
}
