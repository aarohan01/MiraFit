package dev.mirafit

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** DRAFT. Looks that are only shown in pictures until one is chosen. Both start as the app is now. */
internal object Draft {
    /** 0 boxes, 1 a line under each day, 2 one band for days in a row, 3 the weeks side by side. */
    var calendar by mutableIntStateOf(0)

    /** 0 every graph open, 1 lines that open and one graph for all nutrients, 2 lines that open on both tabs. */
    var reports by mutableIntStateOf(0)
}

/** A name with its goal on the left, and an amount with its change on the right. With [toggle], a tap opens its graph below. */
@Composable
internal fun ReportLine(row: AverageRow, open: Boolean = false, toggle: (() -> Unit)? = null) {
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
        Column(horizontalAlignment = Alignment.End) {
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
internal class OpeningLine(val row: AverageRow, val graph: @Composable () -> Unit)

@Composable
internal fun OpeningLines(lines: List<OpeningLine>, open: Set<String>, toggle: (String) -> Unit) = Column {
    lines.forEachIndexed { i, line ->
        key(line.row.name) {
            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            val shown = line.row.name in open
            ReportLine(line.row, shown) { toggle(line.row.name) }
            if (shown) Column(Modifier.padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) { line.graph() }
        }
    }
}

/** "1% more than the period before", shorter, for beside an amount. */
internal fun ChartSummary.short(): String? =
    change?.let { if (it.startsWith("same")) "No change" else it.removeSuffix(" than the period before") }
