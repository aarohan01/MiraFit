package dev.mirafit

import androidx.compose.material3.Text
import androidx.compose.runtime.*
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.round

/** What held before MiraFit changed the deficit or the date by itself on a [day]. */
data class PlanChange(val day: String = "", val deficit: Double = 0.0, val until: String = "") {
    fun check() {
        LocalDate.parse(day)
        LocalDate.parse(until)
        require(abs(deficit) <= MOST_DEFICIT) { "Check the goals" }
    }
}

/** A weight this far off its plan for [OFF_DAYS] days is more than the ups and downs of a week. */
private const val OFF_PLAN = .5

private const val OFF_DAYS = 14L

/** The plan is looked at once a week. */
private const val WEEK = 7L

/** Losing or gaining faster than this in a week is never suggested. */
internal const val FASTEST = .9

/** The weight is off its plan, and this would bring both together again. */
internal data class PlanCheck(
    /** Kilograms behind the plan. Below zero it is ahead. */
    val behind: Double,
    /** The weight now, as an average. */
    val kg: Double,
    /** The deficit that keeps the date, or null when that is too hard. */
    val deficit: Double?,
    /** The date that keeps the deficit, or null when the weight is ahead of the plan. */
    val until: LocalDate?,
    /** Why the date can't be kept. */
    val hard: String? = null,
    /** The weight says first that the burned calories are wrong, and correcting them may already be enough. */
    val waits: Boolean = false,
)

/**
 * Looks whether the weight went away from its plan, or returns null when all is well, when it is too early to tell,
 * or when it was asked less than a week ago. Needs the weights and the burned calories of the last [CHECK_DAYS].
 */
internal fun Diary.planCheck(now: ZonedDateTime, health: HealthTimeline): PlanCheck? {
    val today = now.toLocalDate()
    val plan = planFor(today)
    val goal = weightGoal ?: return null
    if (plan.goal != null || plan.deficit == 0.0 || (plan.deficit > 0) != goal.losing) return null
    if (planAnswer?.let { LocalDate.parse(it) > today.minusDays(WEEK) } == true) return null
    // Every change of the goal or the correction gets two weeks to show, and so does the plan after a fixed goal.
    val recent = today.minusDays(OFF_DAYS).toString()
    if (goal.from > recent || plans.orEmpty().any { it.from > recent && (it.kg != null || it.goal != null) }) return null
    val before = planFor(LocalDate.parse(recent))
    if (before.goal != null || before.own != plan.own || before.correction != plan.correction || before.deficit != plan.deficit) return null
    val kg = weightNow(today, health)?.kg ?: return null
    if (goal.reached(kg)) return null
    val path = weightPath(today, health) ?: return null
    val days = path.trend.map { it.day }.filter { it.toString() > recent }
    if (days.size < 4 || days.first() > today.minusDays(OFF_DAYS - 3) || days.last() < today.minusDays(4)) return null
    val off = days.mapNotNull(path::behind)
    val behind = off.last()
    if (!off.all { it > OFF_PLAN } && !off.all { it < -OFF_PLAN }) return null
    val readings = GoalDays(this, health, now)
    val waits = asksAboutWeight(today) && readings.weightCheck()?.matters == true
    val until = LocalDate.parse(goal.until)
    val left = ChronoUnit.DAYS.between(today, until)
    val needed = if (left > 0) round((kg - goal.target) * KCAL_PER_KG / left) else null
    if (behind < 0) {
        val less = needed?.takeIf { abs(it) <= abs(plan.deficit) - 10 } ?: return null
        return PlanCheck(behind, kg, less, null, waits = waits)
    }
    val eat = readings.usual(today)?.let { it.total - plan.correction - (needed ?: 0.0) }
    val hard = when {
        needed == null -> until.ahead(today) + " has passed."
        abs(needed) * 7 / KCAL_PER_KG > FASTEST -> "To get there by " + until.ahead(today) + " would take more than $FASTEST kg a week."
        paceWarning(needed, eat) != null -> "To get there by " + until.ahead(today) + " would leave less than 1,200 kcal to eat."
        else -> null
    }
    val more = needed?.takeIf { hard == null && abs(it) >= abs(plan.deficit) + 10 }
    val later = dayReached(today, kg, goal.target, plan.deficit)?.takeIf { it > until }
    return if (more == null && later == null) null else PlanCheck(behind, kg, more, later, hard, waits)
}

