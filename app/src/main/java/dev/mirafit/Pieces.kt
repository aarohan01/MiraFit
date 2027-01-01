package dev.mirafit

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*

@Composable
fun Heading(t: String) =
    Text(t, Modifier.findable(t), fontWeight = FontWeight.Bold, fontSize = TextSize.TITLE, letterSpacing = (-0.5).sp)

/** The number a card is about, larger than the title of the card. */
internal val figure =
    TextStyle(
        fontFamily = dm,
        fontWeight = FontWeight.Bold,
        fontSize = TextSize.PAGE,
        lineHeight = TextSize.PAGE_LINE,
        letterSpacing = (-0.5).sp,
    )

@Composable
fun Hint(t: String) =
    Text(
        t,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = TextSize.SMALL,
        lineHeight = TextSize.SMALL_LINE,
    )

/** The card itself, for rows that go from edge to edge. What is in it keeps its own room. Most cards are a [Panel]. */
@Composable
internal fun CardShell(modifier: Modifier = Modifier, body: @Composable () -> Unit) =
    Surface(modifier.fillMaxWidth(), shape = CardShape, color = MaterialTheme.colorScheme.surface, content = body)

@Composable
fun Panel(modifier: Modifier = Modifier, body: @Composable ColumnScope.() -> Unit) {
    CardShell(modifier) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
            content = body,
        )
    }
}

@Composable
fun Liner(body: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = body,
    )
}

/** As wide as the card around it, whose text keeps [room] to its edges. What is in it needs that room of its own. */
internal fun Modifier.toEdges(room: Dp = 16.dp): Modifier =
    layout { measurable, constraints ->
        val side = room.roundToPx()
        val width = constraints.maxWidth + 2 * side
        val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
        layout(constraints.maxWidth, placeable.height) { placeable.place(-side, 0) }
    }

/** The space around the words of a row in a card. The row fills it, so that a touch lights up all of the row. */
internal val LocalRowRoom = compositionLocalOf { PaddingValues(0.dp) }

/**
 * A card of [rows] that go from edge to edge, with a [title] above them if it has one. Only [limit] of them are shown.
 * When that grows by a [page], the new rows unfold. [more] stands below the last one.
 */
@Composable
internal fun <T> RowCard(
    rows: List<T>,
    id: (T) -> Any,
    title: String? = null,
    limit: Int = rows.size,
    page: Int = maxOf(1, rows.size),
    more: (@Composable () -> Unit)? = null,
    row: @Composable (T) -> Unit,
) {
    val shown = rows.take(limit)
    val arrives = rememberArrivals()
    @Composable
    fun Rows(part: Int, items: List<T>) =
        items.forEachIndexed { i, item ->
            val place = part * page + i
            key(id(item)) {
                if (place > 0) CardLine()
                val room =
                    PaddingValues(
                        start = 16.dp,
                        top = if (place == 0 && title == null) 16.dp else 9.dp,
                        end = 16.dp,
                        bottom = if (place == shown.lastIndex && more == null) 16.dp else 9.dp,
                    )
                CompositionLocalProvider(LocalRowRoom provides room) { row(item) }
            }
        }
    CardShell {
        Column {
            if (title != null) Box(Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp)) { Heading(title) }
            shown.chunked(page).forEachIndexed { part, items ->
                key(part) {
                    if (part == 0) Rows(part, items)
                    else Fold(true, opened = remember { !arrives() }) { Rows(part, items) }
                }
            }
            if (more != null) Box(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) { more() }
        }
    }
}

// Compact, wrapping chips instead of an invisible horizontally scrolling row.
// Text is measured at the current font scale, so larger accessibility text wraps.
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Chips(labels: List<String>, sel: Int, flat: Boolean = false, action: (Int) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().semantics { testTag = "chip group" }) {
        val availableWidth = maxWidth
        val density = LocalDensity.current
        val measure = rememberTextMeasurer()
        // Any tab can be the one in bold letters.
        val style = LocalTextStyle.current.copy(fontSize = TextSize.SMALL, fontWeight = if (flat) FontWeight.SemiBold else null)
        val widths =
            labels.map {
                with(density) { measure.measure(it, style, maxLines = 1).size.width.toDp() } + 22.dp
            }
        val total = widths.fold(0.dp) { a, w -> a + w } + (labels.size - 1).coerceAtLeast(0) * 6.dp
        // Tabs that are too wide for the line give up the space around their words first.
        val spare = if (flat && total > maxWidth) 14.dp else 0.dp
        // Keep tabs and four compact filters on one line when possible. At narrower widths
        // two balanced lines avoid an orphaned final chip.
        val columns =
            if (total - spare * labels.size <= maxWidth) labels.size.coerceAtLeast(1)
            else if (flat || labels.size == 4) (labels.size + 1) / 2 else labels.size.coerceAtLeast(1)
        val line = remember { Underline() }
        FlowRow(
            Modifier.fillMaxWidth()
                .selectableGroup()
                .underlined(line, sel.takeIf { flat && it in labels.indices }, 22.dp, MaterialTheme.colorScheme.primary),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            maxItemsInEachRow = columns,
        ) {
            labels.forEachIndexed { i, label ->
                val interaction = remember { MutableInteractionSource() }
                val active = i == sel
                Surface(
                    modifier =
                        line.of(i).widthIn(max = availableWidth)
                            .then(if (flat) Modifier.weight((widths[i] - spare).value) else Modifier)
                            .heightIn(min = 44.dp)
                            .pressMotion(interaction)
                            .clip(ControlShape)
                            .selectable(
                                active,
                                interactionSource = interaction,
                                indication = LocalIndication.current,
                                role = Role.Tab,
                                onClick = { action(i) },
                            ),
                    color =
                        if (flat) Color.Transparent
                        else if (active) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surface,
                    contentColor =
                        if (flat && active) MaterialTheme.colorScheme.primary
                        else if (active) MaterialTheme.colorScheme.onPrimaryContainer
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    shape = ControlShape,
                    border =
                        if (flat) null
                        else if (active) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                        else BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                ) {
                    Box(Modifier.heightIn(min = 44.dp), contentAlignment = Alignment.Center) {
                        Text(
                            label,
                            // Tabs have no frame, so on a narrow screen their words may come closer.
                            Modifier.padding(horizontal = if (flat) 4.dp else 8.dp, vertical = 6.dp),
                            fontWeight =
                                if (active) FontWeight.SemiBold else FontWeight.Normal,
                            fontSize = TextSize.SMALL,
                            textAlign = TextAlign.Center,
                            lineHeight = TextSize.SMALL_LINE,
                        )
                    }
                }
            }
        }
    }
}
