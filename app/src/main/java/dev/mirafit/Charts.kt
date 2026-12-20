package dev.mirafit

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

// One bar or point per day, or per week for long ranges. A null value is a gap.
fun decimal(x: Double) = String.format(Locale.US, "%.1f", x)

data class ChartPoint(val day: LocalDate, val value: Double?, val faded: Boolean = false)

// Long custom ranges are grouped by week, using the average of days that have data.
fun List<ChartPoint>.weekly(): List<ChartPoint> =
    if (size <= 92) this
    else
        chunked(7).map { week ->
            val values = week.mapNotNull { it.value }
            ChartPoint(week.first().day, values.takeIf { it.isNotEmpty() }?.average())
        }

fun trailingAverage(values: Map<LocalDate, Double>, day: LocalDate, days: Long = 7): Double? =
    (0 until days).mapNotNull { values[day.minusDays(it)] }.takeIf { it.isNotEmpty() }?.average()

private fun DrawScope.xLabels(
    days: List<LocalDate>,
    slot: Float,
    bottom: Float,
    start: Float = 0f,
    measure: (String) -> TextLayoutResult,
) {
    val n = days.size
    val weekly = n > 1 && days[1].toEpochDay() - days[0].toEpochDay() >= 7
    val step =
        when {
            n <= 7 -> 1
            n <= 16 -> 2
            weekly -> maxOf(1, n / 5)
            else -> 7
        }
    days.forEachIndexed { i, day ->
        if (i % step != 0) return@forEachIndexed
        val text =
            when {
                n <= 7 && !weekly -> day.format(DateTimeFormatter.ofPattern("EEE"))
                weekly || i == 0 -> day.format(DateTimeFormatter.ofPattern("MMM d"))
                else -> day.dayOfMonth.toString()
            }
        val layout = measure(text)
        val x =
            (start + slot * i + slot / 2 - layout.size.width / 2f)
                .coerceAtMost(size.width - layout.size.width)
                .coerceAtLeast(0f)
        drawText(layout, topLeft = Offset(x, bottom + 4.dp.toPx()))
    }
}

@Composable
fun BarChart(
    points: List<ChartPoint>,
    describe: String,
    target: Double? = null,
    targetLabel: String? = null,
    overlay: List<Double?>? = null,
) {
    val c = MaterialTheme.colorScheme
    val accent = intakeColor(Intake.APPROACHING, bar = true)
    val measurer = rememberTextMeasurer()
    val label = TextStyle(fontSize = 10.sp, color = c.onSurfaceVariant)
    val values = points.mapNotNull { it.value } + listOfNotNull(target) + overlay.orEmpty().filterNotNull()
    val top = (values.maxOrNull()?.takeIf { it > 0 } ?: 1.0) * 1.12
    Canvas(
        Modifier.fillMaxWidth().height(170.dp).semantics { contentDescription = describe }
    ) {
        val labels = 18.dp.toPx()
        val h = size.height - labels
        val slot = size.width / points.size.coerceAtLeast(1)
        val bar = (slot * 0.62f).coerceAtMost(26.dp.toPx())
        fun y(v: Double) = (h - v / top * h).toFloat()
        drawLine(c.outlineVariant, Offset(0f, h), Offset(size.width, h), 1.dp.toPx())
        points.forEachIndexed { i, p ->
            val v = p.value ?: return@forEachIndexed
            if (v <= 0) return@forEachIndexed
            val x = slot * i + (slot - bar) / 2
            drawRoundRect(
                if (p.faded) c.primary.copy(alpha = .35f) else c.primary,
                Offset(x, y(v)),
                Size(bar, h - y(v)),
                CornerRadius(minOf(bar / 2, 3.dp.toPx())),
            )
        }
        overlay?.let { line ->
            val path = Path()
            var drawing = false
            line.forEachIndexed { i, v ->
                if (v == null) {
                    drawing = false
                    return@forEachIndexed
                }
                val pt = Offset(slot * i + slot / 2, y(v))
                if (drawing) path.lineTo(pt.x, pt.y) else path.moveTo(pt.x, pt.y)
                drawing = true
                drawCircle(accent, 3.dp.toPx(), pt)
            }
            drawPath(path, accent, style = Stroke(2.dp.toPx()))
        }
        if (target != null) {
            val ty = y(target)
            drawLine(
                c.onSurfaceVariant,
                Offset(0f, ty),
                Offset(size.width, ty),
                1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)),
            )
            targetLabel?.let {
                val layout = measurer.measure(it, label)
                drawText(
                    layout,
                    topLeft =
                        Offset(
                            size.width - layout.size.width,
                            (ty - layout.size.height - 2.dp.toPx()).coerceAtLeast(0f),
                        ),
                )
            }
        }
        xLabels(points.map { it.day }, slot, h) { measurer.measure(it, label) }
    }
}

@Composable
fun LineChart(points: List<ChartPoint>, trend: List<Double?>, describe: String, unit: String) {
    val c = MaterialTheme.colorScheme
    val measurer = rememberTextMeasurer()
    val label = TextStyle(fontSize = 10.sp, color = c.onSurfaceVariant)
    val all = points.mapNotNull { it.value } + trend.filterNotNull()
    val low = (all.minOrNull() ?: 0.0) - 0.5
    val high = (all.maxOrNull() ?: 1.0) + 0.5
    Canvas(
        Modifier.fillMaxWidth().height(170.dp).semantics { contentDescription = describe }
    ) {
        val labels = 18.dp.toPx()
        val h = size.height - labels
        fun y(v: Double) = (h - (v - low) / (high - low) * h).toFloat()
        // Highest and lowest values sit in a left margin so they never cover the line.
        val marks =
            listOf(high - 0.5, low + 0.5).distinctBy { decimal(it) }.map {
                it to measurer.measure(decimal(it) + unit, label)
            }
        val gutter = marks.maxOf { it.second.size.width } + 8.dp.toPx()
        val slot = (size.width - gutter) / points.size.coerceAtLeast(1)
        fun x(i: Int) = gutter + slot * i + slot / 2
        drawLine(c.outlineVariant, Offset(gutter, h), Offset(size.width, h), 1.dp.toPx())
        marks.forEach { (v, layout) ->
            val top =
                (y(v) - layout.size.height / 2f).coerceAtMost(h - layout.size.height).coerceAtLeast(0f)
            drawText(layout, topLeft = Offset(0f, top))
        }
        val path = Path()
        var drawing = false
        trend.forEachIndexed { i, v ->
            if (v == null) return@forEachIndexed
            val pt = Offset(x(i), y(v))
            if (drawing) path.lineTo(pt.x, pt.y) else path.moveTo(pt.x, pt.y)
            drawing = true
        }
        drawPath(path, c.primary, style = Stroke(2.5.dp.toPx()))
        points.forEachIndexed { i, p ->
            val v = p.value ?: return@forEachIndexed
            drawCircle(c.onSurfaceVariant, 3.dp.toPx(), Offset(x(i), y(v)))
        }
        xLabels(points.map { it.day }, slot, h, gutter) { measurer.measure(it, label) }
    }
}

@Composable
fun ChartPanel(title: String, summary: String, legend: String?, body: @Composable () -> Unit) {
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 17.sp)
            Text(summary, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        body()
        if (legend != null) Hint(legend)
    }
}
