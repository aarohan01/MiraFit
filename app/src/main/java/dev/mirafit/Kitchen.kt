package dev.mirafit

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import java.time.LocalDate
import kotlin.math.roundToInt

@Composable
fun Catalog(d: Diary, choose: (Food) -> Unit, create: ((Boolean) -> Unit)? = null) {
    var search by remember { mutableStateOf("") }
    var kind by remember { mutableIntStateOf(0) }
    Input("Find a food or meal", search) { search = it }
    if (search.isBlank())
        Chips(listOf("All", "Recipes", "Foods", "Favorites", "Recent"), kind) { kind = it }
    val recent = d.log.asReversed().map { it.portion.food }.distinct()
    val items =
        (if (kind == 4) recent.map { d.food(it) } else d.foods.asReversed())
            .filter {
                !it.deleted &&
                    when (kind) {
                        1 -> it.recipe
                        2 -> !it.recipe
                        3 -> it.key in d.favorites
                        else -> true
                    }
            }
            .matched(search)
    if (create != null)
        Liner {
            TextButton({ create(false) }) { Text("New ingredient") }
            TextButton({ create(true) }) { Text("Scan label") }
        }
    if (search.isNotBlank()) {
        val groups = sharedFoodSearch(d.foods, search)
        GroupedFoodResults(groups, search) { f, _ ->
            CatalogSearchRow(f, { choose(f) }) {
                IconButton({ choose(f) }) { Icon(Icons.Default.Add, "Choose " + f.name) }
            }
        }
        return
    }
    if (items.isEmpty()) Hint("No matches. Try another name or scan the package.")
    var limit by remember(kind, search) { mutableIntStateOf(60) }
    val found = items
    found.take(limit).forEachIndexed { i, f ->
        Panel {
            Liner {
                Column(Modifier.weight(1f).clickable { choose(f) }.padding(vertical = 5.dp)) {
                    FoodName(f)
                    val u = f.units.entries.first()
                    val per = if (f.recipe) f.n * (1.0 / u.value) else f.n
                    val basis = if (f.recipe) "1 " + u.key else u.value.f() + " " + u.key
                    Hint(
                        basis +
                            "  ·  " +
                            per.kcal.roundToInt() +
                            " kcal  ·  " +
                            grams(per.protein) +
                            " protein"
                    )
                }
                IconButton({ choose(f) }) { Icon(Icons.Default.Add, "Choose " + f.name) }
            }
        }
    }
    if (found.size > limit) TextButton({ limit += 40 }) { Text("Show more") }
}

@Composable
fun Quantity(f: Food, original: Portion?, action: String, submit: (Portion) -> Unit) {
    PortionEditor(f, original, action, submit)
}

@Composable
fun LogForm(
    d: Diary,
    date: LocalDate,
    cat: Int,
    initial: Food?,
    defaultPortion: Portion?,
    edit: Entry?,
    onSave: (Food, Portion, Int, LocalDate, Boolean) -> Unit,
    remove: () -> Unit,
) {
    var food by remember { mutableStateOf(initial) }
    var category by remember { mutableIntStateOf(cat) }
    var day by remember { mutableStateOf(date) }
    var copy by remember { mutableStateOf(false) }
    DateStrip(day) { day = it }
    Chips(d.categories, category) { category = it }
    val f = food
    if (f == null) Catalog(d, { food = it })
    else
        Panel {
            if (edit != null)
                Chips(listOf("Edit", "Copy as new"), if (copy) 1 else 0) { copy = it == 1 }
            Quantity(
                f,
                (edit?.portion ?: defaultPortion)?.takeIf { it.food == f.key },
                if (edit == null || copy) "Log portion" else "Save entry",
            ) {
                onSave(f, it, category, day, copy)
            }
            TextButton({ food = null }) { Text("Choose another food") }
            if (edit != null && !copy) TextButton(remove) { Text("Remove entry") }
        }
}

