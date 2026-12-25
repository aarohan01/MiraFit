package dev.mirafit

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import java.util.Locale
import kotlin.math.abs

/** The tab Goals of Reports: the weight beside its plan, the question about a correction, and the days that met a goal. */
@Composable
internal fun GoalReports(
    d: Diary,
    now: ZonedDateTime,
    start: LocalDate,
    end: LocalDate,
    period: ReportPeriod,
    health: HealthPages,
    place: ReportPlace,
    change: ((Diary) -> Diary) -> Unit,
) {
    val today = now.toLocalDate()
    if (d.weightGoal == null)
        Panel {
            Heading("Weight goal")
            Hint("No weight goal yet. Set one in Goals, and your weight stands beside its plan here.")
        }
    else PlanChart(d, today, start, end, period, health, place.switches)
    if (end == today) WeightQuestion(d, now, health, change)
    DaysMet(d, now, end, place.kind, { place.kind = it }, health, change)
}

@Composable
private fun PlanChart(
    d: Diary,
    today: LocalDate,
    start: LocalDate,
    end: LocalDate,
    period: ReportPeriod,
    health: HealthPages,
    switches: ChartSwitches,
) {
    // Six more days for the first moving averages.
    val from = start.minusDays(6)
    val timeline = health.timeline(from, end, goalMetrics)
    val all = remember(d, timeline.samples[HealthMetric.WEIGHT], from, end) {
        reportHealthSeries(d, timeline, HealthMetric.WEIGHT, from, end)
    }
    val plan = remember(d, start, end, today) {
        d.plannedWeights(today).filter { (day) -> day in start..end }.map { (day, kg) -> ChartValue(day, kg) }
    }
    val average = chartAverage(averageKind(period, start, end, weight = true), all, start, end)
    ReportChart(
        "Weight goal",
        start,
        end,
        listOf(ChartTrack("Weight", all.filter { it.day >= start }, MaterialTheme.colorScheme.primary, average = average)),
        { it.f() + " kg" },
        "Log a weight in Health, or connect a scale through Health Connect.",
        reference = if (plan.isEmpty()) null else ChartGuide("Plan", plan),
        scaleFromZero = false,
        monthLabels = period == ReportPeriod.YEAR || period == ReportPeriod.THREE_MONTHS,
        // How far the plan is speaks of today, so it stands only where today is.
        subtitle = if (end == today) d.planText(today, d.weightNow(today, health.weights(today))?.kg) else null,
        switches = switches,
        loading = HealthMetric.WEIGHT in timeline.pending,
    )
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

/** Asks for a correction when the weight and the burned calories disagree. Nothing changes without an answer. */
@Composable
internal fun WeightQuestion(d: Diary, now: ZonedDateTime, health: HealthPages, change: ((Diary) -> Diary) -> Unit) {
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

/** The month of [end], with a line under each day in the colors of the Diary. A tap on a day names its numbers. */
@Composable
internal fun DaysMet(
    d: Diary,
    now: ZonedDateTime,
    end: LocalDate,
    kind: GoalKind,
    choose: (GoalKind) -> Unit,
    health: HealthPages,
    change: ((Diary) -> Diary) -> Unit,
) {
    val today = now.toLocalDate()
    var month by remember(end) { mutableStateOf(YearMonth.from(end)) }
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
            Box(Modifier.weight(1f)) { Heading("Days met") }
            StepIcon(false, "Previous month", edge = null, height = 10.dp) { month = month.minusMonths(1) }
            StepIcon(true, "Next month", month < YearMonth.from(today), height = 10.dp) { month = month.plusMonths(1) }
        }
        Chips(GoalKind.entries.map { it.label }, kind.ordinal, flat = true) { choose(GoalKind.entries[it]) }
        val name = month.format(DateTimeFormatter.ofPattern(if (month.year == today.year) "MMMM" else "MMMM yyyy"))
        if (told.isEmpty())
            Hint(
                when {
                    kind == GoalKind.STEPS && plan.steps == null -> "No goal for steps in $name. Set one in Goals, and its days show here."
                    kind == GoalKind.SLEEP && plan.sleep == null -> "No goal for sleep in $name. Set one in Goals, and its nights show here."
                    kind == GoalKind.CALORIES -> "No finished days with food in $name."
                    else -> "No readings in $name."
                }
            )
        else
            Row {
                Text(
                    told.count { it.met }.toString(),
                    Modifier.alignByBaseline(),
                    fontSize = 22.sp,
                    lineHeight = 28.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    " of " + told.size + (if (kind == GoalKind.SLEEP) " nights" else " days") + " in $name",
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
            if (rule != null && told.isNotEmpty()) Hint("Met $rule.")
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
) = Column {
    Row(Modifier.clearAndSetSemantics {}.padding(bottom = 4.dp)) {
        DayOfWeek.entries.forEach {
            Text(
                it.getDisplayName(TextStyle.NARROW, Locale.getDefault()),
                Modifier.weight(1f),
                textAlign = TextAlign.Center,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    val before = month.atDay(1).dayOfWeek.value - 1
    (List<LocalDate?>(before) { null } + results.keys.sorted()).chunked(7).forEach { week ->
        Row {
            for (i in 0..6) {
                val day = week.getOrNull(i)
                if (day == null) Spacer(Modifier.weight(1f))
                else Day(day, today, results[day], day == picked, Modifier.weight(1f)) { pick(day) }
            }
        }
    }
}

@Composable
private fun Day(day: LocalDate, today: LocalDate, result: DayResult?, picked: Boolean, modifier: Modifier, pick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val name = day.format(DateTimeFormatter.ofPattern("MMMM d"))
    val says = when (result?.met) {
        true -> "goal met"
        false -> "goal missed"
        null -> "no result"
    }
    val past = day <= today
    Column(
        modifier.heightIn(min = 44.dp)
            .selectable(picked, enabled = past, onClick = pick)
            .semantics { contentDescription = "$name, $says" }
            .padding(horizontal = 2.dp, vertical = 1.dp)
            .clip(ControlShape)
            .background(
                when {
                    picked -> c.primaryContainer
                    day == today -> c.onSurface.copy(alpha = .07f)
                    else -> Color.Transparent
                }
            )
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text(
            day.dayOfMonth.toString(),
            Modifier.clearAndSetSemantics {},
            fontSize = 14.sp,
            lineHeight = 18.sp,
            fontWeight = if (picked || day == today) FontWeight.Bold else null,
            color = when {
                picked -> c.onPrimaryContainer
                past -> c.onSurface
                else -> c.onSurfaceVariant.copy(alpha = .45f)
            },
        )
        // As in the week at the top of the Diary. A day that fell short shows how far it came.
        val state = result?.let { if (it.met) Intake.REACHED else if (it.value > it.goal) Intake.ABOVE else Intake.BUILDING }
        val color = state?.let { intakeColor(it, bar = true) }
        Box(
            Modifier.width(22.dp).height(3.dp).clip(BarShape)
                .background(if (!past) Color.Transparent else if (color == Color(0xFFEB6000)) Color.White else c.outlineVariant)
        ) {
            if (result != null && color != null)
                Box(
                    Modifier.fillMaxHeight()
                        .fillMaxWidth(if (result.met) 1f else (result.value / result.goal).coerceIn(.04, 1.0).toFloat())
                        .background(color)
                )
        }
    }
}
