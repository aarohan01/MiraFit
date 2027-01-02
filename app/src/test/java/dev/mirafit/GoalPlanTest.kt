package dev.mirafit

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.*
import org.junit.Test

/** Without Health Connect, the readings saved in the diary are all there is. */
internal val NO_HEALTH = HealthTimeline(HealthAccess(false, emptySet()))

/** The calorie goal that follows the burned calories, the plan behind it, and the days that met it. */
class GoalPlanTest {
    private val today = LocalDate.of(2026, 12, 25)

    private fun at(hour: Int, day: LocalDate = today): ZonedDateTime = day.atTime(hour, 0).atZone(ZoneId.of("UTC"))

    /** Two usual days in turn, together 1,750 at rest and 300 active, and today until now. */
    private fun diary(days: Long = 40): Diary {
        val health = (1..days).associate { ago ->
            val more = if (ago % 2 == 0L) 50.0 else -50.0
            today.minusDays(ago).toString() to Reading(active = 300 + more, burn = 2050 + more, steps = 8000 + more, sleepMinutes = 450 + more)
        }
        return seed().copy(health = health + (today.toString() to Reading(source = "Health Connect", active = 320.0, burn = 1270.0, steps = 5200.0, sleepMinutes = 370.0)))
    }

    private fun Diary.losing(deficit: Double = 600.0, from: LocalDate = today.minusDays(30)) =
        withPlan(from) { copy(goal = null, deficit = deficit) }

    private fun Diary.goals(day: LocalDate = today, hour: Int = 13) = goalsOn(day, at(hour), NO_HEALTH)

    private fun Diary.eat(day: LocalDate, kcal: Double) = quick(day, 0, "Meal", kcal, null)

    @Test
    fun aTypedGoalStaysTheSameAllDay() {
        val goals = diary().goals()
        assertEquals(1800.0, goals.kcal, 0.0)
        assertNull(goals.ledger)
        assertNull(goals.why(true))
        assertEquals(listOf(140.0, 175.0, 60.0, 30.0), listOf(goals.protein, goals.carbs, goals.fat, goals.fiber))
    }

    @Test
    fun theGoalGrowsWithTheDay() {
        val d = diary().losing()
        val ledger = d.goals().ledger!!
        assertEquals(1750.0, ledger.rest, 0.0)
        assertEquals(320.0, ledger.active, 0.0)
        assertEquals(1470.0, d.goals().kcal, 0.0)
        // Three fifths of the usual activity are still to come at 1 PM.
        assertEquals(1650.0, ledger.tonight!!, 0.0)
        assertEquals("1,750 rest + 320 active − 600 deficit\nAbout 1,650 by tonight on a usual day", d.goals().why(true))
        assertEquals(
            listOf("Rest, whole day" to "1,750", "Active so far" to "+ 320", "Deficit" to "− 600"),
            ledger.parts(true),
        )
        assertNull(d.goals(hour = 21).ledger!!.tonight)
        // Before anything is synced, the whole day at rest already counts.
        val early = d.copy(health = d.health - today.toString()).goals(hour = 6)
        assertEquals(1150.0, early.kcal, 0.0)
        assertEquals(1450.0, early.ledger!!.tonight!!, 0.0)
    }

    @Test
    fun activityWithoutItsOwnReadingIsWhatWasBurnedAboveRest() {
        val d = diary().losing().let { it.copy(health = it.health + (today.toString() to Reading(burn = 1100.0))) }
        // Half the day at rest is 875.
        assertEquals(225.0, d.goals(hour = 12).ledger!!.active, 0.0)
    }

    @Test
    fun aFinishedDayCountsWhatItBurned() {
        val d = diary().losing()
        val yesterday = d.goals(today.minusDays(1))
        assertEquals(2000.0 - 600, yesterday.kcal, 0.0)
        assertFalse(yesterday.ledger!!.usual)
        assertEquals(listOf("Rest" to "1,750", "Active" to "+ 250", "Deficit" to "− 600"), yesterday.ledger!!.parts(false))
        // A day without a reading, or with only a part of it, counts as a usual one.
        for (reading in listOf(Reading(), Reading(burn = 300.0))) {
            val gap = d.copy(health = d.health + (today.minusDays(1).toString() to reading)).goals(today.minusDays(1))
            assertTrue(gap.ledger!!.usual)
            assertEquals(2050.0 - 600, gap.kcal, 5.0)
            assertTrue(gap.why(false)!!.endsWith("A usual day, because this one has no reading"))
            assertEquals(listOf("Rest, usual day", "Active, usual day", "Deficit"), gap.ledger!!.parts(false).map { it.first })
        }
    }

