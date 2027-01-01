package dev.mirafit

import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.ui.semantics.*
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

/** What Android keeps while MiraFit is ended, and what comes back of it. */
class KeptTest {
    private val today = LocalDate.of(2026, 12, 26)

    private fun <T : Any> Saver<T, String>.keep(value: T): String? =
        with(this) { object : SaverScope { override fun canBeSaved(value: Any) = true }.save(value) }

    private fun place(change: AppPlace.() -> Unit) = AppPlace(today).apply(change)

    private fun AppPlace.restarted(on: LocalDate = today): AppPlace? =
        AppPlace.saver { on }.let { it.restore(checkNotNull(it.keep(this))) }

    @Test
    fun aPageComesBackWithItsFoodAndTheWayBack() {
        val d = seed().put("2026-12-24", 2, Portion("rice", 200.0, "g"))
        val back = place {
            selectDate(today.minusDays(2))
            editEntry(d.log.single(), d.food("rice"))
        }.restarted()!!
        assertEquals(EDIT_ENTRY, back.page)
        assertEquals(d.log.single(), back.entry)
        assertEquals(d.food("rice"), back.food)
        assertEquals(today.minusDays(2), back.date)
        back.close()
        assertEquals("", back.page)
    }

    @Test
    fun theNextDayStartsAnewUnlessSomethingWasOpen() {
        val yesterday = place { tab = Tabs.REPORTS }
        assertEquals(Tabs.REPORTS, yesterday.restarted()!!.tab)
        assertNull(yesterday.restarted(today.plusDays(1)))
        assertEquals(GOALS, place { open(GOALS) }.restarted(today.plusDays(1))!!.page)
    }

    @Test
    fun whatAnotherVersionKeptOrCantBeReadStartsAnew() {
        val saver = AppPlace.saver { today }
        val text = saver.keep(place { open(GOALS) })!!
        assertNotNull(saver.restore(text))
        assertNull(saver.restore("0.6.18/26\n" + text.substringAfter('\n')))
        assertNull(saver.restore(text.dropLast(5)))
        // A page about a food can't open without one.
        assertNull(saver.restore(text.replace("\"page\":\"$GOALS\"", "\"page\":\"$FOOD_PAGE\"")))
    }

    @Test
    fun aHugeTextIsLeftOutInsteadOfEndingTheApp() {
        val state = keptState(String::class.java)
        assertNotNull(state.keep(androidx.compose.runtime.mutableStateOf("a".repeat(1000))))
        assertNull(state.keep(androidx.compose.runtime.mutableStateOf("a".repeat(200_000))))
    }

    @Test
    fun theUnitsOfAnIngredientComeBackAsTheyWere() {
        val base = seed().catalogUpdate().food("rice")
        val forms = ServingForms(base)
        val saver = keptAs<ServingForms, ServingForms.Companion.Kept>(
            ServingForms.Companion.Kept::class.java, { ServingForms.keep(it) }) { ServingForms.open(base, it) }
        val back = saver.restore(saver.keep(forms)!!)!!
        assertEquals(saver.keep(forms), saver.keep(back))
        assertEquals(forms.first?.let { it.unit to it.fields.toList() }, back.first?.let { it.unit to it.fields.toList() })
    }
}

/** Android can end the app behind another one, and it starts anew on the way back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RestartTest {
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

    private fun press(s: String) {
        ui.onAllNodes(hasText(s) and hasClickAction()).onLast().performSemanticsAction(SemanticsActions.OnClick)
        ui.waitForIdle()
    }

    private fun icon(s: String) {
        ui.onAllNodesWithContentDescription(s).onFirst().performSemanticsAction(SemanticsActions.OnClick)
        ui.waitForIdle()
    }

    private fun field(label: String) = ui.onNode(hasSetTextAction() and hasText(label))

    private fun typed(label: String) = field(label).fetchSemanticsNode().config[SemanticsProperties.EditableText].text

    private fun saved(): Diary {
        val c = ui.activity.applicationContext
        return decode(runBlocking(Dispatchers.IO) { LocalDb.open(c).snapshots().get()!!.json })
    }

    private fun waitSaved(ready: (Diary) -> Boolean) = ui.waitForSave { runCatching { ready(saved()) }.getOrDefault(false) }

    private fun restart(until: String) {
        ui.activityRule.scenario.recreate()
        waitFor(until)
        ui.waitForIdle()
    }

    private fun load(d: Diary) {
        waitFor("Breakfast")
        val c = ui.activity.applicationContext
        runBlocking(Dispatchers.IO) { LocalDb.open(c).snapshots().save(Snapshot(json = encode(d))) }
        restart("Breakfast")
    }

    @Test
    fun aHalfFilledIngredientIsStillThere() {
        load(seed().catalogUpdate())
        press("Kitchen")
        icon("Add to Kitchen")
        press("New ingredient")
        field("Ingredient name").performTextInput("Greek yogurt")
        press("Add brand, other names or a picture")
        field("Brand (optional)").performTextInput("Acme")
        restart("Save ingredient")
        assertEquals("Greek yogurt", typed("Ingredient name"))
        assertEquals("Acme", typed("Brand (optional)"))
        // Leaving keeps it in Kitchen, also when Android ends the app.
        icon("Back")
        waitFor("Kept in Kitchen, not saved yet")
        restart("Search your kitchen")
        press("Foods")
        press("Continue")
        assertEquals("Greek yogurt", typed("Ingredient name"))
        assertEquals("Acme", typed("Brand (optional)"))
    }

    @Test
    fun selectedFoodsStayAndAreLoggedInTheirOrder() {
        load(seed().catalogUpdate())
        icon("Add to Breakfast")
        press("Favorites")
        fun adds() = ui.onAllNodes(hasContentDescription("Add ", substring = true) and hasClickAction()).fetchSemanticsNodes()
            .map { it.config[SemanticsProperties.ContentDescription].first() }
            .filter { it.startsWith("Add ") && it != "Add food" }.distinct()
        val names = adds().take(4).reversed()
        assertTrue("$names", names.size > 2)
        names.forEach(::icon)
        restart("Selected foods")
        ui.onNodeWithContentDescription(names[0].replace("Add ", "Deselect ")).assertExists()
        val log = ui.onNode(hasText("Log ", substring = true) and hasClickAction())
        log.performSemanticsAction(SemanticsActions.OnClick)
        waitSaved { it.log.size == names.size }
        val d = saved()
        assertEquals(names.map { it.removePrefix("Add ") }, d.log.map { d.food(it.portion.food).name })
        waitFor("Meals")
    }

    @Test
    fun aQuickEntryKeepsItsText() {
        load(seed())
        icon("Add to Lunch")
        press("Quick add")
        field("Calories").performTextInput("350")
        restart("Quick add")
        assertEquals("350", typed("Calories"))
    }

    @Test
    fun theDayAndTheTabStay() {
        load(seed().quick(today.minusDays(1), 0, "Soup", 300.0, 10.0))
        ui.onNodeWithContentDescription(today.minusDays(1).toString()).performClick()
        waitFor("Soup")
        restart("Soup")
        ui.onNodeWithText("Yesterday").assertIsDisplayed()
        press("Reports")
        restart("3 mo")
    }
}
