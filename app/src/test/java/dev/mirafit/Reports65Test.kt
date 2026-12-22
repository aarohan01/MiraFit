package dev.mirafit

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.*
import org.junit.Test

class Reports65Test {
    private fun date(text: String) = LocalDate.parse(text)

    @Test
    fun calendarPeriodsKeepTheirBoundariesAndStopAtToday() {
        val style = ReportDates.CALENDAR
        val january = date("2026-01-19")
        val later = date("2026-12-21")
        assertEquals(date("2025-11-01") to date("2026-01-31"), ReportPeriod.THREE_MONTHS.dates(january, later, style))
        assertEquals(date("2026-04-19"), ReportPeriod.THREE_MONTHS.advance(january, 1, style))
        assertEquals(date("2025-01-01") to date("2025-12-31"), ReportPeriod.YEAR.dates(date("2025-06-01"), later, style))

        // December 21, 2026 is a Monday, so the calendar week has one day so far.
        assertEquals(later to later, ReportPeriod.WEEK.dates(later, later, style))
        assertEquals(date("2026-12-14") to date("2026-12-20"),
            ReportPeriod.WEEK.dates(ReportPeriod.WEEK.advance(later, -1, style), later, style))
        assertEquals(date("2026-12-01") to later, ReportPeriod.MONTH.dates(later, later, style))
        assertEquals(date("2026-10-01") to later, ReportPeriod.THREE_MONTHS.dates(later, later, style))
        assertEquals(date("2026-01-01") to later, ReportPeriod.YEAR.dates(later, later, style))
    }

    @Test
    fun rollingPeriodsEndTodayAndPagesMeetWithoutGaps() {
        val style = ReportDates.ROLLING
        val today = date("2026-12-21")
        assertEquals(style, seed().reportDateStyle)
        assertEquals(today to today, ReportPeriod.DAY.dates(today, today, style))
        assertEquals(date("2026-12-15") to today, ReportPeriod.WEEK.dates(today, today, style))
        assertEquals(date("2026-11-22") to today, ReportPeriod.MONTH.dates(today, today, style))
        assertEquals(date("2026-09-23") to today, ReportPeriod.THREE_MONTHS.dates(today, today, style))
        assertEquals(date("2026-01-01") to today, ReportPeriod.YEAR.dates(today, today, style))
        assertEquals(date("2025-03-01") to date("2026-02-28"),
            ReportPeriod.YEAR.dates(date("2026-02-10"), today, style))

        for (now in listOf(today, date("2028-02-29"), date("2027-03-31"), date("2027-01-01"))) {
            for (period in ReportPeriod.entries - ReportPeriod.CUSTOM) {
                var anchor = now
                var next = period.dates(anchor, now, style)
                assertEquals("$period ends today", now, next.second)
                repeat(5) {
                    anchor = period.advance(anchor, -1, style)
                    val page = period.dates(anchor, now, style)
                    assertEquals("$period from $now", next.first.minusDays(1), page.second)
                    next = page
                }
            }
        }
    }

    @Test
    fun everyPeriodStaysOutOfTheFuture() {
        val today = date("2026-12-21")
        for (style in ReportDates.entries) for (period in ReportPeriod.entries - ReportPeriod.CUSTOM) {
            for (offset in -40L..40L) {
                val (start, end) = period.dates(today.plusDays(offset), today, style)
                assertTrue("$style $period $offset", start <= end && end <= today)
            }
        }
        val saved = decode(encode(seed().copy(reportDates = ReportDates.CALENDAR.name)))
        assertEquals(ReportDates.CALENDAR, saved.reportDateStyle)
        assertEquals(ReportDates.ROLLING, seed().copy(reportDates = "UNKNOWN").reportDateStyle)
    }

