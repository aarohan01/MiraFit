package dev.mirafit

import androidx.compose.ui.graphics.luminance
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Test

class NutritionReportTest {
    private val today = LocalDate.of(2026, 12, 22)

    private fun report(d: Diary, start: LocalDate = today.minusDays(6), end: LocalDate = today) =
        Report(d, start, end, today)

    private fun goals(d: Diary) = GoalDays(d, NO_HEALTH, today.atStartOfDay(ZoneId.of("UTC")))

    @Test
    fun theGoalsOfADayComeFromOnePlace() {
        val d = seed().copy(goal = 1900.0, protein = 150.0)
        val goals = goals(d).on(today)
        assertEquals(1900.0, goals[null], 0.0)
        assertEquals(150.0, goals[Nutrient.PROTEIN], 0.0)
        assertEquals(d.carbTarget, goals[Nutrient.CARBS], 0.0)
        assertEquals(d.fatTarget, goals[Nutrient.FAT], 0.0)
        assertEquals(d.fiberTarget, goals[Nutrient.FIBER], 0.0)
        // More protein and fiber is fine, more of the others is over the goal.
        assertEquals(Intake.REACHED, goals.level(160.0, Nutrient.PROTEIN))
        assertEquals(Intake.BUILDING, goals.level(140.0, Nutrient.PROTEIN))
        assertEquals(Intake.ABOVE, goals.level(1901.0, null))
        assertEquals(Intake.APPROACHING, goals.level(1800.0, null))
        assertEquals(Intake.OPEN, goals.level(900.0, null))
    }

    @Test
    fun averagesStandNextToTheGoalAndThePeriodBefore() {
        var d = seed().copy(goal = 1800.0)
        for (ago in 1L..3L) d = d.quick(today.minusDays(ago), 0, "Lunch", 1700.0 + 100 * ago, 100.0)
        for (ago in 7L..9L) d = d.quick(today.minusDays(ago), 0, "Lunch", 2000.0, 90.0)
        d = d.quick(today, 0, "Snack", 100.0, 5.0)
        val now = report(d)
        val before = report(d, today.minusDays(13), today.minusDays(7))
        val rows = averageRows(now, before, goals(d))
        assertEquals(listOf("Calories", "Protein", "Carbs", "of which fiber", "Fat"), rows.map { it.name })
        // Today is unfinished, so three days count.
        assertEquals(AverageRow("Calories", "1,900 kcal", "Goal 1,800 kcal", "100 less"), rows[0])
        assertEquals(AverageRow("Protein", "100 g", "Goal 140 g", "10 g more"), rows[1])
        // Quick entries say nothing about carbs, so there is nothing to compare.
        assertEquals("Unknown", rows[2].amount)
        assertNull(rows[2].change)
        assertTrue(rows[3].part)
        assertNull(averageRows(now, null, goals(d))[0].change)
        // One earlier day is not enough to compare three with.
        assertNull(averageRows(now, report(d, today.minusDays(9), today.minusDays(9)), goals(d))[0].change)
        assertEquals("No change", averageRows(now, now, goals(d))[0].change)
    }

    @Test
    fun aPeriodWithoutAFinishedDayHasNoAverage() {
        val onlyToday = seed().quick(today, 0, "Snack", 100.0, 5.0)
        assertEquals(emptyList<AverageRow>(), averageRows(report(onlyToday), null, goals(onlyToday)))
        val empty = report(seed(), today.minusDays(13), today.minusDays(7))
        assertEquals(emptyList<AverageRow>(), averageRows(empty, report(onlyToday), goals(onlyToday)))
    }

    @Test
    fun anAverageSaysWhichDaysItUses() {
        var d = seed()
        d = d.put(today.minusDays(1).toString(), 0, Portion("egg", 2.0, "egg"))
        d = d.put(today.minusDays(2).toString(), 0, Portion("egg", 2.0, "egg")).quick(today.minusDays(2), 0, "Bar", 200.0, null)
        val protein = averageRows(report(d), null, goals(d))[1]
        assertEquals("12.6 g", protein.amount)
        assertEquals("Goal 140 g · 1 of 2 days", protein.goal)
    }

