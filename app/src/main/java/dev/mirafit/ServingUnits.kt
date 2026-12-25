package dev.mirafit

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

data class UnitAmount(val unit: String, val amount: Double) {
    val label
        get() = wheelNumber(amount) + " " + displayUnit(unit)
}

/** The choice on the wheel for a unit that is not on it, such as a slice. */
private const val OTHER_UNIT = ""

/** The wheel's choices beside units that are [taken]. A unit takes all units of its kind with it. */
internal fun freeUnits(taken: Collection<String>): List<String> =
    standardUnits.filter { unit -> taken.none { sameKind(it, unit) } } + OTHER_UNIT

/** What to offer next: a weight, then a volume, then a count. */
private fun nextUnit(free: List<String>) = listOf("g", "cup", "unit").firstOrNull { it in free } ?: free.first()

/**
 * One amount for every kind of unit that a food can be logged in: the one its nutrition was given
 * for, or the amount that unit starts with.
 */
internal fun Food.unitGroups(): List<UnitAmount> {
    val groups = mutableListOf<UnitAmount>()
    for ((unit, amount) in units) {
        if (groups.any { sameKind(it.unit, unit) }) continue
        val own = servingWith(unit)
        groups +=
            if (own != null) UnitAmount(own.unit, own.amount)
            else UnitAmount(unit, if (groups.isEmpty()) amount else startAmount(unit))
    }
    return groups
}

/** The nutrition of each of the [unitGroups]. The first is what the food's own values are for. */
internal fun Food.servingList(): List<Serving> =
    unitGroups().map { Serving(it.unit, it.amount, Portion(key, it.amount, it.unit).of(this)) }

/**
 * Adds a unit that has nutrition of its own, with the other units of its kind. Everything that was
 * known in other units stays as it is.
 */
internal fun Food.withServing(s: Serving): Food {
    require(!recipe && s.unit.isNotBlank() && s.amount.positive() && units.keys.none { sameKind(it, s.unit) }) {
        "A unit can be listed only once"
    }
    return copy(
            units = LinkedHashMap(units).apply { put(s.unit, s.amount / timesReference(s)) },
            servings = servings.orEmpty() + s,
        )
        .withPortions()
        .also { it.check() }
}

/** Takes such a unit away again. Nothing may use it any more. */
internal fun Food.withoutServing(s: Serving): Food =
    copy(
            units = units.filterKeys { !sameKind(it, s.unit) },
            servings = servings.orEmpty().filter { it != s }.ifEmpty { null },
        )
        .also { it.check() }

/**
 * How much more food [s] is than the amount that [Food.n] is for. Calories tell, so that a cup leads
 * to a weight. Without any, 1 mL counts as 1 g.
 */
private fun Food.timesReference(s: Serving): Double {
    if (n.kcal > 0 && s.n.kcal > 0) return s.n.kcal / n.kcal
    fun size(unit: String, amount: Double) =
        listOf("g", "ml").firstNotNullOfOrNull { equalAmount(mapOf(unit to amount), it) }
    val first = units.entries.first().let { size(it.key, it.value) }
    val second = size(s.unit, s.amount)
    return if (first == null || second == null) 1.0 else second / first
}

/**
 * The nutrition typed for another unit: calories, protein, carbs, fat, and fiber. What was left
 * empty is worked out from [base] by calories.
 */
internal fun nutritionFrom(typed: List<Double?>, base: Nutrition): Nutrition? {
    val kcal = typed[0] ?: return null
    val share = if (base.kcal > 0) kcal / base.kcal else null
    fun value(i: Int, known: Double?) =
        typed[i] ?: known?.let { if (it == 0.0) 0.0 else share?.times(it) }
    val protein = value(1, base.knownProtein)
    val carbs = value(2, base.knownCarbs)
    val fat = value(3, base.knownFat)
    return Nutrition(
        kcal,
        protein ?: 0.0,
        carbs ?: 0.0,
        fat ?: 0.0,
        value(4, base.fiber),
        listOf(protein, carbs, fat).withIndex().sumOf { (i, v) -> if (v == null) 1 shl i else 0 },
    )
}