    @Test
    fun withoutReadingsTheTypedGoalStays() {
        val goals = seed().losing().goals()
        assertTrue(goals.waiting)
        assertEquals(1800.0, goals.kcal, 0.0)
    }

    @Test
    fun totalsWithoutActivityGiveOneGoalForTheDay() {
        val d = diary().losing().let { d -> d.copy(health = d.health.mapValues { it.value.copy(active = null) }) }
        val ledger = d.goals().ledger!!
        assertFalse(ledger.split)
        assertEquals(2050.0 - 600, ledger.goal, 0.0)
        assertNull(ledger.tonight)
        assertEquals("2,050 burned − 600 deficit", d.goals().why(true))
        assertEquals(listOf("Burned, usual day" to "2,050", "Deficit" to "− 600"), ledger.parts(true))
        assertEquals("Burned", d.goals(today.minusDays(1)).ledger!!.parts(false).first().first)
        // To gain weight something is added, and to keep it there is nothing to take away.
        assertEquals("Extra" to "+ 300", d.losing(-300.0).goals().ledger!!.parts(true).last())
        assertEquals(listOf("Burned, usual day"), d.losing(0.0).goals().ledger!!.parts(true).map { it.first })
    }

    @Test
    fun macrosFollowTheCalories() {
        val goals = diary().losing().copy(macrosFollow = true).goals()
        assertEquals(140.0, goals.protein, 0.0)
        assertEquals(49.0, goals.fat, 0.0)
        assertEquals(117.0, goals.carbs, 0.0)
        assertEquals(21.0, goals.fiber, 0.0)
        assertEquals("Protein, carbs and fat add up to 1,469 kcal.", goals.macroText())
        // Too few calories for the protein leave no carbs, but never less than one.
        assertEquals(1.0, diary().copy(goal = 700.0, macrosFollow = true).goals().carbs, 0.0)
    }

    @Test
    fun aNewPlanLeavesTheDaysBeforeAlone() {
        val d = diary().losing(600.0, today.minusDays(10)).withPlan(today) { copy(deficit = 400.0) }
        assertEquals(1800.0, d.goals(today.minusDays(11)).kcal, 0.0)
        assertEquals(1400.0, d.goals(today.minusDays(1)).kcal, 0.0)
        assertEquals(400.0, d.goals().ledger!!.deficit, 0.0)
        // A second change on the same day replaces the first, and no change adds nothing.
        val again = d.withPlan(today) { copy(deficit = 450.0) }
        assertEquals(3, again.plans!!.size)
        assertSame(again, again.withPlan(today) { copy(deficit = 450.0) })
        // A typed goal is remembered for coming back to it.
        val typed = again.withPlan(today) { copy(goal = 1900.0) }
        assertEquals(1900.0, typed.goal, 0.0)
        assertEquals(1900.0, typed.goals().kcal, 0.0)
        assertEquals(typed, decode(encode(typed)))
    }

    @Test
    fun aDiaryFromBeforeHasNoPlans() {
        val old = encode(seed())
        assertFalse("plans" in old || "weightGoal" in old || "macrosFollow" in old)
        assertNull(decode(old).plans)
        val wrong = seed().copy(plans = listOf(GoalPlan("2026-12-02", 1800.0), GoalPlan("2026-12-01", 1800.0)))
        assertThrows(IllegalArgumentException::class.java) { wrong.validate() }
        assertThrows(IllegalArgumentException::class.java) {
            seed().copy(plans = listOf(GoalPlan("2026-12-02", deficit = 5000.0))).validate()
        }
    }

