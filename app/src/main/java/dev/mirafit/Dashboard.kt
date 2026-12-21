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
import androidx.compose.ui.platform.LocalDensity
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

data class FoodArtwork(val resource: Int, val photo: Boolean = false)

// Match ingredient identity rather than arbitrary substrings in preparation details.
fun foodArtwork(f: Food): FoodArtwork {
    val main = tokens(if (f.recipe) f.name else parseTitle(f.name).main)
    fun photo(res: Int) = FoodArtwork(res, true)
    fun icon(res: Int) = FoodArtwork(res)
    if (f.recipe) {
        return when {
            "tikka" in main -> photo(R.drawable.dish_tikka)
            "gravy" in main && "rice" in main -> photo(R.drawable.dish_plate)
            "gravy" in main || "curry" in main -> photo(R.drawable.dish_gravy)
            "coffee" in main -> photo(R.drawable.dish_cup)
            "oat" in main -> photo(R.drawable.dish_bowl)
            else -> icon(R.drawable.ic_cookingpot)
        }
    }
    return when {
        main in listOf(listOf("egg"), listOf("chicken", "egg")) -> photo(R.drawable.dish_egg)
        main == listOf("rice") ||
            main == listOf("white", "rice") ||
            main == listOf("brown", "rice") -> photo(R.drawable.dish_rice)
        main == listOf("coffee") -> photo(R.drawable.dish_cup)
        main == listOf("oat") || main == listOf("oatmeal") -> photo(R.drawable.dish_bowl)
        main in
            listOf(listOf("chicken"), listOf("chicken", "thigh"), listOf("chicken", "breast")) ->
            icon(R.drawable.ic_drumstick)
        main in
            listOf(
                listOf("milk"),
                listOf("chocolate", "milk"),
                listOf("whole", "milk"),
                listOf("skim", "milk"),
                listOf("milk", "powder"),
            ) -> icon(R.drawable.ic_milk)
        main == listOf("apple") -> icon(R.drawable.ic_apple)
        main == listOf("oil") || main.lastOrNull() == "oil" -> icon(R.drawable.ic_droplet)
        main == listOf("mint") || main == listOf("coriander") -> icon(R.drawable.ic_leaf)
        main == listOf("cashew") || main == listOf("cashew", "nut") -> icon(R.drawable.ic_nut)
        main == listOf("wheat") || main == listOf("wheat", "flour") -> icon(R.drawable.ic_wheat)
        main == listOf("chili") -> icon(R.drawable.ic_flame)
        else -> icon(R.drawable.ic_salad)
    }
}

@Composable
fun Artwork(f: Food, size: Int = 44) {
    val art = remember(f.name, f.recipe) { foodArtwork(f) }
    val c = MaterialTheme.colorScheme
    Box(
        Modifier.size(size.dp).background(c.surfaceVariant, RoundedCornerShape(14.dp)),
        contentAlignment = Alignment.Center,
    ) {
        if (art.photo) Image(painterResource(art.resource), null, Modifier.fillMaxSize())
        else Glyph(art.resource, size = size / 2, tint = c.secondary)
    }
}

@Composable
fun SwipeRow(enabled: Boolean = true, remove: () -> Unit, content: @Composable () -> Unit) {
    val threshold = with(LocalDensity.current) { 80.dp.toPx() }
    var x by remember { mutableFloatStateOf(0f) }
    val action by rememberUpdatedState(remove)
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp))) {
        if (x < 0)
            Box(
                Modifier.matchParentSize()
                    .background(MaterialTheme.colorScheme.errorContainer)
                    .padding(end = 12.dp),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Icon(Icons.Default.Delete, null, tint = MaterialTheme.colorScheme.onErrorContainer)
            }
        Box(
            Modifier.fillMaxWidth()
                .offset { IntOffset(x.roundToInt(), 0) }
                .then(
                    if (enabled)
                        Modifier.pointerInput(threshold) {
                            detectHorizontalDragGestures(
                                onDragEnd = {
                                    val erase = x <= -threshold
                                    x = 0f
                                    if (erase) action()
                                },
                                onDragCancel = { x = 0f },
                            ) { change, delta ->
                                change.consume()
                                x = (x + delta).coerceIn(-threshold * 1.5f, 0f)
                            }
                        }
                    else Modifier
                )
                .background(MaterialTheme.colorScheme.surface)
        ) {
            content()
        }
    }
}

