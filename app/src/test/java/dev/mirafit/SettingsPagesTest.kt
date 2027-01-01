package dev.mirafit

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What the lines of Settings say about the pages behind them. */
class SettingsTextTest {
    private val today = LocalDate.of(2026, 12, 25)

    @Test
    fun theLinesSayHowThingsStand() {
        val d = seed()
        assertEquals("6 meals", d.mealsText())
        assertEquals("5 meals, 1 hidden", d.withMealToggled(1).mealsText())
        assertEquals("Activity as a grid, rolling dates", d.displayText())
        assertEquals(
            "No Activity, calendar dates",
            d.copy(diaryHealthLayout = "OFF", reportDates = "CALENDAR").displayText(),
        )
        assertEquals("Empty", trashText(0))
        assertEquals("1 item, kept for 30 days", trashText(1))
        assertEquals("3 items, kept for 30 days", trashText(3))
    }

    @Test
    fun theBackupLineNamesWhatNeedsAttention() {
        fun line(state: BackupState) = state.line(today)
        assertEquals("Automatic backups are off" to true, line(BackupState(last = today)))
        assertEquals("Waiting for the first backup" to false, line(BackupState(automatic = true)))
        assertEquals("Backed up today" to false, line(BackupState(automatic = true, last = today)))
        assertEquals("Backed up yesterday" to false, line(BackupState(automatic = true, last = today.minusDays(1))))
        assertEquals("Backed up Dec 20, 2026" to false, line(BackupState(automatic = true, last = today.minusDays(5))))
        assertEquals("The last backup failed" to true, line(BackupState(automatic = true, failed = true, last = today)))
    }

    @Test
    fun theBackupPageSaysWhereAndWhen() {
        val off = backupStatus(null, null, today)
        assertEquals("Not backing up", off.title)
        assertEquals("There is no copy of your diary yet.", off.note)
        assertFalse(off.good)
        assertEquals("The last copy is from yesterday.", backupStatus(null, today.minusDays(1), today).note)
        val at = today.atTime(8, 10)
        val drive = AutoBackup("Google Drive", true, last = at)
        val done = backupStatus(drive, today, today)
        assertTrue(done.done)
        assertEquals("Today, " + at.clock() + ", to Google Drive", done.note)
        assertTrue(backupStatus(drive.copy(leftovers = true), today, today).note.endsWith("could not be removed."))
        // A backup that was just asked for has not been made yet, and neither has the first one.
        for (waiting in listOf(drive.copy(waiting = true), drive.copy(last = null)))
            backupStatus(waiting, today, today).let {
                assertEquals("Waiting to back up", it.title)
                assertTrue(it.good && !it.done)
            }
        val failed = backupStatus(AutoBackup("MiraFit folder", false, failed = true, last = at), today, today)
        assertEquals("The last backup failed", failed.title)
        assertEquals("Check that MiraFit folder can still be used. The last copy is from today.", failed.note)
    }

    @Test
    fun healthSaysWhenItWasSynced() {
        val some = HealthAccess(true, setOf(HealthMetric.STEPS))
        assertEquals("Limited access", healthText(some, null, today))
        val at = today.atTime(9, 24)
        assertEquals("Limited access, synced " + at.clock(), healthText(some, at, today))
        assertEquals("Limited access, synced yesterday", healthText(some, at.minusDays(1), today))
        assertEquals("Not connected", healthText(HealthAccess(true, emptySet()), at, today))
    }

    @Test
    fun theMacrosAreComparedWithTheCalorieGoal() {
        val d = seed().copy(goal = 1800.0, protein = 140.0, carbohydrateGoal = 175.0, fatGoal = 60.0)
        fun of(goal: Double) = d.copy(goal = goal).goalsOn(today, today.atStartOfDay(ZoneId.of("UTC")), NO_HEALTH)
        assertEquals(listOf(560.0, 700.0, 540.0), of(1800.0).macroCalories())
        assertEquals("Protein, carbs and fat add up to 1,800 kcal.", of(1800.0).macroText())
        assertEquals("Protein, carbs and fat add up to 1,800 kcal.", of(1820.0).macroText())
        assertTrue(of(1500.0).macroText().endsWith("1,800 kcal, 300 over your calorie goal."))
        assertTrue(of(2000.0).macroText().endsWith("1,800 kcal, 200 under your calorie goal."))
    }