/** Meals and recipes, also deleted ones, that count a food in this unit or in one that is worked out from it. */
internal fun Diary.uses(food: String, unit: String): Boolean =
    (log.map { it.portion } + trash.orEmpty().mapNotNull { it.entry?.portion } + foods.flatMap { it.parts })
        .any { it.food == food && sameKind(it.unit, unit) }

/** An amount on the wheels with the nutrition typed for it. */
@Stable
class ServingForm(unit: String, start: Double = startAmount(unit), n: Nutrition? = null) {
    /** What the wheel shows: a unit, or [OTHER_UNIT] for the one that [name] says. */
    var wheel by mutableStateOf("")
        private set

    var name by mutableStateOf("")
    var amount by mutableDoubleStateOf(start)

    /** Off after a label whose amount could not be read, so that 100 g is not taken for granted. */
    var known by mutableStateOf(true)

    /** Counts the times that something other than a finger turned the wheels. */
    var turns by mutableIntStateOf(0)
        private set

    /** The numbers behind the fields, which show two decimals. */
    private var exact: List<Double?> = emptyList()

    val fields = mutableStateListOf<String>()

    init {
        set(UnitAmount(unit, start))
        fill(n)
    }

    internal fun fill(n: Nutrition?) {
        exact = listOf(n?.kcal, n?.knownProtein, n?.knownCarbs, n?.knownFat, n?.fiber)
        fields.clear()
        fields.addAll(exact.map { it?.f().orEmpty() })
    }

    val unit: String
        get() {
            if (wheel != OTHER_UNIT) return wheel
            val typed = name.trim()
            return standardUnits.firstOrNull { it.equals(typed, ignoreCase = true) } ?: typed
        }

    val label: String
        get() = if (unit.isEmpty()) "your own unit" else UnitAmount(unit, amount).label

    val complete: Boolean
        get() = known && unit.isNotEmpty() && amount.positive()

    /** Whether nothing was typed for it. */
    val blank: Boolean
        get() = name.isBlank() && fields.all { it.isBlank() }

    /** Everything that the person can change, to see whether they did. */
    internal val content: List<Any>
        get() = listOf(unit, amount) + fields

    internal fun copy() =
        ServingForm("g").also {
            it.wheel = wheel
            it.name = name
            it.amount = amount
            it.known = known
            it.exact = exact
            it.fields.clear()
            it.fields.addAll(fields)
        }

    fun set(to: UnitAmount) {
        val standard = to.unit in standardUnits
        wheel = if (standard) to.unit else OTHER_UNIT
        name = if (standard) "" else to.unit
        amount = to.amount
        known = true
        turns++
    }

    fun choose(next: String) {
        if (next == wheel) return
        wheel = next
        name = ""
        amount = startAmount(next)
        known = true
        turns++
    }

    /** The typed values. Every one of the first amount is needed, except for fiber. */
    fun nutrition(base: Nutrition?): Nutrition? {
        val typed = fields.mapIndexed { i, text -> exact[i].takeIf { text == it?.f() } ?: text.toDoubleOrNull() }
        if (base == null && typed.take(4).any { it == null }) return null
        return nutritionFrom(typed, base ?: Nutrition())
    }

    fun serving(base: Nutrition): Serving? =
        nutrition(base)?.takeIf { complete }?.let { Serving(unit, amount, it) }
}

/**
 * The amounts of an ingredient, new or like [base]. The first is the one its other amounts are compared with, and it
 * stays on the page. The others are filled in on a [sheet], one at a time, and only [keep] puts them in the list.
 */
@Stable
class ServingForms(base: Food? = null) {
    /** Units of [base] that never had nutrition of their own. They follow the first amount. */
    private val following = base?.units.orEmpty().filterKeys { base?.servingWith(it) == null }