/** Keeps the date of the weight goal with the deficit of a [check]. */
internal fun Diary.withDeficitOf(check: PlanCheck, today: LocalDate): Diary {
    val until = LocalDate.parse(weightGoal?.until ?: return this)
    return if (check.deficit == null) this else withUntil(today, check.kg, until).copy(planAnswer = today.toString())
}

/** Keeps the deficit, with the later date of a [check]. */
internal fun Diary.withDateOf(check: PlanCheck, today: LocalDate): Diary {
    val goal = weightGoal ?: return this
    return if (check.until == null) this
    else withGoal(today, check.kg, goal.target, check.until).copy(planAnswer = today.toString())
}

/** What "Adjust by itself" does with a [check]: the date stays when it can be kept. What held before can come back. */
internal fun Diary.adjusted(check: PlanCheck, today: LocalDate): Diary {
    val old = PlanChange(today.toString(), planFor(today).deficit, weightGoal?.until ?: return this)
    return (if (check.deficit != null) withDeficitOf(check, today) else withDateOf(check, today)).copy(planChange = old)
}

/** Takes back what was changed by itself. The next look at the plan is in a week. */
internal fun Diary.withoutPlanChange(today: LocalDate): Diary {
    val old = planChange ?: return this
    return copy(
        weightGoal = weightGoal?.copy(until = old.until),
        // The way goes on from where it was.
        plans = plans?.map { if (it.from == old.day) it.copy(kg = null) else it },
        planChange = null,
        planAnswer = today.toString(),
    ).withPlan(today) { copy(deficit = old.deficit) }
}

/** The last change by itself, for a week. */
internal fun Diary.recentPlanChange(today: LocalDate): PlanChange? =
    planChange?.takeIf { weightGoal != null && planFor(today).goal == null && LocalDate.parse(it.day) > today.minusDays(WEEK) }

private fun daily(deficit: Double) =
    if (deficit > 0) "a deficit of " + kcalText(deficit) + " a day" else kcalText(-deficit) + " extra a day"

internal fun PlanCheck.title(): String =
    "You’re " + kgText(abs(behind)) + (if (behind > 0) " behind" else " ahead of") + " your plan"

/** What the answers to a [PlanCheck] would come to. */
internal fun PlanCheck.reason(d: Diary, today: LocalDate): String {
    val goal = d.weightGoal ?: return ""
    val target = kgText(goal.target)
    val now = d.planFor(today).deficit
    val date = LocalDate.parse(goal.until).ahead(today)
    if (behind < 0 && deficit != null)
        return "You can take it easier. With " + daily(deficit) + " instead of " + whole(abs(now)) + ", you still reach $target by $date."
    return listOfNotNull(
        hard,
        deficit?.let { "With " + daily(it) + " instead of " + whole(abs(now)) + ", you still reach $target by $date. That is " + perWeek(it) + " a week." },
        until?.let { "If you stay at " + kcalText(abs(now)) + ", you get there around " + it.ahead(today) + "." },
    ).joinToString(" ")
}

internal fun PlanChange.title(d: Diary, today: LocalDate): String {
    val deficit = d.planFor(today).deficit
    return when {
        deficit == this.deficit -> "Your new date is " + d.weightGoal?.until?.let { LocalDate.parse(it).ahead(today) }
        deficit > 0 -> "Your deficit is now " + kcalText(deficit) + " a day"
        else -> "Your extra is now " + kcalText(-deficit) + " a day"
    }
}

internal fun PlanChange.reason(d: Diary, today: LocalDate): String {
    val goal = d.weightGoal ?: return ""
    val next = d.planFor(today).deficit
    val date = LocalDate.parse(goal.until).ahead(today)
    val old = LocalDate.parse(until).ahead(today)
    val since = LocalDate.parse(day).let { if (it == today) "today" else "on " + it.ahead(today) }
    return if (next != deficit)
        "Changed $since from " + whole(abs(deficit)) + ", because your weight was " +
            (if (abs(next) > abs(deficit)) "behind" else "ahead of") + " the plan. You still reach " + kgText(goal.target) + " by $date."
    else "Changed $since from $old, because your weight was behind the plan and catching up would be too fast. Your calories stay as they were."
}

/** What there is to say about the plan, on the Diary and above the way in Reports. */
internal sealed interface PlanNews {
    data class Off(val check: PlanCheck) : PlanNews

