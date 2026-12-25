package dev.mirafit

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

/** The readings and meals behind the pictures in Android's list of widgets. All of it is invented. */
internal fun widgetSample(today: LocalDate = LocalDate.now(), time: LocalTime = LocalTime.of(13, 10)): WidgetFacts {
    val now = ZonedDateTime.now().with(today).with(time)
    val readings = (0L..45L).associate { ago ->
        val sway = (ago * 7 % 11).toDouble() / 10
        val active = if (ago == 0L) 320.0 else 440.0 + 40 * sway
        today.minusDays(ago).toString() to Reading(
            kg = if (ago % 2 == 0L && ago <= 24) 84.1 + ago * .055 + sway * .3 else null,
            steps = if (ago == 0L) 5240.0 else 7400.0 + 1300 * sway,
            active = active,
            burn = if (ago == 0L) 1780 * now.toLocalTime().toSecondOfDay() / 86400.0 + active else 1780 + active,
            sleepMinutes = 380.0 + 40 * sway,
        )
    }
    val kitchen = seed().catalogUpdate()
    val start = kitchen.copy(
        foods = kitchen.foods.map { it.copy(name = it.name.substringBefore(" • ").trimEnd('.')) },
        health = readings,
        protein = 140.0,
        macrosFollow = true,
        plans = listOf(GoalPlan(today.minusDays(60).toString(), deficit = 600.0, steps = 8000.0, sleep = 450.0)),
        weightGoal = WeightGoal(today.minusDays(24).toString(), 85.6, 80.0, today.plusDays(54).toString()),
    )
    fun Diary.meal(ago: Long, meal: Int, n: Nutrition): Diary {
        val food = Food(name = "Meal", n = n, units = mapOf("portion" to 1.0), deleted = true)
        return copy(foods = foods + food).put(today.minusDays(ago).toString(), meal, food.standard())
    }
    val week = listOf(1.0, .9, .96, .94, 1.08, 1.12)
    val d = week.foldIndexed(start) { i, d, share -> d.meal(i + 1L, 2, Nutrition(1640 * share, 100.0, 150.0, 50.0, 20.0)) }
        .meal(0, 0, Nutrition(310.0, 21.0, 34.0, 9.0, 4.0))
        .meal(0, 1, Nutrition(120.0, 6.0, 12.0, 5.0, 2.0))
        .meal(0, 2, Nutrition(450.0, 35.0, 38.0, 17.0, 5.0))
    return WidgetFacts(d, HealthTimeline(HealthAccess(true, emptySet())), now)
}
