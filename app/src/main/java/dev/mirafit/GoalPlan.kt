package dev.mirafit

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.round

/** The goals as they hold from the day [from] until the next plan, so a change leaves the days before it alone. */
data class GoalPlan(
    val from: String = "",
    // Calories typed by hand. Without them the goal follows what the day burns.
    val goal: Double? = null,
    // How much less than burned to eat in a day. Below zero to gain weight.
    val deficit: Double = 0.0,
    // Taken off what the watch says was burned, because the weight showed that it is less.
    val correction: Double = 0.0,
    val steps: Double? = null,
    val sleep: Double? = null,
    // The weight that the deficit was worked out from. The way to the target goes on from there.
    val kg: Double? = null,
    // Whether a goal that follows the burned calories goes by MiraFit's own count, which it does as soon as there is one.
    val own: Boolean? = null,
) {
    fun check() {
        LocalDate.parse(from)
        require(
            listOfNotNull(goal, steps, sleep).all { it.positive() } &&
                (sleep ?: 0.0) <= 1440 &&
                (kg == null || kg > 0 && kg <= 1000) &&
                abs(deficit) <= MOST_DEFICIT &&
                abs(correction) <= MOST_DEFICIT
        ) {
            "Check the goals"
        }
    }
}

/** The weight to reach, and the one it started from. */
data class WeightGoal(
    val from: String = "",
    val kg: Double = 0.0,
    val target: Double = 0.0,
    val until: String = "",
) {
    internal val losing
        get() = target < kg

    internal fun reached(now: Double) = if (losing) now <= target else now >= target

    /** Whether the date can still be kept. If not, it follows the deficit. */
    internal fun ahead(today: LocalDate, now: Double) = !reached(now) && LocalDate.parse(until) > today

    /** The target that a [deficit] leads to by the date, or null when nobody weighs that. */
    internal fun targetWith(today: LocalDate, now: Double, deficit: Double): Double? {
        val change = round(abs(deficit) * ChronoUnit.DAYS.between(today, LocalDate.parse(until)) / KCAL_PER_KG * 10) / 10
        val target = if (deficit > 0) now - maxOf(change, .1) else now + maxOf(change, .1)
        return (round(target * 10) / 10).takeIf { it in WEIGHTS }
    }

    fun check() {
        LocalDate.parse(from)
        LocalDate.parse(until)
        require(kg > 0 && kg <= 1000 && target > 0 && target <= 1000 && kg != target) { "Check the weight goal" }
    }
}

internal const val MOST_DEFICIT = 1500.0

/** The weights that can be typed or worked out, in kilograms. */
internal val WEIGHTS = 20.0..400.0

/** No plan runs longer than ten years. */
private const val LONGEST = 3660L

/** The usual estimate of the energy in a kilogram of body weight. */
internal const val KCAL_PER_KG = 7700.0

/** A usual day is the average of this many days before it. */
internal const val USUAL_DAYS = 14L

/** Only keeps the goal above zero, so that shares of it can be drawn. */
private const val LEAST_GOAL = 1.0

/** A finished day with less than this has lost most of its readings. */
private const val LEAST_BURN = 800.0

/** The first day the Diary has a page for. */
private const val FIRST_DAY = "1900-01-01"

internal val burnMetrics = setOf(HealthMetric.TOTAL, HealthMetric.ACTIVE)

internal fun Diary.planFor(day: LocalDate): GoalPlan =
    plans.orEmpty().lastOrNull { it.from <= day.toString() } ?: GoalPlan(FIRST_DAY, goal = goal)

/** Whether the calorie goal of any day follows what was burned. */
internal val Diary.goalMoves: Boolean
    get() = plans.orEmpty().any { it.goal == null }