internal fun Modifier.swipeDiaryDay(date: LocalDate, move: (LocalDate) -> Unit): Modifier =
    horizontalSwipe(date) { right -> move(date.plusDays(if (right) -1 else 1)) }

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

@Composable
fun Week(d: Diary, date: LocalDate, today: LocalDate, move: (LocalDate) -> Unit) {
    val start = if (date >= today.minusDays(6)) today.minusDays(6) else date.minusDays(6)
    val sums = remember(d.log, start) { Report(d, start, start.plusDays(6)).days }
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().semantics { testTag = "Diary week strip" }) {
        repeat(7) { i ->
            val day = start.plusDays(i.toLong())
            val selected = date == day
            val dayColor = if (selected) c.onPrimaryContainer else c.onBackground
            Column(
                Modifier.weight(1f)
                    .clip(RoundedCornerShape(15.dp))
                    .background(if (selected) c.primaryContainer else Color.Transparent)
                    .selectable(selected, role = Role.Tab) { move(day) }
                    .semantics { contentDescription = day.toString() }
                    .padding(vertical = 7.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    day.format(DateTimeFormatter.ofPattern("EEE")),
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = if (selected) dayColor else c.onSurfaceVariant,
                )
                Text(day.dayOfMonth.toString(), fontWeight = FontWeight.Bold, color = dayColor)
                val v = sums[day.toString()]?.kcal ?: 0.0
                val progress = intakeColor(level(v, d.goal), bar = true)
                Box(
                    Modifier.padding(top = 4.dp)
                        .width(22.dp)
                        .height(3.dp)
                        .clip(CircleShape)
                        .background(
                            if (progress == Color(0xFFEB6000)) Color.White else c.outlineVariant
                        )
                ) {
                    if (v > 0)
                        Box(
                            Modifier.fillMaxHeight()
                                .fillMaxWidth((v / d.goal).coerceIn(.04, 1.0).toFloat())
                                .background(progress)
                        )
                }
            }
        }
    }
}

@Composable
fun MealBadge(i: Int) {
    val tint =
        when (i % 6) {
            0,
            4 -> intakeColor(Intake.APPROACHING)
            3,
            5 -> MaterialTheme.colorScheme.primary
            else -> intakeColor(Intake.OPEN)
        }
    Box(
        Modifier.size(36.dp).background(tint.copy(alpha = .11f), RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Glyph(
            listOf(
                R.drawable.ic_sunrise,
                R.drawable.ic_apple,
                R.drawable.ic_sun,
                R.drawable.ic_coffee,
                R.drawable.ic_sunset,
                R.drawable.ic_moonstar,
            )[i % 6],
            tint = tint,
        )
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
            TextButton({
                close()
                save(diary.repeat(date, category))
            }, enabled = copied.isNotEmpty()) { Text("Repeat") }
        },
        dismissButton = { TextButton(close) { Text("Cancel") } },
    )
}