    val all =
        mutableStateListOf<ServingForm>().apply {
            if (base != null)
                base.servingList().forEachIndexed { i, s ->
                    val own = i == 0 || base.servingWith(s.unit) != null
                    add(ServingForm(s.unit, s.amount, if (own) s.n else null))
                }
            if (isEmpty()) add(ServingForm("g"))
        }

    val first: ServingForm
        get() = all.first()

    /** The unit on the sheet: a new one, or a copy of [changing]. */
    var sheet by mutableStateOf<ServingForm?>(null)
        private set

    /** The unit in the list that the sheet changes. */
    var changing by mutableStateOf<ServingForm?>(null)
        private set

    /** A new unit whose sheet was closed after something was typed. The next [add] goes on with it. */
    var waiting by mutableStateOf<ServingForm?>(null)
        private set

    /** Whether something was typed that isn't in the list yet. */
    val unfinished: Boolean
        get() = waiting != null || changing == null && sheet?.blank == false

    /** How many times the first amount this is, when it follows that one. */
    fun share(form: ServingForm): Double? {
        if (form === first || form.fields.any { it.isNotBlank() }) return null
        val reference = following[first.unit] ?: return null
        val amount = following[form.unit] ?: return null
        return form.amount / amount * reference / first.amount
    }

    /** What an amount holds, once the first one does. */
    fun nutrition(form: ServingForm): Nutrition? =
        runCatching {
                val n = first.nutrition(null)?.also { it.check() } ?: return null
                if (form === first) n else (share(form)?.let { n * it } ?: form.nutrition(n))?.also { it.check() }
            }
            .getOrNull()

    /** The ingredient that these amounts describe. It fails while one of them can't be used. */
    fun food(name: String, note: String, icon: String?): Food {
        val n = checkNotNull(nutrition(first))
        require(first.complete)
        val units = linkedMapOf(first.unit to first.amount)
        val (followers, others) = all.drop(1).partition { share(it) != null }
        following[first.unit]?.let { reference ->
            for ((unit, amount) in following)
                if ((followers + first).any { sameKind(it.unit, unit) })
                    units.putIfAbsent(unit, amount * first.amount / reference)
        }
        val start = Food(name = name, n = n, units = units, note = note, icon = icon).withPortions()
        return others.fold(start) { food, form -> food.withServing(checkNotNull(form.serving(n))) }.also { it.check() }
    }

    /** The wheel's choices, without units that another amount already covers. */
    fun free(form: ServingForm): List<String> {
        val own = if (form === sheet) changing else form
        val free = freeUnits(all.filter { it !== own }.map { it.unit })
        return if (form.wheel in free) free else listOf(form.wheel) + free
    }

    /** Opens the sheet for another unit. */
    fun add() {
        val free = freeUnits(all.map { it.unit })
        changing = null
        sheet = waiting?.takeIf { it.wheel in free } ?: ServingForm(nextUnit(free))
        waiting = null
    }

    /** Opens the sheet for a unit in the list. Its changes count once they are kept. */
    fun change(form: ServingForm) {
        changing = form
        sheet = form.copy()
    }

    /** Whether another amount already covers the unit on the sheet. */
    val taken: Boolean
        get() = sheet?.let { form -> form.unit.isNotEmpty() && all.any { it !== changing && sameKind(it.unit, form.unit) } } == true

    /** Whether the unit on the sheet has all it needs. */
    val ready: Boolean
        get() = sheet?.let { it.complete && !taken && nutrition(it) != null } == true

    /** Puts the unit on the sheet in the list. */
    fun keep() {
        val form = sheet ?: return
        val i = all.indexOf(changing)
        if (i < 0) all += form else all[i] = form
        sheet = null
        changing = null
    }