    @Test
    fun theDeficitFollowsTheTargetAndTheDate() {
        val start = diary().withDirection(today, 85.0, Direction.LOSE)
        assertEquals(500.0, start.planFor(today).deficit, 0.0)
        assertEquals(true, start.macrosFollow)
        // 5 kg at 500 kcal a day take 77 days, which is the first date.
        val target = start.withTarget(today, 85.0, 80.0)
        assertEquals(WeightGoal(today.toString(), 85.0, 80.0, today.plusDays(77).toString()), target.weightGoal)
        // From then on the date stays, whatever else changes.
        val lighter = target.withTarget(today, 85.0, 79.0)
        assertEquals(600.0, lighter.planFor(today).deficit, 0.0)
        assertEquals(target.weightGoal!!.copy(target = 79.0), lighter.weightGoal)
        val faster = target.withDeficit(today, 85.0, 700.0)
        assertEquals(700.0, faster.planFor(today).deficit, 0.0)
        assertEquals(target.weightGoal!!.copy(target = 78.0), faster.weightGoal)
        val later = target.withUntil(today, 85.0, today.plusDays(100))
        assertEquals(385.0, later.planFor(today).deficit, 0.0)
        assertEquals(today.plusDays(100).toString(), later.weightGoal!!.until)
        // Tomorrow is out of reach, so the deficit stops at its limit and the date follows it.
        val rushed = target.withUntil(today, 85.0, today.plusDays(1))
        assertEquals(MOST_DEFICIT, rushed.planFor(today).deficit, 0.0)
        assertEquals(today.plusDays(26).toString(), rushed.weightGoal!!.until)
        // The start stays while the target moves on the same side.
        val moved = target.withTarget(today.plusDays(20), 83.6, 79.0)
        assertEquals(today.toString(), moved.weightGoal!!.from)
        assertEquals(85.0, moved.weightGoal!!.kg, 0.0)
        assertEquals(target.weightGoal!!.until, moved.weightGoal!!.until)
        // A target on the wrong side changes nothing.
        assertSame(target, target.withTarget(today, 85.0, 90.0))
        listOf(target, lighter, faster, later, rushed, moved).forEach { it.validate() }
    }

    @Test
    fun aDeficitNeverLeadsToAWeightNobodyHas() {
        val year = diary().withDirection(today, 78.0, Direction.LOSE).withTarget(today, 78.0, 70.0)
            .withUntil(today, 78.0, today.plusDays(385))
        assertEquals(160.0, year.planFor(today).deficit, 0.0)
        assertEquals(38.0, year.withDeficit(today, 78.0, 800.0).weightGoal!!.target, 0.0)
        assertSame(year, year.withDeficit(today, 78.0, 1200.0))
        // A deficit too small to see by the date still leaves something to lose.
        val soon = year.withUntil(today, 78.0, today.plusDays(100)).withDeficit(today, 78.0, 1.0)
        assertEquals(77.9, soon.weightGoal!!.target, 0.0)
        // Heavier than at the start, the plan begins again from now.
        val heavier = year.withDeficit(today.plusDays(1), 80.0, 1.0)
        assertEquals(80.0, heavier.weightGoal!!.kg, 0.0)
        listOf(soon, heavier).forEach { it.validate() }
        val gaining = diary().withDirection(today, 60.0, Direction.GAIN).withTarget(today, 60.0, 65.0)
        assertEquals(today.plusDays(154).toString(), gaining.weightGoal!!.until)
        assertEquals(gaining.weightGoal!!.copy(target = 68.0), gaining.withDeficit(today, 60.0, -400.0).weightGoal)
    }

    @Test
    fun aDatePastOrAGoalReachedLeavesTheRestAlone() {
        val d = diary().withDirection(today, 85.0, Direction.LOSE).withTarget(today, 85.0, 80.0)
        // The date has passed, so it follows the deficit and the target stays.
        val late = today.plusDays(90)
        val slower = d.withDeficit(late, 82.0, 400.0)
        assertEquals(80.0, slower.weightGoal!!.target, 0.0)
        assertEquals(late.plusDays(39).toString(), slower.weightGoal!!.until)
        assertEquals(500.0, d.withTarget(late, 82.0, 79.0).planFor(late).deficit, 0.0)
        // Once it is reached, only a new target starts another one.
        val done = d.withDeficit(today.plusDays(50), 79.8, 300.0)
        assertEquals(d.weightGoal, done.weightGoal)
        assertEquals(d, d.withUntil(today.plusDays(50), 79.8, today.plusDays(70)))
        assertEquals(79.8, d.withTarget(today.plusDays(50), 79.8, 77.0).weightGoal!!.kg, 0.0)
    }

