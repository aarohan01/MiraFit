package dev.mirafit

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.google.gson.*
import java.io.IOException
import java.net.SocketTimeoutException
import java.time.*
import java.time.temporal.WeekFields
import java.util.Locale
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What the review of 0.6.18 found, apart from the screens. */
class Fixes070Test {
    private val day = LocalDate.of(2026, 12, 20)
    private val asked = askForProduct

    @After
    fun reset() {
        askForProduct = asked
    }

    @Test
    fun aCommaIsADecimalPoint() {
        assertEquals("1.5", withDot("1,5", "1"))
        assertEquals("1.", withDot("1,", "1"))
        assertEquals("0.25", withDot("0,25", ""))
        assertEquals("72.500", withDot("72,500", "72500"))
        assertEquals("1250", withDot("1,250", ""))
        assertEquals("1250.5", withDot("1,250.5", ""))
        assertEquals("1.250", withDot("1.250", ""))
        // Two of them are left for the person to see.
        assertEquals("1.5,", withDot("1.5,", "1.5"))
    }

    @Test
    fun readingsHaveOneLimit() {
        val d = seed()
        assertEquals(1000.0, d.recordWeight(day, 1000.0).health.getValue("$day").kg!!, 0.0)
        assertTrue(runCatching { d.recordWeight(day, 1000.5) }.isFailure)
        assertTrue(Reading(kg = 82.0, steps = 9000.0, sleepMinutes = 420.0).possible)
        val wrong = listOf(
            Reading(kg = 1001.0), Reading(kg = 0.0), Reading(sleepMinutes = -5.0), Reading(workoutCalories = -3.0),
            Reading(steps = 1.5), Reading(burn = 1e8), Reading(active = Double.NaN),
        )
        for (r in wrong) assertFalse("$r", r.possible)
        val file = healthFile(d.copy(health = mapOf("$day" to Reading(sleepMinutes = -5.0))), "long enough")
        assertTrue(runCatching { readHealthFile(file, "long enough") }.isFailure)
        // A diary that has more from an older version still opens.
        val old = d.copy(health = mapOf("$day" to Reading(kg = 5000.0)))
        assertEquals(old.health, openDiary(encode(old)).diary.health)
    }

    @Test
    fun weeksBeginOnMondayEverywhere() {
        for (phone in listOf(Locale.US, Locale("en", "IN"), Locale("hi", "IN"), Locale.GERMANY, Locale("ar", "EG"))) {
            val calendar = mondayFirst(phone)
            assertEquals("$phone", DayOfWeek.MONDAY, WeekFields.of(calendar).firstDayOfWeek)
            assertEquals(phone.language, calendar.language)
        }
        assertEquals(Locale.GERMANY, mondayFirst(Locale.GERMANY))
    }

    @Test
    fun noAnswerInTimeIsNoMissingConnection() = runBlocking {
        askForProduct = { throw SocketTimeoutException() }
        assertTrue(runCatching { findProduct("8901234567890") }.exceptionOrNull() is ProductsBusy)
        askForProduct = { throw IOException() }
        assertFalse(runCatching { findProduct("8901234567890") }.exceptionOrNull() is ProductsBusy)
    }

    @Test
    fun aCopyThatDiffersIsRemoved() {
        val lying = mutableMapOf<String, ByteArray>()
        fun store(broken: Boolean) = object : BackupStore {
            override fun write(name: String, bytes: ByteArray) = name.also { lying[it] = bytes }
            override fun read(ref: String, limit: Int) = lying.getValue(ref).let { if (broken) it.dropLast(1).toByteArray() else it }
            override fun drop(ref: String) { lying -= ref }
        }
        assertTrue(runCatching { safeWrite(store(true), "a", byteArrayOf(1, 2, 3)) }.isFailure)
        assertTrue(lying.isEmpty())
        assertEquals("b", safeWrite(store(false), "b", byteArrayOf(1, 2, 3)))
        assertEquals(setOf("b"), lying.keys)
    }

    @Test
    fun whatAFileLeavesOutIsEmpty() {
        val d = seed().catalogUpdate().put("$day", 0, Portion("rice", 100.0, "g"))
        for (key in listOf("favorites", "applied", "hidden", "complete", "health")) {
            val opened = openDiary(changed(d) { remove(key) }).diary
            opened.catalogUpdate().forExport(day)
            assertEquals(key, 0, opened.favorites.size.takeIf { key == "favorites" } ?: 0)
            assertEquals(1, opened.log.size)
        }
        val opened = openDiary(changed(d) { getAsJsonArray("foods").forEach { it.asJsonObject.remove("note") } }).diary
        assertTrue(opened.foods.all { it.note == "" })
        assertEquals(d.log, opened.log)
    }