    @Test
    fun reportDateLabelsNameTheYearOnce() {
        val rolling = ReportDates.ROLLING
        fun label(period: ReportPeriod, style: ReportDates, start: String, end: String) =
            reportDateLabel(period, style, date(start), date(end))
        assertEquals("Dec 15 – Dec 21, 2026", label(ReportPeriod.WEEK, rolling, "2026-12-15", "2026-12-21"))
        assertEquals("Dec 29, 2026 – Jan 4, 2027", label(ReportPeriod.WEEK, rolling, "2026-12-29", "2027-01-04"))
        assertEquals("Dec 21, 2026", label(ReportPeriod.DAY, rolling, "2026-12-21", "2026-12-21"))
        assertEquals("Jan – Dec 2026", label(ReportPeriod.YEAR, rolling, "2026-01-01", "2026-12-21"))
        assertEquals("Feb 2026 – Jan 2027", label(ReportPeriod.YEAR, rolling, "2026-02-01", "2027-01-05"))
        assertEquals("2026", label(ReportPeriod.YEAR, ReportDates.CALENDAR, "2026-01-01", "2026-12-21"))
    }

    @Test
    fun totalBurnReadStopsAtTheCurrentTime() {
        val today = date("2026-12-21")
        val now = today.atTime(9, 4)
        assertEquals(
            BurnRead(date("2026-12-15") to date("2026-12-20"), today.atStartOfDay() to now),
            burnRead(date("2026-12-15"), date("2026-12-27"), now),
        )
        assertEquals(BurnRead(null, today.atStartOfDay() to now), burnRead(today, today, now))
        assertEquals(BurnRead(date("2026-12-01") to date("2026-12-07"), null),
            burnRead(date("2026-12-01"), date("2026-12-07"), now))
        assertEquals(BurnRead(null, null), burnRead(today.plusDays(1), today.plusDays(3), now))
        assertEquals(BurnRead(null, null), burnRead(today, today, today.atStartOfDay()))
    }

    @Test
    fun reportPagesReachTodayFromAnEarlierDay() {
        val today = date("2026-12-21")
        val custom = date("2026-12-01") to date("2026-12-05")
        val week = ReportPages(ReportPeriod.WEEK, ReportDates.ROLLING, date("2026-12-10"), today, custom)
        assertEquals(date("2026-12-04") to date("2026-12-10"), week.dates(week.first))
        assertEquals(date("2026-11-27") to date("2026-12-03"), week.dates(week.first - 1))
        assertEquals(week.first + 3, week.count)
        assertEquals(date("2026-12-15") to today, week.dates(week.count - 1))
        val chosen = week.copy(period = ReportPeriod.CUSTOM)
        assertEquals(1, chosen.count)
        assertEquals(custom, chosen.dates(0))
        for (style in ReportDates.entries) for (period in ReportPeriod.entries - ReportPeriod.CUSTOM) {
            val pages = ReportPages(period, style, today, today, custom)
            assertEquals("$style $period", pages.first + 1, pages.count)
        }
    }

    @Test
    fun shortMonthsAtTheEdgeKeepTheirNamesApart() {
        assertEquals(0f, monthLabelShift(31, 30, .83f, 24f))
        assertEquals(2.8f, monthLabelShift(21, 30, .83f, 24f)!!, .1f)
        assertNull(monthLabelShift(3, 30, .83f, 24f))
    }

    @Test
    fun monthNamesTakeTheWidthOfTheirDays() {
        assertEquals(
            listOf("2026-09-01" to 8, "2026-10-01" to 31, "2026-11-01" to 30, "2026-12-01" to 21),
            monthSpans(date("2026-09-23"), date("2026-12-21")).map { (month, days) -> month.toString() to days },
        )
    }

    private val day = LocalDate.of(2026, 12, 20)
    private val zone = ZoneId.of("America/Phoenix")
    private val start = Instant.parse("2026-12-20T06:00:00Z")

