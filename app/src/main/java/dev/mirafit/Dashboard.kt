package dev.mirafit

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.*

@Composable
fun Glyph(
    icon: Int,
    label: String? = null,
    size: Int = 21,
    tint: Color = LocalContentColor.current,
) {
    Icon(painterResource(icon), label, Modifier.size(size.dp), tint)
}

// Match ingredient identity rather than arbitrary substrings in preparation details.
fun foodIcon(f: Food): Int = foodIcon(f.name, f.recipe)

internal fun foodIcon(name: String, recipe: Boolean): Int {
    val main = tokens(if (recipe) name else parseTitle(name).main)
    if (recipe) {
        return when {
            "tikka" in main -> R.drawable.ic_drumstick
            "coffee" in main -> R.drawable.ic_coffee
            listOf("gravy", "curry", "dal", "soup", "rice", "oat").any { it in main } -> R.drawable.ic_soup
            else -> R.drawable.ic_cookingpot
        }
    }
    return when {
        main in listOf(listOf("egg"), listOf("chicken", "egg")) -> R.drawable.ic_egg
        main == listOf("rice") ||
            main == listOf("white", "rice") ||
            main == listOf("brown", "rice") -> R.drawable.ic_soup
        main == listOf("coffee") -> R.drawable.ic_coffee
        main == listOf("oat") || main == listOf("oatmeal") -> R.drawable.ic_soup
        main in
            listOf(listOf("chicken"), listOf("chicken", "thigh"), listOf("chicken", "breast")) ->
            R.drawable.ic_drumstick
        main in
            listOf(
                listOf("milk"),
                listOf("chocolate", "milk"),
                listOf("whole", "milk"),
                listOf("skim", "milk"),
                listOf("milk", "powder"),
            ) -> R.drawable.ic_milk
        main == listOf("apple") -> R.drawable.ic_apple
        main == listOf("oil") || main.lastOrNull() == "oil" -> R.drawable.ic_droplet
        main == listOf("mint") || main == listOf("coriander") -> R.drawable.ic_leaf
        main == listOf("cashew") || main == listOf("cashew", "nut") -> R.drawable.ic_nut
        main == listOf("wheat") || main == listOf("wheat", "flour") -> R.drawable.ic_wheat
        main == listOf("chili") -> R.drawable.ic_flame
        else -> R.drawable.ic_salad
    }
}

/** The picture of a food, in one size for every list. */
@Composable
fun Artwork(f: Food, size: Int = 38) {
    Picture(f.icon, remember(f.name, f.recipe) { foodIcon(f) }, size)
}

@Composable
internal fun RepeatMealsDialog(
    diary: Diary,
    date: LocalDate,
    category: Int?,
    close: () -> Unit,
    save: (Diary) -> Unit,
) {
    val priorDate = date.minusDays(1).toString()
    val copied = diary.log.filter { it.date == priorDate && (category == null || it.category == category) }
    val meals = copied.map { it.category }.distinct().sorted().joinToString { diary.categories[it] }
    val destination = date.format(DateTimeFormatter.ofPattern("EEE, MMM d"))
    val items = if (copied.size == 1) "1 item" else "${copied.size} items"
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Repeat yesterday?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Add $items to $destination? Existing entries stay in place.")
                Hint(meals)
            }
        },
        confirmButton = {
            DialogAction({
                close()
                save(diary.repeat(date, category))
            }, enabled = copied.isNotEmpty()) { Text("Repeat") }
        },
        dismissButton = { DialogAction(close) { Text("Cancel") } },
    )
}