    private fun changed(d: Diary, change: JsonObject.() -> Unit) =
        JsonParser.parseString(encode(d)).asJsonObject.apply(change).toString()
}

/** The same for what is on the screen. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Fixes070ScreensTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private val today = LocalDate.now()
    private val app
        get() = RuntimeEnvironment.getApplication()

    @After
    fun reset() {
        draftPrefs(app).edit().clear().commit()
        ingredientDrafts(app).edit().clear().commit()
        java.io.File(app.filesDir, "food-photos").deleteRecursively()
        runBlocking(Dispatchers.IO) { LocalDb.open(app).snapshots().clearRows() }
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

    private fun saved(): Diary = decode(runBlocking(Dispatchers.IO) { LocalDb.open(app).snapshots().get()!!.json })

    private fun load(d: Diary) {
        waitFor("Breakfast")
        runBlocking(Dispatchers.IO) { LocalDb.open(app).snapshots().save(Snapshot(json = encode(d))) }
        ui.activityRule.scenario.recreate()
        waitFor("Breakfast")
        ui.waitForIdle()
    }

    private fun place(s: String): Rect = ui.onNodeWithText(s, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    private fun lines(s: String): Int {
        val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        ui.onNodeWithText(s, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        return layouts.single().lineCount
    }

    @Test
    fun twoHeartsInARowAreBothSaved() {
        load(seed().catalogUpdate().copy(favorites = emptySet()))
        press("Kitchen")
        val hearts = ui.onAllNodes(hasContentDescription("Favorite ", substring = true) and hasClickAction()).fetchSemanticsNodes().take(3)
        val names = hearts.map { it.config[SemanticsProperties.ContentDescription].first().removePrefix("Favorite ") }
        assertEquals(3, names.size)
        ui.runOnUiThread { hearts.forEach { checkNotNull(it.config[SemanticsActions.OnClick].action)() } }
        fun now() = ui.waitForIdle().let { saved() }.let { d -> d.favorites.map { d.food(it).name } }
        runCatching { ui.waitUntil(5000) { now().size == names.size } }
        assertEquals(names.sorted(), now().sorted())
    }

    @Test
    fun aFoodOnALaterDayIsDeletedFromItsMenu() {
        load(seed().quick(today.plusDays(2), 0, "Party", 900.0, 10.0))
        press("Show")
        waitFor("Food can’t be logged ahead")
        icon("Actions for Party")
        press("Delete")
        waitFor("Food deleted")
        ui.waitForSave { saved().log.isEmpty() }
        press("Undo")
        ui.waitForSave { saved().log.size == 1 }
    }

    /** Where the calendar in view has the letter of a day. */
    private fun column(day: String) =
        ui.onAllNodesWithContentDescription(day, useUnmergedTree = true).onFirst().fetchSemanticsNode().boundsInWindow.left

    @Test
    fun theCalendarsBeginOnMonday() {
        load(seed())
        icon("Select date")
        assertTrue(column("Monday") < column("Tuesday") && column("Saturday") < column("Sunday"))
        press("Today")
        press("Reports")
        icon("Custom range")
        assertTrue(column("Monday") < column("Tuesday") && column("Saturday") < column("Sunday"))
    }

    @Test
    fun aCommaTurnsIntoADotWhileTyping() {
        load(seed())
        icon("Add to Lunch")
        press("Quick add")
        field("Calories").performTextInput("99")
        field("Calories").performTextInput(",")
        field("Calories").performTextInput("5")
        assertEquals("99.5", typed("Calories"))
    }

    @Test
    fun aPhotoIsOnlyKeptOnceTheBackupIsUsed() {
        val folder = java.io.File(app.filesDir, "food-photos")
        val id = "0123456789abcdef"
        val next = Restorable(openBackup(backup(seed(), "long enough", mapOf(id to byteArrayOf(1, 2, 3))), "long enough"), emptyMap())
        assertEquals(setOf(id), next.photos.keys)
        assertTrue(folder.listFiles().isNullOrEmpty())
    }

    @Test
    @Config(qualifiers = "w280dp-h653dp-xhdpi")
    fun aNarrowScreenBreaksNoWords() {
        load(seed().catalogUpdate())
        press("Kitchen")
        icon("Add to Kitchen")
        press("New ingredient")
        assertEquals(1, lines("Scan"))
        assertTrue(place("New ingredient").right <= place("Scan").left)
        icon("Back")
        press("Settings")
        press("Goals")
        waitFor("Protein, carbs and fat")
        // The unit stands inside the field.
        val calories = field("Calories").fetchSemanticsNode().boundsInRoot
        assertTrue("$calories", calories.right <= 288 * 2)
    }
}