    @Test
    fun mealsAndFoodsAreAveragesOfTheDaysThatCount() {
        var d = seed()
        for (ago in 1L..2L)
            d = d.put(today.minusDays(ago).toString(), 0, Portion("egg", 2.0, "egg"))
                .put(today.minusDays(ago).toString(), 2, Portion("rice", 200.0, "g"))
        d = d.put(today.minusDays(2).toString(), 0, Portion("egg", 2.0, "egg"))
        // Today and a day that was left out don't count.
        d = d.put(today.toString(), 4, Portion("rice", 500.0, "g"))
        d = d.put(today.minusDays(3).toString(), 4, Portion("rice", 500.0, "g"))
            .includeDayInReports(today.minusDays(3).toString(), false)
        val report = report(d)
        val meals = report.sources(null, foods = false)
        assertEquals(listOf(d.categories[2], d.categories[0]), meals.map { it.name })
        assertEquals(260.0, meals[0].amount!!, 1e-9)
        assertEquals(234.0, meals[1].amount!!, 1e-9)
        assertEquals(1.0, meals.sumOf { it.share }, 1e-9)
        // By protein, the eggs come first.
        val foods = report.sources(Nutrient.PROTEIN, foods = true)
        assertEquals(listOf("egg", "rice"), foods.map { it.food!!.key })
        assertEquals(18.9, foods[0].amount!!, 1e-9)
        assertEquals("234 kcal", kcalText(foods[0].n.text().kcal))
    }

    @Test
    fun aSourceWithoutTheNutrientComesLast() {
        val day = today.minusDays(1)
        val d = seed().quick(day, 0, "Bar", 900.0, null).put(day.toString(), 1, Portion("egg", 1.0, "egg"))
        val foods = report(d).sources(Nutrient.PROTEIN, foods = true)
        assertEquals(2, foods.size)
        assertNull(foods[1].amount)
        assertEquals(0.0, foods[1].share, 0.0)
        assertEquals(1.0, foods[0].share, 1e-9)
    }

    @Test
    fun anEditedFoodIsOneSource() {
        val egg = seed().food("egg")
        val first = seed().put(today.minusDays(2).toString(), 0, Portion("egg", 1.0, "egg"))
        val edited = first.editIngredient(egg, egg.copy(key = "egg2", n = egg.n * 1.1))
        val d = edited.put(today.minusDays(1).toString(), 0, Portion("egg2", 1.0, "egg"))
        val foods = report(d).sources(null, foods = true)
        assertEquals(1, foods.size)
        assertEquals("egg2", foods[0].food!!.key)
    }

    @Test
    fun onlyTodayStillShowsItsMeals() {
        val d = seed().put(today.toString(), 0, Portion("egg", 1.0, "egg"))
        assertEquals(78.0, report(d).sources(null, foods = false).single().amount!!, 1e-9)
        assertTrue(report(seed()).sources(null, foods = false).isEmpty())
    }

    @Test
    fun aDaySaysHowItWent() {
        val d = seed().copy(goal = 1800.0)
        val goals = goals(d).on(today)
        assertEquals("46 kcal under", dayText(1754.0, goals, today = false, counts = true))
        assertEquals("254 kcal over", dayText(2054.0, goals, today = false, counts = true))
        assertEquals("On your goal", dayText(1800.2, goals, today = false, counts = true))
        assertEquals("So far", dayText(437.0, goals, today = true, counts = false))
        assertEquals("Not counted", dayText(1688.0, goals, today = false, counts = false))
    }

    @Test
    fun theGoalLineStandsOutFromTheCardAndTheAverageInEveryTheme() {
        for (palette in palettes) {
            val c = palette.fixed ?: continue
            val goal = c.goalLine
            val average = c.averageTint(c.primary)
            val light = listOf(goal, c.surface).map { it.luminance() + .05f }.sorted()
            assertTrue("${palette.name}: card", light[1] / light[0] >= 3f)
            val apart = listOf(goal.red - average.red, goal.green - average.green, goal.blue - average.blue)
            assertTrue("${palette.name}: average", apart.maxOf { abs(it) } >= .2f)
        }
    }
}
