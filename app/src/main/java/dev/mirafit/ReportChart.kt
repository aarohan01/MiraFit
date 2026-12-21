package dev.mirafit

import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

internal data class ChartValue(
    val day: LocalDate,
    val value: Double,
    val detail: String? = null,
    val markerOnly: Boolean = false,
)

internal data class ChartTrack(
    val name: String,
    val values: List<ChartValue>,
    val color: Color,
    val bars: Boolean = false,
)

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

/** The first name shows the whole chart. Each other name shows only its own track. */
@Composable
private fun ChartChoice(tracks: List<ChartTrack>, focus: String?, choose: (String?) -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        tracks.forEachIndexed { index, track ->
            val name = if (index == 0) null else track.name
            val chosen = focus == name
            Row(
                Modifier.clip(ControlShape)
                    .background(if (chosen) track.color.copy(alpha = .18f) else Color.Transparent)
                    .border(1.dp, if (chosen) track.color else muted.copy(alpha = .3f), ControlShape)
                    .selectable(chosen, role = Role.RadioButton) { choose(name) }
                    .heightIn(min = 44.dp).padding(horizontal = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(10.dp).background(track.color, CircleShape))
                Text(track.name, color = if (chosen) track.color else muted,
                    style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

/** Date and values above the finger while it moves along a chart. */
@Composable
private fun ChartBubble(text: AnnotatedString, center: () -> Float) {
    Surface(
        Modifier
            .layout { measurable, constraints ->
                val bubble = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                layout(constraints.maxWidth, 0) {
                    val x = (constraints.maxWidth * center() - bubble.width / 2f).roundToInt()
                    bubble.place(
                        x.coerceIn(0, (constraints.maxWidth - bubble.width).coerceAtLeast(0)),
                        -bubble.height - 4.dp.roundToPx(),
                    )
                }
            }
            .clearAndSetSemantics { testTag = "Chart bubble" },
        shape = ControlShape,
        color = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shadowElevation = 4.dp,
    ) {
        Text(text, Modifier.padding(horizontal = 10.dp, vertical = 5.dp), style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
internal fun ReportChart(
    title: String,
    start: LocalDate,
    end: LocalDate,
    tracks: List<ChartTrack>,
    label: (Double) -> String,
    empty: String,
    target: Double? = null,
    targetName: String = "Current goal",
    scaleFromZero: Boolean = true,
    monthLabels: Boolean = false,
    monthlyValues: Boolean = false,
    overlayBars: Boolean = false,
    subtitle: String? = null,
    focus: String? = null,
    onFocus: ((String?) -> Unit)? = null,
) {
    val shown = if (focus == null) tracks else tracks.filter { it.name == focus }
    val days = shown.flatMap { it.values }.map { it.day }.distinct().sorted()
    var selected by remember(start, end, title, days) { mutableStateOf(days.lastOrNull()) }
    val format = remember(monthlyValues) { DateTimeFormatter.ofPattern(if (monthlyValues) "MMM yyyy" else "MMM d") }
    val monthCount = ChronoUnit.MONTHS.between(start.withDayOfMonth(1), end.withDayOfMonth(1)).toInt() + 1
    fun slot(date: LocalDate): Long = if (monthlyValues) ChronoUnit.MONTHS.between(start, date)
        else ChronoUnit.DAYS.between(start, date)
    val minMax = shown.flatMap { it.values }.map { it.value } + listOfNotNull(target)
    Panel {
        Heading(title)
        subtitle?.let { Hint(it) }
        if (tracks.all { it.values.isEmpty() }) {
            Hint(empty)
            return@Panel
        }
        if (onFocus != null) {
            ChartChoice(tracks, focus, onFocus)
        } else if (tracks.size > 1) {
            Text(buildAnnotatedString {
                tracks.forEachIndexed { index, track ->
                    if (index > 0) append("   ·   ")
                    withStyle(SpanStyle(color = track.color)) { append(track.name) }
                }
            }, style = MaterialTheme.typography.labelMedium)
        }
        if (days.isEmpty()) {
            Hint("No " + shown.joinToString(" or ") { it.name.lowercase() } + " readings for these dates.")
            return@Panel
        }
        val high = minMax.maxOrNull() ?: 0.0
        val low = minMax.minOrNull() ?: 0.0
        val lower = if (scaleFromZero) 0.0 else floor((low - 0.15).coerceAtLeast(0.0) * 2) / 2
        val upper =
            if (scaleFromZero) high.coerceAtLeast(1.0) * 1.08
            else maxOf(lower + 0.5, ceil((high + 0.15) * 2) / 2)
        val slots = if (monthlyValues) monthCount else (ChronoUnit.DAYS.between(start, end) + 1).toInt()
        val axis = MaterialTheme.colorScheme.outlineVariant
        val guide = MaterialTheme.colorScheme.onSurfaceVariant
        val targetColor = MaterialTheme.colorScheme.tertiary
        val haptics = LocalHapticFeedback.current
        var touching by remember { mutableStateOf(false) }
        val pick by rememberUpdatedState { fraction: Float ->
            val touched = (fraction * slots).toInt().coerceIn(0, slots - 1).toLong()
            val requested = if (monthlyValues) start.plusMonths(touched) else start.plusDays(touched)
            val nearest = days.minByOrNull { kotlin.math.abs(ChronoUnit.DAYS.between(requested, it)) }
            if (nearest != selected) {
                selected = nearest
                haptics.performHapticFeedback(
                    if (days.size > 31) HapticFeedbackType.SegmentFrequentTick else HapticFeedbackType.SegmentTick
                )
            }
        }
        // The guide line glides between readings while the finger moves.
        val marker = animateFloatAsState(
            selected?.let { (slot(it) + .5f) / slots } ?: 0f,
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
                                contentDescription = title + " graph, " + days.size + if (monthlyValues) " recorded months" else " recorded days"
                            }
                            .pointerInput(Unit) { detectTapGestures { pick(it.x / size.width) } }
                            .pointerInput(Unit) {
                                detectHorizontalDragGestures(
                                    onDragStart = {
                                        touching = true
                                        pick(it.x / size.width)
                                    },
                                    onDragEnd = { touching = false },
                                    onDragCancel = { touching = false },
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
                        target?.let { value ->
                            drawLine(
                                targetColor,
                                Offset(0f, y(value)),
                                Offset(size.width, y(value)),
                                1.5.dp.toPx(),
                                pathEffect =
                                    androidx.compose.ui.graphics.PathEffect.dashPathEffect(
                                        floatArrayOf(5.dp.toPx(), 4.dp.toPx())
                                    ),
                            )
                        }
                        if (selected != null) {
                            val position = size.width * marker.value
                            drawLine(
                                guide.copy(alpha = .45f),
                                Offset(position, inset),
                                Offset(position, size.height - inset),
                                1.dp.toPx(),
                            )
                        }
                        val barCount = if (overlayBars) 1 else shown.count { it.bars }.coerceAtLeast(1)
                        val barWidth = (step * .72f / barCount).coerceAtMost(28.dp.toPx())
                        var barIndex = 0
                        shown.forEach { track ->
                            val values = track.values.sortedBy { it.day }
                            if (track.bars) {
                                val offset = if (overlayBars) 0f else (barIndex - (barCount - 1) / 2f) * barWidth
                                values.forEach { point ->
                                    val base = y(lower)
                                    val top = y(point.value)
                                    val color = track.color.copy(alpha = if (point.day == selected) 1f else .78f)
                                    if (point.markerOnly && shown.size > 1) {
                                        drawCircle(color, 3.dp.toPx(), Offset(x(point.day), top))
                                    } else {
                                        drawRoundRect(
                                            color,
                                            Offset(x(point.day) + offset - barWidth * .45f, top),
                                            Size(barWidth * .9f, (base - top).coerceAtLeast(1.dp.toPx())),
                                            CornerRadius(2.dp.toPx()),
                                        )
                                    }
                                }
                                barIndex++
                            } else {
                                values.zipWithNext().forEach { (a, b) ->
                                    drawLine(
                                        track.color,
                                        Offset(x(a.day), y(a.value)),
                                        Offset(x(b.day), y(b.value)),
                                        2.dp.toPx(),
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
                    }
                    if (touching) selected?.let { day ->
                        ChartBubble(
                            buildAnnotatedString {
                                append(day.format(format))
                                append("\n")
                                shown.mapNotNull { track ->
                                    track.values.firstOrNull { it.day == day }?.let { track to it }
                                }.forEachIndexed { index, (track, point) ->
                                    if (index > 0) append("  ·  ")
                                    withStyle(SpanStyle(color = track.color)) {
                                        append(track.name + " " + label(point.value))
                                    }
                                }
                            },
                        ) { marker.value }
                    }
                }
                if (monthLabels) {
                    val month = DateTimeFormatter.ofPattern("MMM")
                    val spans = monthSpans(start, end)
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val width = maxWidth
                        val labelWidth = 24.dp * LocalDensity.current.fontScale
                        val compactTicks = monthCount > 6 && width / monthCount < labelWidth
                        Row(Modifier.fillMaxWidth()) {
                            spans.forEachIndexed { index, (date, length) ->
                                // Daily charts can start or stop partway through a month.
                                val weight = if (monthlyValues) 1f else length.toFloat()
                                val edge = !monthlyValues && !compactTicks && spans.size > 1
                                val dayWidth = width.value / slots
                                val shift = when {
                                    compactTicks && index % 2 == 0 -> null
                                    edge && index == 0 ->
                                        monthLabelShift(length, spans[1].second, dayWidth, labelWidth.value)?.let { -it }
                                    edge && index == spans.lastIndex ->
                                        monthLabelShift(length, spans[index - 1].second, dayWidth, labelWidth.value)
                                    else -> 0f
                                }
                                Text(
                                    if (shift != null) date.format(month) else "",
                                    Modifier.weight(weight).offset(x = (shift ?: 0f).dp)
                                        .wrapContentWidth(unbounded = true),
                                    textAlign = TextAlign.Center,
                                    maxLines = 1,
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                        }
                    }
                } else {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(start.format(format), style = MaterialTheme.typography.labelSmall)
                        if (end != start) Text(end.format(format), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
        if (target != null) Hint(targetName + " · " + label(target))
        selected?.let { day ->
            val index = days.indexOf(day)
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton({ selected = days[index - 1] }, enabled = index > 0) {
                    Icon(Icons.Default.KeyboardArrowLeft, "Previous reading")
                }
                Column(Modifier.weight(1f)) {
                    Text(day.format(format), style = MaterialTheme.typography.labelLarge)
                    shown.forEach { track ->
                        track.values
                            .firstOrNull { it.day == day }
                            ?.let { point ->
                                Text(
                                    track.name + "  " + label(point.value),
                                    color = track.color,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                point.detail?.let { Hint(it) }
                            }
                    }
                }
                IconButton({ selected = days[index + 1] }, enabled = index < days.lastIndex) {
                    Icon(Icons.Default.KeyboardArrowRight, "Next reading")
                }
            }
        }
    }
}

internal fun chartInteger(value: Double): String =
    java.text.NumberFormat.getIntegerInstance().format(value.roundToInt())
