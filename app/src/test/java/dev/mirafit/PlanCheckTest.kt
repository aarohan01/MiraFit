package dev.mirafit

import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.*
import org.junit.Test

/** The weekly look at a weight that is off its plan, and what the answers to it change. */
class PlanCheckTest {
    private val today = LocalDate.of(2026, 12, 25)
    private val start = today.minusDays(35)
    private val until = today.plusDays(44)

    private fun at(day: LocalDate = today): ZonedDateTime = day.atTime(13, 0).atZone(ZoneId.of("UTC"))

    private fun Diary.check(day: LocalDate = today) = planCheck(at(day), NO_HEALTH)

    /** From 79.6 to 74 kg with 550 a day, weighed every day up to [last]. The weight shows [real] a day. */
    private fun way(real: Double, last: LocalDate = today): Diary {
        val d = seed().withDirection(start, 79.6, Direction.LOSE).withDeficit(start, 79.6, 550.0).withTarget(start, 79.6, 74.0)
        return generateSequence(start) { it.plusDays(1) }.takeWhile { it <= last }.fold(d) { all, day ->
            all.recordWeight(day, 79.6 - java.time.temporal.ChronoUnit.DAYS.between(start, day) * real / KCAL_PER_KG)
        }
    }

    /** Four weeks that burned [burn] and were eaten with [eaten] a day. */
    private fun Diary.living(burn: Double, eaten: Double? = null): Diary =
        (1L..28L).map { today.minusDays(it) }.fold(this) { d, day ->
            val key = day.toString()
            val next = d.copy(health = d.health + (key to d.health.getValue(key).copy(active = 300.0, burn = burn)))
            if (eaten == null) next else next.quick(day, 0, "Meal", eaten, null)
        }

    @Test
    fun aWeightBehindItsPlanCanTakeMoreOrLonger() {
        val d = way(330.0)
        assertEquals(until.toString(), d.weightGoal!!.until)
        val check = d.check()!!
        assertEquals(PlanCheck(1.1, 78.2, 735.0, today.plusDays(59)), check)
        assertEquals("You’re 1.1 kg behind your plan", check.title())
        assertEquals(
            "With a deficit of 735 kcal a day instead of 550, you still reach 74 kg by Feb 7. That is 0.67 kg a week. " +
                "If you stay at 550 kcal, you get there around Feb 22.",
            check.reason(d, today),
        )

        val more = d.withDeficitOf(check, today).validate()
        assertEquals(735.0, more.planFor(today).deficit, 0.0)
        assertEquals(d.weightGoal, more.weightGoal)
        assertEquals(550.0, more.planFor(today.minusDays(1)).deficit, 0.0)
        assertEquals(0.0, more.weightPath(today, NO_HEALTH)!!.behind(today)!!, 0.0)

        val longer = d.withDateOf(check, today).validate()
        assertEquals(550.0, longer.planFor(today).deficit, 0.0)
        assertEquals(today.plusDays(59).toString(), longer.weightGoal!!.until)
        assertEquals(0.0, longer.weightPath(today, NO_HEALTH)!!.behind(today)!!, 0.0)

        // A change gets two weeks to show, even when the answer itself is forgotten.
        for (next in listOf(more, longer)) {
            assertNull(next.check())
            assertNull(next.copy(planAnswer = null).check(today.plusDays(13)))
        }
        val left = d.copy(planAnswer = today.toString())
        assertNull(left.check())
        assertNull(d.copy(planAnswer = today.minusDays(6).toString()).check())
        assertEquals(check, d.copy(planAnswer = today.minusDays(7).toString()).check())
    }

    @Test
    fun thePlanGetsTwoWeeksAfterAFixedGoal() {
        val d = way(100.0, today.plusDays(35))
        assertNotNull(d.check())
        val now = d.weightNow(today, NO_HEALTH)!!.kg
        for (days in listOf(3L, 30L)) {
            val fixed = d.withFixedGoal(today.minusDays(days))
            assertNull(fixed.check())
            val back = fixed.withGoalByWeight(today, now).validate()
            assertNull(back.check())
            assertNull(back.check(today.plusDays(13)))
            assertEquals(550.0, back.planFor(today).deficit, 0.0)
            // Those days don't count as days behind the plan.
            assertEquals(0.0, back.weightPath(today, NO_HEALTH)!!.behind(today)!!, .1)
            assertEquals(dayReached(today, now, 74.0, 550.0).toString(), back.weightGoal!!.until)
            assertNotNull(back.check(today.plusDays(35)))
        }
    }

    @Test
    fun aWeightAheadOfItsPlanCanTakeItEasier() {
        val d = way(880.0)
        val check = d.check()!!
        assertEquals(-1.2, check.behind, 0.0)
        assertEquals(332.5, check.deficit!!, .6)
        assertNull(check.until)
        assertEquals("You’re 1.2 kg ahead of your plan", check.title())
        assertTrue(check.reason(d, today).endsWith(" kcal a day instead of 550, you still reach 74 kg by Feb 7."))
    }

    @Test
    fun catchingUpTooFastOnlyMovesTheDate() {
        val d = way(-100.0)
        val check = d.check()!!
        assertNull(check.deficit)
        assertEquals(today.plusDays(84), check.until)
        assertEquals(
            "To get there by Feb 7 would take more than 0.9 kg a week. If you stay at 550 kcal, you get there around Mar 19.",
            check.reason(d, today),
        )
        // The same when it would leave too little to eat.
        val little = way(330.0).living(burn = 1900.0)
        assertNull(little.check()!!.deficit)
        assertTrue(little.check()!!.reason(little, today).startsWith("To get there by Feb 7 would leave less than 1,200 kcal to eat."))
        assertEquals(735.0, way(330.0).living(burn = 2400.0).check()!!.deficit!!, 0.0)
        // And when the date is over.
        val over = d.copy(weightGoal = d.weightGoal!!.copy(until = today.minusDays(1).toString()))
        assertTrue(over.check()!!.reason(over, today).startsWith("Dec 24 has passed. If you stay at"))
    }

