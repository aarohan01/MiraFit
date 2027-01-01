package dev.mirafit

import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ReportAveragesTest {
    @get:Rule val folder = TemporaryFolder()

    private val today = LocalDate.now()
    private val both = setOf(HealthMetric.STEPS, HealthMetric.SLEEP)

    @Test
    fun averageFollowsThePeriod() {
        val end = LocalDate.parse("2026-12-21")
        fun kind(period: ReportPeriod, days: Long, weight: Boolean = false) =
            averageKind(period, end.minusDays(days - 1), end, weight)
        assertEquals(AverageKind.NONE, kind(ReportPeriod.DAY, 1))
        assertEquals(AverageKind.FLAT, kind(ReportPeriod.WEEK, 7))
        assertEquals(AverageKind.FLAT, kind(ReportPeriod.MONTH, 30))
        assertEquals(AverageKind.MOVING, kind(ReportPeriod.MONTH, 30, weight = true))
        assertEquals(AverageKind.MOVING, kind(ReportPeriod.THREE_MONTHS, 90))
        assertEquals(AverageKind.MOVING, kind(ReportPeriod.YEAR, 365))
        assertEquals(AverageKind.NONE, kind(ReportPeriod.CUSTOM, 1))
        assertEquals(AverageKind.FLAT, kind(ReportPeriod.CUSTOM, 31))
        assertEquals(AverageKind.MOVING, kind(ReportPeriod.CUSTOM, 31, weight = true))
        assertEquals(AverageKind.MOVING, kind(ReportPeriod.CUSTOM, 32))
    }

    @Test
    fun averagesSkipMissingDaysAndUseTheDaysBeforeThePeriod() {
        val start = LocalDate.parse("2026-12-01")
        val points = listOf(
            ChartValue(start.minusDays(2), 100.0),
            ChartValue(start, 200.0),
            ChartValue(start.plusDays(3), 600.0),
            ChartValue(start.plusDays(20), 900.0),
        )
        val end = start.plusDays(29)
        // A missing day is not a zero, and one flat average covers only the period itself.
        assertEquals((200.0 + 600 + 900) / 3, chartAverage(AverageKind.FLAT, points, start, end)!!.flat!!, .001)
        val line = chartAverage(AverageKind.MOVING, points, start, end)!!.line
        assertEquals(listOf(start to 150.0, start.plusDays(3) to 300.0), line.map { it.day to it.value })
        assertNull(chartAverage(AverageKind.FLAT, points.take(2), start, end))
        assertNull(chartAverage(AverageKind.NONE, points, start, end))
    }

    @Test
    fun summaryComparesTheSameDaysOnePeriodEarlier() {
        val rolling = ReportDates.ROLLING
        fun date(text: String) = LocalDate.parse(text)
        // Today, December 21, is unfinished, so six days are compared with six days.
        assertEquals(date("2026-12-08") to date("2026-12-13"),
            earlierDates(ReportPeriod.WEEK, rolling, date("2026-12-15"), date("2026-12-20")))
        assertEquals(date("2026-02-01") to date("2026-02-28"),
            earlierDates(ReportPeriod.MONTH, ReportDates.CALENDAR, date("2026-03-01"), date("2026-03-30")))
        assertEquals(date("2026-12-01") to date("2026-12-10"),
            earlierDates(ReportPeriod.CUSTOM, rolling, date("2026-12-11"), date("2026-12-20")))
        assertNull(earlierDates(ReportPeriod.DAY, rolling, date("2026-12-20"), date("2026-12-20")))
        // The first day of a calendar week has no finished day yet.
        assertNull(earlierDates(ReportPeriod.WEEK, ReportDates.CALENDAR, date("2026-12-21"), date("2026-12-20")))

        fun days(vararg values: Double) = values.mapIndexed { index, value ->
            ChartValue(date("2026-12-01").plusDays(index.toLong()), value)
        }
        assertEquals(ChartSummary(110.0, "10% more than the period before"), chartSummary(days(100.0, 120.0), days(90.0, 110.0)))
        assertEquals(ChartSummary(90.0, "10% less than the period before"), chartSummary(days(90.0, 90.0), days(100.0, 100.0)))
        assertEquals(ChartSummary(100.0, "same as the period before"), chartSummary(days(100.0, 100.0), days(100.0, 100.0)))
        assertEquals(ChartSummary(86.0, "0.5 kg less than the period before"),
            chartSummary(days(86.0, 86.0), days(86.5, 86.5)) { it.f() + " kg" })
        // Too few earlier days, or none read yet, give no comparison.
        assertNull(chartSummary(days(1.0, 2.0, 3.0, 4.0, 5.0), days(1.0, 2.0))!!.change)
        assertNull(chartSummary(days(1.0, 2.0), null)!!.change)
        assertNull(chartSummary(days(1.0), days(1.0, 2.0)))
    }

    @Test
    fun savedMonthsKeepADayOnlyUntilItEnds() {
        val key = HealthMonthKey(HealthMetric.STEPS, YearMonth.from(today))
        val finished = HealthSample(5000.0, today.minusDays(1), "Watch\tapp")
        val now = HealthSample(20.0, today, "Watch")
        val month = HealthMonth(listOf(finished, now), today.atTime(9, 0), 3, history = true)
        val failed = HealthMonthKey(HealthMetric.SLEEP, key.month) to month.copy(failed = true)
        val text = encodeHealthMonths(mapOf(key to month, failed), LastOwn(today, OwnDay(1500.0, 210.5, today.toString())))
        val restored = decodeHealthMonths(text)
        assertEquals(setOf(key), restored.keys)
        val kept = restored.getValue(key)
        assertEquals(listOf(finished.copy(source = "Watch app"), now), kept.still(today).samples)
        // A day that was still going on when it was read must not count as a whole one later.
        assertEquals(listOf(finished.copy(source = "Watch app")), kept.still(today.plusDays(1)).samples)
        assertEquals(-1, kept.visit)
        assertTrue(kept.history)
        assertEquals(LastOwn(today, OwnDay(1500.0, 210.5, today.toString())), decodeLastOwn(text))
        assertNull(decodeLastOwn(encodeHealthMonths(mapOf(key to month))))
        assertTrue(decodeHealthMonths("damaged").isEmpty())
        assertTrue(decodeHealthMonths("mirafit-health-1\nM\tSTEPS").isEmpty())
    }

    @Test
    fun eachMetricShowsAsSoonAsItIsRead() = runBlocking {
        val slow = CompletableDeferred<Unit>()
        val pages = pages(folder.newFile()) { metric, first, _ ->
            if (metric == HealthMetric.SLEEP) slow.await()
            HealthTimeline(granted, mapOf(metric to listOf(HealthSample(1.0, first, "Watch"))))
        }
        val start = today.withDayOfMonth(1)
        assertEquals(both, pages.readings(start, today, both).pending)
        val load = launch(start = CoroutineStart.UNDISPATCHED) { pages.load(start, today, both) }
        while (HealthMetric.STEPS in pages.readings(start, today, both).pending) kotlinx.coroutines.delay(5)
        val partial = pages.readings(start, today, both)
        assertEquals(setOf(HealthMetric.SLEEP), partial.pending)
        assertEquals(1, partial.samples.getValue(HealthMetric.STEPS).size)
        slow.complete(Unit)
        load.join()
        assertTrue(pages.readings(start, today, both).pending.isEmpty())
    }

    @Test
    fun reopeningShowsSavedDaysAndReadsOnlyRecentMonths() = runBlocking {
        val file = folder.newFile()
        val reads = mutableListOf<LocalDate>()
        val read: suspend (HealthMetric, LocalDate, LocalDate) -> HealthTimeline = { metric, first, _ ->
            reads += first
            HealthTimeline(granted, mapOf(metric to listOf(HealthSample(7.0, first, "Watch"))))
        }
        val metric = setOf(HealthMetric.STEPS)
        val start = today.withDayOfMonth(1).minusMonths(11)
        val first = pages(file, read = read)
        launch { first.load(start, today, metric) }.join()
        assertEquals(12, reads.size)
        // The newest month comes first.
        assertEquals(today.withDayOfMonth(1), reads.first())
        kotlinx.coroutines.withTimeout(10_000) {
            while (!file.readText().contains("STEPS")) kotlinx.coroutines.delay(5)
        }

        reads.clear()
        val second = pages(file, read = read)
        second.load(start, today, metric)
        assertTrue(reads.size in 1..3)
        assertTrue(second.readings(start, today, metric).samples.getValue(HealthMetric.STEPS).size >= 11)
        reads.clear()
        second.load(start, today, metric)
        assertTrue(reads.isEmpty())
        second.load(today, today, metric, force = true)
        assertEquals(1, reads.size)

        // Older months are read again once Android allows them, and nothing outlives its permission.
        reads.clear()
        pages(file, history = false, read = read).load(start, today, metric)
        assertEquals(12, reads.size)
        val revoked = pages(file, access = HealthAccess(true, emptySet()), read = read)
        revoked.load(start, today, metric)
        assertTrue(revoked.readings(start, today, metric).samples.isEmpty())
    }

    private val granted = HealthAccess(true, both)

    private fun kotlinx.coroutines.CoroutineScope.pages(
        file: File,
        access: HealthAccess = granted,
        history: Boolean = true,
        read: suspend (HealthMetric, LocalDate, LocalDate) -> HealthTimeline,
    ) = HealthPages(file, this, { access }, { history }, read)
}
