package dev.mirafit

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.round
import kotlin.math.roundToInt

/** A weight moves by this much from day to day without meaning anything. */
private const val ON_PLAN = .2

/** The pace needs weights that lie this many days apart. */
private const val PACE_DAYS = 10L

private fun tenth(kg: Double) = round(kg * 10) / 10

/** A stretch of days on one side of the plan: each day with its weight and the planned one. */
internal data class PlanGap(val behind: Boolean, val days: List<Triple<LocalDate, Double, Double>>)

/** What the graph says about one day: an [amount], the [words] after it, and a line below. */
internal data class PathText(val amount: String, val words: String, val note: String)

/** The whole way of a weight goal: the plan in [parts], and the weight as it went. */
internal class WeightPath(
    val goal: WeightGoal,
    val parts: List<List<ChartValue>>,
    val weighed: List<ChartValue>,
    /** The average of a week on each day with a weight, since single days go up and down. */
    val trend: List<ChartValue>,
    private val today: LocalDate,
) {
    val start: LocalDate = LocalDate.parse(goal.from)
    val until: LocalDate = LocalDate.parse(goal.until)
    val end: LocalDate = maxOf(until, today)
    val planned = parts.flatten().associate { it.day to it.value }
    private val average = trend.associate { it.day to it.value }

    /** Kilograms a day in the last four weeks, or null without enough weights. */
    val pace: Double? = run {
        val from = maxOf(start, today.minusDays(CHECK_DAYS))
        val points = weighed.filter { it.day >= from }.map { ChronoUnit.DAYS.between(from, it.day).toDouble() to it.value }
        if (points.size < 5 || points.last().first - points.first().first < PACE_DAYS) null else slope(points)
    }

    /** The day the target is reached at this [pace], or null when it leads away from it or takes ten years. */
    val arrival: LocalDate? = trend.lastOrNull()?.let { last ->
        pace?.let { dayReached(last.day, last.value, goal.target, -it * KCAL_PER_KG) }
    }

    /** How far the weight is behind the plan on a [day] with a weight. Below zero it is ahead. */
    fun behind(day: LocalDate): Double? {
        val kg = average[day] ?: return null
        val plan = planned[day] ?: return null
        return round((tenth(kg) - tenth(plan)) * (if (goal.losing) 10 else -10)) / 10
    }

    fun text(day: LocalDate): PathText {
        val name = day.named(today)
        val plan = planned[day] ?: goal.target
        val kg = average[day] ?: return PathText(kgText(plan), "planned", name)
        if (goal.reached(tenth(kg))) return PathText(kgText(goal.target), "reached", name + " · " + kgText(kg))
        if (day > until)
            return PathText(kgText(abs(tenth(kg) - goal.target)), "to go", name + " · " + kgText(kg) + ", planned by " + until.ahead(today))
        val off = behind(day) ?: 0.0
        val note = name + " · " + kgText(kg) + ", planned " + kgText(plan)
        return when {
            abs(off) < ON_PLAN -> PathText("On the plan", "", note)
            off > 0 -> PathText(kgText(off), "behind the plan", note)
            else -> PathText(kgText(-off), "ahead of the plan", note)
        }
    }

    /** When the target comes at the pace of the last four weeks. */
    fun paceText(): String? {
        val last = trend.lastOrNull() ?: return null
        if (pace == null || goal.reached(tenth(last.value))) return null
        val day = arrival ?: return "At your pace you don’t get closer to " + kgText(goal.target) + "."
        val late = ChronoUnit.DAYS.between(until, day)
        val much = abs(late).let { if (it < 14) "$it days" else (it / 7.0).roundToInt().toString() + " weeks" }
        return "At your pace you reach " + kgText(goal.target) + " around " + day.ahead(today) + ", " + when {
            abs(late) <= 3 -> "as planned."
            late > 0 -> "$much late."
            else -> "$much early."
        }
    }

    /** What lies between the weight and the plan, from the first weight to the last. */
    fun gaps(): List<PlanGap> {
        if (trend.size < 2) return emptyList()
        var next = 1
        fun weight(day: LocalDate): Double {
            while (next < trend.lastIndex && trend[next].day < day) next++
            while (next > 1 && trend[next - 1].day > day) next--
            val (a, b) = trend[next - 1] to trend[next]
            return a.value + (b.value - a.value) * ChronoUnit.DAYS.between(a.day, day) / ChronoUnit.DAYS.between(a.day, b.day)
        }
        val gaps = mutableListOf<PlanGap>()
        for (part in parts) {
            var days = mutableListOf<Triple<LocalDate, Double, Double>>()
            var behind = false
            fun close() {
                if (days.size > 1) gaps += PlanGap(behind, days)
                days = mutableListOf()
            }
            for (point in part.filter { it.day in trend.first().day..trend.last().day }) {
                val kg = weight(point.day)
                val now = (kg > point.value) == goal.losing
                if (days.isNotEmpty() && now != behind) close()
                behind = now
                days += Triple(point.day, kg, point.value)
            }
            close()
        }
        return gaps
    }
}

