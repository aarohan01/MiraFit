package dev.mirafit

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.time.LocalDate

/** The page with foods that are on a day after today. The Diary itself ends today. */
internal const val LATER = "Later days"

/** Foods on days that are still to come, from before MiraFit stopped at today. The next day comes first. */
internal fun Diary.laterEntries(today: LocalDate): List<Entry> =
    log.filter { it.date > today.toString() }.sortedWith(compareBy({ it.date }, { it.category }))

/** One quiet line above today, which leads to the foods on later days. */
@Composable
internal fun LaterLine(count: Int, open: () -> Unit) {
    Liner {
        Text(
            if (count == 1) "1 food is on a later day" else "$count foods are on later days",
            Modifier.weight(1f).clickable(onClick = open).padding(vertical = 6.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
        TextAction(open, edge = Edge.END) { Text("Show") }
    }
}

@Composable
internal fun LaterDays(d: Diary, today: LocalDate, move: (Entry) -> Unit, remove: (Entry) -> Unit) {
    val entries = remember(d, today) { d.laterEntries(today) }
    if (entries.isEmpty()) {
        Hint("No food is on a later day.")
        return
    }
    Hint("Food can’t be logged ahead any more. Move these to the day you ate them, or leave them and they show up when their day comes.")
    entries.groupBy { it.date }.forEach { (date, group) ->
        Panel {
            Heading(LocalDate.parse(date).named(today))
            group.forEachIndexed { i, e ->
                if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                key(e.key) {
                    SwipeRow(remove = { remove(e) }) {
                        Liner {
                            val f = d.food(e.portion.food)
                            Artwork(f)
                            Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                                FoodName(f)
                                Hint(d.categories[e.category] + " · " + e.portion.label() + " · " + kcalText(e.n.kcal))
                            }
                            TextAction({ move(e) }, edge = null) { Text("Move") }
                            Box {
                                var menu by remember { mutableStateOf(false) }
                                IconButton({ menu = true }, Modifier.overhang(Edge.END, 4.dp)) {
                                    Icon(Icons.Default.MoreVert, "Actions for " + f.name, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                DropdownMenu(menu, { menu = false }) {
                                    DropdownMenuItem({ Text("Move to") }, { menu = false; move(e) })
                                    DropdownMenuItem(
                                        { Text("Delete", color = MaterialTheme.colorScheme.error) },
                                        { menu = false; remove(e) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
