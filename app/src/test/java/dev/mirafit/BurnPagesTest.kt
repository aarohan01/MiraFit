package dev.mirafit

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The pages about burned calories and where readings come from, with made-up readings. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h892dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BurnPagesTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private val app = RuntimeEnvironment.getApplication()
    private val today: LocalDate = LocalDate.now()
    private val yesterday = today.minusDays(1)
    private val phone = "com.android.healthconnect.phone.ab12"
    private val fit = "com.google.android.apps.fitness"

    @After
    fun reset() = runBlocking(Dispatchers.IO) { LocalDb.open(app).snapshots().clearRows() }

    private fun waitFor(s: String) =
        ui.waitUntil("\"$s\" is shown", 20000) { ui.onAllNodesWithText(s, substring = true).fetchSemanticsNodes().isNotEmpty() }

    private fun saved(): Diary = decode(runBlocking(Dispatchers.IO) { LocalDb.open(app).snapshots().get() }!!.json)

    private fun waitSaved(check: (Diary) -> Boolean) = ui.waitUntil(20000) {
        ui.waitForIdle()
        check(saved())
    }

    private fun tap(s: String) {
        ui.onAllNodes(hasText(s) and hasClickAction()).onFirst().performScrollTo().performClick()
        ui.waitForIdle()
    }

    private fun at(day: LocalDate, hour: Int, minute: Int = 0): Instant = day.atTime(hour, minute).atZone(ZoneId.systemDefault()).toInstant()

    private fun piece(app: String, from: Instant, minutes: Int, kcal: Double) = EnergyPiece(from, from.plusSeconds(minutes * 60L), app, kcal)

    private fun start(change: Diary.() -> Diary = { this }) {
        val readings = (1L..20L).associate { ago ->
            today.minusDays(ago).toString() to
                Reading(68.0, 7000.0, 400.0, 1700.0, "Health Connect", "VeSync", activeSource = "Zepp", burnSource = "Google Fit")
        }
        val d = seed().catalogUpdate().copy(health = readings).change().validate()
        waitFor("Breakfast")
        val pages = HealthPages.of(app)
        pages.moves.forget()
        pages.moves.read = { from, until ->
            val days = generateSequence(from) { it.plusDays(1) }.takeWhile { it <= until && it < today }.toList()
            MoveRecords(
                days.flatMap { listOf(piece(ZEPP, at(it, 17), 30, 240.0), piece(phone, at(it, 8), 10, 30.0), piece(phone, at(it, 20), 10, 36.0)) },
                days.flatMap { day -> (8..12).map { piece(ZEPP, at(day, it), 10, 5.0) } + piece(fit, at(day, 0), 1440, 1700.0) },
                days.map { RecordedWorkout(at(it, 17), at(it, 17, 30), ZEPP, 5) },
                days.flatMap { listOf(piece(ZEPP, at(it, 14), 10, 1000.0), piece(phone, at(it, 8), 10, 700.0), piece(phone, at(it, 20), 10, 900.0)) },
            )
        }
        pages.sharing = { _, _, _ -> mapOf(ZEPP to Instant.now(), phone to Instant.now(), fit to at(today.minusDays(3), 9)) }
        runBlocking(Dispatchers.IO) { LocalDb.open(app).snapshots().save(Snapshot(json = encode(d))) }
        ui.activityRule.scenario.recreate()
        waitFor("Breakfast")
    }

    private val details: Diary.() -> Diary = { copy(body = Body(172.0, "1988-05-14", FEMALE)) }

    private fun settings(page: String) {
        ui.onNode(hasText("Settings") and hasClickAction()).performClick()
        waitFor("Tracking")
        tap(page)
    }

    private fun snap(name: String, sheet: Boolean = false) {
        ui.waitForIdle()
        val image = ui.runOnUiThread {
            (if (sheet) org.robolectric.shadows.ShadowDialog.getLatestDialog().window!! else ui.activity.window).decorView.let { v ->
                android.graphics.Bitmap.createBitmap(v.width, v.height, android.graphics.Bitmap.Config.ARGB_8888).also { v.draw(android.graphics.Canvas(it)) }
            }
        }
        File("build/previews/$name.png").apply { parentFile!!.mkdirs() }.outputStream()
            .use { image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun type(label: String, text: String) = ui.onNode(hasSetTextAction() and hasText(label)).run {
        performScrollTo()
        performClick()
        performTextReplacement(text)
        performImeAction()
    }

    private fun back() {
        // The arrow rests until a change is saved, which ends a moment after the diary is written.
        ui.waitUntil(20000) { ui.onAllNodes(hasContentDescription("Back") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithContentDescription("Back").performClick()
        ui.waitForIdle()
    }

    @Test
    fun theDetailsAndTheFormulaAreSavedAndEachShowsItsResult() {
        start()
        ui.onNode(hasText("Settings") and hasClickAction()).performClick()
        waitFor("Needs your height, birth date, and sex")
        snap("burn-settings")
        tap(ABOUT_ME)
        waitFor("Used for")
        // Inches can come first. They wait for the feet.
        type("And inches", "8")
        ui.waitForIdle()
        assertNull(saved().body)
        type("Height in feet", "5")
        waitSaved { it.body?.cm != null }
        assertEquals(172.72, saved().body!!.cm!!, 1e-9)
        waitFor("173 cm")
        tap("Female")
        waitSaved { it.body?.sex == FEMALE }
        tap("Choose")
        waitFor("Select")
        ui.onNodeWithText("Select").performClick()
        waitSaved { it.body?.born != null }
        // 680 + 1,079.5 - 150 - 161, with the day that the calendar suggests 30 years ago.
        waitFor("Mifflin-St Jeor, 1,449 kcal a day")
        waitFor("Optional, only for Katch-McArdle")
        snap("burn-about")
        tap(RESTING)
        waitFor("Work it out with")
        ui.onNodeWithText("Body fat").assertDoesNotExist()
        tap("Katch-McArdle")
        waitFor("Until your body fat is there, Mifflin-St Jeor is used.")
        type("Body fat", "25")
        waitFor("1,472 kcal")
        waitSaved { it.restPlan(today).run { formula == RestBy.KATCH && fat == 25.0 } }
        snap("burn-resting")
        tap("My own number")
        waitFor("Until you type your number")
        type("My own number", "1550")
        waitSaved { it.restOn(today, null) == 1550.0 }
        assertEquals("One plan for one day", 1, saved().rests!!.size)
        assertEquals("The calorie goal stays", 1800.0, saved().goal, 0.0)
        // An emptied height is gone.
        back()
        waitFor("Used for")
        ui.onNode(hasSetTextAction() and hasText("Height in feet")).performScrollTo().performClick().performTextReplacement("")
        ui.onNode(hasSetTextAction() and hasText("Height in feet")).performImeAction()
        waitSaved { it.body!!.cm == null && it.body!!.sex == FEMALE }
    }

    @Test
    fun theActivityOfADayFollowsTheOrder() {
        start(details)
        settings(HEALTH)
        waitFor("Zepp, then this phone")
        snap("burn-health")
        tap(ACTIVE_FROM)
        waitFor("Order of the apps")
        waitFor("The total calories of Google Fit are left out")
        waitFor("This phone counts by its steps")
        ui.onNodeWithContentDescription("Move This phone up").performClick()
        waitSaved { it.sources.order(today, HealthMetric.ACTIVE)?.apps == listOf(phone, ZEPP) }
        ui.onNodeWithContentDescription("Use Zepp").performClick()
        waitSaved { it.sources.order(today, HealthMetric.ACTIVE)?.off == setOf(ZEPP) }
        ui.waitForIdle()
        ui.onNodeWithContentDescription("Use This phone").assertIsNotEnabled()
        snap("burn-active-order")
        assertNull("Earlier days stay", saved().sources.order(yesterday, HealthMetric.ACTIVE))
        tap("Reset to default")
        waitSaved { it.sources == null }
    }

    @Test
    fun stepsSleepAndWeightHaveAnOrderOnlyWhenItIsChosen() {
        start()
        settings(HEALTH)
        for ((page, metric) in sourcePages - ACTIVE_FROM) {
            waitFor("Where readings come from")
            tap(metric.title)
            waitFor("My own order")
            ui.onNodeWithText("Order of the apps").assertDoesNotExist()
            tap("My own order")
            waitSaved { it.sources.order(today, metric) != null }
            waitFor("Google Fit")
            if (page == STEPS_FROM) snap("burn-steps")
            ui.onNodeWithContentDescription("Move Google Fit up").performScrollTo().performClick()
            waitSaved { it.sources.order(today, metric)?.apps == listOf(fit, ZEPP, phone) }
            back()
            waitFor("Google Fit, then Zepp, then this phone")
            tap(metric.title)
            waitFor("My own order")
            tap("Reset to default")
            waitSaved { it.sources.order(today, metric) == null }
            back()
        }
    }

    @Test
    fun bothCountsStandBesideEachOtherAndAForgottenWorkoutCounts() {
        start(details)
        settings(ACTIVITY)
        waitFor("From Zepp, then this phone")
        snap("burn-activity")
        tap(BURNED)
        waitFor("Where active comes from")
        waitFor("A usual day")
        fun day() = ui.onAllNodesWithContentDescription("Previous day").onFirst()
        if (ui.onAllNodesWithText("So far today", substring = true).fetchSemanticsNodes().isNotEmpty()) day().performClick()
        // 240 from the ride, 25 from strolls, and 0.0278 for each step: 1,000 others of the watch and 900 of the phone in the evening.
        waitFor("318 kcal")
        waitFor("28 kcal from steps")
        for (s in listOf("From steps", "25 kcal")) ui.onNodeWithText(s, useUnmergedTree = true).assertExists()
        // 680 + 1,075 - 190 - 161
        waitFor("1,404")
        waitFor("1,722")
        waitFor("Average of 14 finished days")
        snap("burn-page")
        ui.onNodeWithText("Indoor cycling").assertExists()
        tap("Add a workout")
        waitFor("MiraFit works out the calories")
        tap("Choose")
        ui.onAllNodesWithText("Indoor cycling").onLast().performClick()
        ui.onNode(hasSetTextAction() and hasText("Minutes")).performTextReplacement("20")
        // As fast as the last ride, 240 in 30 minutes.
        waitFor("8 kcal a minute")
        snap("burn-workout", true)
        ui.onNodeWithText("Add").assertIsNotEnabled()
        ui.onAllNodes(hasText("Choose") and hasClickAction()).onFirst().performClick()
        waitFor("Select")
        snap("burn-clock", true)
        ui.onNodeWithText("Select").performClick()
        ui.onNodeWithText("Add").performClick()
        waitSaved { it.workouts?.size == 1 }
        assertEquals(160.0, saved().workouts!!.single().kcal, 0.0)
        assertEquals(yesterday.toString(), saved().workouts!!.single().day)
        waitFor("Workout added")
        waitFor("Added by you")
        ui.waitForIdle()
        tap("Indoor cycling, 160 kcal")
        waitFor("Delete workout")
        ui.onNodeWithText("Delete workout").performClick()
        waitSaved { it.workouts == null }
    }
}