internal fun Diary.weightPath(today: LocalDate, health: HealthTimeline): WeightPath? {
    val goal = weightGoal ?: return null
    val start = LocalDate.parse(goal.from)
    // Six more days for the first averages.
    val all = reportHealthSeries(this, health, HealthMetric.WEIGHT, start.minusDays(6), today).filter { it.value > 0 }
    val weighed = all.filter { it.day >= start }
    val trend = weighed.map { point ->
        point.copy(value = all.filter { it.day <= point.day && it.day > point.day.minusDays(7) }.map { it.value }.average())
    }
    return WeightPath(goal, planParts(today).map { part -> part.map { (day, kg) -> ChartValue(day, kg) } }, weighed, trend, today)
}

/** The weight on its way from the start to the target, whichever dates the page shows. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WeightProgress(d: Diary, today: LocalDate, health: HealthPages) {
    val from = LocalDate.parse(d.weightGoal?.from ?: return).minusDays(6)
    val metrics = remember { setOf(HealthMetric.WEIGHT) }
    LaunchedEffect(from, today, health.visit) { health.load(from, today, metrics) }
    val timeline = health.timeline(from, today, metrics)
    val path = remember(d, timeline, today) { d.weightPath(today, timeline) } ?: return
    val start = path.start
    val end = path.end
    // The days with a weight can be read, and those to come.
    val days = remember(path) {
        path.trend.map { it.day } + generateSequence(today.plusDays(1)) { it.plusDays(1) }.takeWhile { it <= path.until }
    }
    var picked by remember(start, today) { mutableStateOf<LocalDate?>(null) }
    val day = picked?.takeIf { it in days } ?: path.trend.lastOrNull()?.day ?: today
    val index = days.indexOf(day)
    val c = MaterialTheme.colorScheme
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { Heading("Weight progress") }
            StepIcon(false, "Previous day", index > 0, edge = null, height = 10.dp) { picked = days[index - 1] }
            StepIcon(true, "Next day", index < days.lastIndex, height = 10.dp) { picked = days[index + 1] }
        }
        val text = path.text(day)
        Column {
            Row {
                Text(
                    text.amount,
                    Modifier.alignByBaseline(),
                    fontSize = 22.sp,
                    lineHeight = 28.sp,
                    fontWeight = FontWeight.Bold,
                )
                if (text.words.isNotEmpty()) Text(" " + text.words, Modifier.alignByBaseline(), color = c.onSurfaceVariant)
            }
            Hint(text.note)
        }
        if (path.trend.isEmpty())
            Hint(
                if (HealthMetric.WEIGHT in timeline.pending) "Loading earlier readings…"
                else "Log a weight in Health, or connect a scale through Health Connect."
            )
        path.paceText()?.let { Hint(it) }
        PathGraph(path, day, days) { picked = it }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            GoalKey("Plan", c.goalLine)
            if (path.arrival != null) GoalKey("Your pace", c.primary, dots = true)
        }
        chartSources(path.weighed.takeLast(1).map { "Weight" to it.source })?.let { Hint(it) }
    }
}

@Composable
private fun PathGraph(path: WeightPath, day: LocalDate, days: List<LocalDate>, pick: (LocalDate) -> Unit) {
    val c = MaterialTheme.colorScheme
    val plan = c.goalLine
    val behind = intakeColor(Intake.APPROACHING, bar = true)
    val ahead = intakeColor(Intake.REACHED, bar = true)
    val gaps = remember(path) { path.gaps() }
    val goal = path.goal
    val slots = ChronoUnit.DAYS.between(path.start, path.end) + 1
    val all = (path.parts.flatten() + path.weighed + path.trend).map { it.value } + goal.kg + goal.target
    val room = (all.max() - all.min()) * .06
    val upper = all.max() + room
    val lower = all.min() - room
    fun place(day: LocalDate) = (ChronoUnit.DAYS.between(path.start, day) + .5f) / slots
    fun height(kg: Double) = ((upper - kg) / (upper - lower)).toFloat()
    val guide = guide(place(day))
    val haptics = LocalHapticFeedback.current
    val touch by rememberUpdatedState { fraction: Float ->
        val nearest = days.minByOrNull { abs(place(it) - fraction) }
        if (nearest != null && nearest != day) {
            pick(nearest)
            haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
        }
    }
    val edge = remember { DateTimeFormatter.ofPattern("MMM d") }
    val tall = 180.dp
    val line = 16.dp * LocalDensity.current.fontScale
    Row(Modifier.fillMaxWidth()) {
        // Only the start and the target are named. The rest is read with a finger.
        Box(Modifier.height(tall).widthIn(min = 41.dp).padding(end = 7.dp)) {
            for (kg in listOf(goal.kg, goal.target))
                Text(
                    kgText(kg),
                    Modifier.offset(y = tall * height(kg) - line / 2),
                    style = MaterialTheme.typography.labelSmall,
                    lineHeight = 16.sp,
                )
        }
        Column(Modifier.weight(1f)) {
            Canvas(
                Modifier.fillMaxWidth()
                    .height(tall)
                    .semantics { contentDescription = "Weight progress graph, from " + kgText(goal.kg) + " to " + kgText(goal.target) }
                    .pointerInput(Unit) { detectTapGestures { touch(it.x / size.width) } }
                    .pointerInput(Unit) {
                        detectHorizontalDragGestures(onDragStart = { touch(it.x / size.width) }) { change, _ ->
                            change.consume()
                            touch(change.position.x / size.width)
                        }
                    }
            ) {
                fun at(day: LocalDate, kg: Double) = Offset(size.width * place(day), size.height * height(kg))
                for (kg in listOf(goal.kg, goal.target)) {
                    val y = size.height * height(kg)
                    drawLine(c.outlineVariant, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
                }
                gaps.forEach { gap ->
                    val edge = gap.days.map { (day, kg) -> at(day, kg) } + gap.days.asReversed().map { (day, _, kg) -> at(day, kg) }
                    drawPath(through(edge), (if (gap.behind) behind else ahead).copy(alpha = .28f))
                }
                val x = size.width * guide.value
                drawLine(c.onSurfaceVariant.copy(alpha = .45f), Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
                path.parts.forEach { part -> goalLine(plan, part.map { at(it.day, it.value) }) }
                drawCircle(plan, 3.5.dp.toPx(), at(path.until, goal.target))
                // A day to come is read on the plan.
                if (path.trend.none { it.day == day }) path.planned[day]?.let { drawCircle(plan, 4.dp.toPx(), at(day, it)) }
                path.weighed.forEach { drawCircle(c.primary.copy(alpha = .55f), 1.6.dp.toPx(), at(it.day, it.value)) }
                val last = path.trend.lastOrNull() ?: return@Canvas
                path.arrival?.let { arrival ->
                    val whole = ChronoUnit.DAYS.between(last.day, arrival)
                    val left = minOf(whole, ChronoUnit.DAYS.between(last.day, path.end))
                    val kg = last.value + (goal.target - last.value) * left / whole
                    if (left > 0) goalLine(c.primary, listOf(at(last.day, last.value), at(last.day.plusDays(left), kg)), dots = true)
                }
                drawPath(
                    through(path.trend.map { at(it.day, it.value) }),
                    c.primary,
                    style = Stroke(2.25.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
                (path.trend.firstOrNull { it.day == day } ?: last).let { drawCircle(c.primary, 4.dp.toPx(), at(it.day, it.value)) }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(path.start.format(edge), style = MaterialTheme.typography.labelSmall)
                Text(path.end.format(edge), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
