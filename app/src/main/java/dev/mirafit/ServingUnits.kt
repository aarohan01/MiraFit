package dev.mirafit

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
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

/** Meals and recipes that count a food in this unit or in one that is worked out from it. */
internal fun Diary.uses(food: String, unit: String): Boolean =
    (log.map { it.portion } + foods.flatMap { it.parts }).any { it.food == food && sameKind(it.unit, unit) }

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

    val fields =
        mutableStateListOf<String>().apply {
            addAll(listOf(n?.kcal, n?.knownProtein, n?.knownCarbs, n?.knownFat, n?.fiber).map { it?.f().orEmpty() })
        }

    init {
        set(UnitAmount(unit, start))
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

    /** Everything that the person can change, to see whether they did. */
    internal val content: List<Any>
        get() = listOf(unit, amount) + fields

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
        val typed = fields.map { it.toDoubleOrNull() }
        if (base == null && typed.take(4).any { it == null }) return null
        return nutritionFrom(typed, base ?: Nutrition())
    }

    fun serving(base: Nutrition): Serving? =
        nutrition(base)?.takeIf { complete }?.let { Serving(unit, amount, it) }
}

/** The amounts of a new ingredient. The first is the one its other amounts are compared with. */
@Stable
class ServingForms(start: List<Serving> = emptyList()) {
    val all =
        mutableStateListOf<ServingForm>().apply {
            addAll(start.map { ServingForm(it.unit, it.amount, it.n) }.ifEmpty { listOf(ServingForm("g")) })
        }

    /** The one with its wheels and fields in view. */
    var open by mutableStateOf(all.first())

    val first: ServingForm
        get() = all.first()

    /** The wheel's choices, without units that another amount already covers. */
    fun free(form: ServingForm): List<String> =
        freeUnits(all.filter { it !== form }.map { it.unit })
            .let { free -> if (form.wheel in free) free else listOf(form.wheel) + free }

    fun add() {
        open = ServingForm(nextUnit(freeUnits(all.map { it.unit }))).also { all += it }
    }

    fun remove(form: ServingForm) {
        if (all.size == 1) return
        all -= form
        if (open === form) open = all.last()
    }

    /** A scanned label is for one amount, which takes the place of the open one. */
    fun scan(amount: UnitAmount) {
        all.removeAll { it !== open && sameKind(it.unit, amount.unit) }
        open.set(amount)
    }
}

/** One amount in a list of units, what it holds, and the units that come with it. */
@Composable
fun ServingRow(
    label: String,
    unit: String,
    n: Nutrition?,
    open: (() -> Unit)? = null,
    note: String? = null,
    remove: (() -> Unit)? = null,
) {
    Liner {
        Column(Modifier.weight(1f).then(if (open == null) Modifier else Modifier.clickable(onClick = open))) {
            Text(label, fontWeight = FontWeight.Bold)
            Hint(
                if (n == null) "Not filled in yet"
                else kcalText(n.kcal) + (n.knownProtein?.let { " · " + grams(it) + " protein" } ?: "")
            )
            val others = unitsLike(unit)
            if (others.isNotEmpty()) Hint("Also " + others.joinToString { displayUnit(it) })
            note?.let { Hint(it) }
        }
        if (remove != null)
            EdgeIcon(remove, Edge.END, 6.dp) {
                Icon(Icons.Default.Close, "Remove $label", Modifier.size(19.dp))
            }
    }
}

