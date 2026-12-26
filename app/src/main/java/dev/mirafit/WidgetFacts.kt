package dev.mirafit

import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/** An amount of today beside its [goal]. Without a [value] it is not known, and without a goal it only stands there. */
internal class WidgetAmount(
    val name: String,
    val value: Double?,
    val goal: Double?,
    private val least: Boolean,
    private val missing: String = "left",
    private val write: (Double) -> String,
) {
    val level: Intake?
        get() = if (value == null || goal == null) null else level(value, goal, least)

    /** How full the bar is. */
    val share: Float
        get() = if (value == null || goal == null) 0f else (value / goal).toFloat().coerceIn(0f, 1f)

    val shown: String
        get() = value?.let(write) ?: "–"

    private fun gap(left: String, met: String, over: (String) -> String): String {
        if (value == null || goal == null) return if (value == null) "Unknown" else write(value)
        val gap = goal.roundToLong() - value.roundToLong()
        return when {
            gap > 0 -> write(gap.toDouble()) + left
            least || gap == 0L -> met
            else -> over(write(-gap.toDouble()))
        }
    }

    /** "78 g left", "goal met", or "12 g over". Steps and sleep use the words that Goals has for them. */
    val text: String
        get() = gap(" $missing", "goal met") { "$it over" }

    /** The same where the name above it says enough: "78 g", "Met", or "+12 g". */
    val short: String
        get() = if (value == null) "?" else gap("", "Met") { "+$it" }
}

/** One bar of the last seven days. [share] is what was eaten of the goal, or null without food. */
internal class WidgetDay(val day: LocalDate, val share: Float?, val state: State) {
    enum class State {
        /** Met its goal, or can still do so. */
        FINE,
        /** Less than the goal of a plan to gain weight. */
        SHORT,
        OVER,
        /** Left out of the averages, or without a goal to compare with. */
        APART,
    }

    val letter: String
        get() = day.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.US)
}

/** A food to log with one tap. [entry] is the key of what the last tap logged, as long as that can be undone. */
internal class WidgetFood(val food: Food, val portion: Portion, val kcal: Double, val entry: String?) {
    val detail: String
        get() = portion.shortLabel() + " · " + kcalText(kcal)
}

internal class WidgetWeight(
    val now: Double,
    val target: Double?,
    val until: String?,
    val reached: Boolean,
    val start: LocalDate,
    val end: LocalDate,
    val points: List<Pair<LocalDate, Double>>,
    val average: List<Pair<LocalDate, Double>>,
    /** A changed plan starts a new part, as in Reports. */
    val plan: List<List<Pair<LocalDate, Double>>>,
) {
    /** What is still to lose or to gain. */
    val gap: String?
        get() = target?.let { if (reached) null else (kotlin.math.round(abs(now - it) * 10) / 10).shown() }
}

/** Readings count as from now for this long. */
private const val FRESH_MINUTES = 60L

/** The weights that a widget looks back on. */
internal const val WIDGET_WEIGHT_DAYS = 90L