/** Changes the goals from [today] on. */
internal fun Diary.withPlan(today: LocalDate, change: GoalPlan.() -> GoalPlan): Diary {
    // A weight belongs to the day of its plan, so a later one doesn't take it along.
    val now = planFor(today).let { if (it.from == today.toString()) it else it.copy(kg = null) }
    val next = now.change().copy(from = today.toString())
    if (next.copy(from = now.from) == now) return this
    val before = (plans ?: listOf(planFor(today))).filter { it.from < next.from }
    return copy(plans = before + next, goal = next.goal ?: goal)
}

/** Burned calories in two parts. Without [split] the activity is not known, and is part of [rest]. */
internal data class Burn(val rest: Double, val active: Double, val split: Boolean = true) {
    val total
        get() = rest + active
}

/** How a calorie goal that follows the burned calories comes about. The amounts are whole, so they add up as shown. */
internal data class Ledger(
    val rest: Double,
    val active: Double,
    val correction: Double,
    val deficit: Double,
    /** Where today's goal ends up when the rest of the day goes as usual. Null when little of the day is left. */
    val tonight: Double? = null,
    /** The day has no reading, so a usual day stands in for it. */
    val usual: Boolean = false,
    /** Whether activity is known apart from [rest]. */
    val split: Boolean = true,
    /** Who counted the burned calories. */
    val source: BurnSource = BurnSource.HEALTH_CONNECT,
) {
    val goal
        get() = (rest + active - correction - deficit).coerceAtLeast(LEAST_GOAL)
}

/** Where the burned calories behind a goal come from. */
internal enum class BurnSource(val label: String) {
    OWN("by MiraFit’s count"),
    HEALTH_CONNECT("from Health Connect"),
    TYPED("with your manual entries"),
}

/** The goals of one day. Those of today are the ones at this moment. Steps and sleep can be without a goal. */
internal data class DayGoals(
    val kcal: Double,
    val protein: Double,
    val carbs: Double,
    val fat: Double,
    val fiber: Double,
    val steps: Double? = null,
    val sleep: Double? = null,
    /** Null for a calorie goal that was typed. */
    val ledger: Ledger? = null,
    /** The goal should follow the burned calories, but none are known. */
    val waiting: Boolean = false,
) {
    /** The goal for a [nutrient], or for the calories when it is null. */
    operator fun get(nutrient: Nutrient?): Double =
        when (nutrient) {
            null -> kcal
            Nutrient.PROTEIN -> protein
            Nutrient.CARBS -> carbs
            Nutrient.FAT -> fat
            Nutrient.FIBER -> fiber
        }

    /** More protein and fiber than the goal is fine, and so are more calories to gain weight. The others are a limit. */
    fun isLeast(nutrient: Nutrient?): Boolean =
        if (nutrient == null) (ledger?.deficit ?: 0.0) < 0
        else nutrient == Nutrient.PROTEIN || nutrient == Nutrient.FIBER

    /** How an amount compares with its goal. It takes the colors of the Diary. */
    fun level(amount: Double, nutrient: Nutrient?, finished: Boolean = false): Intake =
        level(amount, get(nutrient), isLeast(nutrient), finished)
}

internal enum class GoalKind(val label: String) {
    CALORIES("Calories"),
    STEPS("Steps"),
    SLEEP("Sleep"),
}

/** What a day came to, beside its goal. */
internal data class DayResult(val value: Double, val goal: Double, val met: Boolean)

/** How much of the day's usual activity is still to come. Hardly anyone moves much between 10 PM and 7 AM. */
internal fun activityLeft(time: LocalTime): Double =
    ((22 * 3600 - time.toSecondOfDay()) / (15 * 3600.0)).coerceIn(0.0, 1.0)

/**
 * The goals of any day at the time [now], from the diary and the readings in [health]. The readings of the
 * [USUAL_DAYS] before a day say what is usual for it.
 */
