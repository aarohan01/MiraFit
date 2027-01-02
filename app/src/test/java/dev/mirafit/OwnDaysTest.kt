package dev.mirafit

import java.io.File
import java.time.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

/** From the day of the switch on, MiraFit's own count is the number for burned calories. All readings are made up. */
class OwnDaysTest {
    private val zone = ZoneId.systemDefault()
    private val today: LocalDate = LocalDate.now()
    private val noon: ZonedDateTime = today.atTime(12, 0).atZone(zone)
    private val from = today.minusDays(3)
    private val everything = HealthAccess(true, HealthMetric.entries.toSet())
    private val woman = seed().copy(body = Body(172.0, "1988-05-14", FEMALE))

    private fun day(rest: Double, active: Double, seen: LocalDate = today) = OwnDay(rest, active, seen.toString(), COUNT_RULE)

    /** Health Connect has 1,700 and 400 for every day, and the own count 1,500 and 300 since [from]. */
    private fun readings(own: Map<LocalDate, OwnDay> = mapOf(today to day(1500.0, 200.0)), days: Long = 40) =
        HealthTimeline(
            everything,
            mapOf(HealthMetric.TOTAL to 2100.0, HealthMetric.ACTIVE to 400.0, HealthMetric.WEIGHT to 68.0).mapValues { (_, value) ->
                (0..days).map { HealthSample(value, today.minusDays(it), "Zepp") }.reversed()
            },
            own = own,
        )

    private val switched = woman.withOwnDays(from, emptyMap()).withOwnDays(today, (1L..3L).associate { today.minusDays(it) to day(1500.0, 300.0) })

    @Test
    fun onlyTheDaysSinceTheSwitchGoByTheOwnCount() {
        assertEquals(from.toString(), switched.ownFrom)
        val all = reportHealthSeries(switched, readings(), HealthMetric.TOTAL, today.minusDays(6), today, noon)
        assertEquals(listOf(2100.0, 2100.0, 2100.0, 1800.0, 1800.0, 1800.0), all.dropLast(1).map { it.value })
        assertEquals(listOf("Zepp", "MiraFit"), all.map { it.source }.distinct())
        // Half of today's rest has passed by noon.
        assertEquals(1500 * passedPart(today, noon) + 200, all.last().value, 1e-9)
        assertEquals("so far", all.last().note)
        assertEquals(400.0, readings().forDay(switched, from.minusDays(1), HealthMetric.ACTIVE, noon)!!.value, 0.0)
        assertEquals(300.0, readings().forDay(switched, from, HealthMetric.ACTIVE, noon)!!.value, 0.0)
        // Health Connect's number never stands in for a day that is missing.
        val gap = switched.copy(ownDays = switched.ownDays!! - from.toString())
        assertNull(readings().forDay(gap, from, HealthMetric.TOTAL, noon))
        assertEquals(6, reportHealthSeries(gap, readings(), HealthMetric.TOTAL, today.minusDays(6), today, noon).size)
        // What was typed goes first, and the comparison keeps Health Connect's numbers.
        val typed = switched.withReadings(from, Reading().typed(null, null, 500.0, 2000.0, null))
        assertEquals(HealthSample(2000.0, from, TYPED), readings().forDay(typed, from, HealthMetric.TOTAL, noon))
        assertEquals(TwoParts(1700.0, 400.0, 2100.0), readings().usualBurn(switched, from))
    }

    @Test
    fun aFinishedDayStaysOpenForThreeDaysAndIsThenKept() {
        val d = woman.withOwnDays(today.minusDays(6), emptyMap())
        assertEquals((1L..6L).map { today.minusDays(it) }, d.daysToCount(today, true))
        fun seenAfter(days: Long) = d.withOwnDays(today, mapOf(today.minusDays(5) to day(1500.0, 300.0, today.minusDays(5 - days))))
        assertTrue(today.minusDays(5) in seenAfter(2).daysToCount(today, true))
        assertFalse(today.minusDays(5) in seenAfter(3).daysToCount(today, true))
        // Today isn't over, and days before the switch are not counted.
        val kept = d.withOwnDays(today, mapOf(today to day(1500.0, 10.0), today.minusDays(7) to day(1500.0, 10.0), today.minusDays(1) to day(1500.0, 10.0)))
        assertEquals(setOf(today.minusDays(1).toString()), kept.ownDays!!.keys)
        assertEquals(today.minusDays(6).toString(), kept.ownFrom)
        kept.validate()
        // Older days can't be read without the permission for them.
        assertEquals(29, woman.withOwnDays(today.minusDays(90), emptyMap()).daysToCount(today, false).size)
        assertEquals(emptyList<LocalDate>(), woman.daysToCount(today, true))
    }

