package dev.mirafit

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*

@Composable
fun Heading(t: String) =
    Text(t, fontWeight = FontWeight.Bold, fontSize = 22.sp, letterSpacing = (-0.6).sp)

@Composable
fun Hint(t: String) =
    Text(
        t,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 14.sp,
        lineHeight = 18.sp,
    )

@Composable
fun Panel(modifier: Modifier = Modifier, body: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier.fillMaxWidth(),
        shape = CardShape,
        color = MaterialTheme.colorScheme.surface,
    ) {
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

// Compact, wrapping chips instead of an invisible horizontally scrolling row.
// Text is measured at the current font scale, so larger accessibility text wraps.
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Chips(labels: List<String>, sel: Int, flat: Boolean = false, action: (Int) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().semantics { testTag = "chip group" }) {
        val availableWidth = maxWidth
        val density = LocalDensity.current
        val measure = rememberTextMeasurer()
        val style = LocalTextStyle.current.copy(fontSize = 13.sp)
        val widths =
            labels.map {
                with(density) { measure.measure(it, style, maxLines = 1).size.width.toDp() } + 22.dp
            }
        val total = widths.fold(0.dp) { a, w -> a + w } + (labels.size - 1).coerceAtLeast(0) * 6.dp
        // Keep four compact filters on one line when possible. At narrower widths a
        // balanced two-by-two arrangement avoids an orphaned final chip.
        val columns =
            if (total <= maxWidth) labels.size.coerceAtLeast(1)
            else if (labels.size == 4) 2 else labels.size.coerceAtLeast(1)
        FlowRow(
            Modifier.fillMaxWidth().selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            maxItemsInEachRow = columns,
        ) {
            labels.forEachIndexed { i, label ->
                val interaction = remember { MutableInteractionSource() }
                val active = i == sel
                Surface(
                    modifier =
                        Modifier.widthIn(max = availableWidth)
                            .then(if (flat) Modifier.weight(widths[i].value) else Modifier)
                            .heightIn(min = 44.dp)
                            .pressMotion(interaction)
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
                            Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            fontWeight =
                                if (active) FontWeight.SemiBold else FontWeight.Normal,
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center,
                            lineHeight = 17.sp,
                        )
                        if (flat && active)
                            Spacer(
                                Modifier.align(Alignment.BottomCenter)
                                    .width(22.dp)
                                    .height(2.5.dp)
                                    .background(MaterialTheme.colorScheme.primary, BarShape)
                            )
                    }
                }
            }
        }
    }
}