    @Test
    fun directionsKeepTheirOwnPlan() {
        val losing = diary().withDirection(today.minusDays(5), 85.0, Direction.LOSE).withDeficit(today.minusDays(5), 85.0, 650.0)
            .withTarget(today.minusDays(5), 85.0, 80.0)
        val keeping = losing.withDirection(today, 84.6, Direction.KEEP)
        assertEquals(0.0, keeping.planFor(today).deficit, 0.0)
        assertNull(keeping.weightGoal)
        assertEquals(650.0, keeping.withDirection(today.plusDays(1), 84.6, Direction.LOSE).planFor(today.plusDays(1)).deficit, 0.0)
        assertTrue(losing.withDirection(today, 84.6, Direction.GAIN).planFor(today).deficit < 0)
        // A typed goal keeps the target for later.
        val typed = losing.withPlan(today) { copy(goal = 1800.0) }
        assertNull(typed.planFor(today).direction)
        assertEquals(80.0, typed.withDirection(today, 84.6, Direction.LOSE).weightGoal!!.target, 0.0)
    }

    @Test
    fun daysAreMetByTheirOwnGoal() {
        val d = diary().losing(from = today.minusDays(5))
            .withPlan(today.minusDays(5)) { copy(steps = 8000.0, sleep = 450.0) }
            .eat(today.minusDays(6), 1700.0) // 1,800 typed
            .eat(today.minusDays(4), 1501.0) // 2,100 burned
            .eat(today.minusDays(3), 1400.0) // 2,000 burned
            .eat(today.minusDays(2), 1300.0)
            .eat(today, 200.0)
            .includeDayInReports(today.minusDays(2).toString(), false)
        val days = GoalDays(d, NO_HEALTH, at(13))
        fun met(kind: GoalKind, ago: Long) = days.result(kind, today.minusDays(ago))?.met
        assertEquals(true, met(GoalKind.CALORIES, 6))
        assertEquals(false, met(GoalKind.CALORIES, 4))
        assertEquals(true, met(GoalKind.CALORIES, 3))
        // Left out of the averages, without food, or still going.
        for (ago in listOf(2L, 1L, 0L)) assertNull(met(GoalKind.CALORIES, ago))
        assertEquals(2 to 3, days.met(GoalKind.CALORIES, today.minusDays(24), today))
        assertEquals(true, met(GoalKind.STEPS, 4))
        assertEquals(false, met(GoalKind.STEPS, 3))
        // Steps can still come today. The night is over.
        assertNull(met(GoalKind.STEPS, 0))
        assertEquals(false, met(GoalKind.SLEEP, 0))
        assertNull(met(GoalKind.SLEEP, 6))
        assertEquals("1,501 of 1,500 kcal", days.result(GoalKind.CALORIES, today.minusDays(4))!!.text(GoalKind.CALORIES))
        assertEquals("6h 10m of 7h 30m", days.result(GoalKind.SLEEP, today)!!.text(GoalKind.SLEEP))
    }

    /** Four weeks of meals and weights. [real] is the deficit that the weight shows. */
    private fun month(eaten: Double, real: Double): Diary {
        var d = diary().losing()
        for (ago in 1L..28) {
            val day = today.minusDays(ago)
            val wobble = if (ago % 3 == 0L) .3 else -.15
            d = d.eat(day, eaten).recordWeight(day, 84 + ago * real / KCAL_PER_KG + wobble)
        }
        return d
    }

    @Test
    fun theWeightCanCorrectTheBurnedCalories() {
        // Meals and watch say 600 a day, the weight says 450.
        val check = GoalDays(month(1450.0, 450.0), NO_HEALTH, at(13)).weightCheck()!!
        assertTrue(check.matters)
        assertEquals(150.0, check.correction, 20.0)
        assertEquals(1.6, check.lost, .1)
        assertEquals(2.2, check.expected, .1)
        assertEquals("You lost 1.7 kg in 4 weeks", check.title())
        assertTrue(check.reason().startsWith("By your meals and your watch it should be 2.2 kg lost. The watch may count too much"))
        // Once corrected, there is nothing left to ask.
        val corrected = month(1450.0, 450.0).withPlan(today) { copy(correction = check.correction) }
        val again = GoalDays(corrected, NO_HEALTH, at(13)).weightCheck()!!
        assertFalse(again.matters)
        assertEquals(1750.0 + 320 - 600 - check.correction, corrected.goals().kcal, 0.0)
        assertTrue(corrected.goals().why(true)!!.contains("correction − 600 deficit"))
        // The same when the weight agrees, also for someone who ate more than planned.
        assertFalse(GoalDays(month(1450.0, 600.0), NO_HEALTH, at(13)).weightCheck()!!.matters)
        assertFalse(GoalDays(month(1750.0, 300.0), NO_HEALTH, at(13)).weightCheck()!!.matters)
        assertNull(GoalDays(diary().losing(), NO_HEALTH, at(13)).weightCheck())
    }

