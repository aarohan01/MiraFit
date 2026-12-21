package dev.mirafit

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
) {
    val days = tracks.flatMap { it.values }.map { it.day }.distinct().sorted()
    var selected by remember(start, end, title, days) { mutableStateOf(days.lastOrNull()) }
    val format = remember(monthlyValues) { DateTimeFormatter.ofPattern(if (monthlyValues) "MMM yyyy" else "MMM d") }
    val monthCount = ChronoUnit.MONTHS.between(start.withDayOfMonth(1), end.withDayOfMonth(1)).toInt() + 1
    fun slot(date: LocalDate): Long = if (monthlyValues) ChronoUnit.MONTHS.between(start, date)
        else ChronoUnit.DAYS.between(start, date)
    val minMax = tracks.flatMap { it.values }.map { it.value } + listOfNotNull(target)
    Panel {
        Heading(title)
        subtitle?.let { Hint(it) }
        if (days.isEmpty()) {
            Hint(empty)
            return@Panel
        }
        if (tracks.size > 1) {
            Text(buildAnnotatedString {
                tracks.forEachIndexed { index, track ->
                    if (index > 0) append("   ·   ")
                    withStyle(SpanStyle(color = track.color)) { append(track.name) }
                }
            }, style = MaterialTheme.typography.labelMedium)
        }
        val high = minMax.maxOrNull() ?: 0.0
        val low = minMax.minOrNull() ?: 0.0
        val lower = if (scaleFromZero) 0.0 else floor((low - 0.15).coerceAtLeast(0.0) * 2) / 2
        val upper =
            if (scaleFromZero) high.coerceAtLeast(1.0) * 1.08
            else maxOf(lower + 0.5, ceil((high + 0.15) * 2) / 2)
        val slots = if (monthlyValues) monthCount else (ChronoUnit.DAYS.between(start, end) + 1).toInt()
        val axis = MaterialTheme.colorScheme.outlineVariant
        val focus = MaterialTheme.colorScheme.onSurfaceVariant
        val targetColor = MaterialTheme.colorScheme.tertiary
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
                Canvas(
                    Modifier.fillMaxWidth()
                        .height(150.dp)
                        .semantics {
                            contentDescription = title + " graph, " + days.size + if (monthlyValues) " recorded months" else " recorded days"
                        }
                        .pointerInput(start, end, days, monthlyValues) {
                            detectTapGestures { point ->
                                val tapped =
                                    ((point.x / size.width) * slots).toInt().coerceIn(0, slots - 1)
                                val requested = if (monthlyValues) start.plusMonths(tapped.toLong()) else start.plusDays(tapped.toLong())
                                selected =
                                    days.minByOrNull {
                                        kotlin.math.abs(ChronoUnit.DAYS.between(requested, it))
                                    }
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
                    selected?.let {
                        val position = x(it)
                        drawLine(
                            focus.copy(alpha = .45f),
                            Offset(position, inset),
                            Offset(position, size.height - inset),
                            1.dp.toPx(),
                        )
                    }
                    val barCount = if (overlayBars) 1 else tracks.count { it.bars }.coerceAtLeast(1)
                    val barWidth = (step * .72f / barCount).coerceAtMost(28.dp.toPx())
                    var barIndex = 0
                    tracks.forEach { track ->
                        val values = track.values.sortedBy { it.day }
                        if (track.bars) {
                            val offset = if (overlayBars) 0f else (barIndex - (barCount - 1) / 2f) * barWidth
                            values.forEach { point ->
                                val base = y(lower)
                                val top = y(point.value)
                                val color = track.color.copy(alpha = if (point.day == selected) 1f else .78f)
                                if (point.markerOnly) {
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
                if (monthLabels) {
                    val month = DateTimeFormatter.ofPattern("MMM")
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val compactTicks = monthCount > 6 &&
                            maxWidth / monthCount < 24.dp * LocalDensity.current.fontScale
                        Row(Modifier.fillMaxWidth()) {
                            repeat(monthCount) { index ->
                                val showLabel = !compactTicks || index % 2 == 1
                                Text(
                                    if (showLabel) start.plusMonths(index.toLong()).format(month) else "",
                                    Modifier.weight(1f).wrapContentWidth(unbounded = true),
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
                    tracks.forEach { track ->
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
