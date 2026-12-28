package dev.mirafit

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import java.io.File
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

private val today = LocalDate.of(2026, 12, 28)

/** What the search in Settings finds, by word and by meaning. */
class SettingWordsTest {
    private fun file(name: String) = File("src/main/assets/$name").readLines()

    private val words = SettingWords(file("settings-words.tsv").asSequence(), file("settings-meaning.tsv").asSequence())
    private val fixed = seed()
    private val losing = seed().withDirection(today, 80.0, Direction.LOSE).withTarget(today, 80.0, 72.0)

    private fun search(query: String, d: Diary = fixed) = words.search(settingPlaces(d, today, false), query)

    private fun named(query: String, d: Diary = fixed) = search(query, d).named.map { it.title }

    private fun all(query: String) = search(query).run { named + similar }.map { it.title }

    @Test
    fun everySettingHasItsWordsAndTheMeaningsBelongToThem() {
        val known = listOf(fixed, losing).flatMap { settingPlaces(it, today, true) }.map { it.known }.toSet()
        assertEquals("Words for a setting that isn't there", emptySet<String>(), words.titles - known)
        val own = (privacy.map { it.first } + fixed.categories + palettes.map { it.name }).toSet()
        assertEquals("A setting without words", emptySet<String>(), known - words.titles - own)
        // Otherwise run tools/settings-search/meaning.py again.
        assertEquals(file("settings-words.tsv").map { it.substringBefore('\t') }, file("settings-meaning.tsv").first().split('\t'))
    }

    @Test
    fun theNameComesFirstAlsoWhileItIsTyped() {
        for (typed in listOf("v", "vib", "Vibration", " vibration "))
            assertTrue(typed, "Vibration" in named(typed))
        assertEquals("Vibration", named("vibr").first())
        assertEquals("Corners", named("corner").first())
        assertEquals(listOf("Appearance", "Dark themes", "Light themes"), named("themes").sorted())
        assertEquals("Trash", named("trash").first())
        assertEquals("Breakfast", named("breakfast").first())
        assertEquals("Backup", named("backup").first())
    }

    @Test
    fun otherWordsForASettingFindIt() {
        val expected = mapOf(
            "night mode" to LIGHT_OR_DARK,
            "how do I turn on dark mode?" to LIGHT_OR_DARK,
            "haptic" to "Vibration",
            "excel" to SPREADSHEET,
            "gallery" to "Choose photo from",
            "recycle bin" to TRASH,
            "rename a meal" to MEALS,
            "AI" to MIRA,
            "delete" to TRASH,
            "monday" to "Dates in Reports",
            "new phone" to RESTORE,
        )
        for ((typed, title) in expected) assertTrue("$typed: ${named(typed)}", title in named(typed))
    }

    @Test
    fun wordsWithTheSameMeaningFindIt() {
        val expected = mapOf(
            "noise" to "Vibration",
            "make it stop trembling" to "Vibration",
            "insomnia" to "Sleep",
            "nap" to "Sleep",
            "jogging" to "Steps",
            "beef" to "Protein",
            "selfie" to "Choose photo from",
            "garmin" to HEALTH,
            "obese" to "Calorie goal",
            "upgrade" to VERSION,
            "hacker" to PRIVACY,
            "circle" to "Corners",
        )
        for ((typed, title) in expected) {
            assertFalse("$typed is only close in meaning", title in named(typed))
            assertTrue("$typed: ${all(typed)}", title in all(typed))
        }
    }

    @Test
    fun whatHasNothingToDoWithSettingsFindsNothing() {
        for (typed in listOf("xyzzy", "football", "birthday cake recipe idea", "?", "")) assertEquals(typed, emptyList<String>(), all(typed))
    }

    @Test
    fun theWeightGoalIsWhereTheDiaryHasIt() {
        fun target(d: Diary) = search("target weight", d).named.first()
        // With a fixed goal the choice By weight comes first.
        assertEquals(GOALS to "Calorie goal", target(fixed).run { page to line })
        assertEquals(PLAN to "Target weight", target(losing).run { page to line })
        assertTrue(OFF_THE_PLAN in named("adjust plan", losing))
        val gaining = seed().withDirection(today, 80.0, Direction.GAIN)
        assertEquals("Extra a day", named("surplus", gaining).first())
        assertEquals(PLAN, search("target weight", seed().withDirection(today, 80.0, Direction.KEEP)).run { named + similar }.first().page)
    }
}