internal class GoalDays(private val d: Diary, private val health: HealthTimeline, private val now: ZonedDateTime) {
    private val today = now.toLocalDate()
    private val synced = health.samples.mapValues { (_, values) -> values.associateBy { it.day } }
    private val finished = HashMap<Pair<LocalDate, Boolean>, Burn?>()
    private val known = HashMap<LocalDate, DayGoals>()
    private val eaten by lazy {
        d.log.groupBy({ it.date }, { it.n.kcal }).mapValues { it.value.sum() } + d.fastedDays().associateWith { 0.0 }
    }

    /** Whether the goal of a [day] goes by MiraFit's own count. */
    private fun own(day: LocalDate) = d.planFor(day).own == true && d.countsOwn(day)

    private fun burn(day: LocalDate, metric: HealthMetric, own: Boolean): Double? =
        if (own) health.ownSample(d, day, metric, now)?.value else reading(day, metric)

    private fun reading(day: LocalDate, metric: HealthMetric): Double? =
        chosenSample(d.health[day.toString()]?.let { savedHealthSample(it, metric, day) }, synced[metric]?.get(day))
            ?.value?.takeIf { it.isFinite() && it >= 0 }

    /** What a finished day burned, or null when its readings are missing or can't be for a whole day. */
    fun burned(day: LocalDate, own: Boolean = own(day)): Burn? = finished.getOrPut(day to own) {
        val total = burn(day, HealthMetric.TOTAL, own)?.takeIf { it >= LEAST_BURN }
        val active = burn(day, HealthMetric.ACTIVE, own)?.takeIf { total != null && it <= total }
        total?.let { Burn(it - (active ?: 0.0), active ?: 0.0, active != null) }
    }

    /** The average of the days before [day]. Days of the two counts are never mixed. */
    fun usual(day: LocalDate, own: Boolean = own(day)): Burn? {
        val days = (1..USUAL_DAYS).map { day.minusDays(it) }.filter { !own || d.countsOwn(it) }.mapNotNull { burned(it, own) }
        if (days.isEmpty()) {
            // The first day of the own count has its rest from the formula, and only the movement is still a guess.
            val first = health.ownDay(d, today)?.takeIf { own } ?: return null
            return Burn(first.rest, usual(day, false)?.takeIf { it.split }?.active ?: first.active.takeIf { it.isFinite() } ?: 0.0)
        }
        val used = days.filter { it.split }.ifEmpty { days }
        return Burn(used.map { it.rest }.average(), used.map { it.active }.average(), used.first().split)
    }

    private fun ledger(day: LocalDate, plan: GoalPlan): Ledger? {
        // Days to come are like the usual day of now.
        val own = own(minOf(day, today))
        val usual = usual(minOf(day, today), own)
        fun of(burn: Burn, estimate: Boolean = false, more: Double? = null): Ledger {
            val typed = !estimate && burnMetrics.any { d.typed(it, day) != null }
            val now = Ledger(
                round(burn.rest), round(burn.active), round(plan.correction), round(plan.deficit),
                usual = estimate, split = burn.split,
                source = if (typed) BurnSource.TYPED else if (own) BurnSource.OWN else BurnSource.HEALTH_CONNECT,
            )
            return now.copy(tonight = more?.let { now.goal + round(it) })
        }
        if (day != today) {
            val burnt = if (day < today) burned(day, own) else null
            return (burnt ?: usual)?.let { of(it, burnt == null) }
        }
        if (usual?.split == false) return of(usual)
        val total = burn(day, HealthMetric.TOTAL, own)
        val active = burn(day, HealthMetric.ACTIVE, own)
        val passed = now.toLocalTime().toSecondOfDay() / 86400.0
        // The first days have nothing to compare with. By the afternoon today's own rest says enough.
        val rest = (if (own) health.ownDay(d, day)?.rest else null) ?: usual?.rest
            ?: total?.takeIf { passed >= .5 }?.let { (it - (active ?: 0.0)) / passed }?.takeIf { it >= LEAST_BURN }
            ?: return null
        // Without a reading of its own, activity is what was burned above rest.
        val moved = active ?: total?.let { (it - rest * passed).coerceAtLeast(0.0) } ?: 0.0
        val left = activityLeft(now.toLocalTime())
        // A total that was typed is what was burned so far, and only rest is added for what is left of the day. So the goal
        // comes out the same as tomorrow, when the day is over.
        val whole = d.typed(HealthMetric.TOTAL, day)?.let { typed ->
            val part = moved.takeIf { it <= typed } ?: 0.0
            Burn(typed - part + rest * (1 - passed), part)
        }
        return of(whole ?: Burn(rest, moved), more = usual?.takeIf { left >= .1 }?.let { it.active * left })
    }

