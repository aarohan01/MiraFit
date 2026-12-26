package dev.mirafit

import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/** One reading. [note] says what is special about its day, and [source] names the app it came from. */
internal data class ChartValue(
    val day: LocalDate,
    val value: Double,
    val source: String? = null,
    val markerOnly: Boolean = false,
    val note: String? = null,
)

/** Where the shown readings came from. One name is enough when they all share it. */
internal fun chartSources(points: List<Pair<String, String?>>): String? {
    val known = points.mapNotNull { (name, source) -> source?.let { name to it } }
    return when (known.map { it.second }.distinct().size) {
        0 -> null
        1 -> "Source: " + known.first().second
        else -> "Sources: " + known.joinToString { (name, source) -> "$source (${name.lowercase()})" }
    }
}

/** A line of moving averages, or without one, the [mean] of the whole period drawn as a flat line. */
internal data class ChartAverage(val mean: Double, val line: List<ChartValue> = emptyList()) {
    val flat: Double?
        get() = mean.takeIf { line.isEmpty() }

    /** The newest moving average on [day] or up to six days before, since today has none yet. */
    fun near(day: LocalDate?): ChartValue? =
        if (day == null) null else line.lastOrNull { it.day <= day && it.day >= day.minusDays(6) }
}

internal data class ChartTrack(
    val name: String,
    val values: List<ChartValue>,
    val color: Color,
    val bars: Boolean = false,
    val average: ChartAverage? = null,
    val summary: ChartSummary? = null,
    /** Gives every bar a color of its own, such as one that tells whether its goal was met. */
    val tint: ((ChartValue) -> Color)? = null,
)

/** The average of a whole period and how it differs from the period before. */
internal data class ChartSummary(val average: Double, val change: String?)

/**
 * Compares the finished days of two periods. There is no comparison until [before] is read, or when
 * it has fewer than half as many days. [amount] names a difference; without it, a percentage does.
 */
internal fun chartSummary(
    days: List<ChartValue>,
    before: List<ChartValue>?,
    amount: ((Double) -> String)? = null,
): ChartSummary? {
    if (days.size < 2) return null
    val average = days.sumOf { it.value } / days.size
    if (before == null || before.size < 2 || before.size * 2 < days.size) return ChartSummary(average, null)
    val earlier = before.sumOf { it.value } / before.size
    val difference = average - earlier
    val size = kotlin.math.abs(difference)
    val text = when {
        amount != null -> amount(size).takeIf { it != amount(0.0) }.orEmpty()
        earlier <= 0 -> return ChartSummary(average, null)
        else -> (size / earlier * 100).roundToInt().let { if (it == 0) "" else "$it%" }
    }
    return ChartSummary(
        average,
        if (text.isEmpty()) "same as the period before"
        else text + (if (difference > 0) " more" else " less") + " than the period before",
    )
}

/** Days each month takes up between two dates, so month names sit under their own bars. */
internal fun monthSpans(start: LocalDate, end: LocalDate): List<Pair<LocalDate, Int>> =
    generateSequence(start.withDayOfMonth(1)) { it.plusMonths(1) }
        .takeWhile { it <= end }
        .map { month ->
            val from = maxOf(month, start)
            val until = minOf(month.plusMonths(1).minusDays(1), end)
            month to ChronoUnit.DAYS.between(from, until).toInt() + 1
        }
        .toList()

/**
 * How far to push the first or last month name away from its neighbour, in dp. Null hides the name
 * because its part of the month is too short.
 */
internal fun monthLabelShift(days: Int, neighbourDays: Int, dayWidth: Float, labelWidth: Float): Float? {
    val missing = labelWidth - (days + neighbourDays) / 2f * dayWidth
    return if (missing > 8f) null else missing.coerceAtLeast(0f)
}

@Composable
private fun ChartButton(
    name: String,
    color: Color,
    chosen: Boolean,
    modifier: Modifier,
    line: Boolean = false,
    mark: Color = color,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.clip(ControlShape)
            .background(if (chosen) color.copy(alpha = .18f) else Color.Transparent)
            .border(1.dp, if (chosen) color else muted.copy(alpha = .3f), ControlShape)
            .then(modifier)
            .heightIn(min = 44.dp).padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChartMark(mark, line)
        Text(name, color = if (chosen) MaterialTheme.colorScheme.onSurface else muted, style = MaterialTheme.typography.labelMedium)
    }
}

