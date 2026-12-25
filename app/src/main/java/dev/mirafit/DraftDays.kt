package dev.mirafit

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.CornerSize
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

private const val WEEKS = 13L

/** DRAFT. The days that met a goal, in the look that [Draft] names. */
@Composable
internal fun DraftDays(
    d: Diary,
    now: ZonedDateTime,
    end: LocalDate,
    kind: GoalKind,
    choose: (GoalKind) -> Unit,
    month: YearMonth,
    turn: (YearMonth) -> Unit,
    ofMonth: Map<LocalDate, DayResult?>,
    picked: LocalDate?,
    pick: (LocalDate?) -> Unit,
    health: HealthPages,
) {
    val today = now.toLocalDate()
    val c = MaterialTheme.colorScheme
    val weeks = Draft.calendar == 3
    val metrics = when (kind) {
        GoalKind.CALORIES -> if (d.goalMoves) burnMetrics else emptySet()
        GoalKind.STEPS -> setOf(HealthMetric.STEPS)
        GoalKind.SLEEP -> setOf(HealthMetric.SLEEP)
    }
    val monday = end.minusDays(end.dayOfWeek.value - 1L)
    val first = if (weeks) monday.minusWeeks(WEEKS - 1) else month.atDay(1)
    val until = if (weeks) end else minOf(month.atEndOfMonth(), today)
    LaunchedEffect(kind, first, until, health.visit) { health.load(first.minusDays(USUAL_DAYS), until, metrics) }
    val timeline = health.timeline(first.minusDays(USUAL_DAYS), until, metrics)
    val results = if (!weeks) ofMonth else remember(d, timeline, kind, first, today) {
        val days = GoalDays(d, timeline, now)
        (0 until WEEKS * 7).map { first.plusDays(it) }.associateWith { if (it <= today) days.result(kind, it) else null }
    }
    val told = results.values.filterNotNull()
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { Heading("Days met") }
            if (!weeks) {
                StepIcon(false, "Previous month", edge = null, height = 10.dp) { turn(month.minusMonths(1)) }
                StepIcon(true, "Next month", month < YearMonth.from(today), height = 10.dp) { turn(month.plusMonths(1)) }
            }
        }
        Chips(GoalKind.entries.map { it.label }, kind.ordinal, flat = true) { choose(GoalKind.entries[it]) }
        Row {
            Text(
                told.count { it.met }.toString(),
                Modifier.alignByBaseline(),
                fontSize = 22.sp,
                lineHeight = 28.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                " of " + told.size + (if (kind == GoalKind.SLEEP) " nights" else " days") +
                    if (weeks) " in 13 weeks" else " in " + month.format(DateTimeFormatter.ofPattern(if (month.year == today.year) "MMMM" else "MMMM yyyy")),
                Modifier.alignByBaseline(),
                color = c.onSurfaceVariant,
            )
        }
        if (weeks) Weeks(first, today, results, picked, pick) else MonthDays(month, today, results, picked, pick)
        val rule = when (kind) {
            GoalKind.CALORIES -> "when you ate no more than that day’s goal"
            GoalKind.STEPS -> d.planFor(until).steps?.let { "at " + whole(it) + " steps or more" }
            GoalKind.SLEEP -> d.planFor(until).sleep?.let { "at " + HealthMetric.SLEEP.display(it) + " or more" }
        }
        if (picked == null && rule != null) Hint("Met $rule.")
        val result = picked?.let(results::get)
        if (picked != null) {
            Text(
                picked.named(today) + " · " + (result?.text(kind) ?: "no result"),
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                lineHeight = 20.sp,
            )
            if (kind == GoalKind.CALORIES)
                remember(d, timeline, picked) { d.goalsOn(picked, now, timeline).why(picked == today) }?.let { Hint(it) }
        }
    }
}

@Composable
private fun RowScope.WeekdayNames() =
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

/** The color a finished day has at the top of the Diary: green when met, red when over, orange when short. */
@Composable
private fun DayResult.shade(): Color =
    intakeColor(if (met) Intake.REACHED else if (value > goal) Intake.ABOVE else Intake.BUILDING, bar = true)

