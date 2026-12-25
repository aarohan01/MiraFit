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

/** The question before a food leaves Kitchen, the trash, and days that are still to come. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SafeDeleteTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private val today = LocalDate.now()

    @After
    fun reset() {
        val c = RuntimeEnvironment.getApplication()
        draftPrefs(c).edit().clear().commit()
        runBlocking(Dispatchers.IO) { LocalDb.open(c).snapshots().clearRows() }
    }

    private fun shown(s: String) = ui.onAllNodesWithText(s, substring = true).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(s: String) = ui.waitUntil(20000) { shown(s) }

    private fun tap(s: String) = ui.reveal(ui.onNodeWithText(s)).performClick()

    private fun icon(s: String) = ui.reveal(ui.onNodeWithContentDescription(s)).performClick()

    private fun saved(): Diary {
        val c = ui.activity.applicationContext
        return decode(runBlocking(Dispatchers.IO) { LocalDb.open(c).snapshots().get()!!.json })
    }

    private fun waitSaved(ready: (Diary) -> Boolean) = ui.waitUntil(20000) { ready(saved()) }

    private fun load(d: Diary) {
        waitFor("Breakfast")
        val c = ui.activity.applicationContext
        runBlocking(Dispatchers.IO) { LocalDb.open(c).snapshots().save(Snapshot(json = encode(d))) }
        ui.activityRule.scenario.recreate()
        waitFor("Breakfast")
        ui.waitForIdle()
    }

    private fun kitchen() = ui.onNode(hasText("Kitchen") and hasClickAction()).performClick()

    @Test
    fun aFoodInARecipeIsOnlyDeletedAfterTheQuestion() {
        load(seed().catalogUpdate())
        kitchen()
        ui.onNodeWithText("Recipes").performClick()
        ui.onNodeWithText("Tikka • example").performScrollTo().pull()
        waitFor("Delete Tikka • example?")
        waitFor("Chicken gravy • example uses it and keeps it.")
        ui.onNodeWithText("Cancel").performClick()
        ui.waitForIdle()
        assertFalse(shown("Delete Tikka"))
        assertFalse(saved().food("tikka").deleted)
        // A flick doesn't even ask.
        ui.onNodeWithText("Tikka • example").pull(hold = 0)
        ui.waitForIdle()
        assertFalse(shown("Delete Tikka"))
        icon("Actions for Tikka • example")
        ui.onNodeWithText("Delete").performClick()
        ui.confirmDelete("Tikka • example")
        waitFor("Recipe deleted")
        assertEquals("tikka", saved().trash!!.single().food)
        assertEquals(seed().food("gravy").n, saved().food("gravy").n)
    }

    @Test
    fun theTrashGivesBackWhatWasDeleted() {
        val day = today.minusDays(3)
        val start = seed().catalogUpdate().put(day.toString(), 2, Portion("rice", 200.0, "g"))
            .put(today.toString(), 0, Portion("egg", 1.0, "egg"))
        val rice = start.log.first()
        load(start.trashEntry(rice, today.minusDays(29)).trashFood("bowl", today.minusDays(2)))
        ui.reveal(ui.onNodeWithText("Egg.")).pull()
        waitFor("Food deleted")
        kitchen()
        icon("Trash")
        waitFor("It is part of your backup")
        for (s in listOf("Diary", "Recipes", "30 days left", "28 days left", "1 day left", "Protein oats"))
            assertTrue(s, shown(s))
        assertTrue(shown("Lunch · " + day.named(today)) && shown("Breakfast · Today"))
        assertFalse(shown("Ingredients"))
        // The last one of the three is the recipe. It takes its heart along.
        ui.onAllNodesWithText("Restore").onLast().performScrollTo().performClick()
        waitFor("Back in Kitchen")
        assertTrue(saved().food("bowl").let { !it.deleted } && "bowl" in saved().favorites)
        ui.onNodeWithText("Undo").performClick()
        waitSaved { it.food("bowl").deleted && it.trashCount == 3 }
        ui.onAllNodesWithText("Restore").onLast().performScrollTo().performClick()
        waitSaved { it.trashCount == 2 }
        ui.waitForIdle()
        ui.onAllNodesWithText("Restore").onLast().performScrollTo().performClick()
        waitFor("Back in Lunch · " + day.named(today))
        assertEquals(listOf(rice), saved().log)
    }

    @Test
    fun nothingIsGoneForGoodWithoutTheQuestion() {
        val start = seed().catalogUpdate().trashFood("bowl", today).trashFood("cup", today).trashFood("atta", today)
        load(start)
        kitchen()
        icon("Trash")
        icon("Delete Protein oats for good")
        waitFor("Protein oats will be gone for good.")
        ui.onNodeWithText("Cancel").performClick()
        assertEquals(3, saved().trashCount)
        icon("Delete Protein oats for good")
        waitFor("Protein oats will be gone for good.")
        ui.onNodeWithText("Delete for good").performClick()
        waitSaved { it.trashCount == 2 }
        assertTrue(saved().foods.none { it.key == "bowl" })
        assertFalse(shown("Undo"))
        tap("Empty trash")
        waitFor("2 items will be gone for good.")
        ui.onNode(hasText("Empty trash") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        waitFor("Nothing here.")
        assertNull(saved().trash)
        ui.onNodeWithContentDescription("Back").performClick()
        waitFor("Search your kitchen")
    }

    @Test
    fun foodOnALaterDayIsFoundAndMovedBack() {
        val start = seed().catalogUpdate().put(today.plusDays(2).toString(), 2, Portion("rice", 200.0, "g"))
            .put(today.plusDays(9).toString(), 0, Portion("egg", 1.0, "egg"))
        load(start)
        waitFor("2 foods are on later days")
        ui.onNodeWithText("Show").performClick()
        waitFor(today.plusDays(2).named(today))
        ui.onAllNodesWithText("Move").onFirst().performClick()
        waitFor("Move to")
        // It starts at today, and goes no further.
        ui.onNodeWithText(today.named()).assertExists()
        ui.onNodeWithContentDescription("Next day").assertIsNotEnabled()
        ui.onNode(hasText("Lunch") and hasAnyAncestor(hasTestTag("entry destination"))).performClick()
        waitFor("Food moved")
        assertEquals(today.toString(), saved().log.first { it.portion.food == "rice" }.date)
        ui.waitForIdle()
        ui.onNodeWithText("Egg.").pull()
        waitFor("No food is on a later day.")
        assertEquals("egg", saved().trash!!.single().entry!!.portion.food)
        ui.onNodeWithContentDescription("Back").performClick()
        waitFor("Calories remaining")
        assertFalse(shown("later day"))
    }

    @Test
    fun aFoodInTheDiaryIsNeverCopiedToALaterDay() {
        load(seed().catalogUpdate().put(today.toString(), 0, Portion("egg", 1.0, "egg")))
        icon("Actions for Egg. • Boiled.")
        ui.onNodeWithText("Copy to").performClick()
        ui.onNodeWithContentDescription("Next day").assertIsNotEnabled()
        ui.onNodeWithContentDescription("Previous day").performClick()
        ui.onNodeWithText(today.minusDays(1).named()).assertExists()
        ui.onNodeWithContentDescription("Next day").assertIsEnabled()
    }
}