    /** Closes the sheet. What was typed for a new unit is still there when the sheet opens again. */
    fun close() {
        if (changing == null) waiting = sheet?.takeIf { !it.blank }
        sheet = null
        changing = null
    }

    fun remove(form: ServingForm) {
        if (form !== first) all -= form
        if (changing === form) {
            sheet = null
            changing = null
        }
    }

    /** Puts a unit back that was removed, unless another one took its place. */
    fun putBack(form: ServingForm, place: Int) {
        if (all.none { sameKind(it.unit, form.unit) }) all.add(place.coerceIn(1, all.size), form)
    }

    /** A scanned label is for one amount, which takes the place of the first. */
    fun scan(amount: UnitAmount) {
        all.removeAll { it !== first && sameKind(it.unit, amount.unit) }
        first.set(amount)
    }
}

/** One amount in the list of units, what it holds, and the units that come with it. [open] changes it. */
@Composable
private fun ServingRow(label: String, unit: String, n: Nutrition?, open: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth()
            .then(if (open == null) Modifier else Modifier.clickable(onClickLabel = "Change $label", onClick = open))
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, fontWeight = FontWeight.Bold)
            Hint(
                if (n == null) "Not filled in yet"
                else kcalText(n.kcal) + (n.knownProtein?.let { " · " + grams(it) + " protein" } ?: "")
            )
            val others = unitsLike(unit)
            if (others.isNotEmpty()) Hint("Also " + others.joinToString { displayUnit(it) })
        }
        // The arrow, not the space around it, ends where the text of the card ends.
        if (open != null)
            Icon(
                Icons.Default.KeyboardArrowRight,
                null,
                Modifier.overhang(Edge.END, 8.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
    }
}

/**
 * The units of an ingredient, below the nutrition of the first one. Every other one opens in the sheet, and so does
 * a new one. Without [editable] they are only shown.
 */
@Composable
internal fun UnitList(forms: ServingForms, notice: RemovalNotice? = null, editable: Boolean = true) {
    Panel {
        Heading("Units")
        forms.all.forEachIndexed { i, form ->
            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            ServingRow(
                form.label,
                form.unit,
                forms.nutrition(form),
                if (i == 0 || !editable) null else ({ forms.change(form) }),
            )
        }
        if (notice?.showing == true) notice.Host()
        if (editable)
            TextAction(forms::add, enabled = forms.nutrition(forms.first) != null && forms.first.complete) {
                Text("Add another unit")
            }
    }
}

/** Two fields beside each other, or below each other when large text needs the room. */
@Composable
private fun FieldPair(first: @Composable () -> Unit, second: @Composable () -> Unit) {
    if (LocalDensity.current.fontScale > 1.2f) {
        first()
        second()
    } else
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.weight(1f)) { first() }
            Box(Modifier.weight(1f)) { second() }
        }
}

/** Protein, carbs, fat, and fiber. The keyboard closes after the last one. */
@Composable
private fun NutrientFields(form: ServingForm) {
    val names = listOf("Protein (g)", "Carbs (g)", "Fat (g)", "Fiber (g, optional)")
    @Composable
    fun Field(i: Int) =
        Input(names[i - 1], form.fields[i], true, enter = if (i == names.size) Enter.CLOSE else Enter.NEXT) {
            form.fields[i] = it
        }
    FieldPair({ Field(1) }, { Field(2) })
    FieldPair({ Field(3) }, { Field(4) })
}

/** The first amount of an ingredient, with all of its nutrition. It always stands on the page itself. */
@Composable
internal fun FirstServing(forms: ServingForms) {
    val form = forms.first
    Panel {
        Heading(if (form.known) "Nutrition for " + form.label else "Nutrition")
        UnitWheels(form, forms.free(form))
        if (form.wheel == OTHER_UNIT) UnitName(form)
        if (!form.known) {
            Hint("The label’s amount could not be read. Set it on the wheels, or use this one.")
            SecondAction("Use " + form.label) { form.known = true }
        }
        Input("Calories (kcal)", form.fields[0], true) { form.fields[0] = it }
        NutrientFields(form)
    }
}

