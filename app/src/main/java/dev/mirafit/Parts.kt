package dev.mirafit

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// Small parts that many pages share. docs/DESIGN.md lists them all and says when to use which. DesignPartsTest fails
// when a page draws its own.

/** How large a cross, an arrow or the three dots are in a row, and at the top of a page. */
internal const val ROW_ICON = 20
internal const val PAGE_ICON = 24

/** The tick of something that is selected or saved, wherever that is. */
@Composable
internal fun PickTick(label: String? = null, tint: Color = MaterialTheme.colorScheme.primary) =
    Glyph(R.drawable.ic_check, label, tint = tint)

/** Closes, clears or takes away what it stands in. */
@Composable
internal fun Cross(label: String, size: Int = ROW_ICON) = Glyph(R.drawable.ic_x, label, size)

/** Where an [Arrow] points. */
internal enum class Way(val image: Int) {
    LEFT(R.drawable.ic_chevronleft),
    RIGHT(R.drawable.ic_chevronright),
    UP(R.drawable.ic_chevronup),
    DOWN(R.drawable.ic_chevrondown),
}

@Composable
internal fun Arrow(way: Way, label: String? = null, tint: Color = LocalContentColor.current) =
    Glyph(way.image, label, ROW_ICON, tint)

/** The arrow at the end of a row that opens a page or a sheet. It ends where the text of the card ends. */
@Composable
internal fun LeadsOn() =
    Box(Modifier.overhang(Edge.END, 7.dp)) { Arrow(Way.RIGHT, tint = MaterialTheme.colorScheme.onSurfaceVariant) }

/** The arrow at the end of a row that unfolds right below it. */
@Composable
internal fun Unfolds(open: Boolean, label: String? = null) =
    Box(Modifier.overhang(Edge.END, 4.dp)) {
        Arrow(if (open) Way.UP else Way.DOWN, label, MaterialTheme.colorScheme.onSurfaceVariant)
    }

/** The words of a button or a choice that deletes or drops something. They are red, and nothing else is. */
@Composable
internal fun Removes(text: String, enabled: Boolean = true) =
    Text(text, color = if (enabled) MaterialTheme.colorScheme.error else Color.Unspecified)

/** The thin line between two rows of a card. Where the rows go from edge to edge, it still starts where the words do. */
@Composable
internal fun CardLine(start: Dp = 16.dp, end: Dp = 16.dp) = HorizontalDivider(Modifier.padding(start = start, end = end))

/** The same line in a part of a card that keeps its room to the edges by itself. */
@Composable
internal fun InnerLine() = HorizontalDivider()

/**
 * A button that shows what is chosen, and opens what else there is, in a menu or right below. [says] tells a screen
 * reader what it is for. Where one stands on every row of a long list, it is [plain], without the box.
 */
@Composable
internal fun ListButton(
    text: String,
    modifier: Modifier = Modifier,
    open: Boolean = false,
    says: String? = null,
    tapLabel: String? = null,
    plain: Boolean = false,
    click: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val ink = if (plain) c.onSurfaceVariant else c.onPrimaryContainer
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier.pressMotion(interaction)
            .clip(ControlShape)
            .background(if (plain) Color.Transparent else c.primaryContainer)
            .clickable(interaction, LocalIndication.current, onClickLabel = tapLabel, role = Role.Button, onClick = click)
            .heightIn(min = 44.dp)
            .padding(start = if (plain) 6.dp else 14.dp, end = if (plain) 4.dp else 10.dp),
        horizontalArrangement = Arrangement.spacedBy(if (plain) 0.dp else 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            Modifier.weight(1f, fill = false),
            color = ink,
            fontSize = if (plain) TextSize.SMALL else TextSize.NORMAL,
            lineHeight = if (plain) TextSize.SMALL_LINE else TextSize.NORMAL_LINE,
            fontWeight = if (plain) FontWeight.Medium else FontWeight.SemiBold,
            maxLines = if (plain) 2 else 1,
            overflow = TextOverflow.Ellipsis,
        )
        Arrow(if (open) Way.UP else Way.DOWN, says, ink)
    }
}

/** A [ListButton] with the menu of [choices] behind it. */
@Composable
internal fun <T> ChoiceButton(
    text: String,
    choices: List<T>,
    name: (T) -> String,
    modifier: Modifier = Modifier,
    says: String? = null,
    choose: (T) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        ListButton(text, open = open, says = says) { open = true }
        DropdownMenu(open, { open = false }) {
            choices.forEach { DropdownMenuItem({ Text(name(it)) }, { open = false; choose(it) }) }
        }
    }
}

/**
 * The three dots at the end of the row of the food called [name], and the menu behind them. Deleting stands last, in
 * red. The dots end where the text of the card ends, and their touch area reaches to its edge.
 */
@Composable
internal fun FoodMenu(name: String, vararg choices: Pair<String, () -> Unit>, delete: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton({ open = true }, Modifier.menuPlace()) {
            Box(Modifier.padding(start = 6.dp)) {
                Glyph(R.drawable.ic_dots, "Actions for $name", ROW_ICON, MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        DropdownMenu(open, { open = false }) {
            for ((text, act) in choices) DropdownMenuItem({ Text(text) }, { open = false; act() })
            DropdownMenuItem({ Removes("Delete") }, { open = false; delete() })
        }
    }
}

/** Takes the place of a [FoodMenu] while foods are selected, with the tick if it is [on]. Nothing in the row moves. */
@Composable
internal fun MenuTick(on: Boolean) =
    Box(Modifier.menuPlace(), contentAlignment = Alignment.Center) {
        if (on) Box(Modifier.padding(start = 6.dp)) { PickTick() }
    }

/** As wide as it can be without leaving the card, or moving to it would pull at the page of the Diary. */
private fun Modifier.menuPlace() = overhang(Edge.END, 16.dp, 9.dp).size(42.dp, 48.dp)

/**
 * The row of a food in every list: its picture, its name, and below that what [note] and [more] say. The word for a
 * recipe follows, unless the list is only of recipes and not [marked], and then what stands at the [end].
 */
@Composable
internal fun FoodRow(
    f: Food,
    note: String,
    modifier: Modifier = Modifier,
    marked: Boolean = true,
    more: String? = null,
    end: @Composable RowScope.() -> Unit = {},
) =
    Row(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(f)
        Column(Modifier.weight(1f)) {
            FoodName(f)
            Hint(note)
            if (more != null) Hint(more)
        }
        if (marked) RecipeMark(f)
        end()
    }