    @Test
    fun onlyTwoWeeksOffThePlanCount() {
        assertNull(way(550.0).check())
        // Half a kilogram is nothing.
        assertNull(way(480.0).check())
        // It just fell behind.
        val sudden = (0L..9L).fold(way(550.0)) { d, ago -> d.recordWeight(today.minusDays(ago), 79.0) }
        assertTrue(sudden.weightPath(today, NO_HEALTH)!!.behind(today)!! > 1)
        assertNull(sudden.check())
        // Too few weights, or none in the last days.
        assertNull(way(330.0, last = today.minusDays(5)).check())
        assertNotNull(way(330.0, last = today.minusDays(3)).check())
        val rare = way(330.0).let { d -> d.copy(health = d.health.filterKeys { LocalDate.parse(it).dayOfMonth % 5 == 0 }) }
        assertNull(rare.check())
        // Nothing to look at without a plan, or once the target is reached.
        assertNull(way(330.0).withPlan(today) { copy(goal = 1800.0) }.check())
        assertNull(way(330.0).copy(weightGoal = null).check())
        assertNull(way(330.0).let { d -> d.copy(weightGoal = d.weightGoal!!.copy(target = 78.5)) }.check())
    }

    @Test
    fun theBurnedCaloriesAreCorrectedFirst() {
        // The meals and the watch say 550 a day, and the weight says 330.
        val d = way(330.0).living(burn = 2350.0, eaten = 1800.0)
        assertTrue(d.check()!!.waits)
        assertTrue(d.planNews(at(), NO_HEALTH) is PlanNews.Off)
        val corrected = d.withPlan(today) { copy(correction = 220.0) }.copy(weightAnswer = today.toString())
        assertNull(corrected.check())
        assertNull(corrected.check(today.plusDays(13)))
        // Without a correction the plan has to do.
        val kept = d.copy(weightAnswer = today.toString())
        assertFalse(kept.check()!!.waits)
        assertEquals(735.0, kept.check()!!.deficit!!, 0.0)
        // The meals explain it, so there is nothing to correct.
        assertFalse(way(330.0).living(burn = 2350.0, eaten = 2020.0).check()!!.waits)
    }

    @Test
    fun whatChangedByItselfCanBeTakenBack() {
        val d = way(330.0).copy(planSelf = true)
        val changed = d.adjusted(d.check()!!, today).validate()
        assertEquals(735.0, changed.planFor(today).deficit, 0.0)
        assertEquals(PlanChange(today.toString(), 550.0, until.toString()), changed.planChange)
        assertEquals(changed, decode(encode(changed)))
        assertEquals("Your deficit is now 735 kcal a day", changed.planChange!!.title(changed, today))
        assertEquals(
            "Changed today from 550, because your weight was behind the plan. You still reach 74 kg by Feb 7.",
            changed.planChange!!.reason(changed, today),
        )
        assertTrue(changed.planNews(at(), NO_HEALTH) is PlanNews.Changed)
        assertTrue(changed.planNews(at(today.plusDays(6)), NO_HEALTH) is PlanNews.Changed)
        assertNull(changed.planNews(at(today.plusDays(7)), NO_HEALTH))

        val back = changed.withoutPlanChange(today).validate()
        assertEquals(550.0, back.planFor(today).deficit, 0.0)
        assertEquals(d.weightGoal, back.weightGoal)
        assertEquals(d.planParts(today), back.planParts(today))
        assertNull(back.planNews(at(), NO_HEALTH))
        // Days later, the days in between keep what they had.
        val later = changed.withoutPlanChange(today.plusDays(3)).validate()
        assertEquals(735.0, later.planFor(today.plusDays(2)).deficit, 0.0)
        assertEquals(550.0, later.planFor(today.plusDays(3)).deficit, 0.0)
        assertEquals(1, later.planParts(today.plusDays(3)).size)

        // Too fast, so the date moved.
        val slow = way(-100.0).let { it.adjusted(it.check()!!, today) }.validate()
        assertEquals(550.0, slow.planFor(today).deficit, 0.0)
        assertEquals("Your new date is Mar 19", slow.planChange!!.title(slow, today))
        assertEquals(
            "Changed today from Feb 7, because your weight was behind the plan and catching up would be too fast. " +
                "Your calories stay as they were.",
            slow.planChange!!.reason(slow, today),
        )
        assertEquals(until.toString(), slow.withoutPlanChange(today).weightGoal!!.until)
        // A new plan of one's own leaves nothing to take back.
        assertNull(changed.withUntil(today, 78.2, today.plusDays(90)).planChange)
    }

    @Test
    fun itWorksForGainingToo() {
        val d = (0L..35L).fold(seed().withDirection(start, 70.0, Direction.GAIN).withTarget(start, 70.0, 74.0)) { all, i ->
            all.recordWeight(start.plusDays(i), 70 + i * 50 / KCAL_PER_KG)
        }
        val check = d.check()!!
        assertTrue(check.behind > .5)
        assertTrue(check.deficit!! < -250)
        assertTrue(check.reason(d, today).contains(" kcal extra a day instead of 250, you still reach 74 kg by "))
        val changed = d.adjusted(check, today)
        assertTrue(changed.planChange!!.title(changed, today).startsWith("Your extra is now "))
    }
}