    @Test
    fun aGoalByWeightGoesOverFromTheDayOnThatThereIsACount() {
        val plans = listOf(GoalPlan("1900-01-01", deficit = 500.0, correction = 100.0))
        val d = switched.copy(plans = plans, macrosFollow = true)
        assertEquals(1700.0 + 400 - 100 - 500, d.goalsOn(from, noon, readings()).kcal, 0.0)
        assertTrue(d.needsOwnGoal(today))
        val own = d.withOwnGoalIfCounted(today).validate()
        val ledger = own.goalsOn(today, noon, readings()).ledger!!
        assertEquals(listOf(1500.0, 200.0, 0.0, 500.0), listOf(ledger.rest, ledger.active, ledger.correction, ledger.deficit))
        assertEquals("Rest and active by MiraFit’s count", ledger.sourceText())
        assertEquals("Rest and active from Health Connect", own.goalsOn(today.minusDays(1), noon, readings()).ledger!!.sourceText())
        assertSame(own, own.withOwnGoalIfCounted(today))
        // Tomorrow it goes on, and a goal that was confirmed on an earlier day keeps its correction.
        val corrected = own.withPlan(today) { copy(correction = 150.0) }
        assertSame(corrected, corrected.withOwnGoalIfCounted(today.plusDays(1)))
        // The days before keep their goal.
        for (ago in 1L..10L) assertEquals(d.goalsOn(today.minusDays(ago), noon, readings()), own.goalsOn(today.minusDays(ago), noon, readings()))
        // Days to come are usual ones of the same count.
        assertEquals(1500.0 + 300 - 500, own.goalsOn(today.plusDays(2), noon, readings()).kcal, 0.0)
        // A fixed goal stays as it is, and so does a diary without a count.
        assertSame(switched, switched.withOwnGoalIfCounted(today))
        val without = woman.copy(plans = plans)
        assertSame(without, without.withOwnGoalIfCounted(today))
        // Back from a fixed goal it goes over too, and so does every new direction.
        val back = d.withFixedGoal(today).withGoalByWeight(today, 68.0).planFor(today)
        assertEquals(listOf(true, 0.0, 500.0), listOf(back.own, back.correction, back.deficit))
        assertEquals(true, switched.withDirection(today, 68.0, Direction.LOSE).planFor(today).own)
        assertEquals(true, own.withDirection(today, 68.0, Direction.KEEP).planFor(today).own)
        assertEquals(true, d.withDirection(today, 68.0, Direction.KEEP).planFor(today).own)
    }

    @Test
    fun aTypedTotalCountsForTheGoalAtOnce() {
        val d = switched.copy(plans = listOf(GoalPlan("1900-01-01", deficit = 500.0))).withOwnGoal(today)
        // 1,800 burned by noon, and half a day of 1,500 at rest to come.
        val typed = d.withReadings(today, Reading().typed(null, null, null, 1800.0, null))
        val ledger = typed.goalsOn(today, noon, readings()).ledger!!
        assertEquals(listOf(2350.0, 200.0, 2050.0), listOf(ledger.rest, ledger.active, ledger.goal))
        assertEquals("Rest and active with your manual entries", ledger.sourceText())
        // At the end of the day it is what the finished day has, without a jump at midnight.
        val late = typed.goalsOn(today, today.atTime(23, 59, 59).atZone(zone), readings()).kcal
        val after = typed.goalsOn(today, today.plusDays(1).atTime(8, 0).atZone(zone), readings()).kcal
        assertEquals(1800.0 - 500, after, 0.0)
        assertEquals(after, late, 1.0)
        // Less than the activity that was recorded can't hold all of it.
        assertEquals(150.0 + 750 - 500, d.withReadings(today, Reading().typed(null, null, null, 150.0, null)).goalsOn(today, noon, readings()).kcal, 0.0)
        // It is the same with Health Connect's calories, where a usual day rests 1,700.
        val other = woman.copy(plans = listOf(GoalPlan("1900-01-01", deficit = 500.0)))
            .withReadings(today, Reading().typed(null, null, null, 1800.0, null))
        assertEquals(1800.0 + 850 - 500, other.goalsOn(today, noon, readings()).kcal, 0.0)
    }

