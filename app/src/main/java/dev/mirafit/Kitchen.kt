package dev.mirafit

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import java.time.LocalDate

@Composable
fun Catalog(d: Diary, choose: (Food) -> Unit, create: ((Boolean) -> Unit)? = null) {
    var search by remember { mutableStateOf("") }
    var kind by remember { mutableIntStateOf(0) }
    InlineSearch(search, { search = it }, placeholder = "Find a food or meal")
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
            TextAction({ create(false) }) { Text("New ingredient") }
            TextAction({ create(true) }) { Text("Scan label") }
        }
    if (search.isNotBlank()) {
        val groups = sharedFoodSearch(d.foods, search)
        GroupedFoodResults(groups, search) { f, _ ->
            CatalogSearchRow(f, { choose(f) }) {
                EdgeIcon({ choose(f) }, Edge.END, 5.dp) { Icon(Icons.Default.Add, "Choose " + f.name) }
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
                    val p = f.standard()
                    val per = p.of(f)
                    Hint(
                        p.label() +
                            "  ·  " +
                            kcalText(per.kcal) +
                            "  ·  " +
                            grams(per.protein) +
                            " protein"
                    )
                }
                EdgeIcon({ choose(f) }, Edge.END, 5.dp) { Icon(Icons.Default.Add, "Choose " + f.name) }
            }
        }
    }
    if (found.size > limit) TextAction({ limit += 40 }) { Text("Show more") }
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
    onSave: (Food, Portion, Int, LocalDate) -> Unit,
) {
    var food by remember { mutableStateOf(initial) }
    var category by remember { mutableIntStateOf(cat) }
    var day by remember { mutableStateOf(date) }
    if (edit == null) {
        DateStrip(day) { day = it }
        Chips(d.categories, category) { category = it }
    } else {
        Hint(d.categories[edit.category] + " · " + LocalDate.parse(edit.date).named())
    }
    val f = food
    if (f == null) Catalog(d, { food = it })
    else
        Panel {
            Quantity(
                f,
                (edit?.portion ?: defaultPortion)?.takeIf { it.food == f.key },
                if (edit == null) "Log portion" else "Save entry",
            ) {
                onSave(f, it, category, day)
            }
            TextAction({ food = null }) { Text(if (edit == null) "Choose another food" else "Replace food") }
        }
}