/**
 * The wheels and the nutrition fields of one amount. [base] is what the first amount holds, for a
 * later one, which can leave everything but the calories to MiraFit.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ServingFields(
    form: ServingForm,
    free: List<String>,
    base: Serving? = null,
    first: Boolean = true,
    last: Enter = Enter.NEXT,
    remove: (() -> Unit)? = null,
) {
    val top = remember { BringIntoViewRequester() }
    if (!first) LaunchedEffect(form) { top.bringIntoView() }
    Box(Modifier.bringIntoViewRequester(top)) {
        Liner {
            Box(Modifier.weight(1f)) { Heading(if (form.known) "Nutrition for " + form.label else "Nutrition") }
            if (remove != null)
                EdgeIcon(remove, Edge.END, 6.dp) {
                    Icon(Icons.Default.Close, "Remove " + form.label, Modifier.size(19.dp))
                }
        }
    }
    UnitWheels(form, free)
    val others = unitsLike(form.unit)
    if (!form.known) {
        Hint("The label’s amount could not be read. Set it on the wheels, or use this one.")
        SecondAction("Use " + form.label) { form.known = true }
    } else if (others.isNotEmpty())
        Hint("MiraFit works out " + others.joinToString { displayUnit(it) } + " from this.")
    if (!first)
        Hint(
            "Only the calories are needed. What you leave empty is worked out" +
                (base?.let { " from " + UnitAmount(it.unit, it.amount).label } ?: "") + "."
        )
    val names = listOf("Calories (kcal)", "Protein (g)", "Carbs (g)", "Fat (g)", "Fiber (g, optional)")
    names.forEachIndexed { i, label ->
        Input(label, form.fields[i], true, enter = if (i == names.lastIndex) last else Enter.NEXT) {
            form.fields[i] = it
        }
    }
    val empty = Nutrient.entries.filterIndexed { i, _ -> form.fields[i + 1].toDoubleOrNull() == null }
    val worked = if (first || base == null) null else form.nutrition(base.n)
    val amounts = worked?.let { n -> empty.mapNotNull { x -> x.of(n)?.let { grams(it) + " " + x.title.lowercase() } } }
    if (!amounts.isNullOrEmpty()) Hint("Worked out: " + amounts.joinToString() + ".")
}

@Composable
private fun UnitWheels(form: ServingForm, free: List<String>) {
    val turn = form to form.turns
    var typing by remember(turn) { mutableStateOf(false) }
    var text by remember(turn) { mutableStateOf("") }
    // The wheel keeps an odd number, such as a label's 55 g, as one of its choices.
    var exact by remember(turn) { mutableDoubleStateOf(form.amount) }
    val request = remember { FocusRequester() }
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
            Column(Modifier.weight(1f)) {
                Input(
                    "Amount" + if (form.unit.isEmpty()) "" else " (" + displayUnit(form.unit) + ")",
                    text,
                    true,
                    Modifier.fillMaxWidth().focusRequester(request),
                    enter = Enter.CLOSE,
                    entered = ::finish,
                ) {
                    text = it
                    form.amount = it.toDoubleOrNull() ?: 0.0
                    form.known = true
                }
                TextAction(::finish, enabled = form.amount.positive()) { Text("Done") }
                StartTyping(request)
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
    if (form.wheel == OTHER_UNIT) Input("Name of the unit, e.g. slice", form.name) { form.name = it }
}

/** What a saved food can be logged in. [change] saves it with a unit more or less. */
@Composable
fun FoodUnits(f: Food, used: (Serving) -> Boolean, guard: LeaveGuard?, change: ((Food) -> Unit)?) {
    var adding by remember(f.key) { mutableStateOf<ServingForm?>(null) }
    val list = remember(f) { f.servingList() }
    val notice = remember(f.key) { RemovalNotice() }
    notice.Watch()
    // Undo comes after the removal was saved, so it starts from the food and the diary as they are then.
    val undo by rememberUpdatedState { s: Serving ->
        runCatching { f.withServing(s) }.onSuccess { change?.invoke(it) }
        Unit
    }
    Panel {
        Heading("Units")
        list.forEachIndexed { i, item ->
            if (i > 0) HorizontalDivider()
            val own = f.servings.orEmpty().firstOrNull { it.unit == item.unit }
            val kept = own != null && used(own)
            ServingRow(
                UnitAmount(item.unit, item.amount).label,
                item.unit,
                item.n,
                note = if (kept) "Used in a meal or a recipe" else null,
                remove =
                    if (own == null || kept || change == null) null
                    else ({
                        change(f.withoutServing(own))
                        notice.show(UnitAmount(own.unit, own.amount).label + " removed") { undo(own) }
                    }),
            )
        }
        if (notice.showing) notice.Host()
        if (change != null && adding == null)
            TextAction({ adding = ServingForm(nextUnit(freeUnits(f.units.keys))) }) { Text("Add another unit") }
    }
    val form = adding ?: return
    guard?.Watch(form.content != remember(form) { form.content })
    Panel {
        ServingFields(form, freeUnits(f.units.keys), list.first(), first = false, last = Enter.CLOSE) { adding = null }
        val taken = form.unit.isNotEmpty() && f.units.keys.any { sameKind(it, form.unit) }
        val next = form.serving(f.n)?.takeIf { !taken }?.let { runCatching { f.withServing(it) }.getOrNull() }
        if (taken) Hint("This ingredient already has " + displayUnit(form.unit) + ".")
        Action("Add " + form.label, next != null) {
            change?.invoke(next!!)
            adding = null
        }
    }
}