/** A day of the Diary. While foods are selected in [picks], a tap on a food selects it too. */
@Composable
internal fun Daily(
    d: Diary,
    date: LocalDate,
    now: ZonedDateTime,
    health: HealthPages,
    settled: Boolean,
    save: (Diary) -> Unit,
    saveFast: (Diary) -> Unit,
    quick: () -> Unit,
    openHealth: () -> Unit,
    openReports: () -> Unit,
    removeEntry: (Entry) -> Unit,
    transferEntry: (Entry, Boolean) -> Unit,
    healthSetup: HealthSetup? = null,
    sumOpen: Boolean = false,
    toggleSum: () -> Unit = {},
    note: @Composable () -> Unit = {},
    openBurned: () -> Unit = {},
    picks: Picks = Picks(),
    open: (Int, Entry?) -> Unit,
) {
    val today = now.toLocalDate()
    val entries = d.log.filter { it.date == date.toString() }
    val prev = d.log.filter { it.date == date.minusDays(1).toString() }
    var repeat by remember(date) { mutableStateOf<Int?>(null) }
    repeat?.let { category ->
        RepeatMealsDialog(d, date, category, { repeat = null }, save)
    }
    if (date == today) note()
    val goals = health.goals(d, date, now)
    Overview(d.withGoals(goals), entries.map { it.n }, sumOpen, toggleSum.takeIf { goals.ledger != null }, date < today) {
        goals.ledger?.let { LedgerLines(it, date == today) }
    }
    DiaryHealth(d, date, now, health, settled, openHealth, openReports, healthSetup, openBurned)
    Liner {
        Box(Modifier.weight(1f)) { Heading("Meals") }
        TextAction(quick, enabled = !picks.on, edge = Edge.END) {
            Glyph(R.drawable.ic_zap, size = 17)
            Spacer(Modifier.width(5.dp))
            Text("Quick add")
        }
    }
    d.categories.indices
        .filter { it !in d.hidden || entries.any { e -> e.category == it } }
        .forEach { i ->
            key(date, i) {
                val items = entries.filter { it.category == i }
                val name = d.categories[i]
                var expanded by remember(items.size) { mutableStateOf(items.isNotEmpty()) }
                val c = MaterialTheme.colorScheme
                Surface(shape = CardShape) {
                    Column {
                        MealLine(d, i, name, items, expanded, { expanded = !expanded }, picks, { expanded = true }) { open(i, null) }
                        Fold(expanded) {
                            val arrives = rememberArrivals()
                            val repeats = prev.any { it.category == i }
                            // The last food lights up to the edge of the card.
                            val below = if (items.isEmpty() || repeats) 0.dp else 6.dp
                            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 6.dp - below)) {
                                HorizontalDivider(color = c.outlineVariant)
                                if (items.isEmpty())
                                    Box(Modifier.padding(top = 10.dp, bottom = 4.dp)) {
                                        Hint(if (date == now.toLocalDate()) "Nothing logged yet" else "Nothing logged")
                                    }
                                items.forEachIndexed { place, e ->
                                    val room = PaddingValues(16.dp, 9.dp, 16.dp, if (place == items.lastIndex) 9.dp + below else 9.dp)
                                    key(e.key) {
                                        CompositionLocalProvider(LocalRowRoom provides room) {
                                            SwipeRow({ removeEntry(e) }, modifier = Modifier.toEdges(), arrives = arrives(), on = !picks.on) { delete ->
                                                EntryRow(e, d.food(e.portion.food), picks, { open(i, e) }, delete) { transferEntry(e, it) }
                                            }
                                        }
                                    }
                                }
                                if (repeats)
                                    TextAction({ repeat = i }, enabled = !picks.on) {
                                        Text("Repeat yesterday’s " + name.lowercase())
                                    }
                            }
                        }
                    }
                }
            }
        }
    if (entries.isEmpty() && date <= now.toLocalDate())
        FastLine(date.toString() in d.fastedDays(), date == today) { saveFast(d.withFast(date, it)) }
    Hint("Starter nutrition is approximate. Check labels and edible weights.")
}