/** A dot stands for readings and a short line for an average. */
@Composable
private fun ChartMark(color: Color, line: Boolean) {
    Box(if (line) Modifier.size(14.dp, 3.dp).background(color, BarShape) else Modifier.size(10.dp).background(color, CircleShape))
}

/** The switch that shows or hides a chart's average, beside one switch for each of its readings. */
private const val AVERAGE = "Average"

/** What each chart has switched off, by the chart's title. It stays while periods and pages change. */
@Stable
internal class ChartSwitches {
    private val off = mutableStateMapOf<String, Set<String>>()

    fun off(chart: String): Set<String> = off[chart].orEmpty()

    /** Turns one name on or off. The last one that is on stays on. */
    fun flip(chart: String, name: String, names: List<String>, on: List<String>) {
        val next = if (name in on) on - name else on + name
        if (next.isNotEmpty()) off[chart] = off(chart) - names.toSet() + (names - next.toSet())
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChartSwitchRow(
    chart: String,
    tracks: List<ChartTrack>,
    averageColor: Color?,
    on: List<String>,
    switches: ChartSwitches,
) {
    val names = tracks.map { it.name } + listOfNotNull(AVERAGE.takeIf { averageColor != null })
    if (names.size < 2) return
    val muted = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .5f)
    FlowRow(
        Modifier.semantics { testTag = "$chart switches" },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        names.forEachIndexed { index, name ->
            val track = tracks.getOrNull(index)
            val color = track?.color ?: averageTint(averageColor!!)
            val chosen = name in on
            ChartButton(
                if (track != null && tracks.size == 1) "Actual" else name,
                color,
                chosen,
                Modifier.toggleable(chosen, role = Role.Checkbox) { switches.flip(chart, name, names, on) },
                line = track == null,
                mark = if (chosen) color else muted,
            )
        }
    }
}

/** An average wears a stronger shade of its chart's own color. */
@Composable
private fun averageTint(color: Color): Color = MaterialTheme.colorScheme.averageTint(color)

internal fun ColorScheme.averageTint(color: Color): Color = lerp(color, onSurface, .55f)

/** Blue is none of the goal colors, and it stands apart from the average line in every theme. */
internal fun ColorScheme.goalLine(): Color = if (surface.luminance() < .5) Color(0xFF6FB4FF) else Color(0xFF1B5FC1)

private data class ChartFigure(val name: String, val value: String, val color: Color, val line: Boolean = false)

/** Splits "2,050 kcal" into its number and its unit. Texts such as "7h 15m" stay whole. */
private val numberAndUnit = Regex("(-?[\\d.,]+)( (?:kcal|kg|g))")

/** Every chart uses one size for its numbers. The unit is smaller, so three of them fit in a row. */
@Composable
private fun figureText(value: String): AnnotatedString {
    val (number, unit) = numberAndUnit.matchEntire(value)?.destructured ?: return AnnotatedString(value)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    return buildAnnotatedString {
        append(number)
        withStyle(SpanStyle(muted, 13.sp, FontWeight.Normal)) { append(unit) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChartFigures(figures: List<ChartFigure>) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(18.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        figures.forEach { figure ->
            Column {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ChartMark(figure.color, figure.line)
                    Text(figure.name, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelMedium)
                }
                Text(
                    figureText(figure.value),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

/** The average of the whole period stands out a little from the comparison that follows it. */
@Composable
private fun PeriodSummary(average: String?, change: String?) {
    if (average == null && change == null) return
    val ink = MaterialTheme.colorScheme.onSurface
    Text(
        buildAnnotatedString {
            if (average != null) withStyle(SpanStyle(ink, fontFamily = dmMedium)) { append(average) }
            if (average != null && change != null) append(" · ")
            change?.let { append(if (average == null) it.replaceFirstChar(Char::uppercase) else it) }
        },
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 14.sp,
        lineHeight = 18.sp,
    )
}

/** The chart's dashed goal line, named below the graph. A line of [dots] is a guess. */
@Composable
internal fun GoalKey(text: String, color: Color, dots: Boolean = false) =
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(18.dp, 2.dp)) { goalLine(color, listOf(Offset(0f, center.y), Offset(size.width, center.y)), dots) }
        Hint(text)
    }

/** The same line through all [points], with the dashes running on around its corners. */
internal fun DrawScope.goalLine(color: Color, points: List<Offset>, dots: Boolean = false) {
    val effect = PathEffect.dashPathEffect(if (dots) floatArrayOf(.1f, 5.dp.toPx()) else floatArrayOf(5.dp.toPx(), 4.dp.toPx()))
    val cap = if (dots) StrokeCap.Round else StrokeCap.Butt
    drawPath(through(points), color, style = Stroke((if (dots) 2.dp else 1.5.dp).toPx(), cap = cap, pathEffect = effect))
}

internal fun through(points: List<Offset>) =
    Path().apply { points.forEachIndexed { i, it -> if (i == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) } }

/** What a chart shows while the names in [off] are switched off. */
private class ChartView(tracks: List<ChartTrack>, off: Set<String>, val overlayBars: Boolean) {
    private val chosen = tracks.filter { it.name !in off }
    val averageOn = AVERAGE !in off && tracks.any { it.average != null }
    val onlyAverage = averageOn && chosen.isEmpty()

    /** Without an average, as in Day, the readings always show. */
    val visible = chosen.ifEmpty { tracks }

    /** Bars that overlap have room for one average, the first one's. */
    val averages = visible.filter { it.average != null }.let { if (overlayBars) it.take(1) else it }
    val averaged = if (averageOn) averages else emptyList()
    val shown = if (onlyAverage) averages else visible

    /** Without the daily readings, a finger can still follow a line of moving averages. */
    val onLine = onlyAverage && averaged.any { it.average!!.line.isNotEmpty() }
    val days =
        shown.flatMap { if (onLine) it.average?.line.orEmpty() else it.values }.map { it.day }.distinct().sorted()

    /** Whether a day can be picked to read its values. */
    val readable = !onlyAverage || onLine
    val compare = shown.size > 1

    /** The names that are on, for the switches. */
    val on = (if (onlyAverage) emptyList<String>() else visible.map { it.name }) + listOfNotNull(AVERAGE.takeIf { averageOn })

    /** Everything that has to fit. All views share one scale, so the average stays at the same height when the view changes. */
    fun values(goals: List<Double?>?): List<Double> =
        shown.flatMap { it.values }.map { it.value } + goals.orEmpty().filterNotNull() +
            shown.mapNotNull { it.average }.flatMap { average -> average.line.map { it.value } + listOfNotNull(average.flat) }

    /** The readings of [day], each with its track. */
    fun readings(day: LocalDate?): List<Pair<ChartTrack, ChartValue>> =
        if (onlyAverage || day == null) emptyList()
        else shown.mapNotNull { track -> track.values.firstOrNull { it.day == day }?.let { track to it } }

    fun averageName(track: ChartTrack, name: String): String =
        if (compare) track.name + " " + name.replaceFirstChar { it.lowercase() } else name
}

/** The places in a chart from left to right, one for every day, or with [months] one for every month. */
private class ChartSlots(private val start: LocalDate, end: LocalDate, private val months: Boolean) {
    val monthCount = ChronoUnit.MONTHS.between(start.withDayOfMonth(1), end.withDayOfMonth(1)).toInt() + 1
    val count = if (months) monthCount else (ChronoUnit.DAYS.between(start, end) + 1).toInt()

    fun of(date: LocalDate): Long = (if (months) ChronoUnit.MONTHS else ChronoUnit.DAYS).between(start, date)

    fun middle(date: LocalDate): Float = of(date) + .5f

    /** A moving average keeps its own day inside a month's slot. */
    fun exact(date: LocalDate): Float = of(date) + if (months) (date.dayOfMonth - .5f) / date.lengthOfMonth() else .5f

    /** The goal of every day, or of every month. Days from before there was one have none. */
    fun goals(goal: (LocalDate) -> Double?): List<Double?>? =
        List(count) { goal(if (months) start.plusMonths(it.toLong()) else start.plusDays(it.toLong())) }
            .takeIf { it.any { goal -> goal != null } }
}

/** The values at the bottom and at the top of a chart. */
private class ChartScale(val lower: Double, val upper: Double) {
    val middle
        get() = (upper + lower) / 2

    companion object {
        fun of(values: List<Double>, fromZero: Boolean): ChartScale {
            val high = values.maxOrNull() ?: 0.0
            val low = values.minOrNull() ?: 0.0
            val lower = if (fromZero) 0.0 else floor((low - 0.15).coerceAtLeast(0.0) * 2) / 2
            val upper =
                if (fromZero) high.coerceAtLeast(1.0) * 1.08
                else maxOf(lower + 0.5, ceil((high + 0.15) * 2) / 2)
            return ChartScale(lower, upper)
        }
    }
}

/**
 * Draws the graph of a chart. The scale and the guide lie below the readings, the goal over them, so that it shows how
 * far each one got, and the lines of moving averages on top.
 */
private class ChartPainter(
    private val view: ChartView,
    private val slots: ChartSlots,
    private val scale: ChartScale,
    private val goals: List<Double?>?,
    private val selected: LocalDate?,
    private val colors: ColorScheme,
) {
    private val shown = view.shown
    private val averageColors = view.averaged.associate { it.name to colors.averageTint(it.color) }
    private val barCount = if (view.overlayBars) 1 else shown.count { it.bars }.coerceAtLeast(1)

    /** The part of the height that the graph leaves free at the top and at the bottom. */
    private val DrawScope.inset
        get() = 5.dp.toPx()

    private val DrawScope.step
        get() = size.width / slots.count

    private val DrawScope.barWidth
        get() = (step * .72f / barCount).coerceAtMost(28.dp.toPx())

    private val DrawScope.corner
        get() = CornerRadius(2.dp.toPx())

    private fun DrawScope.x(day: LocalDate) = step * slots.middle(day)

    private fun DrawScope.y(value: Double) =
        inset + (1 - (value - scale.lower) / (scale.upper - scale.lower)).toFloat() * (size.height - inset * 2)

    private fun DrawScope.at(reading: ChartValue) = Offset(x(reading.day), y(reading.value))

    private fun DrawScope.linePoint(average: ChartValue) = Offset(step * slots.exact(average.day), y(average.value))

    /** Where the bars of the track with this [index] stand beside the middle of their day. */
    private fun DrawScope.barOffset(index: Int) = if (view.overlayBars) 0f else (index - (barCount - 1) / 2f) * barWidth

    private fun DrawScope.barAt(point: ChartValue, offset: Float): RoundRect {
        val left = x(point.day) + offset - barWidth * .45f
        val top = y(point.value)
        val height = (y(scale.lower) - top).coerceAtLeast(1.dp.toPx())
        return RoundRect(left, top, left + barWidth * .9f, top + height, corner)
    }

    /** [marker] is where the guide stands, as a part of the width. */
    fun DrawScope.draw(marker: Float) {
        listOf(scale.lower, scale.middle, scale.upper).forEach { value ->
            drawLine(colors.outlineVariant, Offset(0f, y(value)), Offset(size.width, y(value)), 1.dp.toPx())
        }
        // The bars are translucent, so the guide and a flat average are left out where they stand.
        clipPath(covered(), ClipOp.Difference) {
            if (selected != null && view.readable) guide(size.width * marker)
            flatAverages()
        }
        var index = 0
        if (!view.onlyAverage) shown.forEach { track ->
            if (track.bars) bars(track, barOffset(index++)) else line(track)
        }
        if (goals != null) goalSteps(goals)
        movingAverages()
    }

    private fun DrawScope.covered() =
        Path().apply {
            if (!view.onlyAverage) shown.filter { it.bars }.forEachIndexed { index, track ->
                track.values.filterNot { it.markerOnly && shown.size > 1 }
                    .forEach { addRoundRect(barAt(it, barOffset(index))) }
            }
        }

    private fun DrawScope.guide(position: Float) =
        drawLine(
            colors.onSurfaceVariant.copy(alpha = .45f),
            Offset(position, inset),
            Offset(position, size.height - inset),
            1.dp.toPx(),
        )

    private fun DrawScope.flatAverages() {
        val dashes = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 3.dp.toPx()))
        view.averaged.forEach { track ->
            track.average!!.flat?.let {
                drawLine(averageColors.getValue(track.name), Offset(0f, y(it)), Offset(size.width, y(it)),
                    1.25.dp.toPx(), pathEffect = dashes)
            }
        }
    }

    private fun DrawScope.bars(track: ChartTrack, offset: Float) {
        val flat = track.average?.flat?.takeIf { track in view.averaged }
        track.values.sortedBy { it.day }.forEach { point ->
            // Beside a flat average, brightness tells which days reached it.
            val alpha = when {
                flat != null && track.tint == null -> if (point.value >= flat) .78f else .4f
                point.day == selected -> 1f
                else -> .78f
            }
            val color = (track.tint?.invoke(point) ?: track.color).copy(alpha = alpha)
            if (point.markerOnly && shown.size > 1) {
                drawCircle(color, 3.dp.toPx(), at(point))
            } else {
                val bar = barAt(point, offset)
                val topLeft = Offset(bar.left, bar.top)
                val area = Size(bar.width, bar.height)
                drawRoundRect(color, topLeft, area, corner)
                if (flat != null && point.day == selected)
                    drawRoundRect(colors.onSurface, topLeft, area, corner, style = Stroke(1.5.dp.toPx()))
            }
        }
    }

    private fun DrawScope.line(track: ChartTrack) {
        val values = track.values.sortedBy { it.day }
        values.zipWithNext().forEach { (a, b) ->
            drawLine(track.color.copy(alpha = .7f), at(a), at(b), 1.5.dp.toPx())
        }
        values.forEach { point ->
            drawCircle(track.color, if (point.day == selected) 4.dp.toPx() else 2.4.dp.toPx(), at(point))
        }
    }

    private fun DrawScope.goalSteps(goals: List<Double?>) {
        val dashes = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))
        var from = 0
        goals.forEachIndexed { i, goal ->
            if (goal == goals.getOrNull(i + 1) && i < goals.lastIndex) return@forEachIndexed
            // A goal of a single day is a mark on its bar. Joining them up would only be a tangle.
            val single = from == i && goals.size > 1
            val gap = if (single) step * .07f else 0f
            if (goal != null) {
                val left = Offset(step * from + gap, y(goal))
                val right = Offset(step * (i + 1) - gap, y(goal))
                // A thin edge in the color of the card keeps it clear on bars of any color.
                drawLine(colors.surface, left, right, 3.5.dp.toPx())
                drawLine(colors.goalLine(), left, right, 1.5.dp.toPx(), pathEffect = if (single) null else dashes)
            }
            from = i + 1
        }
    }

    private fun DrawScope.movingAverages() =
        view.averaged.forEach { track ->
            val color = averageColors.getValue(track.name)
            val line = track.average!!.line
            // The card's color around the line keeps it clear of the readings beneath.
            for ((paint, width) in listOf(colors.surface.copy(alpha = .7f) to 3.5.dp, color to 1.75.dp))
                line.zipWithNext().forEach { (a, b) ->
                    drawLine(paint, linePoint(a), linePoint(b), width.toPx(), StrokeCap.Round)
                }
            line.singleOrNull()?.let { drawCircle(color, 2.4.dp.toPx(), linePoint(it)) }
            if (view.onLine) line.firstOrNull { it.day == selected }?.let { drawCircle(color, 3.dp.toPx(), linePoint(it)) }
        }
}

/**
 * A card with readings over time. A finger on the graph or the arrows pick a day, whose values stand above it. The names
 * in [switches] turn a track or the average off.
 */
@Composable
internal fun ReportChart(
    title: String,
    start: LocalDate,
    end: LocalDate,
    tracks: List<ChartTrack>,
    label: (Double) -> String,
    empty: String,
    target: ((LocalDate) -> Double?)? = null,
    scaleFromZero: Boolean = true,
    monthLabels: Boolean = false,
    monthlyValues: Boolean = false,
    overlayBars: Boolean = false,
    subtitle: String? = null,
    switches: ChartSwitches,
    loading: Boolean = false,
) {
    val view = ChartView(tracks, switches.off(title), overlayBars)
    val days = view.days
    var selected by remember(start, end, title, days) { mutableStateOf(days.lastOrNull()) }
    val byMonth = monthlyValues && !view.onLine
    val format = remember(byMonth) { DateTimeFormatter.ofPattern(if (byMonth) "MMM yyyy" else "EEE, MMM d") }
    val slots = ChartSlots(start, end, monthlyValues)
    val goals = target?.let { slots.goals(it) }
    Panel {
        val index = days.indexOf(selected)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { Heading(title) }
            if (view.readable && index >= 0) {
                // The arrows are taller than the title, but leave the card's space above it as it is.
                StepIcon(false, "Previous reading", index > 0, edge = null, height = 10.dp) {
                    selected = days[index - 1]
                }
                StepIcon(true, "Next reading", index < days.lastIndex, height = 10.dp) {
                    selected = days[index + 1]
                }
            }
        }
        if (tracks.all { it.values.isEmpty() }) {
            Hint(empty)
            return@Panel
        }
        subtitle?.let { Hint(it) }
        if (loading) Hint("Loading earlier readings…")
        ChartSwitchRow(title, tracks, view.averages.firstOrNull()?.color, view.on, switches)
        if (days.isEmpty()) {
            Hint("No " + view.shown.joinToString(" or ") { it.name.lowercase() } + " readings for these dates.")
            return@Panel
        }
        val day = selected?.takeIf { view.readable }
        val points = view.readings(day)
        // What is special about the day stands beside its date, away from the sources below the graph.
        val dayName = day?.let { listOf(it.format(format)) + points.mapNotNull { (_, point) -> point.note }.distinct() }
            ?.joinToString(" · ")
        ChartReadings(view, points, day, dayName, byMonth, label)
        val haptics = LocalHapticFeedback.current
        fun place(date: LocalDate): Float = if (view.onLine) slots.exact(date) else slots.middle(date)
        ChartGraph(
            view, slots, ChartScale.of(view.values(goals), scaleFromZero), goals, selected,
            selected?.let { place(it) / slots.count } ?: 0f,
            title + " graph, " + days.size + if (byMonth) " recorded months" else " recorded days",
            label,
            pick = { fraction ->
                val nearest = if (!view.readable) selected
                    else days.minByOrNull { kotlin.math.abs(place(it) - fraction * slots.count) }
                if (nearest != selected) {
                    selected = nearest
                    haptics.performHapticFeedback(
                        if (days.size > 31) HapticFeedbackType.SegmentFrequentTick else HapticFeedbackType.SegmentTick
                    )
                }
            },
        ) {
            if (monthLabels) MonthNames(start, end, slots, monthlyValues)
            else {
                val edge = remember { DateTimeFormatter.ofPattern("MMM d") }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(start.format(edge), style = MaterialTheme.typography.labelSmall)
                    if (end != start) Text(end.format(edge), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        if (goals != null) {
            val own = goals.filterNotNull().distinct().singleOrNull() ?: day?.let { goals.getOrNull(slots.of(it).toInt()) }
            GoalKey(if (own == null) "Goal" else "Goal " + label(own), MaterialTheme.colorScheme.goalLine())
        }
        chartSources(points.map { (track, point) -> track.name to point.source })?.let { Hint(it) }
    }
}

/** The values of the picked day and the averages, and below them the average of the whole period. */
@Composable
private fun ChartReadings(
    view: ChartView,
    points: List<Pair<ChartTrack, ChartValue>>,
    day: LocalDate?,
    dayName: String?,
    byMonth: Boolean,
    label: (Double) -> String,
) {
    if (dayName != null && (view.compare || view.onLine)) Text(dayName, style = MaterialTheme.typography.labelLarge)
    ChartFigures(
        points.map { (track, point) ->
            ChartFigure(if (view.compare) track.name else dayName.orEmpty(), label(point.value),
                track.tint?.invoke(point) ?: track.color)
        } + view.averaged.map { track ->
            val average = track.average!!
            val color = averageTint(track.color)
            // A month's bar has no single 7-day average, so it stands beside the mean of the period.
            if (average.line.isEmpty() || byMonth)
                ChartFigure(view.averageName(track, "Average"), label(average.mean), color, line = true)
            else ChartFigure(
                view.averageName(track, "7-day average"),
                average.near(day)?.let { label(it.value) } ?: "—",
                color,
                line = true,
            )
        }
    )
    view.averaged.singleOrNull { it.summary != null }?.let { track ->
        val summary = track.summary!!
        val period = if (track.average!!.line.isEmpty() || byMonth) null
            else "Period average " + label(summary.average)
        PeriodSummary(period, summary.change)
    }
}

/**
 * The graph with its scale on the left and [dates] below it. [place] is where the guide stands, and [pick] gets where the
 * finger is, both as a part of the width.
 */
@Composable
private fun ChartGraph(
    view: ChartView,
    slots: ChartSlots,
    scale: ChartScale,
    goals: List<Double?>?,
    selected: LocalDate?,
    place: Float,
    description: String,
    label: (Double) -> String,
    pick: (Float) -> Unit,
    dates: @Composable () -> Unit,
) {
    val latest by rememberUpdatedState(pick)
    // The guide line glides between readings while the finger moves.
    val marker = animateFloatAsState(
        place,
        if (LocalMotion.current.value == Motion.SUBTLE) tween(90, easing = LinearOutSlowInEasing) else snap(),
        label = "chart marker",
    )
    val painter = ChartPainter(view, slots, scale, goals, selected, MaterialTheme.colorScheme)
    Row(Modifier.fillMaxWidth()) {
        Column(
            Modifier.height(150.dp).widthIn(min = 41.dp).padding(end = 7.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(label(scale.upper), style = MaterialTheme.typography.labelSmall)
            Text(label(scale.middle), style = MaterialTheme.typography.labelSmall)
            Text(label(scale.lower), style = MaterialTheme.typography.labelSmall)
        }
        Column(Modifier.weight(1f)) {
            Box(Modifier.fillMaxWidth()) {
                Canvas(
                    Modifier.fillMaxWidth()
                        .height(150.dp)
                        .semantics { contentDescription = description }
                        .pointerInput(Unit) { detectTapGestures { latest(it.x / size.width) } }
                        .pointerInput(Unit) {
                            detectHorizontalDragGestures(
                                onDragStart = { latest(it.x / size.width) },
                            ) { change, _ ->
                                change.consume()
                                latest(change.position.x / size.width)
                            }
                        }
                ) {
                    with(painter) { draw(marker.value) }
                }
            }
            dates()
        }
    }
}

/** The names of the months, each below its own bars. */
@Composable
private fun MonthNames(start: LocalDate, end: LocalDate, slots: ChartSlots, monthlyValues: Boolean) {
    // A year has room for one letter under every month.
    val letters = slots.monthCount > 6
    val month = DateTimeFormatter.ofPattern(if (letters) "MMMMM" else "MMM")
    val fullMonth = DateTimeFormatter.ofPattern("MMMM yyyy")
    val spans = monthSpans(start, end)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val dayWidth = maxWidth.value / slots.count
        val labelWidth = (if (letters) 10 else 24) * LocalDensity.current.fontScale
        Row(Modifier.fillMaxWidth()) {
            spans.forEachIndexed { index, (date, length) ->
                // Daily charts can start or stop partway through a month.
                val weight = if (monthlyValues) 1f else length.toFloat()
                val edge = !monthlyValues && spans.size > 1
                val shift = when {
                    edge && index == 0 ->
                        monthLabelShift(length, spans[1].second, dayWidth, labelWidth)?.let { -it }
                    edge && index == spans.lastIndex ->
                        monthLabelShift(length, spans[index - 1].second, dayWidth, labelWidth)
                    else -> 0f
                }
                Text(
                    if (shift != null) date.format(month) else "",
                    Modifier.weight(weight).offset(x = (shift ?: 0f).dp)
                        .wrapContentWidth(unbounded = true)
                        .semantics { contentDescription = date.format(fullMonth) },
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
    }
}