/** Lets a wheel on a sheet turn to its end without pulling the sheet along. */
private val stayOnSheet =
    object : NestedScrollConnection {
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) = available

        override suspend fun onPostFling(consumed: Velocity, available: Velocity) = available
    }

/**
 * Adds a unit to an ingredient, or changes one. Only its calories are needed. [save] keeps it, and [remove] takes a
 * unit away that is in the list. [note] says why that isn't possible.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun UnitSheet(forms: ServingForms, save: () -> Unit, remove: (() -> Unit)?, note: String? = null) {
    val form = forms.sheet ?: return
    val base = forms.nutrition(forms.first)
    val source = forms.first.label
    val changing = forms.changing
    ModalBottomSheet(
        onDismissRequest = forms::close,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
        shape = BottomSheetShape,
    ) {
        Column(
            Modifier.fillMaxWidth()
                .imePadding()
                .padding(start = 16.dp, end = 16.dp, bottom = 16.dp)
                .semantics { testTag = "unit sheet" }
        ) {
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                Heading(if (changing == null) "Add a unit" else "Change " + changing.label)
                Box(Modifier.nestedScroll(stayOnSheet)) { UnitWheels(form, forms.free(form)) }
                if (form.wheel == OTHER_UNIT) UnitName(form)
                val others = unitsLike(form.unit).map(::displayUnit)
                if (forms.taken) Hint("This ingredient already has " + displayUnit(form.unit) + ".")
                else if (others.isNotEmpty())
                    Hint(listed(others) + (if (others.size == 1) " is" else " are") + " added with it.")
                var typing by remember(form) { mutableStateOf(form.fields.drop(1).any { it.isNotBlank() }) }
                Input(
                    if (form.unit.isEmpty()) "Calories (kcal)" else "Calories in " + form.label,
                    form.fields[0],
                    true,
                    enter = if (typing) Enter.NEXT else Enter.CLOSE,
                ) {
                    form.fields[0] = it
                }
                val follows = forms.share(form) != null
                val n = forms.nutrition(form)
                Liner {
                    Box(Modifier.weight(1f)) {
                        Hint(
                            if (typing) "What you leave empty is worked out from $source."
                            else if (n == null) "The other nutrients are worked out from $source."
                            else "Worked out from $source"
                        )
                    }
                    TextAction(
                        {
                            if (typing) for (i in 1..form.fields.lastIndex) form.fields[i] = ""
                            typing = !typing
                        },
                        edge = Edge.END,
                    ) {
                        Text(if (typing) "Work them out" else "Type them myself")
                    }
                }
                if (typing) {
                    NutrientFields(form)
                    val left = Nutrient.entries.filterIndexed { i, _ -> form.fields[i + 1].toDoubleOrNull() == null }
                    val amounts = left.mapNotNull { x -> n?.let(x.of)?.let { grams(it) + " " + x.title.lowercase() } }
                    if (base != null && amounts.isNotEmpty()) Hint("Worked out: " + amounts.joinToString() + ".")
                } else if (n != null) NutrientList(n.text(), calories = follows)
            }
            Action((if (changing == null) "Add " else "Save ") + form.label, forms.ready, save)
            if (remove != null)
                TextAction(remove, Modifier.align(Alignment.CenterHorizontally), edge = null) {
                    Text("Remove this unit", color = MaterialTheme.colorScheme.error)
                }
            else if (note != null) Box(Modifier.padding(top = 10.dp)) { Hint(note) }
        }
    }
}

/** "mL, fl oz, and cup" */
private fun listed(names: List<String>): String =
    if (names.size < 3) names.joinToString(" and ")
    else names.dropLast(1).joinToString() + ", and " + names.last()

@Composable
private fun UnitName(form: ServingForm) = Input("Name of the unit, e.g. slice", form.name) { form.name = it }

