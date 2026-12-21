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
    // Days not marked complete are drawn lighter; they stay out of the averages.
    val faded: Boolean = false,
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
    note: String? = null,
) {
    val days = tracks.flatMap { it.values }.map { it.day }.distinct().sorted()
    var selected by remember(start, end, title, days) { mutableStateOf(days.lastOrNull()) }
    val format = remember { DateTimeFormatter.ofPattern("MMM d") }
    val minMax = tracks.flatMap { it.values }.map { it.value } + listOfNotNull(target)
    Panel {
        Heading(title)
        if (days.isEmpty()) {
            Hint(empty)
            return@Panel
        }
        val high = minMax.maxOrNull() ?: 0.0
        val low = minMax.minOrNull() ?: 0.0
        val lower = if (scaleFromZero) 0.0 else floor((low - 0.15).coerceAtLeast(0.0) * 2) / 2
        val upper =
            if (scaleFromZero) high.coerceAtLeast(1.0) * 1.08
            else maxOf(lower + 0.5, ceil((high + 0.15) * 2) / 2)
        val slots = (ChronoUnit.DAYS.between(start, end) + 1).toInt()
        val axis = MaterialTheme.colorScheme.outlineVariant
        val focus = MaterialTheme.colorScheme.onSurfaceVariant
        val targetColor = MaterialTheme.colorScheme.onSurfaceVariant
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(
                Modifier.height(150.dp).widthIn(min = 41.dp).padding(end = 7.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(label(upper), style = MaterialTheme.typography.labelSmall)
                Text(label((upper + lower) / 2), style = MaterialTheme.typography.labelSmall)
                Text(label(lower), style = MaterialTheme.typography.labelSmall)
            }
            Canvas(
                Modifier.weight(1f)
                    .height(150.dp)
                    .semantics {
                        contentDescription = title + " graph, " + days.size + " recorded days"
                    }
                    .pointerInput(start, end, days) {
                        detectTapGestures { point ->
                            val tapped =
                                ((point.x / size.width) * slots).toInt().coerceIn(0, slots - 1)
                            val requested = start.plusDays(tapped.toLong())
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
                fun x(day: LocalDate) = step * (ChronoUnit.DAYS.between(start, day) + 0.5f)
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
                val barCount = tracks.count { it.bars }.coerceAtLeast(1)
                val barWidth = (step * .72f / barCount).coerceAtMost(28.dp.toPx())
                var barIndex = 0
                tracks.forEach { track ->
                    val values = track.values.sortedBy { it.day }
                    if (track.bars) {
                        val offset = (barIndex - (barCount - 1) / 2f) * barWidth
                        values.forEach { point ->
                            val base = y(lower)
                            val top = y(point.value)
                            drawRoundRect(
                                track.color.copy(
                                    alpha =
                                        (if (point.day == selected) 1f else .68f) *
                                            (if (point.faded) .45f else 1f)
                                ),
                                Offset(x(point.day) + offset - barWidth * .45f, top),
                                Size(barWidth * .9f, (base - top).coerceAtLeast(1.dp.toPx())),
                                CornerRadius(2.dp.toPx()),
                            )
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
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 41.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(start.format(format), style = MaterialTheme.typography.labelSmall)
            if (end != start) Text(end.format(format), style = MaterialTheme.typography.labelSmall)
        }
        if (target != null) Hint(targetName + " · " + label(target))
        if (note != null) Hint(note)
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
