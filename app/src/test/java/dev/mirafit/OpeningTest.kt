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
import org.robolectric.shadows.ShadowLooper

/** The Diary opens with the readings of the last visit, and the new ones come in one go without moving anything. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h892dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OpeningTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val app get() = RuntimeEnvironment.getApplication()
    private val today: LocalDate = LocalDate.now()
    private val access = HealthAccess(true, HealthMetric.entries.toSet())
    private val path by lazy { File(app.cacheDir, "opening-" + id() + ".txt") }
    private val gates = HealthMetric.entries.associateWith { CompletableDeferred<Unit>() }
    private val records = CompletableDeferred<Unit>()

    private fun share(pages: HealthPages?) =
        HealthPages::class.java.getDeclaredField("shared").apply { isAccessible = true }.set(null, pages?.let { app.applicationContext to it })

    private fun values(metric: HealthMetric, steps: Double, active: Double, total: Double) = (0L..75L).map { ago ->
        val now = ago == 0L
        val value = when (metric) {
            HealthMetric.STEPS -> if (now) steps else 7200.0
            HealthMetric.WEIGHT -> 74.0
            HealthMetric.ACTIVE -> if (now) active else 400.0
            HealthMetric.TOTAL -> if (now) total else 2100.0
            HealthMetric.SLEEP -> 400.0
            HealthMetric.WORKOUT -> 0.0
        }
        HealthSample(value, today.minusDays(ago), "Zepp")
    }

    private val rest = seed().copy(body = Body(172.0, "1990-05-14", FEMALE)).restOn(today, 74.0)!!

    private fun counted(active: Double) = OwnDay(rest, active, today.toString())

    private fun goal(active: Double) = kcalText(kotlin.math.round(rest) + active - 500)

    private fun texts() =
        ui.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true).fetchSemanticsNodes()
            .flatMap { it.config[SemanticsProperties.Text] }.map { it.text }

    private fun top(text: String) = ui.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode().positionInRoot.y

    private fun settle() {
        repeat(5) {
            ShadowLooper.idleMainLooper()
            ui.waitForIdle()
            Thread.sleep(20)
        }
    }

    /** Opens the app after a visit that left readings of [lastRead] behind. */
    private fun open(lastRead: LocalDateTime) {
        ui.waitUntil(20000) { "Breakfast" in texts() }
        val d = seed().copy(
            body = Body(172.0, "1990-05-14", FEMALE), ownFrom = today.minusDays(2).toString(),
            plans = listOf(GoalPlan("1900-01-01", deficit = 500.0, steps = 10000.0, own = true)), macrosFollow = true,
        ).quick(today, 0, "Oats", 420.0, 18.0)
        runBlocking(Dispatchers.IO) { LocalDb.open(app).snapshots().save(Snapshot(json = encode(d.validate()))) }
        val left = HealthMetric.entries.flatMap { metric ->
            values(metric, 4810.0, 290.0, 1240.0).filter { it.day <= lastRead.toLocalDate() }.groupBy { YearMonth.from(it.day) }
                .map { (month, days) -> HealthMonthKey(metric, month) to HealthMonth(days, lastRead, history = true) }
        }.toMap()
        path.writeText(encodeHealthMonths(left, LastOwn(lastRead.toLocalDate(), counted(290.0))))
        val pages = HealthPages(path, CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate), { access }, { true }) { metric, from, until ->
            gates.getValue(metric).await()
            HealthTimeline(access, mapOf(metric to values(metric, 6240.0, 410.0, 1580.0).filter { it.day in from..until }), checkedAt = LocalDateTime.now())
        }
        pages.moves.read = { _, _ ->
            records.await()
            val start = today.atStartOfDay(ZoneId.systemDefault()).toInstant()
            MoveRecords(active = listOf(EnergyPiece(start, start.plusSeconds(600), "zepp", 410.0)))
        }
        share(pages)
        ui.activityRule.scenario.recreate()
        ui.waitUntil(20000) { "Breakfast" in texts() }
        ui.waitForIdle()
    }

    @After
    fun reset() {
        runBlocking(Dispatchers.IO) { LocalDb.open(app).snapshots().clearRows() }
        share(null)
        path.delete()
    }

    @Test
    fun theLastReadingsStandThereUntilAllNewOnesAreIn() {
        open(today.atStartOfDay())
        // The whole rest + 290 active - 500 deficit, and not the fixed goal of before.
        for (s in listOf(goal(290.0), "290 kcal", "6h 40m")) assertTrue(s, s in texts())
        assertTrue(texts().any { it.startsWith("4,810") })
        val meals = top("Meals")
        for (metric in listOf(HealthMetric.TOTAL, HealthMetric.STEPS, HealthMetric.ACTIVE)) gates.getValue(metric).complete(Unit)
        settle()
        assertTrue(goal(290.0) in texts())
        assertTrue("290 kcal" in texts())
        gates.values.forEach { it.complete(Unit) }
        records.complete(Unit)
        ui.waitUntil(5000) { settle(); goal(410.0) in texts() }
        assertTrue("410 kcal" in texts())
        assertTrue(texts().any { it.startsWith("6,240") })
        assertEquals(meals, top("Meals"), 0f)
        // The next visit begins with these.
        ui.waitUntil(5000) { decodeLastOwn(path.readText())?.count?.active == 410.0 }
        assertTrue(decodeHealthMonths(path.readText()).getValue(HealthMonthKey(HealthMetric.STEPS, YearMonth.from(today))).samples.any { it.value == 6240.0 })
    }

    @Test
    fun aNewDayBeginsWithoutTheReadingsOfTheOneBefore() {
        open(today.minusDays(1).atTime(20, 0))
        assertTrue(goal(0.0) in texts())
        assertFalse("Movement that isn't read yet is not zero", "0 kcal" in texts())
        assertFalse(texts().any { it.startsWith("4,810") })
        val meals = top("Meals")
        gates.values.forEach { it.complete(Unit) }
        records.complete(Unit)
        ui.waitUntil(5000) { settle(); goal(410.0) in texts() }
        assertEquals(meals, top("Meals"), 0f)
    }

    @Test
    fun aSlowReadingHoldsTheOthersBackForASecondAtMost() {
        open(today.atStartOfDay())
        gates.getValue(HealthMetric.STEPS).complete(Unit)
        settle()
        assertTrue(texts().any { it.startsWith("4,810") })
        ShadowLooper.idleMainLooper(TOGETHER, java.util.concurrent.TimeUnit.MILLISECONDS)
        ui.waitUntil(5000) { settle(); texts().any { it.startsWith("6,240") } }
        assertTrue("290 kcal" in texts())
    }
}