@Composable
private fun UnitWheels(form: ServingForm, free: List<String>) {
    val turn = form to form.turns
    var typing by remember(turn) { mutableStateOf(false) }
    var text by remember(turn) { mutableStateOf("") }
    // The wheel keeps an odd number, such as a label's 55 g, as one of its choices.
    var exact by remember(turn) { mutableDoubleStateOf(form.amount) }
    val keyboard = LocalSoftwareKeyboardController.current
    fun finish() {
        keyboard?.hide()
        if (!form.amount.positive()) return
        exact = form.amount
        typing = false
    }
    Row(
        Modifier.fillMaxWidth().semantics { testTag = "unit entry" },
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (typing)
            TypedAmount(form.unit, text, form.amount.positive(), Modifier.weight(1f), ::finish) {
                text = it
                form.amount = it.toDoubleOrNull() ?: 0.0
                form.known = true
            }
        else
            PortionWheel(
                wheelAmounts(form.wheel, exact),
                form.amount,
                "Amount",
                Modifier.weight(1f),
                reset = turn,
                format = ::wheelNumber,
                onCenterTap = {
                    text = precise(form.amount)
                    typing = true
                },
            ) {
                if (it != form.amount) {
                    form.amount = it
                    form.known = true
                }
            }
        PortionWheel(
            free,
            form.wheel,
            "Unit",
            Modifier.weight(1f),
            reset = form,
            format = {
                when (it) {
                    "unit" -> "count / unit"
                    OTHER_UNIT -> "your own"
                    else -> displayUnit(it)
                }
            },
            onChoose = form::choose,
        )
    }
}

/**
 * What a saved food can be logged in. [change] saves it with a unit more or less, and [revise] with other numbers
 * for a unit, which count from now on. Without them the units are only shown.
 */
@Composable
internal fun FoodUnits(
    f: Food,
    used: (Serving) -> Boolean,
    guard: LeaveGuard?,
    change: ((Food) -> Unit)?,
    revise: ((Food) -> Unit)?,
) {
    val forms = remember(f.key, f.units, f.servings) { ServingForms(f) }
    val notice = remember(f.key) { RemovalNotice() }
    notice.Watch()
    // Undo comes after the removal was saved, so it starts from the food and the diary as they are then.
    val undo by rememberUpdatedState { s: Serving ->
        runCatching { f.withServing(s) }.onSuccess { change?.invoke(it) }
        Unit
    }
    UnitList(forms, notice, editable = change != null && revise != null)
    guard?.Watch(forms.unfinished)
    if (change == null || revise == null) return
    val own = forms.changing?.let { form -> f.servings.orEmpty().firstOrNull { it.unit == form.unit } }
    val kept = own != null && used(own)
    UnitSheet(
        forms,
        save = {
            val form = checkNotNull(forms.sheet)
            val before = forms.changing
            if (before == null) form.serving(f.n)?.let { change(f.withServing(it)) }
            else if (form.content == before.content) forms.close()
            else {
                forms.keep()
                // Numbers typed over a USDA food are no longer USDA's.
                val note = if (f.key.startsWith("fdc_") && !f.note.endsWith(EDITED)) f.note + EDITED else f.note
                revise(forms.food(f.name, note, f.icon))
            }
        },
        remove =
            if (own == null || kept) null
            else ({
                forms.close()
                change(f.withoutServing(own))
                notice.show(UnitAmount(own.unit, own.amount).label + " removed") { undo(own) }
            }),
        note =
            if (own == null || !kept) null
            else if (forms.sheet?.let { sameKind(it.unit, own.unit) } == true)
                "A meal or a recipe uses this unit, so it can’t be removed."
            else "Meals and recipes that use " + displayUnit(own.unit) + " keep it with its old numbers.",
    )
}

/** Marks a source whose numbers were changed by hand. */
internal const val EDITED = " · edited"
