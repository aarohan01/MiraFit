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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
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
        PortionEditor(food, portion, "Save entry", open = true) { save(food, it) }
        TextAction(replace) { Text("Replace food") }
    }
}

/** The field for the name of the ingredient itself, in a [Missing]. */
private const val TITLE = -4

/** The list of units as a whole, in a [Missing]. */
private const val UNITS = -5

private const val NO_UNIT = "Add at least one unit with its nutrition."

/** Something about an ingredient that can stay empty. It stands under the picture, and its value under the name. */
@Composable
private fun Extra(
    label: String,
    hint: String,
    value: String,
    m: Modifier = Modifier,
    enter: Enter = Enter.NEXT,
    update: (String) -> Unit,
) {
    val scale = (LocalDensity.current.fontScale / 1.4f).coerceAtLeast(1f)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            label.substringBefore(" (").substringBefore(","),
            Modifier.width(86.dp * scale).clearAndSetSemantics {},
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Input(label, value, m = Modifier.weight(1f).then(m), enter = enter, look = FieldLook.LINE, hint = hint, update = update)
    }
}

/**
 * The page of a new ingredient, of a copy of [base], or with [replace] of the saved ingredient itself. Every unit is
 * saved on its own, and then the ingredient with all of them. [submit] receives it under a new key. After the scan of a
 * package, [scanned] says what is known, and [base] is the product when its numbers are listed.
 */