@Composable
internal fun Daily(
    d: Diary,
    date: LocalDate,
    now: ZonedDateTime,
    save: (Diary) -> Unit,
    quick: () -> Unit,
    openHealth: () -> Unit,
    openSleep: () -> Unit,
    openReports: () -> Unit,
    removeEntry: (Entry) -> Unit,
    transferEntry: (Entry, Boolean) -> Unit,
    healthSetup: HealthSetup? = null,
    open: (Int, Entry?) -> Unit,
) {
    val today = date.toString()
    val entries = d.log.filter { it.date == today }
    val prev = d.log.filter { it.date == date.minusDays(1).toString() }
    var repeat by remember(date) { mutableStateOf<Int?>(null) }
    repeat?.let { category ->
        RepeatMealsDialog(d, date, category, { repeat = null }, save)
    }
    Overview(d, entries.map { it.n }.total())
    DiaryHealth(d, date, now, openSleep, openHealth, openReports, healthSetup)
    Liner {
        Box(Modifier.weight(1f)) { Heading("Meals") }
        TextButton(quick) {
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
                Surface(shape = RoundedCornerShape(18.dp)) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
                        Liner {
                            Row(
                                Modifier.weight(1f)
                                    .clickable {
                                        if (items.isEmpty()) open(i, null) else expanded = !expanded
                                    }
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                MealBadge(i)
                                Column(Modifier.weight(1f)) {
                                    Text(name, fontWeight = FontWeight.Bold)
                                    if (items.isNotEmpty()) {
                                        val n = items.map { it.n }.total()
                                        Text(
                                            "${n.kcal.roundToInt()} kcal · ${grams(n.knownProtein)} protein",
                                            color = c.onSurfaceVariant,
                                            fontSize = 13.sp,
                                            lineHeight = 17.sp,
                                        )
                                    }
                                }
                                if (items.isNotEmpty())
                                    Icon(
                                        if (expanded) Icons.Default.KeyboardArrowUp
                                        else Icons.Default.KeyboardArrowDown,
                                        if (expanded) "Collapse $name" else "Expand $name",
                                        Modifier.size(19.dp),
                                    )
                            }
                            FilledTonalIconButton(
                                { open(i, null) },
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Icon(Icons.Default.Add, "Add to $name")
                            }
                        }
                        if (expanded && items.isNotEmpty()) {
                            HorizontalDivider(color = c.outlineVariant)
                            items.forEach { e ->
                                key(e.key) {
                                    Liner {
                                        Row(
                                            Modifier.weight(1f)
                                                .clickable { open(i, e) }
                                                .padding(vertical = 9.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            val f = d.food(e.portion.food)
                                            Artwork(f, 36)
                                            Column {
                                                FoodName(f)
                                                Hint(
                                                    e.portion.label() +
                                                        " · ${e.n.kcal.roundToInt()} kcal"
                                                )
                                            }
                                        }
                                        Box {
                                            var menu by remember { mutableStateOf(false) }
                                            IconButton({ menu = true }) {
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
                            if (prev.any { it.category == i })
                                TextButton({ repeat = i }) {
                                    Text("Repeat yesterday’s " + name.lowercase())
                                }
                        }
                    }
                }
            }
        }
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
                shape = RoundedCornerShape(16.dp),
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
                    .background(ink, CircleShape)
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EntryDestination(
    diary: Diary,
    entry: Entry,
    duplicate: Boolean,
    choose: (LocalDate, Int) -> Unit,
) {
    val originalDate = LocalDate.parse(entry.date)
    var date by remember { mutableStateOf(originalDate) }
    var category by remember { mutableIntStateOf(entry.category) }
    var calendar by remember { mutableStateOf(false) }
    Panel {
        FoodName(diary.food(entry.portion.food))
        Hint(entry.portion.label())
        Liner {
            IconButton({ date = date.minusDays(1) }) {
                Icon(Icons.Default.KeyboardArrowLeft, "Previous date")
            }
            TextButton({ calendar = true }, Modifier.weight(1f)) {
                Text(date.format(DateTimeFormatter.ofPattern("MMM d, yyyy")))
            }
            IconButton({ date = date.plusDays(1) }) {
                Icon(Icons.Default.KeyboardArrowRight, "Next date")
            }
        }
        Chips(diary.categories, category) { category = it }
        Action(
            if (duplicate) "Copy food" else "Move food",
            duplicate || date != originalDate || category != entry.category,
        ) {
            choose(date, category)
        }
    }
    if (calendar) {
        val picker = rememberDatePickerState(initialSelectedDateMillis = date.toEpochDay() * 86400000L)
        DatePickerDialog(
            onDismissRequest = { calendar = false },
            confirmButton = {
                TextButton({
                    picker.selectedDateMillis?.let { date = LocalDate.ofEpochDay(it / 86400000L) }
                    calendar = false
                }) { Text("Select date") }
            },
            dismissButton = { TextButton({ calendar = false }) { Text("Cancel") } },
        ) { DatePicker(picker) }
    }
}