    @Test
    fun diaryBurnSplitsElapsedDayBetweenActiveAndPassive() {
        val noon = day.atTime(12, 0).atZone(zone)
        val share = burnShare(150.0, 1500.0, day, noon)!!
        assertEquals(0.05f, share.active, 0.0001f)
        assertEquals(0.45f, share.passive, 0.0001f)
        assertEquals(0.5f, share.remaining, 0.0001f)
        assertEquals(720, share.minutesLeft)
        assertEquals(0f, burnShare(150.0, 1500.0, day.minusDays(1), noon)!!.remaining, 0f)
        assertNull(burnShare(150.0, 1500.0, day.plusDays(1), noon))
        val totalOnly = burnShare(null, 1500.0, day, noon)!!
        assertFalse(totalOnly.splitKnown)
        assertEquals(0.5f, totalOnly.passive, 0.0001f)
        assertEquals(totalOnly, burnShare(1600.0, 1500.0, day, noon))
        assertFalse(burnShare(0.0, 0.0, day, noon)!!.totalKnown)

        val spring = ZonedDateTime.parse("2026-03-08T13:00:00-04:00[America/New_York]")
        val shortened = burnShare(0.0, 1500.0, spring.toLocalDate(), spring)!!
        assertEquals(11f / 23f, shortened.remaining, 0.0001f)
        assertEquals(660, shortened.minutesLeft)
    }

    @Test
    fun savedSleepSurvivesSnapshottedDataAndAnEnergyImport() {
        val key = day.toString()
        val original = seed().copy(
            health = mapOf(key to Reading(sleepMinutes = 415.0, sleepSource = "Manual"))
        )
        val restored = decode(encode(original))
        val history = HealthHistoryPreview(
            mapOf(day to mapOf(
                HealthMetric.TOTAL to HealthSample(2011.0, day, "Zepp"),
                HealthMetric.SLEEP to HealthSample(400.0, day, "Zepp"),
            )),
            emptySet(),
        )
        val imported = mergeHealthHistory(restored.health, history).getValue(key)
        assertEquals(2011.0, imported.burn!!, 0.0)
        assertEquals(415.0, imported.sleepMinutes!!, 0.0)
        val saved = savedHealthSample(imported, HealthMetric.SLEEP, day)
        assertEquals(HealthSample(415.0, day, "Manual"), saved)
    }

    @Test
    fun healthHistoryFillsMissingDaysAndMetricsAndPreservesManualReadings() {
        val older = day.minusYears(2)
        val existing = mapOf(day.toString() to Reading(steps = 8000.0))
        val newer = HealthSample(9000.0, day, "Zepp")
        val sleep = HealthSample(480.0, day, "Samsung Health")
        val workout = HealthSample(150.0, older, "Zepp")
        val history = HealthHistoryPreview(
            mapOf(
                day to mapOf(HealthMetric.STEPS to newer, HealthMetric.SLEEP to sleep),
                older to mapOf(HealthMetric.WORKOUT to workout),
            ),
            emptySet(),
        )
        val updates = mergeHealthHistory(existing, history)
        val saved = decode(encode(seed().copy(health = existing + updates))).health
        assertEquals(8000.0, saved.getValue(day.toString()).steps!!, 0.0)
        assertEquals(sleep, savedHealthSample(saved.getValue(day.toString()), HealthMetric.SLEEP, day))
        assertEquals(workout, savedHealthSample(saved.getValue(older.toString()), HealthMetric.WORKOUT, older))
        assertTrue(mergeHealthHistory(saved, history).isEmpty())
    }

    @Test
    fun diaryTransferPreservesTheHistoricalPortionAndNutrition() {
        val logged = seed().quick(day, 0, "Example breakfast", 400.0, 20.0)
        val original = logged.log.single()
        val tomorrow = day.plusDays(1)
        val moved = logged.transferEntry(original, tomorrow, 2, duplicate = false)
        assertEquals(original.copy(date = tomorrow.toString(), category = 2), moved.log.single())
        val copied = moved.transferEntry(moved.log.single(), day, 4, duplicate = true)
        assertEquals(2, copied.log.size)
        assertNotEquals(original.key, copied.log.last().key)
        assertEquals(original.portion, copied.log.last().portion)
        assertEquals(original.n, copied.log.last().n)
    }