@Composable
fun FoodEditor(
    base: Food?,
    back: () -> Unit,
    scan: Boolean = false,
    existing: List<Food> = emptyList(),
    guard: LeaveGuard? = null,
    replace: Boolean = false,
    backLabel: String = "Back",
    busy: Boolean = false,
    scanned: Scanned? = null,
    submit: (Food) -> Unit,
) {
    val initial = if (scanned != null) scanned.title else base?.let { parseTitle(it.name) }
    // A copy or a product that was found can be saved as it is. Everything else waits for a change.
    val copy = base != null && !replace
    var showScan by remember { mutableStateOf(scan) }
    var brand by remember { mutableStateOf(initial?.brand ?: "") }
    var details by remember { mutableStateOf(initial?.traits ?: "") }
    val initialName = initial?.main?.let { if (replace || scanned != null) it else "$it copy" }.orEmpty()
    var name by remember { mutableStateOf(initialName) }
    var icon by remember { mutableStateOf(base?.icon) }
    var packagePhoto by remember { mutableStateOf<String?>(null) }
    val barcode = if (replace) base?.barcode else scanned?.code
    val initialLabel = base?.note ?: "Package label"
    var label by remember { mutableStateOf(initialLabel) }
    // Brand, details, source, and photo are extras. They are in sight as soon as one of them says something.
    var more by remember { mutableStateOf(brand.isNotBlank() || details.isNotBlank()) }
    val forms = remember { ServingForms(base) }
    val titleChanged =
        name != initialName ||
            brand != initial?.brand.orEmpty() ||
            details != initial?.traits.orEmpty() ||
            icon != base?.icon ||
            label != initialLabel
    guard?.Watch(titleChanged || forms.changed || forms.unfinished)

    var asked by remember { mutableStateOf<Ask?>(null) }
    // The unit whose numbers come from a label, and the one that has to be finished before the ingredient is saved.
    var read by remember { mutableStateOf<ServingForm?>(null) }
    var blocking by remember { mutableStateOf<ServingForm?>(null) }

    fun scannedAmount(draft: LabelDraft): UnitAmount? {
        val unit = draft.unit.trim()
        val amount = draft.amount.toDoubleOrNull()?.takeIf { it.positive() } ?: return null
        return if (unit.isEmpty()) null else UnitAmount(UnitKind.named(unit), amount)
    }
    fun ServingForm.isFor(amount: UnitAmount?) = amount == null || amount == UnitAmount(unit, this.amount)
    fun merge(form: ServingForm, draft: LabelDraft, all: Boolean) {
        val amount = scannedAmount(draft)
        if (form.isFor(amount))
            draft.nutrients.forEachIndexed { i, v -> if (v.isNotBlank() && (all || form.fields[i].isBlank())) form.fields[i] = v }
        else if (all) {
            if (!form.own) form.choose(amount!!.unit)
            form.set(amount!!.amount)
            draft.nutrients.forEachIndexed { i, v -> form.fields[i] = v }
        }
    }
    var conflict by remember { mutableStateOf<Pair<ServingForm, LabelDraft>?>(null) }
    conflict?.let { (form, draft) ->
        AlertDialog(
            onDismissRequest = { conflict = null },
            title = { Text("Review rescan") },
            text = {
                Text(
                    "The new scan differs from what is filled in for " + form.label + ". Keep your edits, or use the new readings. Values that the label doesn’t show are kept only if the amount is the same."
                )
            },
            confirmButton = {
                DialogAction({
                    merge(form, draft, true)
                    conflict = null
                }) {
                    Text("Use new readings")
                }
            },
            dismissButton = {
                DialogAction({
                    merge(form, draft, false)
                    conflict = null
                }) {
                    Text("Keep edits")
                }
            },
        )
    }
    /** Puts the numbers of a label in the unit that it is for. They count once that unit is saved. */
    fun apply(draft: LabelDraft) {
        val amount = scannedAmount(draft)
        val form = forms.openFor(amount)
        val filled = form.fields.any { it.isNotBlank() }
        val differs =
            draft.nutrients.indices.any { i ->
                draft.nutrients[i].isNotBlank() &&
                    form.fields[i].isNotBlank() &&
                    draft.nutrients[i].toDoubleOrNull() != form.fields[i].toDoubleOrNull()
            }
        if (filled && (differs || !form.isFor(amount))) conflict = form to draft else merge(form, draft, true)
        // Without an amount, 100 g is not taken for granted.
        if (amount == null && !filled && form.amount == startAmount(form.unit)) {
            form.amountText = ""
            asked = Ask(Missing(Missing.AMOUNT, "The label’s amount could not be read. Fill it in."))
        }
        read = form
        label = "Package label · reviewed scan"
    }

    val large = LocalDensity.current.fontScale > 1.2f
    val scroll = rememberScrollState()
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    // A new ingredient starts with its name. A scan or a copy brings one along.
    val nameField = remember { FocusRequester() }
    StartTyping(nameField, !scan && base == null && name.isBlank())
    LaunchedEffect(asked) { if (asked?.missing?.field == TITLE) nameField.requestFocus() }
    val removed = remember { RemovalNotice() }
    removed.Watch()
    Column(Modifier.fillMaxSize()) {
        PageHeader(if (replace) "Edit ingredient" else "New ingredient", back, backLabel, enabled = !busy) {
            if (busy) CircularProgressIndicator(Modifier.size(20.dp))
            TextAction({ showScan = !showScan }, edge = Edge.END) {
                if (!large) {
                    Glyph(R.drawable.ic_scan, null, 19)
                    Spacer(Modifier.width(6.dp))
                }
                Text(if (showScan) "Close scan" else "Scan label")
            }
        }
        Column(
            Modifier.weight(1f).verticalScroll(scroll).padding(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (scanned?.food != null)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { SourceHint(scanned.code.orEmpty(), scanned.doubt) }
            if (showScan)
                LabelScanner(
                    autoOpen = scan,
                    packagePhoto = {
                        packagePhoto = it
                        more = true
                    },
                ) { draft, front ->
                    if (draft.title.main.isNotBlank() && (front || name.isBlank())) name = draft.title.main
                    if (draft.title.brand.isNotBlank() && (front || brand.isBlank())) brand = draft.title.brand
                    if (draft.title.traits.isNotBlank() && (front || details.isBlank())) details = draft.title.traits
                    if (brand.isNotBlank() || details.isNotBlank()) more = true
                    if (!front) apply(draft)
                }
            val automatic = remember(name) { foodIcon(name, false) }
            val choosePicture = rememberIconSheet(icon, automatic) { icon = it }
            val brandField = remember { FocusRequester() }
            var opened by remember { mutableStateOf(false) }
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Picture(icon, automatic, 72, Modifier.size(72.dp).changesPicture(choosePicture))
                Column(Modifier.weight(1f)) {
                    Input(
                        "Ingredient name",
                        name,
                        m = Modifier.fillMaxWidth().focusRequester(nameField),
                        textStyle = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold, letterSpacing = (-.3).sp),
                        // Without the extras and an open unit there is no field after it.
                        enter = if (more || forms.open != null) Enter.NEXT else Enter.CLOSE,
                        look = FieldLook.LINE,
                        wrong = asked?.missing?.field == TITLE && noName(name),
                    ) {
                        name = it
                    }
                    if (!more)
                        TextAction({
                            more = true
                            opened = true
                        }) {
                            Text("Add brand, details or a photo")
                        }
                }
            }
            if (more)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Extra("Brand (optional)", "optional", brand, Modifier.focusRequester(brandField)) { brand = it }
                    StartTyping(brandField, opened)
                    Extra("Details, e.g. raw, skinless", "e.g. raw, skinless", details) { details = it }
                    Extra("Source", "optional", label, enter = if (forms.open != null) Enter.NEXT else Enter.CLOSE) { label = it }
                    PhotoLine(icon, packagePhoto) { icon = it }
                }
            UnitsCard(forms, asked, read) {
                val name = checkNotNull(forms.changing).label
                removed.show("$name removed", forms.remove())
            }
            if (replace) {
                val recipes = existing.filter { r -> !r.deleted && r.parts.any { it.food == base!!.key } }
                val units = runCatching { forms.food("x", "", null).units.keys }.getOrNull()
                val left = recipes.filter { r -> units != null && r.parts.any { it.food == base!!.key && it.unit !in units } }
                Hint(
                    "Meals you already logged keep their numbers." +
                        if (recipes.isEmpty()) "" else " Recipes with this ingredient use the new ones from now on."
                )
                if (left.isNotEmpty())
                    Hint("These count it in a unit that is gone now, so they keep the old ones: " + left.joinToString { it.name } + ".")
            }
        }

        /** The ingredient as it is filled in, once every unit is saved and it has a name. */
        fun made(): Food? =
            runCatching {
                    val stored = formatLabel(name, brand, details).stored()
                    // Values that nobody touched stay exactly as they are.
                    if ((replace || scanned != null) && base != null && !forms.changed)
                        base.copy(key = id(), name = stored, note = label, icon = icon)
                    else {
                        // Numbers typed over those of a catalog are no longer the catalog's.
                        val edited =
                            (replace || scanned != null) && forms.numbersChanged && label == initialLabel &&
                                base?.fromCatalog == true && !label.endsWith(EDITED)
                        forms.food(stored, if (edited) label + EDITED else label, icon).copy(barcode = barcode)
                    }
                }
                .getOrNull()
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
                        // From then on, a scan of the package finds the saved one.
                        submit(if (barcode != null) old.copy(barcode = barcode) else old)
                    }) {
                        Text("Use existing")
                    }
                },
                dismissButton = {
                    DialogAction({
                        duplicate = null
                        made()?.let(submit)
                    }) {
                        Text("Save a copy")
                    }
                },
            )
        }
        /** Shows what was saved, without the keyboard over it. */
        fun stopTyping() {
            keyboard?.hide()
            focus.clearFocus()
        }
        fun saveUnit() {
            val problem = forms.keep()
            asked = problem?.let(::Ask)
            if (problem == null) stopTyping()
        }
        fun saveIngredient() {
            val open = forms.waiting
            blocking = open
            if (open != null) {
                forms.resume(open)
                return
            }
            if (noName(name)) {
                asked = Ask(Missing(TITLE, "The ingredient needs a name."))
                return
            }
            if (forms.kept.isEmpty()) {
                asked = Ask(Missing(UNITS, NO_UNIT))
                return
            }
            val f = made()
            if (f == null) {
                asked = Ask(Missing(UNITS, "Check the numbers of the units."))
                return
            }
            val old =
                if (replace) null
                else existing.firstOrNull { !it.deleted && !it.recipe && tokens(it.name) == tokens(f.name) }
            stopTyping()
            if (old != null) duplicate = old else submit(f)
        }

        // One button at a time: for the open unit, or for the ingredient with all of its units.
        val form = forms.open
        val problem =
            when {
                form != null && form === blocking -> "Save or cancel " + form.label + " first."
                asked?.missing?.field == TITLE -> asked!!.missing.text.takeIf { noName(name) }
                form != null -> asked?.missing?.takeIf { forms.missing()?.field == it.field }?.text
                else -> asked?.missing?.takeIf { it.field == UNITS && made() == null }?.text
            }
        Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 9.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            removed.Host()
            if (problem != null)
                Text(
                    problem,
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = intakeColor(Intake.APPROACHING),
                    fontSize = 14.sp,
                    lineHeight = 18.sp,
                )
            else if (form == null && forms.kept.isEmpty()) Hint(NO_UNIT)
            else if (form == null)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Check, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                    Hint("Includes " + listed(forms.kept.map { it.label }))
                }
            if (form != null) Action("Save", form.changed && !busy, ::saveUnit)
            else Action("Save ingredient", !busy && (copy || titleChanged || forms.changed), ::saveIngredient)
        }
    }
}

private fun noName(name: String) = name.trim().trim('.').isBlank()
