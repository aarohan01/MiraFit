package dev.mirafit

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** DRAFT. Looks that are only shown in pictures until one is chosen. Both start as the app is now. */
internal object Draft {
    /** 0 boxes, 1 a line under each day, 2 one band for days in a row, 3 the weeks side by side. */
    var calendar by mutableIntStateOf(0)

    /** 0 every graph open, 1 lines that open and one graph for all nutrients, 2 lines with small graphs on both tabs. */
    var reports by mutableIntStateOf(0)
}

/** The shape of a period in a few strokes. Several days share one when there are many. */
internal data class SmallGraph(val points: List<Double?>, val color: Color, val line: Boolean = false)

private const val STROKES = 15

internal fun smallGraph(values: List<ChartValue>, start: LocalDate, end: LocalDate, color: Color, line: Boolean = false): SmallGraph {
    val days = ChronoUnit.DAYS.between(start, end).toInt() + 1
    val each = (days + STROKES - 1) / STROKES
    val parts = values.filter { it.day in start..end }.groupBy { ChronoUnit.DAYS.between(it.day, end).toInt() / each }
    return SmallGraph(
        ((days - 1) / each downTo 0).map { i -> parts[i]?.map { it.value }?.average() },
        color,
        line,
    )
}

@Composable
private fun Small(graph: SmallGraph) {
    val known = graph.points.filterNotNull()
    Canvas(Modifier.size(64.dp, 26.dp)) {
        if (known.isEmpty()) return@Canvas
        val step = size.width / graph.points.size
        val most = known.max()
        if (graph.line) {
            val least = known.min()
            val inset = 2.dp.toPx()
            fun at(i: Int, value: Double) =
                Offset(step * (i + .5f), inset + ((most - value) / (most - least).coerceAtLeast(.1) * (size.height - 2 * inset)).toFloat())
            val path = Path()
            graph.points.forEachIndexed { i, value ->
                if (value != null) at(i, value).let { if (path.isEmpty) path.moveTo(it.x, it.y) else path.lineTo(it.x, it.y) }
            }
            drawPath(path, graph.color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        } else {
            val width = (step - 1.5.dp.toPx()).coerceIn(1f, 8.dp.toPx())
            graph.points.forEachIndexed { i, value ->
                if (value == null) return@forEachIndexed
                val height = (value / most * size.height).toFloat().coerceAtLeast(1.dp.toPx())
                drawRoundRect(
                    graph.color.copy(alpha = .78f),
                    Offset(step * i + (step - width) / 2, size.height - height),
                    Size(width, height),
                    CornerRadius(1.dp.toPx()),
                )
            }
        }
    }
}

/** A name with its goal on the left, and an amount with its change on the right. With [toggle], a tap opens its graph below. */
@Composable
internal fun ReportLine(row: AverageRow, small: SmallGraph? = null, open: Boolean = false, toggle: (() -> Unit)? = null) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth()
            .then(
                if (toggle == null) Modifier
                else Modifier.clickable(role = Role.Button, onClickLabel = if (open) "Close" else "Open", onClick = toggle)
            )
            .semantics(mergeDescendants = true) { if (toggle != null) stateDescription = if (open) "Open" else "Closed" }
            .padding(start = if (row.part) 16.dp else 0.dp, top = if (toggle == null) 7.dp else 10.dp, bottom = if (toggle == null) 7.dp else 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = if (toggle == null) Alignment.Top else Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(row.name, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = if (open) FontWeight.Bold else null)
            Text(row.goal, fontSize = 13.sp, lineHeight = 17.sp, color = c.onSurfaceVariant)
        }
        // Large text needs the room.
        if (small != null && LocalDensity.current.fontScale <= 1.2f) Small(small)
        Column(if (small == null) Modifier else Modifier.widthIn(min = 76.dp), horizontalAlignment = Alignment.End) {
            Text(
                row.amount,
                fontWeight = if (row.part) FontWeight.Normal else FontWeight.SemiBold,
                fontSize = 15.sp,
                lineHeight = 20.sp,
            )
            row.change?.let { Text(it, fontSize = 13.sp, lineHeight = 17.sp, color = c.onSurfaceVariant) }
        }
    }
}

/** One line of a list whose graph opens right below it. */
internal class OpeningLine(val row: AverageRow, val small: SmallGraph?, val graph: @Composable () -> Unit)

@Composable
internal fun OpeningLines(lines: List<OpeningLine>, open: Set<String>, toggle: (String) -> Unit) = Column {
    lines.forEachIndexed { i, line ->
        key(line.row.name) {
            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            val shown = line.row.name in open
            ReportLine(line.row, line.small.takeIf { !shown }, shown) { toggle(line.row.name) }
            if (shown) Column(Modifier.padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) { line.graph() }
        }
    }
}

/** "1% more than the period before", shorter, for beside an amount. */
internal fun ChartSummary.short(): String? =
    change?.let { if (it.startsWith("same")) "No change" else it.removeSuffix(" than the period before") }
