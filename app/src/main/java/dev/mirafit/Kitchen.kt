package dev.mirafit

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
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
import kotlinx.coroutines.launch

/** Changes a food in the Diary. [food] and [portion] are what it was logged with, or what replaces it. */
@Composable
fun EntryForm(
    d: Diary,
    entry: Entry,
    food: Food,
    portion: Portion?,
    guard: LeaveGuard,
    replace: () -> Unit,
    save: (Food, Portion) -> Unit,
) {
    Hint(d.categories[entry.category] + " · " + LocalDate.parse(entry.date).named())
    Panel {
        PortionEditor(food, portion, "Save entry", open = true, guard, replaced = food.key != entry.portion.food) { save(food, it) }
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
 * An ingredient as it is filled in: its name and what else it says, its units in [forms], and what still has to be
 * done before it can be saved. [replace] and [scanned] are those of [FoodEditor].
 */
@Stable
private class IngredientFields(private val base: Food?, private val replace: Boolean, private val scanned: Scanned?) {
    private val title = if (scanned != null) scanned.title else base?.let { parseTitle(it.name) }
    private val firstName = title?.main?.let { if (replace || scanned != null) it else "$it copy" }.orEmpty()
    private val firstOthers = base?.otherNames.orEmpty().joinToString(", ")
    private val firstLabel = base?.note ?: "Package label"
    private val barcode = if (replace) base?.barcode else scanned?.code

    var name by mutableStateOf(firstName)
    var brand by mutableStateOf(title?.brand.orEmpty())
    var details by mutableStateOf(title?.traits.orEmpty())

    /** What it is also called, with commas between the names. */
    var others by mutableStateOf(firstOthers)

    /** Where the numbers come from. */
    var label by mutableStateOf(firstLabel)
    var icon by mutableStateOf(base?.icon)
    var packagePhoto by mutableStateOf<String?>(null)

    /** Brand, details, source, and photo are extras. They are in sight as soon as one of them says something. */
    var more by mutableStateOf(brand.isNotBlank() || details.isNotBlank() || firstOthers.isNotBlank())
    var forms = ServingForms(base)
        private set

    var asked by mutableStateOf<Ask?>(null)
        private set

    /** The unit whose numbers come from a label. */
    var read by mutableStateOf<ServingForm?>(null)
        private set

    /** The unit that has to be finished before the ingredient is saved. */
    private var blocking by mutableStateOf<ServingForm?>(null)

    /** A label that says something else than what is filled in for a unit. */
    var conflict by mutableStateOf<Pair<ServingForm, LabelDraft>?>(null)

    val titleChanged
        get() =
            name != firstName ||
                brand != title?.brand.orEmpty() ||
                details != title?.traits.orEmpty() ||
                others != firstOthers ||
                icon != base?.icon ||
                label != firstLabel

    /** What the page says about the first thing that is missing, until it is there. */
    val problem: String?
        get() {
            val form = forms.open
            val missing = asked?.missing
            return when {
                form != null && form === blocking -> (if (form.captured) "Save or leave out " else "Save or cancel ") + form.label + " first."
                missing?.field == TITLE -> missing.text.takeIf { noName(name) }
                form != null -> missing?.takeIf { forms.missing()?.field == it.field }?.text
                else -> missing?.takeIf { it.field == UNITS && made() == null }?.text
            }
        }

    private fun amountOf(draft: LabelDraft): UnitAmount? {
        val unit = draft.unit.trim()
        val read = draft.amount.toDoubleOrNull()?.takeIf { it.positive() } ?: return null
        val amount = measures.firstOrNull { kotlin.math.abs(it - read) < 1e-6 } ?: read
        return if (unit.isEmpty()) null else UnitAmount(UnitKind.named(unit), amount)
    }

    /** Additional nutrients can be smaller than the two decimals of a field. */
    private fun sameNumber(a: String, b: String, room: Double): Boolean {
        val (x, y) = listOf(a, b).map { it.toDoubleOrNull() }
        return x == y || x != null && y != null && kotlin.math.abs(x - y) <= room
    }

    private fun ServingForm.isFor(amount: UnitAmount?) = amount == null || amount == UnitAmount(unit, this.amount)

    /** Fills [form] with the numbers of [draft]: with [all] of them, or only where nothing is filled in. */
    fun merge(form: ServingForm, draft: LabelDraft, all: Boolean) {
        val amount = amountOf(draft)
        if (form.isFor(amount))
            draft.fields.forEachIndexed { i, v ->
                // A percentage never takes the place of an amount.
                val twin = if (i < MAIN_FIELDS) "" else form.fields[More.twin(i)]
                if (v.isNotBlank() && (all && (twin.isBlank() || !More.isPercent(i)) || form.fields[i].isBlank() && twin.isBlank())) form.write(i, v)
            }
        else if (all) {
            if (!form.own) form.choose(amount!!.unit)
            form.set(amount!!.amount)
            form.fields.indices.forEach { i -> form.fields[i] = draft.fields.getOrElse(i) { "" } }
        }
    }

    /** Puts the numbers of a label in the unit that it is for. They count once that unit is saved. */
    private fun apply(draft: LabelDraft) {
        val amount = amountOf(draft)
        val form = forms.openFor(amount)
        val filled = form.fields.any { it.isNotBlank() }
        val differs =
            draft.fields.indices.any { i ->
                draft.fields[i].isNotBlank() &&
                    form.fields[i].isNotBlank() &&
                    !sameNumber(draft.fields[i], form.fields[i], if (i < MAIN_FIELDS) 0.0 else .006)
            }
        if (filled && (differs || !form.isFor(amount))) conflict = form to draft else merge(form, draft, true)
        // Without an amount, 100 g is not taken for granted.
        if (amount == null && !filled && form.amount == startAmount(form.unit)) {
            form.amountText = ""
            asked = Ask(Missing(Missing.AMOUNT, "The label’s amount could not be read. Fill it in."))
        }
        forms.alongside(draft.along)
        read = form
        label = "Package label · reviewed scan"
    }

    /** Takes over what a scan read. The [front] of a package has the name, and any other side only fills in what is blank. */
    fun take(draft: LabelDraft, front: Boolean) {
        val words = draft.title
        if (words.main.isNotBlank() && (front || name.isBlank())) name = words.main
        if (words.brand.isNotBlank() && (front || brand.isBlank())) brand = words.brand
        if (words.traits.isNotBlank() && (front || details.isBlank())) details = words.traits
        if (brand.isNotBlank() || details.isNotBlank()) more = true
        if (!front) apply(draft)
    }

    /** The ingredient as it is filled in, once every unit is saved and it has a name. */
    fun made(): Food? =
        runCatching {
                val stored = formatLabel(name, brand, details).stored()
                val names = if (others == firstOthers) base?.otherNames else otherNames(others, name)
                // Values that nobody touched stay exactly as they are.
                if ((replace || scanned != null) && base != null && !forms.changed)
                    base.copy(key = id(), name = stored, note = label, icon = icon, otherNames = names)
                else {
                    // Numbers typed over those of a catalog are no longer the catalog's.
                    val edited =
                        (replace || scanned != null) && forms.numbersChanged && label == firstLabel &&
                            base?.fromCatalog == true && !label.endsWith(EDITED)
                    forms.food(stored, if (edited) label + EDITED else label, icon).copy(barcode = barcode, otherNames = names)
                }
            }
            .getOrNull()

    /** From then on, a scan of the package finds [saved]. */
    fun withBarcode(saved: Food): Food = if (barcode != null) saved.copy(barcode = barcode) else saved

    /** Saves the open unit, or asks for what it still needs. */
    fun keepUnit(): Boolean {
        val problem = forms.keep()
        asked = problem?.let(::Ask)
        return problem == null
    }

    companion object {
        private class Kept(
            val name: String,
            val brand: String,
            val details: String,
            val others: String?,
            val label: String,
            val icon: String?,
            val packagePhoto: String?,
            val more: Boolean,
            val forms: ServingForms.Companion.Kept,
            /** Whether the open unit has its numbers from a label. */
            val read: Boolean,
        )

        fun saver(base: Food?, replace: Boolean, scanned: Scanned?) =
            keptAs<IngredientFields, Kept>(
                Kept::class.java,
                {
                    Kept(
                        it.name, it.brand, it.details, it.others, it.label, it.icon, it.packagePhoto, it.more, ServingForms.keep(it.forms),
                        it.read != null && it.read === it.forms.open,
                    )
                },
            ) { kept ->
                IngredientFields(base, replace, scanned).apply {
                    name = kept.name
                    brand = kept.brand
                    details = kept.details
                    others = kept.others.orEmpty()
                    label = kept.label
                    icon = kept.icon
                    packagePhoto = kept.packagePhoto
                    more = kept.more
                    forms = ServingForms.open(base, kept.forms)
                    if (kept.read) read = forms.open
                }
            }
    }

    /** The finished ingredient. When something is missing, the page asks for that instead. */
    fun finish(): Food? {
        val open = forms.waiting
        blocking = open
        if (open != null) {
            forms.resume(open)
            return null
        }
        val food = if (noName(name) || forms.kept.isEmpty()) null else made()
        if (food == null)
            asked =
                Ask(
                    if (noName(name)) Missing(TITLE, "The ingredient needs a name.")
                    else Missing(UNITS, if (forms.kept.isEmpty()) NO_UNIT else "Check the numbers of the units.")
                )
        return food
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
    val fields =
        rememberSaveable(saver = IngredientFields.saver(base, replace, scanned)) { IngredientFields(base, replace, scanned) }
    val forms = fields.forms
    var showScan by rememberSaveable { mutableStateOf(scan) }
    // Until something is typed, the scan stands at the top. Then it moves down to the button, as in a recipe.
    val started = fields.titleChanged || forms.changed || forms.unfinished
    guard?.Watch(started)
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    fields.conflict?.let { (form, draft) -> RescanConflict(fields, form, draft) }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    // A new ingredient starts with its name. A scan or a copy brings one along.
    val nameField = remember { FocusRequester() }
    StartTyping(nameField, !scan && base == null && fields.name.isBlank())
    LaunchedEffect(fields.asked) { if (fields.asked?.missing?.field == TITLE) nameField.requestFocus() }
    val removed = remember { RemovalNotice() }
    removed.Watch()
    var duplicate by remember { mutableStateOf<Food?>(null) }
    duplicate?.let { DuplicateIngredient(fields, it, { duplicate = null }, submit) }

    /** Shows what was saved, without the keyboard over it. */
    fun stopTyping() {
        keyboard?.hide()
        focus.clearFocus()
    }
    fun openScan() {
        stopTyping()
        showScan = true
        scope.launch { scroll.animateScrollTo(0) }
    }
    fun saveUnit() {
        if (fields.keepUnit()) stopTyping()
    }
    fun saveIngredient() {
        val f = fields.finish() ?: return
        val old =
            if (replace) null
            else existing.firstOrNull { !it.deleted && !it.recipe && sameName(it.name, f.name) }
        stopTyping()
        if (old != null) duplicate = old else submit(f)
    }
    val camera = remember { LabelCamera() }
    FormWithCamera(camera) {
        BoxWithConstraints {
            // The title keeps its words whole, so the button is shorter on a narrow screen.
            val narrow = maxWidth < 300.dp
            PageHeader(if (replace) "Edit ingredient" else "New ingredient", back, backLabel, enabled = !busy) {
                Busy(busy)
                if (started) TextAction(back, enabled = !busy, edge = Edge.END) { Text("Discard", color = MaterialTheme.colorScheme.error) }
                else if (!showScan)
                    TextAction(::openScan, edge = Edge.END) {
                        if (!narrow && LocalDensity.current.fontScale <= 1.2f) {
                            Glyph(R.drawable.ic_scan, null, 19)
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(if (narrow) "Scan" else "Scan label")
                    }
            }
        }
        Column(
            Modifier.weight(1f).verticalScroll(scroll).padding(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (scanned?.food != null)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { SourceHint(scanned.code.orEmpty(), scanned.doubt) }
            Column {
                Fold(showScan) {
                    LabelScanner(
                        camera,
                        close = { showScan = false },
                        autoOpen = scan,
                        photo = scanned?.photo,
                        packagePhoto = {
                            fields.packagePhoto = it
                            fields.more = true
                        },
                        apply = fields::take,
                    )
                    Spacer(Modifier.height(14.dp))
                }
                NameAndExtras(fields, nameField)
            }
            UnitsCard(forms, fields.asked, fields.read) {
                val name = checkNotNull(forms.changing).label
                removed.show("$name removed", forms.remove())
            }
            if (replace) EditedRecipes(base!!, existing, forms)
        }

        // One button at a time: for the open unit, or for the ingredient with all of its units.
        val form = forms.open
        val problem = fields.problem
        Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 9.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            removed.Host()
            if (started && !showScan) ScanBar(::openScan)
            if (problem != null)
                Text(
                    problem,
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = intakeColor(Intake.APPROACHING),
                    fontSize = TextSize.SMALL,
                    lineHeight = TextSize.SMALL_LINE,
                )
            else if (form == null && forms.kept.isEmpty()) Hint(NO_UNIT)
            else if (form == null)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Check, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                    Hint("Includes " + listed(forms.kept.map { it.label }))
                }
            // A copy or a product that was found can be saved as it is. Everything else waits for a change.
            val copy = base != null && !replace
            if (form != null) Action("Save", form.toSave && !busy, ::saveUnit)
            else Action("Save ingredient", !busy && (copy || fields.titleChanged || forms.changed), ::saveIngredient)
        }
    }
}

@Composable
private fun RescanConflict(fields: IngredientFields, form: ServingForm, draft: LabelDraft) {
    fun merge(all: Boolean) {
        fields.merge(form, draft, all)
        fields.conflict = null
    }
    AlertDialog(
        onDismissRequest = { fields.conflict = null },
        title = { Text("Review rescan") },
        text = {
            Text(
                "The new scan differs from what is filled in for " + form.label + ". Keep your edits, or use the new readings. Values that the label doesn’t show are kept only if the amount is the same."
            )
        },
        confirmButton = { DialogAction({ merge(true) }) { Text("Use new readings") } },
        dismissButton = { DialogAction({ merge(false) }) { Text("Keep edits") } },
    )
}

@Composable
private fun DuplicateIngredient(fields: IngredientFields, saved: Food, close: () -> Unit, submit: (Food) -> Unit) =
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Ingredient already exists") },
        text = {
            Text(
                "Use the saved ingredient or save this label as a separate ingredient. Existing recipes and logs will not be overwritten."
            )
        },
        confirmButton = {
            DialogAction({
                close()
                submit(fields.withBarcode(saved))
            }) {
                Text("Use existing")
            }
        },
        dismissButton = {
            DialogAction({
                close()
                fields.made()?.let(submit)
            }) {
                Text("Save a copy")
            }
        },
    )

/** Opens the label scan. It stands where a recipe has the bar that adds an ingredient. */
@Composable
private fun ScanBar(scan: () -> Unit) =
    Surface(scan, Modifier.fillMaxWidth(), shape = ControlShape, color = MaterialTheme.colorScheme.surface) {
        Row(Modifier.heightIn(min = 56.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Scan nutrition label", Modifier.weight(1f))
            Glyph(R.drawable.ic_scan, null, 22)
        }
    }

/** The picture and the name, and below them what else can be said about the ingredient. */
@Composable
private fun NameAndExtras(fields: IngredientFields, nameField: FocusRequester) {
    val automatic = remember(fields.name) { foodIcon(fields.name, false) }
    val choosePicture = rememberIconSheet(fields.icon, automatic) { fields.icon = it }
    val brandField = remember { FocusRequester() }
    var opened by remember { mutableStateOf(false) }
    // Without an open unit there is no field after these.
    val last = if (fields.forms.open != null) Enter.NEXT else Enter.CLOSE
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Picture(fields.icon, automatic, 72, Modifier.size(72.dp).changesPicture(choosePicture))
        Column(Modifier.weight(1f)) {
            Input(
                "Ingredient name",
                fields.name,
                m = Modifier.fillMaxWidth().focusRequester(nameField),
                textStyle = TextStyle(fontSize = TextSize.TITLE, fontWeight = FontWeight.Bold, letterSpacing = (-.3).sp),
                enter = if (fields.more) Enter.NEXT else last,
                look = FieldLook.LINE,
                wrong = fields.asked?.missing?.field == TITLE && noName(fields.name),
            ) {
                fields.name = it
            }
            if (!fields.more)
                TextAction({
                    fields.more = true
                    opened = true
                }) {
                    Text("Add brand, other names or a picture")
                }
        }
    }
    Fold(fields.more) {
        Column(Modifier.padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Extra("Brand (optional)", "optional", fields.brand, Modifier.focusRequester(brandField)) { fields.brand = it }
            StartTyping(brandField, opened)
            Extra("Details, e.g. raw, skinless", "e.g. raw, skinless", fields.details) { fields.details = it }
            Extra("Other names, e.g. milk powder", "e.g. milk powder", fields.others) { fields.others = it }
            Extra("Source", "optional", fields.label, enter = last) { fields.label = it }
            PictureLine(fields.icon, fields.packagePhoto, choosePicture) { fields.icon = it }
        }
    }
}

/** What an edit of [food] means for the meals and recipes that have it. */
@Composable
private fun EditedRecipes(food: Food, existing: List<Food>, forms: ServingForms) {
    val recipes = existing.filter { r -> !r.deleted && r.parts.any { it.food == food.key } }
    val units = runCatching { forms.food("x", "", null).units.keys }.getOrNull()
    val left = recipes.filter { r -> units != null && r.parts.any { it.food == food.key && it.unit !in units } }
    Hint(
        "Meals you already logged keep their numbers." +
            if (recipes.isEmpty()) "" else " Recipes with this ingredient use the new ones from now on."
    )
    if (left.isNotEmpty())
        Hint("These count it in a unit that is gone now, so they keep the old ones: " + left.joinToString { it.shortName } + ".")
}

private fun noName(name: String) = name.trim().trim('.').isBlank()