/**
 * The name of a meal with what was eaten. All of it opens and closes the meal, except the plus on top of it. A long press
 * selects all of its foods or none, and [show]s them.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MealLine(
    d: Diary,
    i: Int,
    name: String,
    items: List<Entry>,
    expanded: Boolean,
    toggle: () -> Unit,
    picks: Picks,
    show: () -> Unit,
    add: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val haptics = LocalHaptics.current
    val chosen = picks.count(items)
    val pick = {
        haptics.play(Feel.HELD)
        picks.toggle(items)
        show()
    }
    Row(
        Modifier.fillMaxWidth()
            .combinedClickable(
                role = Role.Button,
                onClickLabel = if (expanded) "Close" else "Open",
                onLongClickLabel = if (chosen == items.size) "Deselect all" else "Select all",
                onLongClick = pick.takeIf { items.isNotEmpty() },
                hapticFeedbackEnabled = false,
                onClick = toggle,
            )
            // Without an arrow, this is how a screen reader knows.
            .semantics { stateDescription = if (expanded) "Open" else "Closed" }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        MealBadge(d, i)
        Column(Modifier.weight(1f)) {
            Text(name, fontWeight = FontWeight.Bold)
            if (items.isNotEmpty()) {
                val n = items.map { it.n }
                Text(
                    kcalText(n.sumOf { it.kcal }) + " · " + n.known(Nutrient.PROTEIN).proteinText(),
                    color = c.onSurfaceVariant,
                    fontSize = TextSize.SMALL,
                    lineHeight = TextSize.SMALL_LINE,
                )
            }
        }
        if (picks.on) {
            if (chosen > 0) Hint("$chosen of ${items.size}")
            return@Row
        }
        val interaction = remember { MutableInteractionSource() }
        // The box, not its touch area, ends where the other cards' text ends.
        FilledTonalIconButton(
            add,
            Modifier.overhang(Edge.END, 4.dp, 6.dp).pressMotion(interaction),
            shape = ControlShape,
            interactionSource = interaction,
        ) {
            Icon(Icons.Default.Add, "Add to $name")
        }
    }
}

/**
 * A logged food. All of it opens the entry, except the dots on top of it. [transfer] copies the food, or moves it. A long
 * press selects it, and then so does a tap.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EntryRow(e: Entry, f: Food, picks: Picks, open: () -> Unit, delete: () -> Unit, transfer: (copy: Boolean) -> Unit) {
    val c = MaterialTheme.colorScheme
    val haptics = LocalHaptics.current
    val chosen = e.key in picks.keys
    Row(
        Modifier.fillMaxWidth()
            .combinedClickable(
                onClickLabel = if (!picks.on) null else if (chosen) "Deselect" else "Select",
                onLongClickLabel = if (chosen) "Deselect" else "Select",
                onLongClick = {
                    haptics.play(Feel.HELD)
                    picks.toggle(e)
                },
                hapticFeedbackEnabled = false,
            ) {
                if (!picks.on) open()
                else {
                    haptics.play(if (chosen) Feel.OFF else Feel.ON)
                    picks.toggle(e)
                }
            }
            .semantics { if (picks.on) selected = chosen }
            .padding(LocalRowRoom.current),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Artwork(f)
        Column(Modifier.weight(1f)) {
            FoodName(f)
            Hint(e.portion.label() + " · " + kcalText(e.n.kcal))
        }
        RecipeMark(f)
        // As wide as the dots, so nothing in the row moves. The tick ends where the other cards' text ends.
        if (picks.on)
            Box(Modifier.size(44.dp, 30.dp), contentAlignment = Alignment.CenterEnd) {
                if (chosen) Box(Modifier.offset(x = 3.dp)) { PickTick() }
            }
        else Box {
            var menu by remember { mutableStateOf(false) }
            IconButton({ menu = true }, Modifier.overhang(Edge.END, 4.dp, 9.dp)) {
                Icon(Icons.Default.MoreVert, "Actions for " + f.name, tint = c.onSurfaceVariant)
            }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem({ Text("Edit") }, { menu = false; open() })
                DropdownMenuItem({ Text("Delete", color = c.error) }, { menu = false; delete() })
                DropdownMenuItem({ Text("Move to") }, { menu = false; transfer(false) })
                DropdownMenuItem({ Text("Copy to") }, { menu = false; transfer(true) })
            }
        }
    }
}

@Composable
fun BottomTabs(tab: Int, go: (Int) -> Unit, add: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val line = remember { Underline() }
    Surface(color = c.background) {
        Row(
            Modifier.fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 6.dp, vertical = 6.dp)
                .selectableGroup()
                .underlined(line, tab, 17.dp, c.primary),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            @Composable
            fun Destination(id: Int, label: String, outline: Int) {
                val active = tab == id
                val interaction = remember { MutableInteractionSource() }
                BottomTab(
                    id,
                    label,
                    outline,
                    active,
                    line.of(id).weight(1f).pressMotion(interaction).clip(ControlShape).selectable(
                        selected = active,
                        interactionSource = interaction,
                        indication = LocalIndication.current,
                        role = Role.Tab,
                    ) {
                        go(id)
                    },
                )
            }

            Destination(0, "Diary", R.drawable.ic_notebooktext)
            Destination(1, "Kitchen", R.drawable.ic_cookingpot)
            val plusInteraction = remember { MutableInteractionSource() }
            FilledIconButton(
                add,
                Modifier.size(48.dp).pressMotion(plusInteraction),
                shape = PlusShape,
                interactionSource = plusInteraction,
            ) {
                Icon(Icons.Default.Add, if (tab == 1) "Add to Kitchen" else "Add food")
            }
            Destination(2, "Reports", R.drawable.ic_chartnoaxescolumn)
            Destination(4, "Settings", R.drawable.ic_slidershorizontal)
        }
    }
}

@Composable
private fun BottomTab(id: Int, label: String, outline: Int, active: Boolean, modifier: Modifier) {
    val c = MaterialTheme.colorScheme
    val ink = if (active) c.primary else c.onSurfaceVariant
    Box(modifier.heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
        Column(
            Modifier.padding(vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (active) SelectedTabIcon(id, ink) else Glyph(outline, tint = ink)
            Text(
                label,
                fontSize = TextSize.TINY,
                lineHeight = TextSize.TINY_LINE,
                fontWeight = FontWeight.Medium,
                color = ink,
            )
        }
    }
}

internal fun Diary.transferEntry(entry: Entry, date: LocalDate, category: Int, duplicate: Boolean): Diary {
    val original = log.first { it.key == entry.key }
    val updated = original.copy(date = date.toString(), category = category)
    val entries =
        if (duplicate) log + updated.copy(key = id())
        else log.map { if (it.key == original.key) updated else it }
    return copy(log = entries)
}

/** Where logged foods of one day go, over the Diary: a day up to [today], and below it the meals. A tap on a meal finishes it. */
@Composable
internal fun EntryDestination(
    diary: Diary,
    entries: List<Entry>,
    duplicate: Boolean,
    enabled: Boolean,
    today: LocalDate,
    close: () -> Unit,
    choose: (LocalDate, Int) -> Unit,
) {
    val from = LocalDate.parse(entries.first().date)
    var date by remember { mutableStateOf(minOf(from, today)) }
    val c = MaterialTheme.colorScheme
    BottomCard(close) {
        Column(
            Modifier.fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 20.dp)
                .semantics { testTag = "entry destination" },
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Heading(if (duplicate) "Copy to" else "Move to")
            val entry = entries.first()
            if (entries.size > 1)
                Column {
                    Text("${entries.size} foods", fontWeight = FontWeight.Bold)
                    Hint(entries.joinToString { diary.food(it.portion.food).titleLine } + " · " + kcalText(entries.sumOf { it.n.kcal }))
                }
            else Liner {
                val food = diary.food(entry.portion.food)
                Artwork(food)
                Column(Modifier.weight(1f)) {
                    FoodName(food)
                    Hint(entry.portion.label() + " · " + kcalText(entry.n.kcal))
                }
                RecipeMark(food)
            }
            Column {
                HorizontalDivider(color = c.outlineVariant)
                DateStrip(date, last = today) { date = it }
                HorizontalDivider(color = c.outlineVariant)
            }
            Column {
                diary.categories.forEachIndexed { i, name ->
                    if (i in diary.hidden && entries.none { it.category == i }) return@forEachIndexed
                    val here = !duplicate && date == from && entries.all { it.category == i }
                    Row(
                        Modifier.fillMaxWidth()
                            .clip(ControlShape)
                            .clickable(enabled && !here, role = Role.Button) { choose(date, i) }
                            .padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MealBadge(diary, i)
                        Text(
                            name,
                            Modifier.weight(1f),
                            color = if (here) c.onSurfaceVariant else c.onSurface,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (here) Hint(if (entries.size > 1) "They are here now" else "It is here now")
                    }
                }
            }
        }
    }
}
