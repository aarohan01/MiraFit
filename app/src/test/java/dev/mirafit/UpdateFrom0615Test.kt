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

/** The app itself, opened on what 0.6.15 left in its database. See [SavedBy0615Test] for what the diary holds. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UpdateFrom0615Test {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val app = RuntimeEnvironment.getApplication()
    private val json = javaClass.getResourceAsStream("/saved0615.json")!!.bufferedReader().readText()

    @After
    fun reset() {
        runBlocking(Dispatchers.IO) { LocalDb.open(app).snapshots().clearRows() }
    }

    private fun waitFor(s: String) =
        ui.waitUntil(20000) { ui.onAllNodesWithText(s, substring = true).fetchSemanticsNodes().isNotEmpty() }

    private fun saved() = decode(runBlocking(Dispatchers.IO) { LocalDb.open(app).snapshots().get()!!.json })

    @Test
    fun theDiaryOpensAndTheFirstChangeKeepsEverything() {
        waitFor("Breakfast")
        runBlocking(Dispatchers.IO) { LocalDb.open(app).snapshots().save(Snapshot(json = json)) }
        ui.activityRule.scenario.recreate()
        waitFor("Midnight")
        waitFor("2,150")
        waitFor("1 food is on a later day")
        val before = decode(json)
        ui.reveal(ui.onNodeWithText("Record fast")).performClick()
        ui.waitForSave { saved().fasts != null }
        // Since 0.7.12 the foods that the USDA lists have its units too.
        assertEquals(before.copy(fasts = setOf(LocalDate.now().toString())).catalogUpdate(app), saved())
        assertEquals(before.foods, before.foods.map { old -> saved().food(old.key).let { it.copy(units = it.units.filterKeys { unit -> unit in old.units }) } })
        ui.onNode(hasText("Kitchen") and hasClickAction()).performClick()
        waitFor("Oat bowl")
    }
}
