package dev.mirafit

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.*
import org.junit.Test

class Reports65Test {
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
        val updates = mapOf(key to Reading(
            burn = 2011.0, source = "Health Connect", sleepMinutes = 400.0, sleepSource = "Zepp",
        ))
        val imported = importWeek(restored.health, updates).getValue(key)
        assertEquals(2011.0, imported.burn!!, 0.0)
        assertEquals(415.0, imported.sleepMinutes!!, 0.0)
        val saved = savedHealthSample(imported, HealthMetric.SLEEP, day)
        assertEquals(HealthSample(415.0, day, "Manual"), saved)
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
        val dayKey = day.toString()
        val latest = mapOf(dayKey to Reading(kg = 91.0, steps = 9500.0, source = "Health Connect"))
        val imported = importWeek(next.health, latest).getValue(dayKey)
        assertEquals(86.5, imported.kg!!, 0.0)
        assertEquals(9500.0, imported.steps!!, 0.0)
        val manualOnly = seed().recordWeight(day, 87.5)
        assertEquals(87.5, importWeek(manualOnly.health, latest).getValue(dayKey).kg!!, 0.0)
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
        val trend = weeklyWeightTrend(weights, day.minusDays(20), day)
        assertEquals(listOf(ChartValue(day, 86.5, "2 weigh-ins in 7 days")), trend)
        for (layout in DiaryHealthLayout.entries) {
            assertEquals(
                layout,
                decode(encode(seed().copy(diaryHealthLayout = layout.name))).healthLayout,
            )
        }
        assertEquals(DiaryHealthLayout.GRID, seed().healthLayout)
    }
}
