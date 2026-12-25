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

/** A dashed line that the readings are compared with, such as a goal that is different every day. */
internal data class ChartGuide(val name: String, val values: List<ChartValue>)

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

/** The chart's dashed goal line, named below the graph. */
@Composable
private fun GoalKey(text: String, color: Color) =
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(18.dp, 2.dp)) {
            drawLine(color, Offset(0f, center.y), Offset(size.width, center.y), 1.5.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())))
        }
        Hint(text)
    }

/** A card of its own, or part of the one it opened in. */
@Composable
private fun Framed(card: Boolean, body: @Composable ColumnScope.() -> Unit) =
    if (card) Panel(body = body) else Column(verticalArrangement = Arrangement.spacedBy(9.dp), content = body)

@Composable
internal fun ReportChart(
    title: String,
    start: LocalDate,
    end: LocalDate,
    tracks: List<ChartTrack>,
    label: (Double) -> String,
    empty: String,
    target: ((LocalDate) -> Double?)? = null,
    reference: ChartGuide? = null,
    scaleFromZero: Boolean = true,
    monthLabels: Boolean = false,
    monthlyValues: Boolean = false,
    overlayBars: Boolean = false,
    subtitle: String? = null,
    switches: ChartSwitches,
    loading: Boolean = false,
    card: Boolean = true,
    choices: (@Composable () -> Unit)? = null,
) {
    val off = switches.off(title)
    val chosen = tracks.filter { it.name !in off }
    val averageOn = AVERAGE !in off && tracks.any { it.average != null }
    val onlyAverage = averageOn && chosen.isEmpty()
    // Without an average, as in Day, the readings always show.
    val visible = chosen.ifEmpty { tracks }
    // Bars that overlap have room for one average, the first one's.
    val averages = visible.filter { it.average != null }.let { if (overlayBars) it.take(1) else it }
    val averaged = if (averageOn) averages else emptyList()
    val shown = if (onlyAverage) averages else visible
    // Without the daily readings, a finger can still follow a line of moving averages.
    val onLine = onlyAverage && averaged.any { it.average!!.line.isNotEmpty() }
    val days = shown.flatMap { if (onLine) it.average?.line.orEmpty() else it.values }
        .map { it.day }.distinct().sorted()
    var selected by remember(start, end, title, days) { mutableStateOf(days.lastOrNull()) }
    val byMonth = monthlyValues && !onLine
    val format = remember(byMonth) { DateTimeFormatter.ofPattern(if (byMonth) "MMM yyyy" else "EEE, MMM d") }
    val edgeFormat = remember { DateTimeFormatter.ofPattern("MMM d") }
    val monthCount = ChronoUnit.MONTHS.between(start.withDayOfMonth(1), end.withDayOfMonth(1)).toInt() + 1
    fun slot(date: LocalDate): Long = if (monthlyValues) ChronoUnit.MONTHS.between(start, date)
        else ChronoUnit.DAYS.between(start, date)
    // A moving average keeps its own day inside a month's slot.
    fun linePlace(date: LocalDate): Float = slot(date) +
        if (monthlyValues) (date.dayOfMonth - .5f) / date.lengthOfMonth() else .5f
    fun place(date: LocalDate): Float = if (onLine) linePlace(date) else slot(date) + .5f
    val compare = shown.size > 1
    fun averageName(track: ChartTrack, name: String): String =
        if (compare) track.name + " " + name.replaceFirstChar { it.lowercase() } else name
    val slots = if (monthlyValues) monthCount else (ChronoUnit.DAYS.between(start, end) + 1).toInt()
    // The goal of every day, or of every month. Days from before there was one have none.
    val goals = target?.let { goal ->
        List(slots) { goal(if (monthlyValues) start.plusMonths(it.toLong()) else start.plusDays(it.toLong())) }
    }?.takeIf { it.any { goal -> goal != null } }
    // All views share one scale, so the average stays at the same height when the view changes.
    val minMax = shown.flatMap { it.values }.map { it.value } + goals.orEmpty().filterNotNull() +
        reference?.values.orEmpty().map { it.value } +
        shown.mapNotNull { it.average }.flatMap { average -> average.line.map { it.value } + listOfNotNull(average.flat) }
    val readable = !onlyAverage || onLine
    Framed(card) {
        val index = days.indexOf(selected)
        val steps = @Composable {
            if (readable && index >= 0) {
                // The arrows are taller than the title, but leave the card's space above it as it is.
                StepIcon(false, "Previous reading", index > 0, edge = null, height = 10.dp) {
                    selected = days[index - 1]
                }
                StepIcon(true, "Next reading", index < days.lastIndex, height = 10.dp) {
                    selected = days[index + 1]
                }
            }
        }
        if (card)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { Heading(title) }
                steps()
            }
        choices?.invoke()
        if (tracks.all { it.values.isEmpty() }) {
            Hint(empty)
            return@Framed
        }
        subtitle?.let { Hint(it) }
        if (loading) Hint("Loading earlier readings…")
        ChartSwitchRow(title, tracks, averages.firstOrNull()?.color,
            (if (onlyAverage) emptyList<String>() else visible.map { it.name }) + listOfNotNull(AVERAGE.takeIf { averageOn }),
            switches)
        if (days.isEmpty()) {
            Hint("No " + shown.joinToString(" or ") { it.name.lowercase() } + " readings for these dates.")
            return@Framed
        }
        val day = selected?.takeIf { readable }
        val points = if (onlyAverage || day == null) emptyList()
            else shown.mapNotNull { track -> track.values.firstOrNull { it.day == day }?.let { track to it } }
        // What is special about the day stands beside its date, away from the sources below the graph.
        val beside = if (onlyAverage) null else reference?.values?.firstOrNull { it.day == day }
        val dayName = day?.let { listOf(it.format(format)) + points.mapNotNull { (_, point) -> point.note }.distinct() }
            ?.joinToString(" · ")
        if (dayName != null && (compare || onLine)) Text(dayName, style = MaterialTheme.typography.labelLarge)
        val figures =
            points.map { (track, point) ->
                ChartFigure(if (compare) track.name else dayName.orEmpty(), label(point.value),
                    track.tint?.invoke(point) ?: track.color)
            } + listOfNotNull(
                beside?.let { ChartFigure(reference!!.name, label(it.value), MaterialTheme.colorScheme.goalLine(), line = true) }
            ) + averaged.map { track ->
                val average = track.average!!
                val color = averageTint(track.color)
                // A month's bar has no single 7-day average, so it stands beside the mean of the period.
                if (average.line.isEmpty() || byMonth)
                    ChartFigure(averageName(track, "Average"), label(average.mean), color, line = true)
                else ChartFigure(
                    averageName(track, "7-day average"),
                    average.near(day)?.let { label(it.value) } ?: "—",
                    color,
                    line = true,
                )
            }
        if (card) ChartFigures(figures)
        else
            Row {
                Box(Modifier.weight(1f)) { ChartFigures(figures) }
                steps()
            }
        // Without a card of its own, the line above has said it.
        if (card) averaged.singleOrNull { it.summary != null }?.let { track ->
            val summary = track.summary!!
            val period = if (track.average!!.line.isEmpty() || byMonth) null
                else "Period average " + label(summary.average)
            PeriodSummary(period, summary.change)
        }
        val high = minMax.maxOrNull() ?: 0.0
        val low = minMax.minOrNull() ?: 0.0
        val lower = if (scaleFromZero) 0.0 else floor((low - 0.15).coerceAtLeast(0.0) * 2) / 2
        val upper =
            if (scaleFromZero) high.coerceAtLeast(1.0) * 1.08
            else maxOf(lower + 0.5, ceil((high + 0.15) * 2) / 2)
        val axis = MaterialTheme.colorScheme.outlineVariant
        val guide = MaterialTheme.colorScheme.onSurfaceVariant
        val targetColor = MaterialTheme.colorScheme.goalLine()
        val card = MaterialTheme.colorScheme.surface
        val ink = MaterialTheme.colorScheme.onSurface
        val averageColors = averaged.associate { it.name to averageTint(it.color) }
        val haptics = LocalHapticFeedback.current
        val pick by rememberUpdatedState { fraction: Float ->
            val nearest = if (!readable) selected
                else days.minByOrNull { kotlin.math.abs(place(it) - fraction * slots) }
            if (nearest != selected) {
                selected = nearest
                haptics.performHapticFeedback(
                    if (days.size > 31) HapticFeedbackType.SegmentFrequentTick else HapticFeedbackType.SegmentTick
                )
            }
        }
        // The guide line glides between readings while the finger moves.
        val marker = animateFloatAsState(
            selected?.let { place(it) / slots } ?: 0f,
            if (LocalMotion.current.value == Motion.SUBTLE) tween(90, easing = LinearOutSlowInEasing) else snap(),
            label = "chart marker",
        )
        Row(Modifier.fillMaxWidth()) {
            Column(
                Modifier.height(150.dp).widthIn(min = 41.dp).padding(end = 7.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(label(upper), style = MaterialTheme.typography.labelSmall)
                Text(label((upper + lower) / 2), style = MaterialTheme.typography.labelSmall)
                Text(label(lower), style = MaterialTheme.typography.labelSmall)
            }
            Column(Modifier.weight(1f)) {
                Box(Modifier.fillMaxWidth()) {
                    Canvas(
                        Modifier.fillMaxWidth()
                            .height(150.dp)
                            .semantics {
                                contentDescription = title + " graph, " + days.size + if (byMonth) " recorded months" else " recorded days"
                            }
                            .pointerInput(Unit) { detectTapGestures { pick(it.x / size.width) } }
                            .pointerInput(Unit) {
                                detectHorizontalDragGestures(
                                    onDragStart = { pick(it.x / size.width) },
                                ) { change, _ ->
                                    change.consume()
                                    pick(change.position.x / size.width)
                                }
                            }
                    ) {
                        val step = size.width / slots
                        val inset = 5.dp.toPx()
                        val drawHeight = size.height - inset * 2
                        fun x(day: LocalDate) = step * (slot(day) + 0.5f)
                        fun y(value: Double) =
                            inset + (1 - (value - lower) / (upper - lower)).toFloat() * drawHeight
                        listOf(lower, (upper + lower) / 2, upper).forEach { value ->
                            drawLine(axis, Offset(0f, y(value)), Offset(size.width, y(value)), 1.dp.toPx())
                        }
                        reference?.values.orEmpty().let { line ->
                            val path = Path()
                            line.forEachIndexed { i, point ->
                                if (i == 0) path.moveTo(x(point.day), y(point.value)) else path.lineTo(x(point.day), y(point.value))
                            }
                            drawPath(
                                path,
                                targetColor,
                                style = Stroke(
                                    1.5.dp.toPx(),
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())),
                                ),
                            )
                        }
                        val barCount = if (overlayBars) 1 else shown.count { it.bars }.coerceAtLeast(1)
                        val barWidth = (step * .72f / barCount).coerceAtMost(28.dp.toPx())
                        val corner = CornerRadius(2.dp.toPx())
                        fun barAt(point: ChartValue, offset: Float): RoundRect {
                            val left = x(point.day) + offset - barWidth * .45f
                            val top = y(point.value)
                            val height = (y(lower) - top).coerceAtLeast(1.dp.toPx())
                            return RoundRect(left, top, left + barWidth * .9f, top + height, corner)
                        }
                        fun barOffset(index: Int) =
                            if (overlayBars) 0f else (index - (barCount - 1) / 2f) * barWidth
                        // The bars are translucent, so the guide and a flat average are left out where they stand.
                        val covered = Path().apply {
                            if (!onlyAverage) shown.filter { it.bars }.forEachIndexed { index, track ->
                                track.values.filterNot { it.markerOnly && shown.size > 1 }
                                    .forEach { addRoundRect(barAt(it, barOffset(index))) }
                            }
                        }
                        val dashes = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 3.dp.toPx()))
                        clipPath(covered, ClipOp.Difference) {
                            if (selected != null && readable) {
                                val position = size.width * marker.value
                                drawLine(
                                    guide.copy(alpha = .45f),
                                    Offset(position, inset),
                                    Offset(position, size.height - inset),
                                    1.dp.toPx(),
                                )
                            }
                            averaged.forEach { track ->
                                track.average!!.flat?.let {
                                    drawLine(averageColors.getValue(track.name), Offset(0f, y(it)), Offset(size.width, y(it)),
                                        1.25.dp.toPx(), pathEffect = dashes)
                                }
                            }
                        }
                        var barIndex = 0
                        if (!onlyAverage) shown.forEach { track ->
                            val values = track.values.sortedBy { it.day }
                            if (track.bars) {
                                val offset = barOffset(barIndex)
                                val flat = track.average?.flat?.takeIf { track in averaged }
                                values.forEach { point ->
                                    // Beside a flat average, brightness tells which days reached it.
                                    val alpha = when {
                                        flat != null && track.tint == null -> if (point.value >= flat) .78f else .4f
                                        point.day == selected -> 1f
                                        else -> .78f
                                    }
                                    val color = (track.tint?.invoke(point) ?: track.color).copy(alpha = alpha)
                                    if (point.markerOnly && shown.size > 1) {
                                        drawCircle(color, 3.dp.toPx(), Offset(x(point.day), y(point.value)))
                                    } else {
                                        val bar = barAt(point, offset)
                                        val topLeft = Offset(bar.left, bar.top)
                                        val area = Size(bar.width, bar.height)
                                        drawRoundRect(color, topLeft, area, corner)
                                        if (flat != null && point.day == selected)
                                            drawRoundRect(ink, topLeft, area, corner, style = Stroke(1.5.dp.toPx()))
                                    }
                                }
                                barIndex++
                            } else {
                                values.zipWithNext().forEach { (a, b) ->
                                    drawLine(
                                        track.color.copy(alpha = .7f),
                                        Offset(x(a.day), y(a.value)),
                                        Offset(x(b.day), y(b.value)),
                                        1.5.dp.toPx(),
                                    )
                                }
                                values.forEach { point ->
                                    drawCircle(
                                        track.color,
                                        if (point.day == selected) 4.dp.toPx() else 2.4.dp.toPx(),
                                        Offset(x(point.day), y(point.value)),
                                    )
                                }
                            }
                        }
                        // The goal lies over the bars, so it shows how far each one got.
                        if (goals != null) {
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
                                    drawLine(card, left, right, 3.5.dp.toPx())
                                    drawLine(targetColor, left, right, 1.5.dp.toPx(), pathEffect = if (single) null else dashes)
                                }
                                from = i + 1
                            }
                        }
                        averaged.forEach { track ->
                            val color = averageColors.getValue(track.name)
                            val line = track.average!!.line
                            // The card's color around the line keeps it clear of the readings beneath.
                            for ((paint, width) in listOf(card.copy(alpha = .7f) to 3.5.dp, color to 1.75.dp))
                                line.zipWithNext().forEach { (a, b) ->
                                    drawLine(
                                        paint,
                                        Offset(step * linePlace(a.day), y(a.value)),
                                        Offset(step * linePlace(b.day), y(b.value)),
                                        width.toPx(),
                                        StrokeCap.Round,
                                    )
                                }
                            line.singleOrNull()?.let {
                                drawCircle(color, 2.4.dp.toPx(), Offset(step * linePlace(it.day), y(it.value)))
                            }
                            if (onLine) line.firstOrNull { it.day == selected }?.let {
                                drawCircle(color, 3.dp.toPx(), Offset(step * linePlace(it.day), y(it.value)))
                            }
                        }
                    }
                }
                if (monthLabels) {
                    // A year has room for one letter under every month.
                    val letters = monthCount > 6
                    val month = DateTimeFormatter.ofPattern(if (letters) "MMMMM" else "MMM")
                    val fullMonth = DateTimeFormatter.ofPattern("MMMM yyyy")
                    val spans = monthSpans(start, end)
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val dayWidth = maxWidth.value / slots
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
                } else {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(start.format(edgeFormat), style = MaterialTheme.typography.labelSmall)
                        if (end != start) Text(end.format(edgeFormat), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
        if (goals != null) {
            val own = goals.filterNotNull().distinct().singleOrNull()
                ?: day?.let { goals.getOrNull((if (monthlyValues) ChronoUnit.MONTHS.between(start, it) else ChronoUnit.DAYS.between(start, it)).toInt()) }
            GoalKey(if (own == null) "Goal" else "Goal " + label(own), targetColor)
        }
        if (reference != null) GoalKey(reference.name, targetColor)
        chartSources(points.map { (track, point) -> track.name to point.source })?.let { Hint(it) }
    }
}
