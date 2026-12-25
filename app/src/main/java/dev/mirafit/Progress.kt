package dev.mirafit

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs

/** The page behind Progress: the weight beside the plan, and the days that met their goals. */
@Composable
internal fun ProgressPage(
    d: Diary,
    now: ZonedDateTime,
    health: HealthPages,
    change: ((Diary) -> Diary) -> Unit,
) {
    val today = now.toLocalDate()
    WeightAndPlan(d, today, health)
    WeightQuestion(d, now, health, change)
    DaysMet(d, now, health, change)
}

/** How far the weight has come since the plan started, and how far the plan would be by now. */
internal fun Diary.planText(today: LocalDate, now: Double?): String? {
    val goal = weightGoal ?: return null
    val start = LocalDate.parse(goal.from)
    val planned = plannedWeights(today).lastOrNull { it.first <= today }?.second
    if (now == null || planned == null || start > today.minusDays(3))
        return kgText(goal.target) + " by " + LocalDate.parse(goal.until).ahead(today)
    val sign = if (goal.losing) 1 else -1
    val done = (goal.kg - now) * sign
    val word = if (goal.losing == done >= 0) "lost" else "gained"
    return kgText(abs(done)) + " $word since " + start.format(DateTimeFormatter.ofPattern("MMM d")) +
        ", the plan was " + kgText(abs(goal.kg - planned))
}

@Composable
private fun WeightAndPlan(d: Diary, today: LocalDate, health: HealthPages) {
    val goal = d.weightGoal
    val start = minOf(today.minusDays(CHECK_DAYS), goal?.let { LocalDate.parse(it.from) } ?: today)
    val end = maxOf(today, goal?.let { LocalDate.parse(it.until) } ?: today)
    val metric = setOf(HealthMetric.WEIGHT)
    // Six more days for the first moving averages.
    val from = start.minusDays(6)
    LaunchedEffect(from, today, health.visit) { health.load(from, today, metric) }
    val timeline = health.timeline(from, today, metric)
    val all = remember(d, timeline, from, today) { reportHealthSeries(d, timeline, HealthMetric.WEIGHT, from, today) }
    val plan = remember(d, today) { d.plannedWeights(today).map { (day, kg) -> ChartValue(day, kg) } }
    ReportChart(
        "Weight",
        start,
        end,
        listOf(
            ChartTrack(
                "Weight",
                all.filter { it.day >= start },
                MaterialTheme.colorScheme.primary,
                average = chartAverage(AverageKind.MOVING, all, start, today),
            )
        ),
        ::kgText,
        "Log a weight in Reports, or connect a scale through Health Connect.",
        reference = if (plan.isEmpty()) null else ChartGuide("Plan", plan),
        scaleFromZero = false,
        monthLabels = ChronoUnit.DAYS.between(start, end) > 45,
        subtitle = d.planText(today, d.weightNow(today, timeline)?.kg),
        switches = remember { ChartSwitches() },
        loading = HealthMetric.WEIGHT in timeline.pending,
    )
}

/** Asks for a correction when the weight and the burned calories disagree. Nothing changes without an answer. */
@Composable
private fun WeightQuestion(d: Diary, now: ZonedDateTime, health: HealthPages, change: ((Diary) -> Diary) -> Unit) {
    val today = now.toLocalDate()
    val plan = d.planFor(today)
    if (plan.goal != null) return
    val from = today.minusDays(CHECK_DAYS)
    val metrics = burnMetrics + HealthMetric.WEIGHT
    LaunchedEffect(today, health.visit) { health.load(from, today, metrics) }
    val timeline = health.timeline(from, today, metrics)
    val check = remember(d, timeline, today) { GoalDays(d, timeline, now).weightCheck() }
    if (check != null && check.matters && timeline.pending.isEmpty() && d.asksAboutWeight(today)) {
        val by = whole(abs(check.change))
        fun answer(correct: Boolean) = change {
            val next = if (correct) it.withPlan(today) { copy(correction = check.correction) } else it
            next.copy(weightAnswer = today.toString())
        }
        Panel {
            Heading(check.title())
            Text(check.reason())
            Hint("If you keep it as it is, MiraFit asks again in two weeks.")
            ButtonPair(
                { Action("Correct by $by") { answer(true) } },
                { SecondAction("Keep as it is") { answer(false) } },
            )
        }
    } else if (plan.correction != 0.0)
        Panel {
            Heading("Corrected by " + whole(abs(plan.correction)) + " kcal a day")
            Hint(
                "Your weight showed that you burn " + (if (plan.correction > 0) "less" else "more") +
                    " than the watch says, so your calorie goal is " + (if (plan.correction > 0) "lower." else "higher.")
            )
            TextAction({ change { it.withPlan(today) { copy(correction = 0.0) }.copy(weightAnswer = today.toString()) } }) {
                Text("Remove the correction")
            }
        }
}