@Composable
private fun MonthDays(month: YearMonth, today: LocalDate, results: Map<LocalDate, DayResult?>, picked: LocalDate?, pick: (LocalDate?) -> Unit) {
    val c = MaterialTheme.colorScheme
    val before = month.atDay(1).dayOfWeek.value - 1
    val band = Draft.calendar == 2
    fun met(day: LocalDate?) = day != null && results[day]?.met == true
    Column {
        Row(Modifier.clearAndSetSemantics {}.padding(bottom = 4.dp)) { WeekdayNames() }
        (List<LocalDate?>(before) { null } + results.keys.sorted()).chunked(7).forEach { week ->
            Row {
                for (i in 0..6) {
                    val day = week.getOrNull(i)
                    if (day == null) {
                        Spacer(Modifier.weight(1f))
                        continue
                    }
                    val result = results[day]
                    val chosen = day == picked
                    val number = @Composable { color: Color, bold: Boolean ->
                        Text(
                            day.dayOfMonth.toString(),
                            Modifier.clearAndSetSemantics {},
                            fontSize = 14.sp,
                            lineHeight = 18.sp,
                            fontWeight = if (bold) FontWeight.Bold else null,
                            color = color,
                        )
                    }
                    val faded = c.onSurfaceVariant.copy(alpha = if (day <= today) 1f else .4f)
                    val touch = Modifier.weight(1f).heightIn(min = 44.dp)
                        .selectable(chosen, enabled = day <= today) { pick(day.takeIf { !chosen }) }
                        .semantics { contentDescription = day.format(DateTimeFormatter.ofPattern("MMMM d")) }
                    if (band)
                        Box(touch, contentAlignment = Alignment.Center) {
                            val shape = ControlShape.ends(!met(week.getOrNull(i - 1)), !met(week.getOrNull(i + 1)))
                            Box(
                                Modifier.fillMaxWidth().height(34.dp)
                                    .then(if (met(day)) Modifier.clip(shape).background(c.primaryContainer) else Modifier)
                                    .then(if (chosen) Modifier.border(1.5.dp, c.onSurface, ControlShape) else Modifier),
                                contentAlignment = Alignment.Center,
                            ) {
                                number(if (met(day)) c.onPrimaryContainer else if (day == today) c.primary else faded, met(day) || day == today)
                            }
                        }
                    else
                        Column(
                            touch.padding(horizontal = 2.dp, vertical = 1.dp).clip(ControlShape)
                                .background(
                                    if (chosen) c.primaryContainer
                                    else if (day == today) c.onSurface.copy(alpha = .07f)
                                    else Color.Transparent
                                )
                                .padding(vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            number(if (day <= today) c.onSurface else faded, day == today)
                            Box(
                                Modifier.width(22.dp).height(3.dp).clip(BarShape)
                                    .background(if (day <= today) c.outlineVariant else Color.Transparent)
                            ) {
                                if (result != null)
                                    Box(
                                        Modifier.fillMaxHeight()
                                            .fillMaxWidth(if (result.met) 1f else (result.value / result.goal).coerceIn(.04, 1.0).toFloat())
                                            .background(result.shade())
                                    )
                            }
                        }
                }
            }
        }
    }
}

/** Corners only where a band of days begins and ends. */
private fun CornerBasedShape.ends(first: Boolean, last: Boolean): CornerBasedShape {
    val none = CornerSize(0.dp)
    return copy(
        topStart = if (first) topStart else none,
        bottomStart = if (first) bottomStart else none,
        topEnd = if (last) topEnd else none,
        bottomEnd = if (last) bottomEnd else none,
    )
}

/** A column for each week, the newest on the right. */
@Composable
private fun Weeks(first: LocalDate, today: LocalDate, results: Map<LocalDate, DayResult?>, picked: LocalDate?, pick: (LocalDate?) -> Unit) {
    val c = MaterialTheme.colorScheme
    val names = DateTimeFormatter.ofPattern("MMM")
    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        Column(Modifier.width(18.dp).padding(top = 18.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            DayOfWeek.entries.forEach {
                Box(Modifier.height(22.dp), contentAlignment = Alignment.CenterStart) {
                    Text(it.getDisplayName(TextStyle.NARROW, Locale.getDefault()), fontSize = 12.sp, lineHeight = 16.sp, color = c.onSurfaceVariant)
                }
            }
        }
        for (week in 0 until WEEKS) {
            val monday = first.plusWeeks(week)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Box(Modifier.height(15.dp)) {
                    // The name of a month stands over the week that holds its first Monday.
                    if (monday.dayOfMonth <= 7)
                        Text(monday.format(names), Modifier.wrapContentWidth(Alignment.Start, unbounded = true), fontSize = 12.sp, lineHeight = 15.sp,
                            color = c.onSurfaceVariant, maxLines = 1, softWrap = false)
                }
                for (i in 0L..6L) {
                    val day = monday.plusDays(i)
                    val met = results[day]?.met
                    Box(
                        Modifier.fillMaxWidth().height(22.dp).clip(BarShape)
                            .background(
                                when {
                                    day > today -> Color.Transparent
                                    met == true -> c.primary.copy(alpha = .85f)
                                    met == false -> c.onSurface.copy(alpha = .16f)
                                    else -> c.onSurface.copy(alpha = .05f)
                                }
                            )
                            .then(if (day == picked) Modifier.border(1.5.dp, c.onSurface, BarShape) else Modifier)
                            .selectable(day == picked, enabled = day <= today) { pick(day.takeIf { it != picked }) }
                            .semantics { contentDescription = day.toString() }
                    )
                }
            }
        }
    }
}