    fun on(day: LocalDate): DayGoals = known.getOrPut(day) { find(day) }

    private fun find(day: LocalDate): DayGoals {
        val plan = d.planFor(day)
        val ledger = if (plan.goal == null) ledger(day, plan) else null
        val kcal = plan.goal ?: ledger?.goal ?: d.goal
        val follow = d.macrosFollow == true
        fun share(amount: Double, typed: Double) = if (follow) round(amount).coerceAtLeast(1.0) else typed
        return DayGoals(
            kcal,
            d.protein,
            share((kcal * (1 - FAT_SHARE) - d.protein * 4) / 4, d.carbTarget),
            share(kcal * FAT_SHARE / 9, d.fatTarget),
            share(kcal * FIBER_PER_KCAL, d.fiberTarget),
            plan.steps,
            plan.sleep,
            ledger,
            plan.goal == null && ledger == null,
        )
    }

    /**
     * Whether a day met a goal. Null when it can't tell: without a goal or a reading, without food, left out of the
     * averages, or with the day still going.
     */
    fun result(kind: GoalKind, day: LocalDate): DayResult? {
        if (day > today) return null
        if (kind == GoalKind.CALORIES) {
            val sum = eaten[day.toString()] ?: return null
            if (!d.includedReportDay(day.toString(), today.toString())) return null
            val goals = on(day)
            if (goals.waiting) return null
            val met = if (goals.isLeast(null)) round(sum) >= round(goals.kcal) else round(sum) <= round(goals.kcal)
            return DayResult(sum, goals.kcal, met)
        }
        val plan = d.planFor(day)
        val goal = (if (kind == GoalKind.STEPS) plan.steps else plan.sleep) ?: return null
        val value = reading(day, if (kind == GoalKind.STEPS) HealthMetric.STEPS else HealthMetric.SLEEP) ?: return null
        val met = round(value) >= round(goal)
        return DayResult(value, goal, met).takeIf { met || day < today || kind == GoalKind.SLEEP }
    }

    /** How many days of a period met a goal, of those that can tell. */
    fun met(kind: GoalKind, from: LocalDate, until: LocalDate): Pair<Int, Int> {
        val results = generateSequence(from) { it.plusDays(1) }.takeWhile { it <= until }.mapNotNull { result(kind, it) }.toList()
        return results.count { it.met } to results.size
    }

    /** What the weight says about the burned calories and the meals of the last four weeks, or null without enough days. */
    fun weightCheck(): WeightCheck? {
        val start = today.minusDays(CHECK_DAYS)
        val own = own(today)
        // A goal that just went over to the own count has to wait for four weeks of it.
        if (own && !d.countsOwn(start)) return null
        val weights = (0 until CHECK_DAYS).mapNotNull { i ->
            reading(start.plusDays(i), HealthMetric.WEIGHT)?.takeIf { it > 0 }?.let { i.toDouble() to it }
        }
        if (weights.size < 8 || weights.last().first - weights.first().first < 20) return null
        val gaps = (0 until CHECK_DAYS).mapNotNull { i ->
            val day = start.plusDays(i)
            val sum = eaten[day.toString()]?.takeIf { d.includedReportDay(day.toString(), today.toString()) }
            val burn = burned(day, own)
            if (sum == null || burn == null) null else burn.total - sum
        }
        if (gaps.size < 14) return null
        val real = -slope(weights) * KCAL_PER_KG
        val logged = gaps.average()
        val now = d.planFor(today).correction
        val all = (round((logged - real) / 10) * 10).coerceIn(-MOST_CORRECTION, MOST_CORRECTION)
        fun kg(kcal: Double) = kcal * CHECK_DAYS / KCAL_PER_KG
        return WeightCheck(kg(real), kg(logged - now), all, all - now)
    }
}