    @Test
    fun theQuestionWaitsTwoWeeksAfterAnAnswer() {
        assertTrue(seed().asksAboutWeight(today))
        assertFalse(seed().copy(weightAnswer = today.minusDays(13).toString()).asksAboutWeight(today))
        assertTrue(seed().copy(weightAnswer = today.minusDays(14).toString()).asksAboutWeight(today))
    }

    @Test
    fun thePlanRunsFromTheStartToTheTarget() {
        val start = today.minusDays(11)
        val d = diary().withDirection(start, 85.0, Direction.LOSE).withDeficit(start, 85.0, 700.0).withTarget(start, 85.0, 80.0)
        val plan = d.planParts(today).flatten()
        assertEquals(start to 85.0, plan.first())
        assertEquals(84.0, plan.first { it.first == today }.second, 1e-6)
        assertEquals(LocalDate.parse(d.weightGoal!!.until), plan.last().first)
        assertEquals(80.0, plan.last().second, 1e-6)
        assertEquals("700 kcal deficit, 80 kg by Feb 7\nNo goals for steps and sleep yet", d.goalsText(today))
        val steps = seed().withPlan(today) { copy(steps = 8000.0) }
        assertEquals("1,800 kcal, 140 g protein\n8,000 steps", steps.goalsText(today))
        assertEquals("1,800 kcal, 140 g protein\n8,000 steps, 7h 30m sleep", steps.withPlan(today) { copy(sleep = 450.0) }.goalsText(today))
    }

    /** Losing 550 a day from 79.6 to 74 kg, weighed every day. The weight falls by [real] a day. */
    private fun onTheWay(days: Long, real: Double): Diary {
        val start = today.minusDays(days)
        val d = diary().withDirection(start, 79.6, Direction.LOSE).withDeficit(start, 79.6, 550.0).withTarget(start, 79.6, 74.0)
        return (0..days).fold(d) { all, i -> all.recordWeight(start.plusDays(i), 79.6 - i * real / KCAL_PER_KG) }
    }

    @Test
    fun theWayTellsHowFarBehindAndWhenItEnds() {
        val path = onTheWay(35, 330.0).weightPath(today, NO_HEALTH)!!
        // Planned 77.1. The average of the last week is the weight of three days ago, 78.2.
        assertEquals(1.1, path.behind(today)!!, 1e-9)
        assertEquals(PathText("1.1 kg", "behind the plan", "Today · Fri, Dec 25 · 78.2 kg, planned 77.1 kg"), path.text(today))
        assertEquals(330 / KCAL_PER_KG, -path.pace!!, 1e-9)
        // 4.2 kg more at 0.3 kg a week, where the plan has 44 days left.
        assertEquals(today.plusDays(99), path.arrival)
        assertEquals("At your pace you reach 74 kg around Apr 3, 8 weeks late.", path.paceText())
        assertEquals(PathText("76.4 kg", "planned", "Mon, Jan 4, 2027"), path.text(today.plusDays(10)))
        assertEquals(listOf(true), path.gaps().map { it.behind }.distinct())

        val quick = onTheWay(35, 770.0).weightPath(today, NO_HEALTH)!!
        assertEquals("ahead of the plan", quick.text(today).words)
        assertTrue(quick.paceText()!!.endsWith(", 3 weeks early."))
        assertEquals("On the plan", onTheWay(35, 620.0).weightPath(today, NO_HEALTH)!!.text(today).amount)
        assertTrue(onTheWay(35, -100.0).weightPath(today, NO_HEALTH)!!.paceText()!!.startsWith("At your pace you don’t get closer to 74 kg"))
        assertEquals("reached", onTheWay(90, 550.0).weightPath(today, NO_HEALTH)!!.text(today).words)
        // The first days say nothing about a pace.
        assertNull(onTheWay(6, 550.0).weightPath(today, NO_HEALTH)!!.paceText())
        assertNull(seed().weightPath(today, NO_HEALTH))
    }

