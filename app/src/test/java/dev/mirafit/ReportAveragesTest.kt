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
    fun savedMonthsKeepFinishedDaysOnly() {
        val key = HealthMonthKey(HealthMetric.STEPS, YearMonth.from(today))
        val finished = HealthSample(5000.0, today.minusDays(1), "Watch\tapp")
        val month = HealthMonth(listOf(finished, HealthSample(20.0, today, "Watch")), LocalDateTime.now(), 3, history = true)
        val failed = HealthMonthKey(HealthMetric.SLEEP, key.month) to month.copy(failed = true)
        val restored = decodeHealthMonths(encodeHealthMonths(mapOf(key to month, failed), today))
        assertEquals(setOf(key), restored.keys)
        assertEquals(listOf(finished.copy(source = "Watch app")), restored.getValue(key).samples)
        assertEquals(-1, restored.getValue(key).visit)
        assertTrue(restored.getValue(key).history)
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
        while (!file.readText().contains("STEPS")) kotlinx.coroutines.delay(5)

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