@Composable
fun FoodEditor(
    base: Food?,
    scan: Boolean = false,
    existing: List<Food> = emptyList(),
    guard: LeaveGuard? = null,
    offerPhoto: Boolean = false,
    submit: (Food) -> Unit,
) {
    val initial = base?.let { parseTitle(it.name) }
    var showScan by remember { mutableStateOf(scan) }
    var brand by remember { mutableStateOf(initial?.brand ?: "") }
    var details by remember { mutableStateOf(initial?.traits ?: "") }
    var scanned by remember { mutableStateOf(false) }
    var checked by remember { mutableStateOf(false) }
    val initialName = initial?.main?.let { it + " copy" }.orEmpty()
    var name by remember { mutableStateOf(initialName) }
    var icon by remember { mutableStateOf(base?.icon) }
    var packagePhoto by remember { mutableStateOf<String?>(null) }
    var offered by remember { mutableStateOf<Food?>(null) }
    val initialUnits = remember { base?.servingUnits().orEmpty() }
    val serving = remember { ServingUnits(initialUnits) }
    var custom by remember { mutableStateOf(false) }
    var extraUnit by remember { mutableStateOf("") }
    var extraAmount by remember { mutableStateOf("") }
    var label by remember { mutableStateOf(base?.note ?: "Package label") }
    val initialFields = remember {
        listOf(base?.n?.kcal, base?.n?.protein, base?.n?.carbs, base?.n?.fat, base?.n?.fiber)
            .map { it?.f().orEmpty() }
    }
    val fields = remember { mutableStateListOf<String>().apply { addAll(initialFields) } }
    guard?.Watch(
        name != initialName ||
            brand != initial?.brand.orEmpty() ||
            details != initial?.traits.orEmpty() ||
            icon != base?.icon ||
            fields.toList() != initialFields ||
            serving.added.toList() != initialUnits
    )
    var conflict by remember { mutableStateOf<LabelDraft?>(null) }
    fun scannedAmount(draft: LabelDraft): UnitAmount? {
        val unit = draft.unit.trim()
        val amount = draft.amount.toDoubleOrNull()?.takeIf { it.positive() } ?: return null
        if (unit.isEmpty()) return null
        return UnitAmount(unit.lowercase().takeIf { it in standardUnits } ?: unit, amount)
    }
    fun merge(draft: LabelDraft, replace: Boolean) {
        val amount = scannedAmount(draft)
        val changed = amount != null && amount != serving.reference
        if (changed && replace) {
            serving.replace(amount!!)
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
                DialogAction({
                    merge(draft, true)
                    conflict = null
                }) {
                    Text("Use new readings")
                }
            },
            dismissButton = {
                DialogAction({
                    merge(draft, false)
                    conflict = null
                }) {
                    Text("Keep edits")
                }
            },
        )
    }
    // A new ingredient starts with its name. A scan or a copy brings one along.
    val nameField = remember { FocusRequester() }
    StartTyping(nameField, !scan && base == null)
    if (!showScan) TextAction({ showScan = true }) { Text("Scan nutrition label") }
    if (showScan)
        LabelScanner(autoOpen = scan, packagePhoto = { packagePhoto = it }) { draft, front ->
            if (draft.title.main.isNotBlank() && (front || name.isBlank())) name = draft.title.main
            if (draft.title.brand.isNotBlank() && (front || brand.isBlank()))
                brand = draft.title.brand
            if (draft.title.traits.isNotBlank() && (front || details.isBlank()))
                details = draft.title.traits
            if (!front) {
                val hadValues = fields.any { it.isNotBlank() }
                val amount = scannedAmount(draft)
                val changed = amount != null && amount != serving.reference
                val differs =
                    draft.nutrients.indices.any { i ->
                        draft.nutrients[i].isNotBlank() &&
                            fields[i].isNotBlank() &&
                            draft.nutrients[i].toDoubleOrNull() != fields[i].toDoubleOrNull()
                    }
                if (!hadValues && amount == null) serving.clear()
                if (hadValues && (changed || differs)) conflict = draft else merge(draft, true)
                scanned = true
                checked = false
                label = "Package label · reviewed scan"
            }
        }
    Panel {
        Liner {
            EditablePicture(icon, remember(name) { foodIcon(name, false) }, 52) { icon = it }
            Input("Ingredient name", name, m = Modifier.weight(1f).focusRequester(nameField)) { name = it }
        }
        Input("Brand (optional)", brand) { brand = it }
        // The wheels for the amount come next, so the keyboard makes room until an amount is added.
        Input(
            "Details, e.g. raw, skinless",
            details,
            enter = if (serving.reference == null) Enter.CLOSE else Enter.NEXT,
        ) {
            details = it
        }
        if (name.isNotBlank()) {
            val t = formatLabel(name, brand, details)
            Text(t.first, fontWeight = FontWeight.Bold)
            if (t.second.isNotBlank()) Hint(t.second)
        }
    }
    val reference = serving.reference
    Panel {
        ServingUnitsEditor(serving)
        val unitField = remember { FocusRequester() }
        TextAction({
            custom = !custom
            extraUnit = if (custom) "portion" else ""
            extraAmount = ""
        }) {
            Text(if (custom) "Remove custom portion" else "Add custom portion")
        }
        if (custom) {
            Liner {
                Input("Custom unit", extraUnit, m = Modifier.weight(1f).focusRequester(unitField), replace = true) {
                    extraUnit = it
                }
                Input("How many", extraAmount, true, Modifier.weight(1f)) { extraAmount = it }
            }
            StartTyping(unitField)
            Hint("How many of the custom unit make " + (reference?.label ?: "the amount above") + ".")
        }
    }
    Panel {
        Heading(if (reference == null) "Nutrition" else "Nutrition for " + reference.label)
        listOf(
                "Calories (kcal)",
                "Protein (g)",
                "Carbs (g)",
                "Fat (g)",
                "Fiber (g, optional)",
            )
            .forEachIndexed { i, t -> Input(t, fields[i], true) { fields[i] = it } }
        Input("Source", label, enter = Enter.CLOSE) { label = it }
    }
    val ready =
        runCatching {
                val units = serving.units()
                if (custom) {
                    require(extraUnit.isNotBlank() && extraUnit.trim() !in units)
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
                        icon = icon,
                    )
                    .withPortions()
                    .also { it.check() }
            }
            .getOrNull()
    if (scanned)
        Liner {
            Checkbox(checked, { checked = it }, Modifier.overhang(Edge.START, 14.dp))
            Text("I checked the amount and nutrients against the package.")
        }
    val missing = buildList {
        if (name.trim().trim('.').isBlank()) add("a name")
        if (reference == null) add("an amount")
        listOf("calories", "protein", "carbs", "fat").forEachIndexed { i, nutrient ->
            if (fields[i].toDoubleOrNull() == null) add(nutrient)
        }
        if (custom && extraUnit.isBlank()) add("the custom portion’s name")
        if (custom && extraAmount.toDoubleOrNull()?.positive() != true)
            add("the custom portion’s number")
    }
    when {
        missing.isNotEmpty() -> Hint("Still needed: " + missing.joinToString() + ".")
        ready == null -> Hint("Check the numbers and units. A unit can be listed only once.")
        scanned && !checked -> Hint("Tick the box once you have checked the label.")
    }
    fun save(f: Food) {
        if (offerPhoto && f.icon == null) offered = f else submit(f)
    }
    offered?.let { f ->
        PhotoOffer(packagePhoto, { offered = null }) { photo ->
            offered = null
            icon = photo
            submit(f.copy(icon = photo))
        }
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
                DialogAction({
                    duplicate = null
                    submit(old)
                }) {
                    Text("Use existing")
                }
            },
            dismissButton = {
                DialogAction({
                    duplicate = null
                    ready?.let(::save)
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
        if (old != null) duplicate = old else save(f)
    }
}