    @Test
    fun theFirstDayOfTheCountHasItsRestFromTheFormula() {
        val d = woman.withOwnDays(today, emptyMap()).copy(plans = listOf(GoalPlan("1900-01-01", deficit = 500.0))).withOwnGoal(today)
        val goals = d.goalsOn(today, noon, readings())
        assertEquals(1500.0 + 200 - 500, goals.kcal, 0.0)
        // Tomorrow's movement is a guess from Health Connect's days.
        assertEquals(1500.0 + 400 - 500, d.goalsOn(today.plusDays(1), noon, readings()).kcal, 0.0)
        // Until the count is there, the goal waits instead of taking the other one.
        assertTrue(d.goalsOn(today, noon, readings(own = emptyMap())).waiting)
    }

    @Test
    fun theWeightIsComparedWithFourWeeksOfOneCount() {
        fun since(days: Long): Diary {
            val counted = (1L..days).associate { today.minusDays(it) to day(1500.0, 300.0) }
            var d = woman.withOwnDays(today.minusDays(days), counted).copy(plans = listOf(GoalPlan("1900-01-01", own = true)))
            for (ago in 1L..40L) d = d.quick(today.minusDays(ago), 0, "Food", 2300.0, 100.0)
            return d.withOwnDays(today, counted)
        }
        assertNull(GoalDays(since(20), readings(), noon).weightCheck())
        // 1,800 burned and 2,300 eaten with the same weight: 500 more were burned.
        assertEquals(-500.0, GoalDays(since(30), readings(), noon).weightCheck()!!.correction, 1e-9)
        assertTrue("MiraFit’s count" in GoalDays(since(30), readings(), noon).weightCheck()!!.reason(true))
    }

    @Test
    fun whatWasTypedGoesBeforeWhatWasRead() {
        val read = seed().withBodyRead(BodyRead(172.0, 30.0)).validate()
        assertEquals(172.0, read.body!!.height!!, 0.0)
        assertEquals(listOf("birth date", "sex"), read.missingDetails(today))
        assertEquals("Needs your birth date and sex", read.aboutText(today))
        val typed = read.copy(body = read.body!!.copy(cm = 180.0)).withRest(today) { copy(fat = 25.0) }
        assertEquals(180.0, typed.body!!.height!!, 0.0)
        assertEquals(25.0, typed.fatOn(today)!!, 0.0)
        assertEquals(typed, typed.withBodyRead(BodyRead()))
        assertSame(read, read.withBodyRead(BodyRead(172.0, 30.0)))
        assertEquals(30.0, typed.withRest(today) { copy(fat = null) }.fatOn(today)!!, 0.0)
        assertNull(seed().withBodyRead(BodyRead()).body)
        // Body fat alone is enough for Katch-McArdle, and without it the default stands in.
        val katch = seed().withRest(today) { copy(by = "KATCH") }
        assertEquals(370 + 21.6 * 68 * .7, katch.withBodyRead(BodyRead(fat = 30.0)).restOn(today, 68.0)!!, 1e-9)
        assertEquals(woman.restOn(today, 68.0), katch.copy(body = woman.body).restOn(today, 68.0))
        assertEquals(emptyList<String>(), woman.missingDetails(today))
    }

    private fun piece(from: LocalDateTime, minutes: Long, kcal: Double) =
        from.atZone(zone).toInstant().let { EnergyPiece(it, it.plusSeconds(minutes * 60), ZEPP, kcal) }

    private fun pages(
        scope: CoroutineScope,
        access: HealthAccess = everything,
        weighed: LocalDate = today.minusDays(20),
        kcal: (LocalDate) -> Double = { 250.0 },
    ) =
        HealthPages(File.createTempFile("own-days", ".txt").apply { delete() }, scope, { access }, { true }) { metric, start, end ->
            HealthTimeline(
                access,
                mapOf(metric to if (metric != HealthMetric.WEIGHT) emptyList() else listOf(HealthSample(68.0, weighed, "Scale")).filter { it.day in start..end }),
                checkedAt = LocalDateTime.now(),
            )
        }.apply {
            moves.read = { start, end ->
                MoveRecords(generateSequence(start) { it.plusDays(1) }.takeWhile { it <= end }.map { piece(it.atTime(0, 0), 1, kcal(it)) }.toList())
            }
        }

