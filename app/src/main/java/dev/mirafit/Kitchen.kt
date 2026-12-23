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

/** Changes a food in the Diary. [food] and [portion] are what it was logged with, or what replaces it. */
@Composable
fun EntryForm(
    d: Diary,
    entry: Entry,
    food: Food,
    portion: Portion?,
    replace: () -> Unit,
    save: (Food, Portion) -> Unit,
) {
    Hint(d.categories[entry.category] + " · " + LocalDate.parse(entry.date).named())
    Panel {
        PortionEditor(food, portion, "Save entry") { save(food, it) }
        TextAction(replace) { Text("Replace food") }
    }
}

/**
 * A new ingredient, a copy of [base], or with [replace] the saved ingredient itself. [submit] receives the
 * ingredient as it was filled in, under a new key.
 */
@Composable
fun FoodEditor(
    base: Food?,
    scan: Boolean = false,
    existing: List<Food> = emptyList(),
    guard: LeaveGuard? = null,
    replace: Boolean = false,
    submit: (Food) -> Unit,
) {
    val initial = base?.let { parseTitle(it.name) }
    var showScan by remember { mutableStateOf(scan) }
    var brand by remember { mutableStateOf(initial?.brand ?: "") }
    var details by remember { mutableStateOf(initial?.traits ?: "") }
    var scanned by remember { mutableStateOf(false) }
    var checked by remember { mutableStateOf(false) }
    val initialName = initial?.main?.let { if (replace) it else "$it copy" }.orEmpty()
    var name by remember { mutableStateOf(initialName) }
    var icon by remember { mutableStateOf(base?.icon) }
    var packagePhoto by remember { mutableStateOf<String?>(null) }
    val forms = remember { ServingForms(base) }
    val initialForms = remember { forms.all.map { it.content } }
    val initialLabel = base?.note ?: "Package label"
    var label by remember { mutableStateOf(initialLabel) }
    guard?.Watch(
        name != initialName ||
            brand != initial?.brand.orEmpty() ||
            details != initial?.traits.orEmpty() ||
            icon != base?.icon ||
            label != initialLabel ||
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
        val form = forms.open ?: forms.first
        return scannedAmount(draft)?.takeIf { !form.known || it != UnitAmount(form.unit, form.amount) }
    }
    fun merge(draft: LabelDraft, replace: Boolean) {
        val fields = forms.forLabel().fields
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
                val form = forms.forLabel()
                val fields = form.fields
                val hadValues = fields.any { it.isNotBlank() }
                val differs =
                    draft.nutrients.indices.any { i ->
                        draft.nutrients[i].isNotBlank() &&
                            fields[i].isNotBlank() &&
                            draft.nutrients[i].toDoubleOrNull() != fields[i].toDoubleOrNull()
                    }
                if (!hadValues && scannedAmount(draft) == null) form.known = false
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
        Input("Source", label) { label = it }
        if (name.isNotBlank()) {
            val t = formatLabel(name, brand, details)
            Text(t.first, fontWeight = FontWeight.Bold)
            if (t.second.isNotBlank()) Hint(t.second)
        }
    }
    val firstValues = forms.nutrition(forms.first)
    val open = forms.open
    val listed = forms.all.filter { it !== open }
    if (listed.isNotEmpty())
        Panel {
            Heading("Units")
            listed.forEachIndexed { i, form ->
                if (i > 0) HorizontalDivider()
                ServingRow(
                    form.label,
                    form.unit,
                    forms.nutrition(form),
                    open = { forms.show(form) },
                    remove = if (forms.all.size == 1) null else ({ forms.remove(form) }),
                )
            }
            if (open == null) TextAction(forms::add) { Text("Add another unit") }
        }
    if (open != null)
        Panel {
            key(open) {
                ServingFields(
                    open,
                    forms.free(open),
                    firstValues?.let { Serving(forms.first.unit, forms.first.amount, it) },
                    first = open === forms.first,
                    follows = if (forms.share(open) == null) null else forms.nutrition(open),
                    remove = if (listed.isEmpty()) null else ({ forms.remove(open) }),
                )
                SecondAction(if (open.added) "Done" else "Add " + open.label, forms.finished, click = forms::done)
            }
        }
    val changed = forms.all.map { it.content } != initialForms
    val ready =
        runCatching {
                require(name.trim().trim('.').isNotBlank())
                val stored = formatLabel(name, brand, details).stored()
                // Values that nobody touched stay exactly as they are.
                if (replace && !changed) base!!.copy(key = id(), name = stored, note = label, icon = icon)
                else {
                    // Numbers typed over a USDA food are no longer USDA's.
                    val edited = replace && label == initialLabel && base!!.key.startsWith("fdc_")
                    forms.food(stored, if (edited) "$label · edited" else label, icon)
                }
            }
            .getOrNull()
    if (scanned)
        Liner {
            Checkbox(checked, { checked = it }, Modifier.overhang(Edge.START, 14.dp))
            Text("I checked the amount and nutrients against the package.")
        }
    val missing = buildList {
        if (name.trim().trim('.').isBlank()) add("a name")
        forms.kept.forEachIndexed { i, form ->
            if (forms.share(form) != null) return@forEachIndexed
            val of = if (forms.kept.size == 1) "" else " for " + form.label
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
    if (replace) {
        val recipes = existing.filter { r -> !r.deleted && r.parts.any { it.food == base!!.key } }
        val left = recipes.filter { r -> ready != null && r.parts.any { it.food == base!!.key && it.unit !in ready.units } }
        Hint(
            "Meals you already logged keep their numbers." +
                if (recipes.isEmpty()) "" else " Recipes with this ingredient use the new ones from now on."
        )
        if (left.isNotEmpty())
            Hint("These count it in a unit that is gone now, so they keep the old ones: " + left.joinToString { it.name } + ".")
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
            if (replace) null
            else existing.firstOrNull { !it.deleted && !it.recipe && tokens(it.name) == tokens(f.name) }
        if (old != null) duplicate = old else submit(f)
    }
}
