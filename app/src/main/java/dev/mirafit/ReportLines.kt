package dev.mirafit

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** One line of a report: a [name] with what is [below] it, and an amount with its change. A [part] belongs to the line above it. */
internal data class ReportLine(
    val name: String,
    val amount: String,
    val below: String,
    val change: String?,
    val part: Boolean = false,
)

/** "1% more than the period before", short enough for beside an amount. */
internal fun ChartSummary.short(): String? =
    change?.let { if (it.startsWith("same")) "No change" else it.removeSuffix(" than the period before") }

/**
 * The numbers of a report, one per line. With a [graph], a tap on a line opens its graph right below it. [open] holds
 * the names of the lines that are open.
 */
@Composable
internal fun ReportLines(
    lines: List<ReportLine>,
    open: Set<String> = emptySet(),
    toggle: (String) -> Unit = {},
    graph: (@Composable (Int) -> Unit)? = null,
) = Column {
    lines.forEachIndexed { i, line ->
        key(line.name) {
            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            if (graph == null) Line(line, Modifier.padding(vertical = 7.dp))
            else {
                val shown = line.name in open
                Line(
                    line,
                    Modifier.clickable(role = Role.Button, onClickLabel = if (shown) "Close" else "Open") { toggle(line.name) }
                        .semantics { stateDescription = if (shown) "Open" else "Closed" }
                        .padding(vertical = 10.dp),
                    bold = shown,
                )
                if (shown) Column(Modifier.padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) { graph(i) }
            }
        }
    }
}

@Composable
private fun Line(line: ReportLine, modifier: Modifier, bold: Boolean = false) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().then(modifier)
            .semantics(mergeDescendants = true) {}
            .padding(start = if (line.part) 16.dp else 0.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(line.name, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = if (bold) FontWeight.Bold else null)
            Text(line.below, fontSize = 13.sp, lineHeight = 17.sp, color = c.onSurfaceVariant)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                line.amount,
                fontWeight = if (line.part) FontWeight.Normal else FontWeight.SemiBold,
                fontSize = 15.sp,
                lineHeight = 20.sp,
            )
            line.change?.let { Text(it, fontSize = 13.sp, lineHeight = 17.sp, color = c.onSurfaceVariant) }
        }
    }
}