@Composable
fun FoodEditor(
    base: Food?,
    scan: Boolean = false,
    existing: List<Food> = emptyList(),
    submit: (Food) -> Unit,
) {
    val initial = base?.let { parseTitle(it.name) }
    var showScan by remember { mutableStateOf(scan) }
    var brand by remember { mutableStateOf(initial?.brand ?: "") }
    var details by remember { mutableStateOf(initial?.traits ?: "") }
    var scanned by remember { mutableStateOf(false) }
    var checked by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf(initial?.main?.let { it + " copy" } ?: "") }
    var unit by remember { mutableStateOf(base?.units?.keys?.first() ?: "g") }
    var count by remember { mutableStateOf(base?.units?.values?.first()?.f() ?: "100") }
    var weight by remember {
        mutableStateOf(if (unit == "g") "" else base?.units?.get("g")?.f() ?: "")
    }
    var extraUnit by remember { mutableStateOf("") }
    var extraAmount by remember { mutableStateOf("") }
    var label by remember { mutableStateOf(base?.note ?: "Package label") }
    val fields = remember {
        mutableStateListOf(
            base?.n?.kcal?.f() ?: "",
            base?.n?.protein?.f() ?: "",
            base?.n?.carbs?.f() ?: "",
            base?.n?.fat?.f() ?: "",
            base?.n?.fiber?.f() ?: "",
        )
    }
    var conflict by remember { mutableStateOf<LabelDraft?>(null) }
    fun merge(draft: LabelDraft, replace: Boolean) {
        val changed =
            draft.amount.isNotBlank() &&
                draft.unit.isNotBlank() &&
                (unit != draft.unit || count.toDoubleOrNull() != draft.amount.toDoubleOrNull())
        if (changed && replace) {
            count = draft.amount
            unit = draft.unit
            weight = ""
            draft.nutrients.forEachIndexed { i, v -> fields[i] = v }
        } else if (!changed)
            draft.nutrients.forEachIndexed { i, v ->
                if (v.isNotBlank() && (replace || fields[i].isBlank())) fields[i] = v
            }
        checked = false
    }
    conflict?.let { draft ->
        AlertDialog(
            onDismissRequest = { conflict = null },
            title = { Text("Review rescan") },
            text = {
                Text(
                    "The new scan differs from your current values or reference amount. Keep your edits, or use the new readings. Missing readings are kept only if the reference amount is unchanged."
                )
            },
            confirmButton = {
                TextButton({
                    merge(draft, true)
                    conflict = null
                }) {
                    Text("Use new readings")
                }
            },
            dismissButton = {
                TextButton({
                    merge(draft, false)
                    conflict = null
                }) {
                    Text("Keep edits")
                }
            },
        )
    }
    if (!showScan) TextButton({ showScan = true }) { Text("Scan nutrition label") }
    if (showScan)
        LabelScanner(autoOpen = scan) { draft, front ->
            if (draft.title.main.isNotBlank() && (front || name.isBlank())) name = draft.title.main
            if (draft.title.brand.isNotBlank() && (front || brand.isBlank()))
                brand = draft.title.brand
            if (draft.title.traits.isNotBlank() && (front || details.isBlank()))
                details = draft.title.traits
            if (!front) {
                val hadValues = fields.any { it.isNotBlank() }
                val changed =
                    draft.amount.isNotBlank() &&
                        draft.unit.isNotBlank() &&
                        (unit != draft.unit ||
                            count.toDoubleOrNull() != draft.amount.toDoubleOrNull())
                val differs =
                    draft.nutrients.indices.any { i ->
                        draft.nutrients[i].isNotBlank() &&
                            fields[i].isNotBlank() &&
                            draft.nutrients[i].toDoubleOrNull() != fields[i].toDoubleOrNull()
                    }
                if (!hadValues && draft.amount.isBlank()) {
                    count = ""
                    unit = ""
                }
                if (hadValues && (changed || differs)) conflict = draft else merge(draft, true)
                scanned = true
                checked = false
                label = "Package label · reviewed scan"
            }
        }
    Panel {
        Input("Ingredient name", name) { name = it }
        Input("Brand (optional)", brand) { brand = it }
        Input("Details, e.g. raw, skinless", details) { details = it }
        if (name.isNotBlank()) {
            val t = formatLabel(name, brand, details)
            Text(t.first, fontWeight = FontWeight.Bold)
            if (t.second.isNotBlank()) Hint(t.second)
        }
        Heading("Reference amount")
        Liner {
            Input("Reference amount", count, true, Modifier.weight(1f)) { count = it }
            Input("Unit, e.g. g, ml, slice", unit, m = Modifier.weight(1f)) { unit = it }
        }
        if (unit.trim() != "g") Input("Equivalent grams (optional)", weight, true) { weight = it }
        TextButton({
            if (extraUnit.isBlank()) extraUnit = "portion"
            else {
                extraUnit = ""
                extraAmount = ""
            }
        }) {
            Text(if (extraUnit.isBlank()) "Add custom portion" else "Remove custom portion")
        }
        if (extraUnit.isNotBlank())
            Liner {
                Input("Custom unit", extraUnit, m = Modifier.weight(1f)) { extraUnit = it }
                Input("Units per reference", extraAmount, true, Modifier.weight(1f)) {
                    extraAmount = it
                }
            }
    }
    Panel {
        Heading("Nutrition per reference")
        listOf(
                "Calories (kcal)",
                "Protein (g)",
                "Carbohydrate (g)",
                "Fat (g)",
                "Fiber (g, optional)",
            )
            .forEachIndexed { i, t -> Input(t, fields[i], true) { fields[i] = it } }
        Input("Source", label) { label = it }
    }
    val ready =
        runCatching {
                val u = unit.trim()
                val units = linkedMapOf(u to count.toDouble())
                if (u != "g" && weight.isNotBlank()) units["g"] = weight.toDouble()
                if (extraUnit.isNotBlank()) {
                    require(extraUnit.trim() !in units)
                    units[extraUnit.trim()] = extraAmount.toDouble()
                }
                require(name.trim().trim('.').isNotBlank())
                Food(
                        name = formatLabel(name, brand, details).stored(),
                        n =
                            Nutrition(
                                fields[0].toDouble(),
                                fields[1].toDouble(),
                                fields[2].toDouble(),
                                fields[3].toDouble(),
                                fields[4].takeIf { it.isNotBlank() }?.toDouble(),
                            ),
                        units = units,
                        note = label,
                    )
                    .withPortions()
                    .also { it.check() }
            }
            .getOrNull()
    if (scanned)
        Liner {
            Checkbox(checked, { checked = it })
            Text("I checked the amount and nutrients against the package.")
        }
    var duplicate by remember { mutableStateOf<Food?>(null) }
    duplicate?.let { old ->
        AlertDialog(
            onDismissRequest = { duplicate = null },
            title = { Text("Ingredient already exists") },
            text = {
                Text(
                    "Use the saved ingredient or save this label as a separate ingredient. Existing recipes and logs will not be overwritten."
                )
            },
            confirmButton = {
                TextButton({
                    duplicate = null
                    submit(old)
                }) {
                    Text("Use existing")
                }
            },
            dismissButton = {
                TextButton({
                    duplicate = null
                    ready?.let(submit)
                }) {
                    Text("Save a copy")
                }
            },
        )
    }
    Action("Save ingredient", ready != null && (!scanned || checked)) {
        val f = ready!!
        val old =
            existing.firstOrNull { !it.deleted && !it.recipe && tokens(it.name) == tokens(f.name) }
        if (old != null) duplicate = old else submit(f)
    }
}