/** The search on the screen, and where its results lead. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsSearchTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @After
    fun reset() = runBlocking(Dispatchers.IO) { LocalDb.open(RuntimeEnvironment.getApplication()).snapshots().clearRows() }

    private fun waitFor(s: String) = ui.waitUntil(20000) { ui.onAllNodesWithText(s, substring = true).fetchSemanticsNodes().isNotEmpty() }

    private fun openSettings() {
        waitFor("Breakfast")
        ui.onNode(hasText("Settings") and hasClickAction()).performClick()
        waitFor("Tracking")
    }

    private val field = hasSetTextAction() and hasText("Search settings")

    private fun type(s: String) {
        ui.onNode(hasSetTextAction()).performScrollTo().performTextReplacement(s)
        ui.waitForIdle()
    }

    private fun result(place: SettingPlace) = hasText(place.title) and hasText(place.under) and hasClickAction()

    private fun inSight(s: String) = ui.onAllNodesWithText(s).run { fetchSemanticsNodes().indices.any { runCatching { get(it).assertIsDisplayed() }.isSuccess } }

    @Test
    fun aResultOpensThePageAtItsLineAndBackReturnsToTheResults() {
        openSettings()
        ui.onNode(field).assertIsNotFocused()
        type("buzz")
        waitFor("Vibration")
        ui.onNodeWithText("Tracking").assertDoesNotExist()
        ui.onNode(hasText("Vibration") and hasText("Appearance")).performClick()
        waitFor("Dark themes")
        // It is far down the page.
        ui.waitUntil(20000) { inSight("Vibration") }
        ui.onNodeWithContentDescription("Back").performClick()
        waitFor("buzz")
        ui.onNode(hasText("Vibration") and hasText("Appearance")).assertExists()
        ui.onNodeWithContentDescription("Clear search").performClick()
        waitFor("Tracking")
    }

    @Test
    fun closeMeaningsStandUnderSimilarAndNonsenseSaysSo() {
        openSettings()
        type("insomnia")
        waitFor("Similar")
        ui.onNode(hasText("Sleep") and hasText("Goals")).assertExists()
        type("xyzzy")
        waitFor("No matching settings")
    }

    /** Every page is opened once for each of its lines, except for the themes, which all work alike. */
    private fun everyLineIsThere(part: (SettingPlace) -> Boolean) {
        openSettings()
        val themes = palettes.map { it.name }.drop(1)
        val places = settingPlaces(seed(), LocalDate.now(), false).filter { it.title !in themes && part(it) }
        assertTrue(places.isNotEmpty())
        for (place in places) {
            type(place.title)
            ui.waitUntil(20000) { ui.onAllNodes(result(place)).fetchSemanticsNodes().isNotEmpty() }
            ui.onAllNodes(result(place)).onFirst().performScrollTo().performClick()
            ui.waitForIdle()
            val line = when (place.line) {
                null -> place.page
                AUTOMATIC -> "Turn on automatic backups"
                LIGHT_OR_DARK -> "Follow phone"
                else -> place.line!!
            }
            ui.waitUntil("${place.title} on ${place.page}", 20000) { inSight(line) }
            ui.onNodeWithContentDescription("Back").performClick()
            ui.waitForIdle()
        }
    }

    @Test fun everyGoalIsWhereTheSearchSays() = everyLineIsThere { it.page == GOALS }

    @Test fun everyLineOfMealsAndHealthIsWhereTheSearchSays() = everyLineIsThere { it.page == MEALS || it.page == HEALTH }

    @Test fun everyLineOfTheAppIsWhereTheSearchSays() = everyLineIsThere { it.page == APPEARANCE || it.page == DISPLAY }

    @Test
    fun everyLineOfTheDataIsWhereTheSearchSays() =
        everyLineIsThere { it.page in listOf(BACKUP, TRASH, MIRA, PRIVACY, VERSION) }
}
