package dev.mirafit

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.ui.input.pointer.pointerInput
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

internal fun Modifier.horizontalSwipe(key: Any, swiped: (right: Boolean) -> Unit): Modifier =
    pointerInput(key) {
        var drag = 0f
        val threshold = 64.dp.toPx()
        detectHorizontalDragGestures(
            onDragStart = { drag = 0f },
            onDragEnd = {
                if (abs(drag) >= threshold) swiped(drag > 0)
            },
        ) { change, delta ->
            change.consume()
            drag += delta
        }
    }

/** The picture of a meal, and the goal color it has. Without one it takes the color of the theme. */
internal class MealLook(val image: Int, val tint: Intake?)

private val mealLooks =
    listOf(
        MealLook(R.drawable.ic_sunrise, Intake.APPROACHING),
        MealLook(R.drawable.ic_apple, Intake.OPEN),
        MealLook(R.drawable.ic_sun, Intake.OPEN),
        MealLook(R.drawable.ic_coffee, null),
        MealLook(R.drawable.ic_sunset, Intake.APPROACHING),
        MealLook(R.drawable.ic_moonstar, null),
    )

internal fun mealLook(i: Int): MealLook = mealLooks[i % mealLooks.size]

/** How strong the box behind the picture of a meal is. */
internal const val MEAL_BOX = .11f