    data class Changed(val change: PlanChange) : PlanNews
}

internal fun Diary.planNews(now: ZonedDateTime, health: HealthTimeline): PlanNews? =
    recentPlanChange(now.toLocalDate())?.let { PlanNews.Changed(it) } ?: planCheck(now, health)?.let { PlanNews.Off(it) }

/** Looks at the plan with the readings that are known. */
@Composable
internal fun HealthPages.planNews(d: Diary, now: ZonedDateTime): PlanNews? {
    val today = now.toLocalDate()
    if (d.weightGoal == null || d.planFor(today).goal != null) return null
    val from = today.minusDays(CHECK_DAYS)
    val metrics = remember { burnMetrics + HealthMetric.WEIGHT }
    LaunchedEffect(today, visit) { load(from, today, metrics) }
    val known = timeline(from, today, metrics)
    return remember(d, known, today) { if (known.pending.isEmpty()) d.planNews(now, known) else null }
}

/** Changes the plan by itself where that was chosen, while the app is open. */
@Composable
internal fun AdjustPlan(d: Diary, news: PlanNews?, today: LocalDate, change: ((Diary) -> Diary) -> Unit) {
    val check = (news as? PlanNews.Off)?.check?.takeIf { d.planSelf == true && !it.waits } ?: return
    // Whatever was saved in the meantime goes first.
    LaunchedEffect(check, today) {
        change {
            val same = it.planFor(today) == d.planFor(today) && it.weightGoal == d.weightGoal && it.planAnswer == d.planAnswer
            if (same) it.adjusted(check, today) else it
        }
    }
}

/** One quiet line on the Diary. It leads to the question or the change in Reports, and the cross puts it away. */
@Composable
internal fun PlanLine(d: Diary, news: PlanNews, today: LocalDate, open: () -> Unit, change: ((Diary) -> Diary) -> Unit) {
    val text = when (news) {
        is PlanNews.Changed -> news.change.title(d, today)
        is PlanNews.Off ->
            when {
                news.check.waits -> if (d.planFor(today).own == true) "Your weight and MiraFit’s count don’t agree" else "Your weight and your watch don’t agree"
                // The change that is about to be made tells about itself.
                d.planSelf == true -> return
                else -> news.check.title()
            }
    }
    QuietLine(text, "Look", if (news is PlanNews.Changed) "Keep it" else "Remind me in a week", open) {
        change { if (news is PlanNews.Changed) it.copy(planChange = null) else it.copy(planAnswer = today.toString()) }
    }
}

/** Asks what to do about a weight that is off its plan, or tells what was changed by itself. */
@Composable
internal fun PlanQuestion(d: Diary, news: PlanNews, today: LocalDate, tell: (String, (Diary) -> Diary) -> Unit) {
    if (news is PlanNews.Changed)
        Panel {
            Heading(news.change.title(d, today))
            Text(news.change.reason(d, today))
            ButtonPair(
                { Action("Keep it") { tell("Change kept") { it.copy(planChange = null) } } },
                { SecondAction("Undo") { tell("Change taken back") { it.withoutPlanChange(today) } } },
            )
        }
    val check = (news as? PlanNews.Off)?.check?.takeIf { !it.waits && d.planSelf != true } ?: return
    val leave = { tell("MiraFit asks again in a week") { it.copy(planAnswer = today.toString()) } }
    val later = check.until?.let { "Move to " + it.ahead(today) }
    Panel {
        Heading(check.title())
        Text(check.reason(d, today))
        @Composable
        fun Deficit(kcal: Double) =
            Action((if (kcal > 0) "Deficit " else "Extra ") + kcalText(abs(kcal))) {
                tell((if (kcal > 0) "Deficit" else "Extra") + " is now " + kcalText(abs(kcal)) + " a day") { it.withDeficitOf(check, today) }
            }
        val move = { tell("Target date moved to " + check.until?.ahead(today)) { it.withDateOf(check, today) } }
        if (check.deficit != null && later != null) {
            ButtonPair({ Deficit(check.deficit) }, { SecondAction(later, click = move) })
            TextAction(leave) { Text("Leave it for a week") }
        } else
            ButtonPair(
                { if (check.deficit != null) Deficit(check.deficit) else if (later != null) Action(later, click = move) },
                { SecondAction("Leave it for a week", click = leave) },
            )
    }
}