/** Calories from fat, the rest after protein goes to carbs. */
internal const val FAT_SHARE = .3

internal const val FIBER_PER_KCAL = 14.0 / 1000

internal const val CHECK_DAYS = 28L

private const val MOST_CORRECTION = 500.0

/**
 * The kilograms [lost] in four weeks by the weight, and those [expected] from the meals and the burned calories.
 * [correction] would make both agree, and is [change] more than the one in use.
 */
internal data class WeightCheck(val lost: Double, val expected: Double, val correction: Double, val change: Double) {
    /** Water moves the weight by more than a small difference. */
    val matters
        get() = abs(change) >= 100
}

/** After an answer the question stays away for two weeks. */
internal fun Diary.asksAboutWeight(today: LocalDate): Boolean =
    weightAnswer == null || LocalDate.parse(weightAnswer) <= today.minusDays(14)

/** How much the second value changes with each step of the first, along the line that fits the points best. */
internal fun slope(points: List<Pair<Double, Double>>): Double {
    val x = points.map { it.first }.average()
    val y = points.map { it.second }.average()
    return points.sumOf { (it.first - x) * (it.second - y) } / points.sumOf { (it.first - x) * (it.first - x) }
}

/** The diary with [goals] as its own, for what only knows one goal for every day. */
internal fun Diary.withGoals(goals: DayGoals): Diary =
    copy(
        goal = goals.kcal,
        protein = goals.protein,
        carbohydrateGoal = goals.carbs,
        fatGoal = goals.fat,
        fiberGoal = goals.fiber,
    )

/** The goals of one [day] at the time [now]. For more than one day, keep a [GoalDays]. */
internal fun Diary.goalsOn(day: LocalDate, now: ZonedDateTime, health: HealthTimeline): DayGoals =
    GoalDays(this, health, now).on(day)

/** A weight, and the day it was last measured. */
internal data class WeightNow(val kg: Double, val last: LocalDate)

/** The weight without the ups and downs of single days: the average of a week, or else the latest of two months. */
internal fun Diary.weightNow(today: LocalDate, health: HealthTimeline): WeightNow? {
    val all = reportHealthSeries(this, health, HealthMetric.WEIGHT, today.minusDays(60), today).filter { it.value > 0 }
    val last = all.lastOrNull() ?: return null
    val week = all.filter { it.day > last.day.minusDays(7) }
    return WeightNow(round(week.map { it.value }.average() * 10) / 10, last.day)
}

/** The day the [target] is reached with this [deficit], or null when it leads away from it or takes over ten years. */
internal fun dayReached(today: LocalDate, now: Double, target: Double, deficit: Double): LocalDate? {
    val days = (now - target) * KCAL_PER_KG / deficit
    return if (days.isFinite() && days > 0 && days <= LONGEST) today.plusDays(ceil(days - 1e-6).toLong()) else null
}

/** The start stays while the target moves on the same side of it. From today the way goes on from the weight [now]. */
internal fun Diary.withGoal(today: LocalDate, now: Double, target: Double, until: LocalDate): Diary {
    val losing = target < now
    val old = weightGoal?.takeIf { !it.reached(now) && it.losing == losing && (if (losing) target < it.kg else target > it.kg) }
    return copy(
        weightGoal =
            old?.copy(target = target, until = until.toString()) ?: WeightGoal(today.toString(), now, target, until.toString()),
        planChange = null,
    ).withPlan(today) { copy(kg = now) }
}