    @Test
    fun theDaysAreCountedFromTheRecordsAndKeptWithTheirRest() = runBlocking {
        val walk = mutableMapOf<LocalDate, Double>()
        val pages = pages(this) { walk[it] ?: 250.0 }
        val first = pages.count(woman.forCount(), today)!!
        assertEquals(setOf(today), first.keys)
        val d = woman.withOwnDays(today.minusDays(4), emptyMap())
        val days = pages.count(d.forCount(), today)!!
        assertEquals((0L..4L).map { today.minusDays(it) }.toSet(), days.keys)
        assertEquals(day(woman.restOn(today, 68.0)!!, 250.0), days.getValue(today))
        assertEquals(days, pages.readings(today, today, emptySet()).own)
        // The watch sends more for yesterday, and the details are others now. The rest of a counted day stays.
        walk[today.minusDays(1)] = 300.0
        val kept = d.withOwnDays(today, days).copy(body = woman.body!!.copy(cm = 180.0))
        pages.resume()
        val again = pages.count(kept.forCount(), today)!!
        assertEquals(day(days.getValue(today).rest, 300.0), again.getValue(today.minusDays(1)))
        assertEquals(kept.restOn(today, 68.0)!!, again.getValue(today).rest, 1e-9)
        // A workout that is added to an older day counts there too.
        val ride = AddedWorkout("r", today.minusDays(4).toString(), "10:00", 30, "CYCLING", 200.0)
        val older = kept.copy(workouts = listOf(ride), ownDays = kept.ownDays!!.mapValues { it.value.copy(seen = today.toString()) })
        assertEquals(setOf(today.minusDays(4)), older.otherWorkouts(null))
        assertEquals(450.0, pages.count(older.forCount(), today, older.otherWorkouts(null))!!.getValue(today.minusDays(4)).active, 1e-9)
        coroutineContext.cancelChildren()
    }

    @Test
    fun daysOfAnEarlierRuleAreCountedOnceMore() = runBlocking {
        val old = (1L..9L).associate { today.minusDays(it) to OwnDay(1600.0, 210.0, today.minusDays(maxOf(it - LATE_DAYS, 0)).toString()) }
        val d = woman.withOwnDays(today.minusDays(9), emptyMap()).withOwnDays(today, old)
        assertEquals(old.keys, d.daysToCount(today, true).toSet())
        val moved = mutableMapOf(today.minusDays(8) to 0.0)
        val pages = pages(this) { moved[it] ?: 330.0 }
        val kept = d.withOwnDays(today, pages.count(d.forCount(), today)!!).validate()
        // The rest of a counted day stays. Another phone has no records of a day, so there its movement stays too.
        assertEquals(day(1600.0, 330.0), kept.ownDays!![today.minusDays(9).toString()])
        assertEquals(day(1600.0, 210.0), kept.ownDays!![today.minusDays(8).toString()])
        // Only the last days are open from now on, as before.
        assertEquals((1L..2L).map { today.minusDays(it) }, kept.daysToCount(today, true))
        coroutineContext.cancelChildren()
    }

    @Test
    fun stepsOfAnOldDayGoByTheWeightOfThatTime() = runBlocking {
        val day = today.minusDays(120)
        val old = mapOf(day to OwnDay(1600.0, 210.0, day.plusDays(LATE_DAYS).toString()))
        val d = woman.withOwnDays(day, emptyMap()).withOwnDays(today, old)
        val pages = pages(this, weighed = day.minusDays(5))
        pages.moves.read = { start, end ->
            MoveRecords(steps = listOf(piece(day.atTime(10, 0), 10, 1000.0)).filter { day in start..end })
        }
        pages.count(d.copy(health = mapOf(today.toString() to Reading(kg = 80.0))).forCount(), today)
        assertEquals(1000 * stepKcal(68.0, 172.0), pages.readings(day, today, emptySet()).own.getValue(day).active, 1e-9)
        coroutineContext.cancelChildren()
    }

    @Test
    fun withoutAccessOrDetailsNothingStarts() = runBlocking {
        assertNull(pages(this).count(seed().forCount(), today))
        assertNull(pages(this, HealthAccess(true, setOf(HealthMetric.TOTAL, HealthMetric.WEIGHT))).count(woman.forCount(), today))
        coroutineContext.cancelChildren()
    }
}
