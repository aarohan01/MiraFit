package dev.mirafit

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlin.math.*

@Composable
fun DeleteDialog(target: Food, close: () -> Unit, yes: () -> Unit) {
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Delete recipe?") },
        text = {
            Text(
                "Remove “" +
                    target.name +
                    "” from your kitchen? Earlier meals and recipes using it keep their ingredients and nutrition."
            )
        },
        confirmButton = {
            TextButton(yes) { Text("Delete recipe", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(close) { Text("Cancel") } },
    )
}

@Composable
fun Kitchen(
    d: Diary,
    save: (Diary) -> Unit,
    view: (Food) -> Unit,
    create: (Boolean) -> Unit,
    initialSection: Int = 0,
    keyboardVisible: Boolean = false,
) {
    var section by remember { mutableIntStateOf(initialSection) }
    var search by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf<Food?>(null) }
    pending?.let { f ->
        DeleteDialog(f, { pending = null }) {
            pending = null
            save(d.deleteRecipe(f.key))
        }
    }
    val global = search.isNotBlank() && section != 3
    Column(
        Modifier.fillMaxSize().padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (!keyboardVisible)
            Chips(
                listOf("Recipes", "Foods", "Favorites", "USDA search"),
                if (global) -1 else section,
                flat = true,
            ) {
                section = it
                search = ""
            }
        if (section == 3) {
            Lookup(d, save, view)
            return@Column
        }
        Input("Search your kitchen", search) { search = it }
        val scroll = rememberScrollState()
        LaunchedEffect(search, section) { scroll.scrollTo(0) }
        Column(
            Modifier.weight(1f)
                .fillMaxWidth()
                .verticalScroll(scroll)
                .semantics { testTag = "kitchen results" }
                .padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (global) {
                val groups = sharedFoodSearch(d.foods, search)
                GroupedFoodResults(groups, search) { f, saved ->
                    if (saved) {
                        SwipeRow(f.recipe, remove = { pending = f }) {
                            CatalogSearchRow(f, { view(f) }) {
                                IconButton(
                                    { save(d.copy(favorites = d.favorites.toggle(f.key))) },
                                    Modifier.size(40.dp),
                                ) {
                                    Icon(
                                        if (f.key in d.favorites) Icons.Default.Favorite
                                        else Icons.Default.FavoriteBorder,
                                        "Favorite " + f.name,
                                        Modifier.size(19.dp),
                                        if (f.key in d.favorites) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (f.recipe)
                                    IconButton({ pending = f }, Modifier.size(40.dp)) {
                                        Icon(
                                            Icons.Default.Delete,
                                            "Delete " + f.name,
                                            Modifier.size(19.dp),
                                        )
                                    }
                            }
                        }
                    } else {
                        CatalogSearchRow(f, { view(f) }) { SaveCatalogFood(d, f, save) }
                    }
                }
                TextButton({ create(true) }) { Text("Scan a missing ingredient") }
                return@Column
            }
            val results =
                remember(d, section, search) {
                    d.foods
                        .asReversed()
                        .filter {
                            !it.deleted &&
                                (global ||
                                    when (section) {
                                        0 -> it.recipe
                                        1 -> !it.recipe && !it.catalogOnly
                                        else -> it.key in d.favorites
                                    })
                        }
                        .matched(search)
                }
            if (results.isEmpty()) Hint("No matching items")
            var limit by remember(section, search) { mutableIntStateOf(40) }
            results.take(limit).forEach { f ->
                key(f.key) {
                    SwipeRow(f.recipe, remove = { pending = f }) {
                        Row(
                            Modifier.padding(start = 10.dp, end = 2.dp, top = 9.dp, bottom = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                Modifier.weight(1f).clickable { view(f) },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(9.dp),
                            ) {
                                Artwork(f, if (f.recipe) 44 else 36)
                                val p = f.standard()
                                val n = p.of(f)
                                Column(Modifier.weight(1f)) {
                                    FoodName(f)
                                    Text(
                                        p.label() +
                                            " · " +
                                            (if (f.recipe) ""
                                            else n.kcal.roundToInt().toString() + " kcal · ") +
                                            grams(n.protein) +
                                            " protein",
                                        fontSize = 13.sp,
                                        lineHeight = 17.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (f.recipe)
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(
                                            n.kcal.roundToInt().toString(),
                                            fontWeight = FontWeight.Bold,
                                        )
                                        Hint("kcal")
                                    }
                            }
                            IconButton(
                                { save(d.copy(favorites = d.favorites.toggle(f.key))) },
                                Modifier.size(40.dp),
                            ) {
                                Icon(
                                    if (f.key in d.favorites) Icons.Default.Favorite
                                    else Icons.Default.FavoriteBorder,
                                    "Favorite " + f.name,
                                    Modifier.size(19.dp),
                                    if (f.key in d.favorites) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (f.recipe)
                                IconButton({ pending = f }, Modifier.size(40.dp)) {
                                    Icon(
                                        Icons.Default.Delete,
                                        "Delete " + f.name,
                                        Modifier.size(19.dp),
                                        MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                        }
                    }
                }
            }
            if (results.size > limit) TextButton({ limit += 40 }) { Text("Show more") }
        }
    }
}

@Composable
fun Breakdown(d: Diary, f: Food, scale: Double, depth: Int = 0) {
    d.breakdown(f, scale).forEachIndexed { i, e ->
        key(f.key, i) {
            var expanded by remember { mutableStateOf(false) }
            val child = e.food
            Column(
                Modifier.fillMaxWidth()
                    .then(
                        if (child.recipe) Modifier.clickable { expanded = !expanded } else Modifier
                    )
                    .padding(vertical = 6.dp)
            ) {
                Liner {
                    if (depth < 2) Artwork(child, 34)
                    Column(Modifier.weight(1f)) {
                        FoodName(child, size = 14)
                        Hint(
                            e.portion.label() +
                                " · " +
                                (e.share * 100).roundToInt() +
                                "% of calories"
                        )
                    }
                    Text("${e.kcal.roundToInt()} kcal", fontSize = 13.sp)
                    if (child.recipe)
                        Icon(
                            if (expanded) Icons.Default.KeyboardArrowUp
                            else Icons.Default.KeyboardArrowDown,
                            if (expanded) "Collapse " + child.name else "Expand " + child.name,
                            Modifier.size(18.dp),
                        )
                }
                Box(
                    Modifier.padding(top = 7.dp)
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Box(
                        Modifier.fillMaxHeight()
                            .fillMaxWidth(e.share.toFloat().coerceIn(0f, 1f))
                            .background(intakeColor(Intake.OPEN))
                    )
                }
            }
            if (expanded)
                Column(Modifier.padding(start = if (depth < 3) 12.dp else 0.dp)) {
                    Breakdown(d, child, e.scale, depth + 1)
                }
        }
    }
}

@Composable
fun Detail(d: Diary, f: Food, log: (Portion) -> Unit, edit: (Boolean) -> Unit, remove: () -> Unit) {
    var batch by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf(false) }
    if (pending)
        DeleteDialog(f, { pending = false }) {
            pending = false
            remove()
        }
    val p = if (batch) Portion(f.key, 1.0, "batch") else f.standard()
    val unit = f.units.keys.first()
    val n = p.of(f)
    Liner {
        Artwork(f, 75)
        Column(Modifier.weight(1f)) {
            FoodName(f, size = 22)
            Hint(
                if (f.recipe)
                    f.units.getValue(unit).f() +
                        " " +
                        unit +
                        (if (f.units[unit] == 1.0) "" else "s") +
                        " per recipe" +
                        (f.units["g"]?.let { " · " + it.f() + " g" } ?: "")
                else p.label()
            )
        }
    }
    if (f.recipe)
        Chips(listOf("Per $unit", "Whole recipe"), if (batch) 1 else 0) { batch = it == 1 }
    Panel {
        Heading("${n.kcal.roundToInt()} kcal")
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                NameAndValue("Protein", grams(n.protein))
                NameAndValue("Fat", grams(n.fat))
            }
            Column(Modifier.weight(1.2f)) {
                NameAndValue("Carbohydrates", grams(n.carbs))
                NameAndValue("Fiber", grams(n.fiber))
            }
        }
    }
    Action(if (batch) "Log whole recipe" else "Log portion") { log(p) }
    if (f.recipe) {
        Liner {
            Box(Modifier.weight(1f)) { Heading("Ingredients") }
            TextButton({ edit(false) }) { Text("Edit") }
        }
        Panel { Breakdown(d, f, 1.0 / f.units.getValue(p.unit)) }
        Liner {
            TextButton({ edit(true) }) { Text("Duplicate") }
            Spacer(Modifier.weight(1f))
            TextButton({ pending = true }) {
                Text("Delete recipe", color = MaterialTheme.colorScheme.error)
            }
        }
    } else {
        Hint(f.note)
        TextButton({ edit(true) }) { Text("Copy and edit food") }
    }
}