@Composable
fun MealBadge(i: Int) {
    val look = mealLook(i)
    val tint = look.tint?.let { intakeColor(it) } ?: MaterialTheme.colorScheme.primary
    Box(
        Modifier.size(38.dp).background(tint.copy(alpha = MEAL_BOX), ControlShape),
        contentAlignment = Alignment.Center,
    ) {
        Glyph(look.image, tint = tint)
    }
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
    open: (Int, Entry?) -> Unit,
) {
    SideEffect { Counts.hit("day " + date) }
    val today = date.toString()
    val entries = d.log.filter { it.date == today }
    val prev = d.log.filter { it.date == date.minusDays(1).toString() }
    var repeat by remember(date) { mutableStateOf<Int?>(null) }
    repeat?.let { category ->
        RepeatMealsDialog(d, date, category, { repeat = null }, save)
    }
    if (date == now.toLocalDate()) note()
    val goals = health.goals(d, date, now)
    Overview(d.withGoals(goals), entries.map { it.n }, sumOpen, toggleSum.takeIf { goals.ledger != null }) {
        goals.ledger?.let { LedgerLines(it, date == now.toLocalDate()) }
    }
    DiaryHealth(d, date, now, health, settled, openHealth, openReports, healthSetup)
    Liner {
        Box(Modifier.weight(1f)) { Heading("Meals") }
        TextAction(quick, edge = Edge.END) {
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
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                        Liner {
                            Row(
                                Modifier.weight(1f)
                                    .clickable(
                                        role = Role.Button,
                                        onClickLabel = if (expanded) "Close" else "Open",
                                    ) { expanded = !expanded }
                                    // Without an arrow, this is how a screen reader knows.
                                    .semantics { stateDescription = if (expanded) "Open" else "Closed" }
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                MealBadge(i)
                                Column(Modifier.weight(1f)) {
                                    Text(name, fontWeight = FontWeight.Bold)
                                    if (items.isNotEmpty()) {
                                        val n = items.map { it.n }
                                        Text(
                                            kcalText(n.sumOf { it.kcal }) + " · " +
                                                n.known(Nutrient.PROTEIN).proteinText(),
                                            color = c.onSurfaceVariant,
                                            fontSize = 13.sp,
                                            lineHeight = 17.sp,
                                        )
                                    }
                                }
                            }
                            // The box, not its touch area, ends where the other cards' text ends.
                            FilledTonalIconButton(
                                { open(i, null) },
                                Modifier.overhang(Edge.END, 4.dp),
                                shape = ControlShape,
                            ) {
                                Icon(Icons.Default.Add, "Add to $name")
                            }
                        }
                        if (expanded) {
                            HorizontalDivider(color = c.outlineVariant)
                            if (items.isEmpty())
                                Box(Modifier.padding(top = 10.dp, bottom = 4.dp)) {
                                    Hint(if (date == now.toLocalDate()) "Nothing logged yet" else "Nothing logged")
                                }
                            items.forEach { e ->
                                key(e.key) {
                                    SwipeRow(remove = { removeEntry(e) }) {
                                        Liner {
                                            Row(
                                                Modifier.weight(1f)
                                                    .clickable { open(i, e) }
                                                    .padding(vertical = 9.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                val f = d.food(e.portion.food)
                                                Artwork(f)
                                                Column(Modifier.weight(1f)) {
                                                    FoodName(f)
                                                    Hint(
                                                        e.portion.label() +
                                                            " · " + kcalText(e.n.kcal)
                                                    )
                                                }
                                                RecipeMark(f)
                                            }
                                            Box {
                                                var menu by remember { mutableStateOf(false) }
                                                IconButton({ menu = true }, Modifier.overhang(Edge.END, 4.dp)) {
                                                    Icon(
                                                        Icons.Default.MoreVert,
                                                        "Actions for " + d.food(e.portion.food).name,
                                                        tint = c.onSurfaceVariant,
                                                    )
                                                }
                                                DropdownMenu(menu, { menu = false }) {
                                                    DropdownMenuItem({ Text("Edit") }, { menu = false; open(i, e) })
                                                    DropdownMenuItem(
                                                        { Text("Delete", color = c.error) },
                                                        { menu = false; removeEntry(e) },
                                                    )
                                                    DropdownMenuItem({ Text("Move to") }, { menu = false; transferEntry(e, false) })
                                                    DropdownMenuItem({ Text("Copy to") }, { menu = false; transferEntry(e, true) })
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            if (prev.any { it.category == i })
                                TextAction({ repeat = i }) {
                                    Text("Repeat yesterday’s " + name.lowercase())
                                }
                        }
                    }
                }
            }
        }
    if (entries.isEmpty() && date <= now.toLocalDate())
        FastLine(today in d.fastedDays(), date == now.toLocalDate()) { saveFast(d.withFast(date, it)) }
    Hint("Starter nutrition is approximate. Check labels and edible weights.")
}

@Composable
fun BottomTabs(tab: Int, go: (Int) -> Unit, add: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Surface(color = c.background) {
        Row(
            Modifier.fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 6.dp, vertical = 6.dp)
                .selectableGroup(),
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
                    Modifier.weight(1f).pressMotion(interaction).selectable(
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
                fontSize = 12.sp,
                lineHeight = 19.sp,
                fontWeight = FontWeight.Medium,
                color = ink,
            )
        }
        if (active) {
            Spacer(
                Modifier.align(Alignment.BottomCenter)
                    .width(17.dp)
                    .height(2.5.dp)
                    .background(ink, BarShape)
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

/** Where a logged food goes, over the Diary: a day up to [today], and below it the meals. A tap on a meal finishes it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EntryDestination(
    diary: Diary,
    entry: Entry,
    duplicate: Boolean,
    enabled: Boolean,
    today: LocalDate,
    close: () -> Unit,
    choose: (LocalDate, Int) -> Unit,
) {
    val from = LocalDate.parse(entry.date)
    var date by remember { mutableStateOf(minOf(from, today)) }
    val c = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = close,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = c.surface,
        shape = BottomSheetShape,
    ) {
        Column(
            Modifier.fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 20.dp)
                .semantics { testTag = "entry destination" },
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Heading(if (duplicate) "Copy to" else "Move to")
            Liner {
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
                    if (i in diary.hidden && i != entry.category) return@forEachIndexed
                    val here = !duplicate && date == from && i == entry.category
                    Row(
                        Modifier.fillMaxWidth()
                            .clip(ControlShape)
                            .clickable(enabled && !here, role = Role.Button) { choose(date, i) }
                            .padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MealBadge(i)
                        Text(
                            name,
                            Modifier.weight(1f),
                            color = if (here) c.onSurfaceVariant else c.onSurface,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (here) Hint("It is here now")
                    }
                }
            }
        }
    }
}