    @Test
    fun aChangedPlanGoesOnFromTheWeightOfThatDay() {
        val change = today.minusDays(10)
        val d = onTheWay(35, 330.0).withUntil(change, 78.6, today.plusDays(90))
        val parts = d.planParts(today)
        assertEquals(2, parts.size)
        // The first part ends where it would have been.
        assertEquals(change, parts[0].last().first)
        assertEquals(79.6 - 25 * 550 / KCAL_PER_KG, parts[0].last().second, 1e-9)
        assertEquals(change to 78.6, parts[1].first())
        assertEquals(today.plusDays(90), parts[1].last().first)
        assertEquals(74.0, parts[1].last().second, 1e-9)
        assertEquals(78.6, d.planParts(today).flatten().toMap().getValue(change), 0.0)
        assertEquals(78.6, d.planFor(today).kg!!, 0.0)
        // Another goal from a later day on is no new start.
        val steps = d.withPlan(today) { copy(steps = 9000.0) }
        assertNull(steps.planFor(today).kg)
        assertEquals(parts, steps.planParts(today))
        // Plans from before the weight was kept run on as they were.
        val old = d.copy(plans = d.plans!!.map { it.copy(kg = null) })
        assertEquals(1, old.planParts(today).size)
        assertEquals(d, decode(encode(d.validate())))
    }

    @Test
    fun fixedAndByWeightKeepWhatBelongsToEach() {
        val d = onTheWay(35, 330.0)
        val typed = d.goal
        val fixed = d.withFixedGoal(today).validate()
        assertEquals(typed, fixed.planFor(today).goal!!, 0.0)
        assertNull(fixed.planFor(today.minusDays(1)).goal)
        assertEquals(d.weightGoal, fixed.weightGoal)
        assertNull(fixed.activeWeightGoal(today))
        val back = fixed.withGoalByWeight(today, 78.0).validate()
        assertEquals(550.0, back.planFor(today).deficit, 0.0)
        assertEquals(d.weightGoal, back.activeWeightGoal(today))
        assertEquals(d.planParts(today), back.planParts(today))
        // Another number, and the plan again ten days later. The target and the deficit are the same, and the date moves.
        val other = fixed.withPlan(today) { copy(goal = 2000.0) }
        val again = today.plusDays(10)
        val later = other.withGoalByWeight(again, 78.0).validate()
        assertEquals(d.weightGoal!!.copy(until = again.plusDays(56).toString()), later.activeWeightGoal(again))
        // The way goes on from the weight of that day, and stood still until then.
        val parts = later.planParts(again)
        assertEquals(2, parts.size)
        assertEquals(again to 78.0, parts[1].first())
        assertEquals(again.plusDays(56) to 74.0, parts[1].last())
        assertEquals(1, parts[0].filter { it.first >= today }.map { it.second }.distinct().size)
        // Without a weight the date moves on by the ten days.
        val blind = other.withGoalByWeight(again, null).validate()
        assertEquals(LocalDate.parse(d.weightGoal!!.until).plusDays(10).toString(), blind.weightGoal!!.until)
        assertEquals(1, blind.planParts(again).size)
        // A target that was reached in between stays reached.
        assertEquals(d.weightGoal, other.withGoalByWeight(again, 73.5).weightGoal)
        assertEquals(550.0, later.planFor(today.plusDays(10)).deficit, 0.0)
        assertEquals(2000.0, later.planFor(today.plusDays(9)).goal!!, 0.0)
        assertEquals(2000.0, later.withFixedGoal(today.plusDays(11)).planFor(today.plusDays(11)).goal!!, 0.0)
        // Set and left on the same day, it is still known.
        assertFalse(seed().hadGoalByWeight(today))
        val brief = seed().withDirection(today, 85.0, Direction.LOSE).withFixedGoal(today).validate()
        assertFalse(brief.goalMoves)
        assertTrue(brief.hadGoalByWeight(today))
        assertEquals(500.0, brief.withGoalByWeight(today, 85.0).planFor(today).deficit, 0.0)
        // Tapping the one that is on already changes nothing.
        assertEquals(d, d.withGoalByWeight(today, 78.0))
        assertEquals(fixed, fixed.withFixedGoal(today))
    }

