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
    InlineSearch(search, { search = it }, label = "Find a food or meal")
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
    val forms = remember { ServingForms(base?.servingList().orEmpty()) }
    val initialForms = remember { forms.all.map { it.content } }
    var label by remember { mutableStateOf(base?.note ?: "Package label") }
    guard?.Watch(
        name != initialName ||
            brand != initial?.brand.orEmpty() ||
            details != initial?.traits.orEmpty() ||
            icon != base?.icon ||
            forms.all.map { it.content } != initialForms
    )
    var conflict by remember { mutableStateOf<LabelDraft?>(null) }
    fun scannedAmount(draft: LabelDraft): UnitAmount? {
        val unit = draft.unit.trim()
        val amount = draft.amount.toDoubleOrNull()?.takeIf { it.positive() } ?: return null
        if (unit.isEmpty()) return null
        return UnitAmount(unit.lowercase().takeIf { it in standardUnits } ?: unit, amount)
    }
    // A label is for one amount, so it fills in the one that is open.
    fun newAmount(draft: LabelDraft): UnitAmount? {
        val open = forms.open
        return scannedAmount(draft)?.takeIf { !open.known || it != UnitAmount(open.unit, open.amount) }
    }
    fun merge(draft: LabelDraft, replace: Boolean) {
        val fields = forms.open.fields
        val amount = newAmount(draft)
        if (amount != null && replace) {
            forms.scan(amount)
            draft.nutrients.forEachIndexed { i, v -> fields[i] = v }
        } else if (amount == null)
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
                val fields = forms.open.fields
                val hadValues = fields.any { it.isNotBlank() }
                val differs =
                    draft.nutrients.indices.any { i ->
                        draft.nutrients[i].isNotBlank() &&
                            fields[i].isNotBlank() &&
                            draft.nutrients[i].toDoubleOrNull() != fields[i].toDoubleOrNull()
                    }
                if (!hadValues && scannedAmount(draft) == null) forms.open.known = false
                if (hadValues && (newAmount(draft) != null || differs)) conflict = draft else merge(draft, true)
                scanned = true
                checked = false
                label = "Package label · reviewed scan"
            }
        }
    Panel {
        PictureAndName(icon, remember(name) { foodIcon(name, false) }, packagePhoto, { icon = it }) { m ->
            Input("Ingredient name", name, m = m.focusRequester(nameField)) { name = it }
        }
        Input("Brand (optional)", brand) { brand = it }
        Input("Details, e.g. raw, skinless", details) { details = it }
        if (name.isNotBlank()) {
            val t = formatLabel(name, brand, details)
            Text(t.first, fontWeight = FontWeight.Bold)
            if (t.second.isNotBlank()) Hint(t.second)
        }
    }
    val firstValues = runCatching { forms.first.nutrition(null)?.also { it.check() } }.getOrNull()
    val closed = forms.all.filter { it !== forms.open }
    if (closed.isNotEmpty())
        Panel {
            Heading("Units")
            closed.forEachIndexed { i, form ->
                if (i > 0) HorizontalDivider()
                ServingRow(
                    form.label,
                    form.unit,
                    if (form === forms.first) firstValues else firstValues?.let(form::nutrition),
                    open = { forms.open = form },
                    remove = { forms.remove(form) },
                )
            }
        }
    Panel {
        val open = forms.open
        key(open) {
            ServingFields(
                open,
                forms.free(open),
                firstValues?.let { Serving(forms.first.unit, forms.first.amount, it) },
                first = open === forms.first,
                remove = if (closed.isEmpty()) null else ({ forms.remove(open) }),
            )
        }
        Input("Source", label, enter = Enter.CLOSE) { label = it }
        TextAction(forms::add) { Text("Add another unit") }
    }
    val ready =
        runCatching {
                require(name.trim().trim('.').isNotBlank() && forms.first.complete)
                val start =
                    Food(
                            name = formatLabel(name, brand, details).stored(),
                            n = firstValues!!,
                            units = mapOf(forms.first.unit to forms.first.amount),
                            note = label,
                            icon = icon,
                        )
                        .withPortions()
                forms.all
                    .drop(1)
                    .fold(start) { food, form -> food.withServing(form.serving(food.n)!!) }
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
        forms.all.forEachIndexed { i, form ->
            val of = if (forms.all.size == 1) "" else " for " + form.label
            if (form.unit.isEmpty()) add("a name for your own unit")
            else if (!form.complete) add("an amount" + if (of.isEmpty()) "" else " of " + displayUnit(form.unit))
            // The other values of a later amount are worked out from the first.
            listOf("calories", "protein", "carbs", "fat").take(if (i == 0) 4 else 1).forEachIndexed { j, nutrient ->
                if (form.fields[j].toDoubleOrNull() == null) add(nutrient + of)
            }
        }
    }
    when {
        missing.isNotEmpty() -> Hint("Still needed: " + missing.joinToString() + ".")
        ready == null -> Hint("Check the numbers and units. A unit can be listed only once.")
        scanned && !checked -> Hint("Tick the box once you have checked the label.")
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