/**
 * The weight that the way to a [goal] is measured from. It is the one of its first day, or of a later change of the plan
 * when the weight had gone further away from the target by then. The deficit was worked out from that one.
 */
internal fun Diary.startWeight(goal: WeightGoal): Double {
    val all = plans.orEmpty().filter { it.from >= goal.from }.mapNotNull { it.kg } + goal.kg
    return if (goal.losing) all.max() else all.min()
}

/** Aims for the [target] on the day [until]. The deficit follows, and at its limit the day moves back. */
private fun Diary.aim(today: LocalDate, now: Double, target: Double, until: LocalDate): Diary {
    val days = ChronoUnit.DAYS.between(today, until)
    if (days <= 0) return this
    val needed = round((now - target) * KCAL_PER_KG / days)
    if (needed == 0.0) return this
    val deficit = needed.coerceIn(-MOST_DEFICIT, MOST_DEFICIT)
    val day = if (deficit == needed) until else dayReached(today, now, target, deficit) ?: return this
    return withPlan(today) { copy(goal = null, deficit = deficit) }.withGoal(today, now, target, day)
}

/** Sets the [target] weight. The date stays and the deficit follows. */
internal fun Diary.withTarget(today: LocalDate, now: Double, target: Double): Diary {
    val deficit = planFor(today).deficit
    if (target == now || (target < now) != (deficit > 0)) return this
    val old = weightGoal
    if (old != null && old.ahead(today, now)) return aim(today, now, target, LocalDate.parse(old.until))
    // Without a date to keep, the deficit so far suggests one.
    val until = dayReached(today, now, target, deficit) ?: return aim(today, now, target, today.plusDays(LONGEST))
    return withGoal(today, now, target, until)
}

/** Sets the day to reach the weight goal. The deficit follows, as far as it can go. */
internal fun Diary.withUntil(today: LocalDate, now: Double, until: LocalDate): Diary {
    val goal = weightGoal?.takeUnless { it.reached(now) } ?: return this
    return aim(today, now, goal.target, until)
}

/** Sets the [deficit]. The date stays and the target follows, unless that leads to a weight nobody has. */
internal fun Diary.withDeficit(today: LocalDate, now: Double?, deficit: Double): Diary {
    val next = withPlan(today) { copy(goal = null, deficit = deficit) }
    val goal = weightGoal
    if (goal == null || now == null || goal.reached(now)) return next
    if (!goal.ahead(today, now)) return next.withTarget(today, now, goal.target)
    val target = goal.targetWith(today, now, deficit) ?: return this
    return next.withGoal(today, now, target, LocalDate.parse(goal.until))
}

internal enum class Direction(val label: String) {
    LOSE("Lose"),
    KEEP("Keep"),
    GAIN("Gain"),
}

/** Null while the calorie goal is a typed one. */
internal val GoalPlan.direction: Direction?
    get() =
        when {
            goal != null -> null
            deficit > 0 -> Direction.LOSE
            deficit < 0 -> Direction.GAIN
            else -> Direction.KEEP
        }

/** Goes back to the number that was typed last. The weight goal and its deficit are kept for later. */
internal fun Diary.withFixedGoal(today: LocalDate): Diary =
    withPlan(today) { copy(goal = goal ?: this@withFixedGoal.goal) }

/**
 * Lets the goal go by MiraFit's own count from [today] on. The correction belonged to the other count, so it starts again.
 */
internal fun Diary.withOwnGoal(today: LocalDate): Diary = withPlan(today) { copy(own = true, correction = 0.0) }

/** Whether the goal goes by the weight and still by Health Connect's calories, although there is an own count. */
internal fun Diary.needsOwnGoal(today: LocalDate): Boolean =
    countsOwn(today) && planFor(today).let { it.goal == null && it.own != true }

/** A goal by weight goes by MiraFit's own count from the day on that there is one. The days before keep their goals. */
internal fun Diary.withOwnGoalIfCounted(today: LocalDate): Diary = if (needsOwnGoal(today)) withOwnGoal(today) else this