    @Test
    fun theWayIsMeasuredFromTheWeightOfTheLastChangeWhenItWentUp() {
        val d = diary().withDirection(today.minusDays(7), 82.0, Direction.LOSE).withTarget(today.minusDays(7), 82.0, 74.0)
        assertEquals(82.0, d.startWeight(d.weightGoal!!), 0.0)
        // The plan was changed at a higher weight, and its deficit goes by that one.
        val until = today.plusDays(180)
        val up = d.withUntil(today, 83.5, until)
        assertEquals(83.5, up.startWeight(up.weightGoal!!), 0.0)
        assertEquals(kotlin.math.round(9.5 * KCAL_PER_KG / 180), up.planFor(today).deficit, 0.0)
        // Later days and other goals don't take it back, and a change at a lower weight keeps what was lost.
        val later = up.withPlan(today.plusDays(3)) { copy(steps = 9000.0) }
        assertEquals(83.5, later.startWeight(later.weightGoal!!), 0.0)
        val down = d.withUntil(today, 80.0, until)
        assertEquals(82.0, down.startWeight(down.weightGoal!!), 0.0)
        // Plans from before the goal don't count.
        val old = d.copy(plans = listOf(GoalPlan(today.minusDays(60).toString(), deficit = 300.0, kg = 90.0)) + d.plans!!)
        assertEquals(82.0, old.startWeight(old.weightGoal!!), 0.0)
        val gaining = diary().withDirection(today.minusDays(7), 60.0, Direction.GAIN).withTarget(today.minusDays(7), 60.0, 65.0)
            .withUntil(today, 59.0, until)
        assertEquals(59.0, gaining.startWeight(gaining.weightGoal!!), 0.0)
    }

    @Test
    fun theWeightNowIsAnAverage() {
        val d = seed().recordWeight(today, 80.0).recordWeight(today.minusDays(3), 81.0).recordWeight(today.minusDays(9), 90.0)
        assertEquals(WeightNow(80.5, today), d.weightNow(today, NO_HEALTH))
        assertNull(seed().weightNow(today, NO_HEALTH))
    }

    @Test
    fun aHardPlanIsNamed() {
        assertNull(paceWarning(500.0, 1500.0))
        assertNull(paceWarning(-300.0, 2500.0))
        assertNull(paceWarning(-990.0, 2500.0))
        assertEquals("That is gaining faster than 0.9 kg a week. Pick less extra a day.", paceWarning(-1500.0, 3500.0))
        assertEquals(
            "That is gaining faster than 0.9 kg a week. Pick a later date or less extra a day.",
            paceWarning(-1500.0, 3500.0, 90.0),
        )
        assertTrue(paceWarning(500.0, 1100.0)!!.startsWith("That leaves less than 1,200 kcal"))
        assertTrue(paceWarning(1100.0, 1500.0)!!.startsWith("That is faster"))
        assertEquals("That is faster than 0.9 kg a week. Pick a smaller deficit.", paceWarning(1100.0, null))
        assertTrue(paceWarning(500.0, 1500.0, 39.9)!!.startsWith("Below 40 kg is underweight"))
        assertNull(paceWarning(500.0, 1500.0, 40.0))
    }

    @Test
    fun theUsualActivityEndsAtNight() {
        assertEquals(1.0, activityLeft(LocalTime.of(3, 0)), 0.0)
        assertEquals(.6, activityLeft(LocalTime.of(13, 0)), 1e-9)
        assertEquals(0.0, activityLeft(LocalTime.of(23, 0)), 0.0)
    }

    @Test
    fun stepsAndSleepSayHowFarTheyAre() {
        assertEquals("5,200 so far, 2,800 to go", HealthMetric.STEPS.goalText(5200.0, 8000.0))
        assertEquals("6h 10m, 1h 20m short", HealthMetric.SLEEP.goalText(370.0, 450.0))
        assertEquals("7h 30m, goal met", HealthMetric.SLEEP.goalText(450.0, 450.0))
        assertEquals("", wholeText(" ", 100))
        assertEquals("90", wholeText("90.4", 100))
        assertNull(wholeText("101", 100))
        assertNull(weightText("19"))
    }
}