/** Everything the widgets show, worked out from the diary and the [health] readings that are known at the time [now]. */
internal class WidgetFacts(
    val d: Diary,
    val health: HealthTimeline,
    val now: ZonedDateTime,
    /** What was logged from this widget a moment ago. */
    private val added: WidgetAdded? = null,
) {
    val today: LocalDate = now.toLocalDate()
    private val days = GoalDays(d, health, now)
    val goals: DayGoals = days.on(today)
    private val eatenToday = d.log.filter { it.date == today.toString() }
    private val foods = eatenToday.map { it.n }
    /** The meal of the hour. After a tap a widget stays at its meal for as long as it offers Undo. */
    val meal: Int = added?.meal?.takeIf { it in d.categories.indices } ?: d.mealAt(now.hour)
    val mealName: String = d.categories[meal]

    private val grams: (Double) -> String = { whole(it) + " g" }

    val calories = WidgetAmount("Calories", foods.sumOf { it.kcal }, goals.kcal, goals.isLeast(null)) { whole(it) }

    /** What is left of the calories, below zero when it was more than the goal. The Diary shows the same number. */
    val left: Double = goals.kcal - calories.value!!

    val macros: List<WidgetAmount> =
        listOf(Nutrient.PROTEIN, Nutrient.CARBS, Nutrient.FAT, Nutrient.FIBER).map {
            WidgetAmount(it.title, foods.known(it).value, goals[it], goals.isLeast(it), write = grams)
        }

    val steps = reading(HealthMetric.STEPS, goals.steps)
    val sleep = reading(HealthMetric.SLEEP, goals.sleep)

    private fun reading(metric: HealthMetric, goal: Double?) =
        WidgetAmount(
            metric.title, health.forDay(d, today, metric)?.value, goal, true,
            if (metric == HealthMetric.SLEEP) "short" else "to go", metric::display,
        )

    private val checked = health.checkedAt?.takeIf { it.toLocalDate() == today }

    /** The time of the readings of today, when they are no longer from now. */
    val readAt: String? =
        checked?.takeIf { ChronoUnit.MINUTES.between(it, now.toLocalDateTime()) >= FRESH_MINUTES }?.clock()

    /** When the readings of today stop being from now, or null when they are not. */
    val stale: ZonedDateTime? =
        checked?.plusMinutes(FRESH_MINUTES)?.atZone(now.zone)?.takeIf { it > now && it.toLocalDate() == today }

    /** Health Connect has readings that were not looked at yet today. */
    private val unread = burnMetrics.any(health.access::canRead) && health.checkedAt?.toLocalDate() != today

    val goalText: String =
        (if (goals.ledger != null && readAt == null && !unread) "Goal now " else "Goal ") + whole(goals.kcal)

    /** Where the goal goes from here, or how it came about. Null when it is the same all day. */
    val outlook: String?
        get() {
            val ledger = goals.ledger
            return when {
                goals.waiting -> "No readings of what you burn"
                ledger == null -> null
                unread -> "Open MiraFit to read today’s activity"
                readAt != null -> "With your activity until $readAt"
                ledger.tonight != null && ledger.tonight > goals.kcal ->
                    "About " + whole(ledger.tonight) + " by tonight on a usual day"
                ledger.split && ledger.active > 0 -> kcalText(ledger.active) + " earned by moving"
                else -> null
            }
        }

    /** The meals in sight, with what was eaten at each. As in the Diary, a hidden one comes back on a day with food in it. */
    val meals: List<Pair<Int, Double?>> =
        d.categories.indices.map { i ->
            i to eatenToday.filter { it.category == i }.takeIf { it.isNotEmpty() }?.sumOf { it.n.kcal }
        }.filter { (i, kcal) -> i !in d.hidden || kcal != null }

    /** The foods that Add food offers first for the meal of now. */
    fun usual(count: Int): List<WidgetFood> {
        val offered = added?.shown?.mapNotNull { d.latest(it) } ?: d.suggestions(meal, "", 0)
        return offered.take(count).map { f ->
            val portion = d.suggestedPortion(f, meal)
            WidgetFood(f, portion, portion.of(f).kcal, added?.entryOf(f.key, d))
        }
    }

    val week: List<WidgetDay> = d.fastedDays().let { fasted ->
        (6L downTo 0L).map { ago ->
            val day = today.minusDays(ago)
            val entries = d.log.filter { it.date == day.toString() }
            val goals = days.on(day)
            // A fast is a day of 0 kcal, and gets the foot of a bar. A day that says nothing gets none.
            val silent = entries.isEmpty() && day.toString() !in fasted
            val share = if (silent) null else (entries.sumOf { it.n.kcal } / goals.kcal).toFloat()
            val state =
                when {
                    goals.waiting || day.toString() in d.excludedReportDays.orEmpty() -> WidgetDay.State.APART
                    share == null -> WidgetDay.State.FINE
                    goals.isLeast(null) ->
                        if (share >= 1f || day == today) WidgetDay.State.FINE else WidgetDay.State.SHORT
                    // The same whole numbers that decide whether the day counts as met.
                    entries.sumOf { it.n.kcal }.roundToLong() > goals.kcal.roundToLong() -> WidgetDay.State.OVER
                    else -> WidgetDay.State.FINE
                }
            WidgetDay(day, share, state)
        }
    }

    /** "4 of 6 days met". */
    val weekText: String =
        days.met(GoalKind.CALORIES, today.minusDays(6), today.minusDays(1)).let { (met, known) ->
            if (known == 0) "No finished days yet" else "$met of $known " + (if (known == 1) "day" else "days") + " met"
        }

    val todayShare: String = "Today " + (calories.value!! / goals.kcal * 100).roundToLong() + "%"

    val weight: WidgetWeight? by lazy {
        val last = d.weightNow(today, health) ?: return@lazy null
        val goal = d.weightGoal
        val from = goal?.let { LocalDate.parse(it.from) } ?: today
        val start = maxOf(minOf(from, today.minusDays(CHECK_DAYS)), today.minusDays(WIDGET_WEIGHT_DAYS - 7))
        val end = maxOf(today, goal?.let { LocalDate.parse(it.until) } ?: today)
        val all = reportHealthSeries(d, health, HealthMetric.WEIGHT, start.minusDays(6), today).filter { it.value > 0 }
        WidgetWeight(
            last.kg,
            goal?.target,
            goal?.let { LocalDate.parse(it.until).ahead(today) },
            goal?.reached(last.kg) == true,
            start,
            end,
            all.filter { it.day >= start }.map { it.day to it.value },
            chartAverage(AverageKind.MOVING, all, start, today)?.line.orEmpty().map { it.day to it.value },
            d.planParts(today).map { part -> part.filter { it.first >= start } }.filter { it.size > 1 },
        )
    }
}