/** Whether there is a goal by weight to go back to. One that was set and left on the same day has no plan of its own. */
internal fun Diary.hadGoalByWeight(today: LocalDate): Boolean = goalMoves || planFor(today).deficit != 0.0

/**
 * Goes back to the target and the deficit as they were. After days with a typed goal, the way starts again from the weight
 * [now], so the target takes longer. Without a weight, the date moves on by those days.
 */
internal fun Diary.withGoalByWeight(today: LocalDate, now: Double?): Diary {
    val typed = plans.orEmpty().takeLastWhile { it.goal != null }.firstOrNull()?.from
    val next = withPlan(today) { copy(goal = null) }.withOwnGoalIfCounted(today)
    val goal = weightGoal
    if (typed == null || typed >= today.toString() || goal == null || goal.from >= today.toString()) return next
    if (now == null) {
        val rested = ChronoUnit.DAYS.between(LocalDate.parse(maxOf(typed, goal.from)), today)
        return next.copy(weightGoal = goal.copy(until = LocalDate.parse(goal.until).plusDays(rested).toString()))
    }
    if (goal.reached(now)) return next
    val until = dayReached(today, now, goal.target, planFor(today).deficit) ?: return next
    return next.withGoal(today, now, goal.target, until)
}

/** The weight goal while the calorie goal goes by it. With a typed calorie goal it rests. */
internal fun Diary.activeWeightGoal(today: LocalDate): WeightGoal? = weightGoal?.takeIf { planFor(today).goal == null }

/** Lets the calorie goal follow what is burned, and turns the plan to a new [direction]. */
internal fun Diary.withDirection(today: LocalDate, now: Double?, direction: Direction): Diary {
    val plan = planFor(today)
    if (plan.direction == direction) return this
    // Coming back from a typed goal picks up the plan from before.
    val last = plans.orEmpty().lastOrNull { it.direction == direction }?.deficit
    val deficit = last ?: when (direction) {
        Direction.LOSE -> 500.0
        Direction.KEEP -> 0.0
        Direction.GAIN -> -250.0
    }
    val kept = weightGoal?.takeIf { direction != Direction.KEEP && it.losing == (direction == Direction.LOSE) }
    val next = copy(weightGoal = kept, macrosFollow = macrosFollow ?: true).withPlan(today) {
        copy(goal = null, deficit = deficit)
    }.withOwnGoalIfCounted(today)
    return if (kept == null || now == null) next else next.withTarget(today, now, kept.target)
}

/**
 * What the plan expected to weigh on each day since it started, then straight on to the target. Where the plan was
 * changed, a new part begins at the weight of that day, and the part before it ends where it would have been. It stands
 * still while the calorie goal is a typed one.
 */
internal fun Diary.planParts(today: LocalDate): List<List<Pair<LocalDate, Double>>> {
    val goal = weightGoal ?: return emptyList()
    val start = LocalDate.parse(goal.from)
    if (start > today) return emptyList()
    val parts = mutableListOf(mutableListOf<Pair<LocalDate, Double>>())
    var kg = goal.kg
    generateSequence(start) { it.plusDays(1) }.takeWhile { it <= today }.forEach { day ->
        val plan = planFor(day)
        if (plan.kg != null && plan.from == day.toString() && day > start) {
            parts.last() += day to kg
            parts.add(mutableListOf())
            kg = plan.kg
        }
        parts.last() += day to kg
        val step = if (plan.goal == null) plan.deficit / KCAL_PER_KG else 0.0
        kg = (kg - step).let { if (goal.losing) maxOf(it, goal.target) else minOf(it, goal.target) }
    }
    val planned = parts.last().last().second
    val left = ChronoUnit.DAYS.between(today, maxOf(LocalDate.parse(goal.until), today))
    parts.last() += (1..left).map { today.plusDays(it) to planned + (goal.target - planned) * it / left }
    return parts
}