    @Test
    fun sleepUsesWakeDateAndDoesNotDoubleCountOverlaps() {
        val watch = HealthInterval(start, start.plusSeconds(7 * 3600), "watch", 406.0)
        val other =
            HealthInterval(start.plusSeconds(600), start.plusSeconds(6 * 3600), "fit", 350.0)
        val nap =
            HealthInterval(
                start.plusSeconds(14 * 3600),
                start.plusSeconds(15 * 3600),
                "watch",
                52.0,
            )
        assertEquals(listOf(watch, nap), sleepByWakeDay(listOf(watch, other, nap), zone)[day])
        assertFalse(sleepByWakeDay(listOf(watch), zone).containsKey(day.minusDays(1)))
    }

    @Test
    fun workoutEnergyRequiresSameSourceAndSessionSpecificCoverage() {
        val workout = HealthInterval(start, start.plusSeconds(3600), "watch")
        val outside = HealthInterval(start.minusSeconds(2), start.plusSeconds(7200), "watch", 800.0)
        val conflicting = workout.copy(source = "fit", value = 350.0)
        val partial = workout.copy(end = start.plusSeconds(1800), value = 150.0)
        assertTrue(
            workoutEnergyByDay(listOf(workout), listOf(outside, conflicting, partial), zone)
                .isEmpty()
        )
        val matched = workout.copy(value = 270.0)
        assertEquals(
            listOf(matched),
            workoutEnergyByDay(listOf(workout), listOf(matched, conflicting, outside), zone)[
                day.minusDays(1)],
        )
        val second = workout.copy(start = start.minusSeconds(3600), end = start.minusSeconds(1800))
        assertTrue(workoutEnergyByDay(listOf(workout, second), listOf(matched), zone).isEmpty())
    }

    @Test
    fun weightUpdatePreservesOtherMetricsAndReportsPreferManualWeight() {
        val data =
            seed()
                .copy(
                    health =
                        mapOf(
                            day.toString() to
                                Reading(
                                    kg = 88.0,
                                    steps = 7900.0,
                                    burn = 2200.0,
                                    source = "Health Connect",
                                )
                        )
                )
        val next = decode(encode(data.recordWeight(day, 87.0).recordWeight(day, 86.5)))
        assertEquals(1, next.health.size)
        assertEquals(7900.0, next.health.getValue(day.toString()).steps!!, 0.0)
        val latest = HealthHistoryPreview(
            mapOf(day to mapOf(
                HealthMetric.WEIGHT to HealthSample(91.0, day, "VeSync"),
                HealthMetric.SLEEP to HealthSample(400.0, day, "Zepp"),
            )),
            emptySet(),
        )
        val imported = mergeHealthHistory(next.health, latest).getValue(day.toString())
        assertEquals(86.5, imported.kg!!, 0.0)
        assertEquals(7900.0, imported.steps!!, 0.0)
        assertEquals(400.0, imported.sleepMinutes!!, 0.0)
        assertEquals("Health Connect", next.health.getValue(day.toString()).source)
        val synced =
            HealthTimeline(
                HealthAccess(true, setOf(HealthMetric.WEIGHT)),
                mapOf(HealthMetric.WEIGHT to listOf(HealthSample(88.0, day, "Zepp"))),
            )
        assertEquals(
            listOf(ChartValue(day, 86.5, "Manual")),
            reportHealthSeries(next, synced, HealthMetric.WEIGHT, day, day),
        )
    }

    @Test
    fun weightTrendRequiresTwoRealWeighInsInSevenDays() {
        val weights =
            listOf(
                ChartValue(day.minusDays(14), 91.0),
                ChartValue(day.minusDays(2), 87.0),
                ChartValue(day, 86.0),
            )
        val trend = movingAverage(weights, day.minusDays(20), day)
        assertEquals(listOf(ChartValue(day, 86.5)), trend)
        for (layout in DiaryHealthLayout.entries) {
            assertEquals(
                layout,
                decode(encode(seed().copy(diaryHealthLayout = layout.name))).healthLayout,
            )
        }
        assertEquals(DiaryHealthLayout.GRID, seed().healthLayout)
    }
}