private fun moved(kg: Double) = kgText(abs(kg)) + if (kg >= 0) " lost" else " gained"

internal fun WeightCheck.title(): String =
    "You " + (if (lost >= 0) "lost " else "gained ") + kgText(abs(lost)) + " in 4 weeks"

internal fun WeightCheck.reason(): String {
    val by = whole(abs(change))
    return "By your meals and your watch it should be " + moved(expected) + ". " +
        if (change > 0) "The watch may count too much, or some food was not logged. A correction makes your calorie goal $by lower each day."
        else "You seem to burn more than the watch says. A correction makes your calorie goal $by higher each day."
}

/** What a day came to, for the line below the calendar. */
internal fun DayResult.text(kind: GoalKind): String =
    when (kind) {
        GoalKind.CALORIES -> whole(value) + " of " + kcalText(goal)
        GoalKind.STEPS -> whole(value) + " of " + whole(goal) + " steps"
        GoalKind.SLEEP -> HealthMetric.SLEEP.display(value) + " of " + HealthMetric.SLEEP.display(goal)
    }

/** A month in which every day shows whether it met its goal. A tap on a day names its numbers. */
@Composable
private fun DaysMet(d: Diary, now: ZonedDateTime, health: HealthPages, change: ((Diary) -> Diary) -> Unit) {
    val today = now.toLocalDate()
    var kind by remember { mutableStateOf(GoalKind.CALORIES) }
    var month by remember { mutableStateOf(YearMonth.from(today)) }
    var picked by remember(month) { mutableStateOf<LocalDate?>(null) }
    val metrics = when (kind) {
        GoalKind.CALORIES -> if (d.goalMoves) burnMetrics else emptySet()
        GoalKind.STEPS -> setOf(HealthMetric.STEPS)
        GoalKind.SLEEP -> setOf(HealthMetric.SLEEP)
    }
    val from = month.atDay(1).minusDays(USUAL_DAYS)
    val until = minOf(month.atEndOfMonth(), today)
    LaunchedEffect(kind, month, today, health.visit) { health.load(from, until, metrics) }
    val timeline = health.timeline(from, until, metrics)
    val results = remember(d, timeline, kind, month, today) {
        val days = GoalDays(d, timeline, now)
        (1..month.lengthOfMonth()).map { month.atDay(it) }.associateWith { days.result(kind, it) }
    }
    val told = results.values.filterNotNull()
    val plan = d.planFor(until)
    val c = MaterialTheme.colorScheme
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { Heading(month.format(DateTimeFormatter.ofPattern("MMMM yyyy"))) }
            StepIcon(false, "Previous month", edge = null, height = 10.dp) { month = month.minusMonths(1) }
            StepIcon(true, "Next month", month < YearMonth.from(today), height = 10.dp) { month = month.plusMonths(1) }
        }
        Chips(GoalKind.entries.map { it.label }, kind.ordinal) { kind = GoalKind.entries[it] }
        if (told.isEmpty())
            Hint(
                when {
                    kind == GoalKind.STEPS && plan.steps == null -> "Set a goal for steps in Goals, and its days show here."
                    kind == GoalKind.SLEEP && plan.sleep == null -> "Set a goal for sleep in Goals, and its nights show here."
                    kind == GoalKind.CALORIES -> "No finished days with food in this month."
                    else -> "No readings in this month."
                }
            )
        else
            Row {
                Text(
                    told.count { it.met }.toString(),
                    Modifier.alignByBaseline(),
                    fontSize = 26.sp,
                    lineHeight = 32.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    " of " + told.size + (if (kind == GoalKind.SLEEP) " nights" else " days") + " met",
                    Modifier.alignByBaseline(),
                    color = c.onSurfaceVariant,
                )
            }
        Month(month, today, results, picked) { picked = it.takeIf { day -> day != picked } }
        val day = picked
        if (day == null) {
            val rule = when (kind) {
                GoalKind.CALORIES ->
                    if (plan.direction == Direction.GAIN) "when you ate at least that day’s goal"
                    else "when you ate no more than that day’s goal"
                GoalKind.STEPS -> plan.steps?.let { "at " + whole(it) + " steps or more" }
                GoalKind.SLEEP -> plan.sleep?.let { "at " + HealthMetric.SLEEP.display(it) + " or more" }
            }
            if (rule != null) Hint("Met $rule. Thin boxes are days you missed. Tap a day for its numbers.")
        } else {
            val key = day.toString()
            val result = results[day]
            val excluded = key in d.excludedReportDays.orEmpty()
            val fasted = kind == GoalKind.CALORIES && key in d.fastedDays()
            Text(
                day.named(today) + " · " + when {
                    result != null -> (if (fasted) "fasted, " else "") + result.text(kind)
                    kind == GoalKind.CALORIES && excluded -> "left out"
                    fasted -> "fasted so far"
                    kind == GoalKind.CALORIES && day == today -> "still going"
                    kind == GoalKind.CALORIES -> "no food"
                    else -> "nothing to compare"
                },
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                lineHeight = 20.sp,
            )
            if (kind == GoalKind.CALORIES)
                remember(d, timeline, day, now.toEpochSecond() / 60) { d.goalsOn(day, now, timeline).why(day == today) }?.let { Hint(it) }
            // A day that was only half logged would look better than it was.
            if (kind == GoalKind.CALORIES && day < today && (result != null && !fasted || excluded))
                TextAction({ change { it.includeDayInReports(key, excluded) } }) {
                    Text(if (excluded) "Count this day again" else "Not all food logged? Leave this day out")
                }
        }
    }
}