    @Test
    fun aDiaryFromAFileSaysWhatItHolds() {
        val none = seed()
        val foods = none.foods.count { !it.deleted && !it.catalogOnly }
        assertEquals("0 entries, and $foods foods and recipes", none.contents())
        val one = none.put("2026-12-20", 0, Portion("egg", 1.0, "egg"))
        assertEquals("1 entry, up to Dec 20, 2026, and $foods foods and recipes", one.contents())
    }
}

/** The pages of Settings, and the files they save and open. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsPagesTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private val uri = Uri.parse("content://files/chosen")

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

    private fun saved(): Diary? {
        val c = ui.activity.applicationContext
        return runBlocking(Dispatchers.IO) { LocalDb.open(c).snapshots().get() }?.let { decode(it.json) }
    }

    private fun page(name: String) {
        waitFor("Breakfast")
        tap("Settings")
        tap(name)
    }

    /** Answers the file picker that is open. */
    private fun choose() {
        ui.waitForIdle()
        val asked = checkNotNull(shadowOf(ui.activity).nextStartedActivityForResult)
        ui.runOnUiThread {
            shadowOf(ui.activity).receiveResult(asked.intent, Activity.RESULT_OK, Intent().setData(uri))
        }
    }

    @Test
    fun everyLineOpensItsPageAndBackReturns() {
        waitFor("Breakfast")
        tap("Settings")
        val inside =
            mapOf(
                "Goals" to "What the colors mean",
                "Meals" to "Tap an icon or a name to change it.",
                "Health Connect" to "Manual entries",
                "Appearance" to "Motion",
                "Diary and Reports" to "Dates in Reports",
                "Backup" to "Not backing up",
                "Mira requests" to "Paste a request",
                "Privacy" to "Taking it back",
                "Version" to "MiraFit Debug (this app)",
            )
        for ((page, text) in inside) {
            tap(page)
            waitFor(text)
            ui.onNodeWithText("Kitchen").assertDoesNotExist()
            ui.onNodeWithContentDescription("Back").performClick()
            waitFor("Tracking")
        }
        assertTrue(shown("Automatic backups are off"))
        assertTrue(shown("Empty"))
    }

    @Test
    fun anExportSaysHowItWentWhereItWasTapped() {
        page("Backup")
        val file = ByteArrayOutputStream()
        shadowOf(ui.activity.contentResolver).registerOutputStream(uri, file)
        shadowOf(ui.activity.contentResolver).registerInputStreamSupplier(uri) { ByteArrayInputStream(file.toByteArray()) }
        tap("Export for a spreadsheet")
        choose()
        waitFor("Saved and checked")
        ui.onNode(hasText("Export for a spreadsheet") and hasText("Saved and checked")).assertExists()
        assertEquals(csv(seed().catalogUpdate()).lines().first(), file.toString().lines().first())
        assertTrue(shown("JSON file, not encrypted"))
    }

    @Test
    fun aBackupIsOpenedWithItsPassphrase() {
        page("Backup")
        val other = seed().put("2026-12-20", 0, Portion("egg", 1.0, "egg"))
        val bytes = backup(other, "sample-key-1234")
        shadowOf(ui.activity.contentResolver).registerInputStreamSupplier(uri) { ByteArrayInputStream(bytes) }
        tap("Restore from a backup")
        choose()
        waitFor("Enter the passphrase")
        val open = ui.onNodeWithText("Open the file")
        open.assertIsNotEnabled()
        val field = ui.onNode(hasSetTextAction() and hasText("Passphrase"))
        field.performTextInput("wrong")
        waitFor("5 more characters")
        open.assertIsNotEnabled()
        field.performTextReplacement("wrong-key-1234")
        open.assertIsEnabled().performClick()
        waitFor("It could not be opened.")
        // Nothing has to be chosen again.
        field.performTextReplacement("sample-key-1234")
        open.performClick()
        waitFor("Replace diary?")
        assertTrue(shown("1 entry, up to Dec 20, 2026"))
        ui.onNodeWithText("Replace diary").performClick()
        waitFor("Backup restored")
        assertEquals("egg", saved()!!.log.single().portion.food)
        waitFor("Undo the last restore")
    }
}
