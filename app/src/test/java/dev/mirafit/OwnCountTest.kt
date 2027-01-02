package dev.mirafit

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import java.io.File
import java.time.*
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** MiraFit's own count in the whole app, with made-up readings: the day of the switch, Reports, and the goal. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h892dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OwnCountTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val app get() = RuntimeEnvironment.getApplication()
    private val today: LocalDate = LocalDate.now()
    private val access = HealthAccess(true, HealthMetric.entries.toSet())
    private val path by lazy { File(app.cacheDir, "count-" + id() + ".txt") }
    private val woman = Body(172.0, "1990-05-14", FEMALE)
    private val rest = seed().copy(body = woman).restOn(today, 74.0)!!

    private fun share(pages: HealthPages?) =
        HealthPages::class.java.getDeclaredField("shared").apply { isAccessible = true }.set(null, pages?.let { app.applicationContext to it })

    private fun shown(s: String) = ui.onAllNodesWithText(s, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(s: String) = ui.waitUntil("\"$s\" is shown", 20000) { shown(s) }

    private fun saved(): Diary = decode(runBlocking(Dispatchers.IO) { LocalDb.open(app).snapshots().get() }!!.json)

    private fun tap(s: String) {
        ui.onAllNodes(hasText(s) and hasClickAction()).onFirst().run { runCatching { performScrollTo() }; performClick() }
        ui.waitForIdle()
    }

    private fun tab(name: String) = ui.onNode(hasText(name) and hasClickAction()).performClick()

    private fun texts() =
        ui.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true).fetchSemanticsNodes()
            .flatMap { it.config[SemanticsProperties.Text] }.map { it.text }

    private fun snap(name: String, dialog: Boolean = false) {
        ui.waitForIdle()
        val image = ui.runOnUiThread {
            (if (dialog) org.robolectric.shadows.ShadowDialog.getLatestDialog().window!! else ui.activity.window).decorView.let { v ->
                android.graphics.Bitmap.createBitmap(v.width, v.height, android.graphics.Bitmap.Config.ARGB_8888).also { v.draw(android.graphics.Canvas(it)) }
            }
        }
        File("build/previews/$name.png").apply { parentFile!!.mkdirs() }.outputStream()
            .use { image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Health Connect has 2,100 and 400 on every day, and the records say 310 of movement. */
    private fun open(change: Diary.() -> Diary) {
        waitFor("Breakfast")
        runBlocking(Dispatchers.IO) { LocalDb.open(app).snapshots().save(Snapshot(json = encode(seed().change().validate()))) }
        val pages = HealthPages(path, CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate), { access }, { true }) { metric, from, until ->
            val value = when (metric) {
                HealthMetric.STEPS -> 7200.0
                HealthMetric.WEIGHT -> 74.0
                HealthMetric.ACTIVE, HealthMetric.SLEEP -> 400.0
                HealthMetric.TOTAL -> 2100.0
                HealthMetric.WORKOUT -> 0.0
            }
            val days = (0L..90L).map { today.minusDays(it) }.filter { it in from..until }
            HealthTimeline(access, mapOf(metric to days.map { HealthSample(value, it, "Zepp") }), checkedAt = LocalDateTime.now())
        }
        pages.moves.read = { from, until ->
            MoveRecords(
                generateSequence(from) { it.plusDays(1) }.takeWhile { it <= until }
                    .map { it.atStartOfDay(ZoneId.systemDefault()).toInstant() }.map { EnergyPiece(it, it.plusSeconds(60), ZEPP, 310.0) }.toList()
            )
        }
        share(pages)
        ui.activityRule.scenario.recreate()
        waitFor("Breakfast")
    }

    @After
    fun reset() {
        app.getSharedPreferences("health-setup", 0).edit().clear().commit()
        runBlocking(Dispatchers.IO) { LocalDb.open(app).snapshots().clearRows() }
        share(null)
        path.delete()
    }

    @Test
    fun theFirstDaySwitchesByItselfAndTheGoalWithIt() {
        open { copy(body = woman, plans = listOf(GoalPlan("1900-01-01", deficit = 500.0, correction = 100.0)), macrosFollow = true) }
        ui.waitUntil(20000) { ui.waitForIdle(); saved().ownFrom == today.toString() }
        waitFor("310 kcal")
        assertFalse("The line of its own is gone", shown("own count"))
        ui.waitUntil(20000) { ui.waitForIdle(); saved().planFor(today).run { own == true && correction == 0.0 } }
        // Yesterday keeps its goal with the correction: 1,700 rest and 400 active.
        assertEquals(listOf(null, 100.0), saved().planFor(today.minusDays(1)).run { listOf(own, correction) })
        // 1,500 or so at rest for the whole day, 310 active and 500 less.
        val goal = kcalText(kotlin.math.round(rest) + 310 - 500)
        waitFor(goal)
        ui.onNodeWithText("Daily goal").performClick()
        waitFor("Rest and active by MiraFit’s count")
        snap("own-sum")
        // Steps stand beside active calories, below sleep.
        fun place(s: String) = ui.onNodeWithText(s, useUnmergedTree = true).fetchSemanticsNode().positionInRoot
        assertEquals(place("Active calories").y, place("Steps").y, 1f)
        assertEquals(place("Steps").x, place("Sleep").x, 1f)
        assertTrue(place("Sleep").y < place("Steps").y)
        snap("own-diary")
        tab("Settings")
        waitFor("Mifflin-St Jeor, active from Zepp")
        snap("own-settings")
        tap(ACTIVITY)
        waitFor("310 active")
        snap("own-activity")
        ui.onNodeWithContentDescription("Back").performClick()
        ui.waitForIdle()
        tap(GOALS)
        waitFor("Calorie goal")
        snap("own-goals")
        assertFalse("Nothing to confirm", shown("Use MiraFit’s count"))
    }

    @Test
    fun aGoalThatGoesBackToByWeightUsesTheCount() {
        open { copy(body = woman, goal = 1900.0, plans = listOf(GoalPlan("1900-01-01", deficit = 500.0), GoalPlan(today.minusDays(5).toString(), goal = 1900.0, deficit = 500.0))) }
        ui.waitUntil(20000) { ui.waitForIdle(); saved().ownFrom == today.toString() }
        assertNull("A fixed goal stays", saved().planFor(today).own)
        assertEquals(1900.0, saved().planFor(today).goal!!, 0.0)
        tab("Settings")
        tap(GOALS)
        waitFor("Calorie goal")
        tap("By weight")
        ui.waitUntil(20000) { ui.waitForIdle(); saved().planFor(today).run { goal == null && own == true } }
    }

    @Test
    fun reportsMarkTheDayAndFinishedDaysAreSaved() {
        val from = today.minusDays(3)
        open {
            copy(body = woman, ownFrom = from.toString()).run { (1L..6L).fold(this) { d, ago -> d.quick(today.minusDays(ago), 0, "Food", 1900.0, 90.0) } }
        }
        ui.waitUntil(20000) { ui.waitForIdle(); saved().ownDays?.size == 3 }
        assertEquals(OwnDay(rest, 310.0, today.toString(), COUNT_RULE), saved().ownDays!!.getValue(from.toString()))
        tab("Reports")
        waitFor("Calories burned")
        val since = "MiraFit’s own count since " + from.format(java.time.format.DateTimeFormatter.ofPattern("MMM d"))
        waitFor(since)
        ui.onNodeWithText(since).performScrollTo()
        snap("own-reports")
        tap("Nutrition")
        waitFor("Intake & total burned")
        waitFor(since)
    }

    @Test
    fun aMissingDetailIsNamedInTheDiaryOnceThePopupWasAnswered() {
        app.getSharedPreferences("health-setup", 0).edit().putBoolean("details", true).commit()
        open { copy(body = Body(readCm = 172.0)) }
        waitFor("Add birth date and sex for your own count")
        // Nothing switches, so Health Connect's numbers stay.
        waitFor("400 kcal")
        snap("own-missing")
        tap("Add birth date and sex for your own count")
        waitFor("From Health Connect")
        assertNull(saved().ownFrom)
        snap("own-about")
    }
}