@Composable
private fun Month(
    month: YearMonth,
    today: LocalDate,
    results: Map<LocalDate, DayResult?>,
    picked: LocalDate?,
    pick: (LocalDate) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val before = month.atDay(1).dayOfWeek.value - 1
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            DayOfWeek.entries.forEach {
                Text(
                    it.getDisplayName(TextStyle.NARROW, Locale.getDefault()),
                    Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = c.onSurfaceVariant,
                )
            }
        }
        (List<LocalDate?>(before) { null } + results.keys.sorted()).chunked(7).forEach { week ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (i in 0..6) {
                    val day = week.getOrNull(i)
                    if (day == null) Spacer(Modifier.weight(1f))
                    else Day(day, day == today, day <= today, results[day]?.met, day == picked, Modifier.weight(1f)) { pick(day) }
                }
            }
        }
    }
}

@Composable
private fun Day(day: LocalDate, today: Boolean, past: Boolean, met: Boolean?, picked: Boolean, modifier: Modifier, pick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val name = day.format(DateTimeFormatter.ofPattern("MMMM d"))
    val says = when (met) {
        true -> "goal met"
        false -> "goal missed"
        null -> "no result"
    }
    // Today is still open.
    val open = today && met == null
    Box(
        modifier.heightIn(min = 44.dp)
            .clip(ControlShape)
            .background(if (met == true) c.primary else Color.Transparent)
            .then(
                when {
                    picked -> Modifier.border(2.dp, c.onSurface, ControlShape)
                    met == false -> Modifier.border(1.dp, c.outlineVariant, ControlShape)
                    open -> Modifier.drawBehind {
                        val dashes = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))
                        val outline = ControlShape.createOutline(size, layoutDirection, this)
                        // Half of the line is outside and clipped away.
                        drawOutline(outline, c.primary, style = Stroke(2.dp.toPx(), pathEffect = dashes))
                    }
                    else -> Modifier
                }
            )
            .selectable(picked, enabled = past, onClick = pick)
            .semantics { contentDescription = "$name, $says" },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            day.dayOfMonth.toString(),
            Modifier.clearAndSetSemantics {},
            fontSize = 14.sp,
            lineHeight = 18.sp,
            fontWeight = if (met == true || today) FontWeight.Bold else null,
            color = when {
                met == true -> c.onPrimary
                today -> c.primary
                else -> c.onSurfaceVariant.copy(alpha = if (past) 1f else .45f)
            },
        )
    }
}
