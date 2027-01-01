package dev.mirafit

import androidx.compose.runtime.*
import kotlin.math.abs

data class UnitAmount(val unit: String, val amount: Double) {
    val label
        get() = wheelNumber(amount) + " " + displayUnit(unit)
}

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

/**
 * What a saved food's nutrition is shown for: 100 g, 100 mL, or 1 of every other unit, so that foods can be compared.
 * The amounts of the label stay as they were saved. A new entry in the diary still starts from [standard].
 */
internal fun Food.shownPortions(): List<Portion> =
    if (recipe) listOf(standard())
    else unitGroups().map { group ->
        Portion(key, startAmount(group.unit), group.unit).takeIf { runCatching { it.of(this) }.isSuccess }
            ?: Portion(key, group.amount, group.unit)
    }

/** The first of the [shownPortions], or the portion of a dish that its table lists first. */
internal fun Food.shownPortion(): Portion = household() ?: shownPortions().first()

/**
 * The amount with its unit. One serving also says how much that is, when the package told it, and so do the units of the
 * USDA.
 */
internal fun Portion.shownLabel(f: Food): String {
    val label = UnitAmount(unit, amount).label
    if (unit != SERVING && !(f.measured && UnitKind.of(unit) != UnitKind.WEIGHT) || f.recipe) return label
    val (first, reference) = f.units.entries.first()
    if (first != "g" && first != "ml") return label
    val own = f.servingWith(unit)
    val size =
        when {
            own == null -> amount / f.units.getValue(unit) * reference
            // Calories lead from one to the other, so only the same nutrition is the same amount.
            own.n.kcal > 0 && own.n == f.n -> amount / own.amount * reference
            else -> return label
        }
    return label + " (" + size.shown() + " " + displayUnit(first) + ")"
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
 * The nutrition typed for another unit, in the order of [ServingForm.fields]. What was left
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
    val more = linkedMapOf<String, Double>()
    More.entries.forEach { x ->
        val amount = typed.getOrNull(x.field(false))
        val percent = typed.getOrNull(x.field(true))
        val known = base.moreOf(x)
        when {
            amount != null -> more[x.key] = amount
            percent != null -> more[x.percentKey] = percent
            known != null ->
                (if (known.value == 0.0) 0.0 else share?.times(known.value))?.let { more[if (known.percent) x.percentKey else x.key] = it }
        }
    }
    return Nutrition(
        kcal,
        protein ?: 0.0,
        carbs ?: 0.0,
        fat ?: 0.0,
        value(4, base.fiber),
        listOf(protein, carbs, fat).withIndex().sumOf { (i, v) -> if (v == null) 1 shl i else 0 },
        more.ifEmpty { null },
    )
}

/** The kinds of unit that every ingredient can have, besides one's own. Each has nutrition of its own. */
enum class UnitKind(val title: String, val examples: String, val units: List<String>) {
    WEIGHT("Weight", "g, oz", listOf("g", "oz")),
    VOLUME("Volume", "cup, tbsp, tsp, fl oz, mL", listOf("cup", "tbsp", "tsp", "fl oz", "ml")),
    COUNT("Count", "pieces, like eggs", listOf("unit")),
    SERVING_SIZE("Serving", "as the package counts it", listOf(SERVING));

    companion object {
        /** The kind of a unit that MiraFit knows. Older ingredients can have a "piece" that a person named. */
        fun of(unit: String): UnitKind? = if (unit == "piece") COUNT else entries.firstOrNull { unit in it.units }

        /** The unit that a typed name means. */
        internal fun named(text: String): String {
            val typed = text.trim()
            return if (typed.lowercase() in listOf("piece", "pieces", "count")) "unit"
            else if (typed.lowercase() in listOf(SERVING, "servings")) SERVING
            else standardUnits.firstOrNull { it.equals(typed, ignoreCase = true) } ?: typed
        }
    }
}

/** Whether an ingredient can have only one of these units, because one is worked out from the other. */
private fun sameUnit(a: String, b: String) = sameKind(a, b) || displayUnit(a).equals(displayUnit(b), ignoreCase = true)

private val fractions = listOf(0.25, 1.0 / 3, 0.5, 2.0 / 3, 0.75).associateBy { wheelNumber(it) }

/** The parts of a cup or a spoon that are one tap away. */
internal val measures: List<Double> = fractions.values + 1.0

/** An amount as its field shows it. */
private fun shownAmount(amount: Double) = wheelNumber(amount).takeIf { it in fractions } ?: precise(amount)

/** An amount of an ingredient with the nutrition typed for it. */
@Stable
class ServingForm(unit: String, amount: Double = startAmount(unit), n: Nutrition? = null) {
    /** Whether the person names this unit. */
    val own = UnitKind.of(unit) == null

    var unit by mutableStateOf(unit)
        private set

    /** What was typed as the name of an [own] unit. */
    var name by mutableStateOf(unit)
        private set

    /** The amount behind the field, which can't show every number exactly. */
    private var exactAmount = shownAmount(amount) to amount

    var amountText: String by mutableStateOf(exactAmount.first)

    val amount: Double
        get() =
            if (amountText == exactAmount.first) exactAmount.second
            else fractions[amountText.trim()] ?: amountText.toDoubleOrNull() ?: 0.0

    /** The numbers behind the fields, which show two decimals. */
    private var exact: List<Double?> = emptyList()

    /**
     * Calories, protein, carbs, fat, and fiber, and then two for each nutrient of [More]: its amount and its percentage.
     * What is empty is worked out where that is possible.
     */
    val fields = mutableStateListOf<String>()

    /** The unit whose numbers are those of this one too, because a label names both for the same amount of food. */
    internal var like by mutableStateOf<String?>(null)

    /** Whether a label named this unit beside another one, and it isn't saved yet. */
    val captured: Boolean
        get() = like != null

    /** Whether a label was just read for this unit. */
    internal var scanned by mutableStateOf(false)

    /** Nutrients that the saved food says nothing about, so they aren't asked for. */
    private var unknown: Set<Int> = emptySet()

    /** What a saved food says about this amount. */
    private var saved: Nutrition? = n

    private var savedContent: List<String> = emptyList()

    /** What the person found when this was opened. */
    private var opened: List<String> = emptyList()

    /** The order of the units that the person named. */
    internal var place = 0

    init {
        fill(n)
        savedContent = content
        opened = content
    }

    /** Everything that the person can change. */
    internal val content: List<String>
        get() = listOf(unit, precise(amount)) + fields

    val changed: Boolean
        get() = content != opened

    /** Whether there is something to save, if only what a label says. */
    val toSave: Boolean
        get() = changed || captured || scanned

    /** Exactly what the saved food says, as long as nothing here is different. */
    internal val untouched: Nutrition?
        get() = saved?.takeIf { content == savedContent }

    val label: String
        get() = (if (amount.positive()) wheelNumber(amount) else "…") + " " + if (unit.isEmpty()) "unit" else displayUnit(unit)

    internal fun fill(n: Nutrition?) {
        exact = values(n)
        fields.clear()
        fields.addAll(exact.map { it?.f().orEmpty() })
        unknown = if (n == null) emptySet() else exact.indices.filter { exact[it] == null }.toSet()
    }

    /** Shows the numbers [n] that a label gives for this amount, as long as nobody changed anything. */
    internal fun show(n: Nutrition) {
        fill(n)
        saved = n
        savedContent = content
        opened = content
    }

    /** Leaves the values empty that are worked out from [base] anyway, so that they go on following it. */
    internal fun follow(base: Nutrition) {
        val kcal = exact[0] ?: return
        val worked = values(nutritionFrom(listOf(kcal, null, null, null, null), base))
        exact = exact.mapIndexed { i, own -> own.takeUnless { i > 0 && it != null && worked[i]?.isAbout(it) == true } }
        exact.forEachIndexed { i, own -> if (own == null) fields[i] = "" }
        savedContent = content
        opened = content
    }

    /** Leaves everything empty, because it all follows from another amount. */
    internal fun followAll() {
        exact = exact.map { null }
        for (i in fields.indices) fields[i] = ""
        savedContent = content
        opened = content
    }

    /** Fills in a field. A nutrient is either an amount or a percentage, so the other one gets empty. */
    fun write(field: Int, text: String) {
        fields[field] = text
        if (field >= MAIN_FIELDS && text.isNotBlank()) fields[More.twin(field)] = ""
    }

    internal fun copy(): ServingForm =
        ServingForm(unit).also {
            it.name = name
            it.exactAmount = exactAmount
            it.amountText = amountText
            it.exact = exact
            it.fields.clear()
            it.fields.addAll(fields)
            it.unknown = unknown
            it.saved = saved
            it.savedContent = savedContent
            it.place = place
            it.opened = it.content
        }

    internal companion object {
        /** All of a form as Android can keep it. */
        internal class Kept(
            val own: Boolean,
            val unit: String,
            val name: String,
            val shown: String,
            val amount: Double,
            val amountText: String,
            val exact: List<Double?>,
            val fields: List<String>,
            val unknown: Set<Int>,
            val saved: Nutrition?,
            val savedContent: List<String>,
            val opened: List<String>,
            val place: Int,
            val like: String?,
            val scanned: Boolean,
        )

        internal fun keep(form: ServingForm) =
            with(form) {
                Kept(
                    own, unit, name, exactAmount.first, exactAmount.second, amountText, exact, fields.toList(), unknown, saved,
                    savedContent, opened, place, like, scanned,
                )
            }

        internal fun open(kept: Kept) =
            ServingForm(if (kept.own) "" else kept.unit).apply {
                unit = kept.unit
                name = kept.name
                exactAmount = kept.shown to kept.amount
                amountText = kept.amountText
                exact = kept.exact
                fields.clear()
                fields.addAll(kept.fields)
                unknown = kept.unknown
                saved = kept.saved
                savedContent = kept.savedContent
                opened = kept.opened
                place = kept.place
                like = kept.like
                scanned = kept.scanned
            }
    }

    fun set(amount: Double) {
        exactAmount = shownAmount(amount) to amount
        amountText = exactAmount.first
    }

    /** Another unit of the same kind. An amount that nobody chose becomes the usual one of that unit. */
    fun choose(next: String) {
        val usual = amount == startAmount(unit)
        unit = next
        if (usual) set(startAmount(next))
    }

    fun rename(text: String) {
        name = text
        unit = UnitKind.named(text)
    }

    /** The first field with something in it that is no number. */
    internal val wrong: Int?
        get() = fields.indices.firstOrNull { fields[it].isNotBlank() && fields[it].toDoubleOrNull() == null }

    /** What still has to be typed when nothing leads to it. */
    internal val empty: List<Int>
        get() = (0..3).filter { fields[it].isBlank() && it !in unknown }

    /** The typed values, with what is empty worked out from [base]. Without it every one is needed, except for fiber. */
    internal fun nutrition(base: Nutrition?): Nutrition? {
        if (wrong != null || base == null && empty.isNotEmpty()) return null
        val typed = fields.mapIndexed { i, text -> exact[i].takeIf { text == it?.f() } ?: text.toDoubleOrNull() }
        return nutritionFrom(typed, base ?: Nutrition(missing = 7))
    }
}

/** In the order of [ServingForm.fields]. */
internal fun values(n: Nutrition?): List<Double?> =
    listOf(n?.kcal, n?.knownProtein, n?.knownCarbs, n?.knownFat, n?.fiber) +
        More.entries.flatMap { x -> n?.moreOf(x).let { listOf(it?.takeIf { !it.percent }?.value, it?.takeIf { it.percent }?.value) } }

private fun Double.isAbout(other: Double) = abs(this - other) <= 1e-9 * maxOf(1.0, abs(this), abs(other))

/** What keeps a unit or an ingredient from being saved, and the [field] it is about. */
data class Missing(val field: Int, val text: String) {
    companion object {
        /** Not about one field. The others are the places in [ServingForm.fields]. */
        const val NONE = -1
        const val NAME = -2
        const val AMOUNT = -3
    }
}

enum class RowState {
    /** Not there yet. */
    ADD,

    /** Being filled in. */
    OPEN,

    /** Half filled in. */
    WAITING,

    SAVED,
}

/** One line in the list of units. It has a [form] unless it only offers to add one of its [kind], or of one's own. */
internal data class UnitRow(val state: RowState, val kind: UnitKind?, val form: ServingForm? = null)

/**
 * The units of an ingredient, new or like [base]. Each is saved on its own with [keep]. The other units are worked
 * out from the first one, as far as nothing is typed for them.
 */
@Stable
class ServingForms(base: Food? = null) {
    /** Something half typed, and the saved unit that it changes. */
    private class Aside(val form: ServingForm, val changing: ServingForm?)

    /** Units of [base] that never had nutrition of their own. They follow the first amount. */
    private var following = base?.units.orEmpty().filterKeys { base?.servingWith(it) == null }

    /** The saved units. */
    val kept =
        mutableStateListOf<ServingForm>().apply {
            base?.servingList()?.forEachIndexed { i, s ->
                add(
                    ServingForm(s.unit, s.amount, s.n).also {
                        it.place = i
                        if (i > 0) if (base.servingWith(s.unit) == null) it.followAll() else it.follow(checkNotNull(get(0).untouched))
                    }
                )
            }
        }

    private val before = kept.map { it.content }

    private var places = kept.size

    private val aside = mutableStateListOf<Aside>()

    /** The unit that is being filled in: a new one, or a copy of [changing]. */
    var open by mutableStateOf<ServingForm?>(null)
        private set

    /** The saved unit that the open one changes. */
    var changing by mutableStateOf<ServingForm?>(null)
        private set

    /** The unit that was saved last, for a moment to show it. */
    var latest by mutableStateOf<ServingForm?>(null)
        private set

    val first: ServingForm
        get() = kept.first()

    /** Something half typed that isn't open. */
    val waiting: ServingForm?
        get() = aside.firstOrNull()?.form

    /** Whether something was typed that isn't saved yet. */
    val unfinished: Boolean
        get() = aside.isNotEmpty() || open?.toSave == true

    /** Whether the saved units are others than before. */
    val changed: Boolean
        get() = kept.map { it.content } != before

    /** Whether a unit that was there before is gone or has other numbers. */
    val numbersChanged: Boolean
        get() = kept.map { it.content }.let { now -> before.any { it !in now } }

    /** The list: a line for each kind, saved or not, and then one's own units. */
    internal val rows: List<UnitRow>
        get() {
            val all =
                kept.map { form ->
                    val typed = aside.firstOrNull { it.changing === form }
                    if (form === changing) UnitRow(RowState.OPEN, UnitKind.of(form.unit), open)
                    else if (typed != null) UnitRow(RowState.WAITING, UnitKind.of(form.unit), typed.form)
                    else UnitRow(RowState.SAVED, UnitKind.of(form.unit), form)
                } +
                    aside.filter { it.changing == null }.map { UnitRow(RowState.WAITING, it.form.kind, it.form) } +
                    listOfNotNull(open?.takeIf { changing == null }).map { UnitRow(RowState.OPEN, it.kind, it) }
            return UnitKind.entries.flatMap { kind -> all.filter { it.kind == kind }.ifEmpty { listOf(UnitRow(RowState.ADD, kind)) } } +
                all.filter { it.kind == null }.sortedBy { it.form!!.place } +
                UnitRow(RowState.ADD, null)
        }

    /** A unit that is being named keeps its line, whatever the name is so far. */
    private val ServingForm.kind
        get() = if (own) null else UnitKind.of(unit)

    /** Whether nothing leads to the values of this one. */
    private fun leads(form: ServingForm) =
        kept.isEmpty() || form === first || form === open && changing === first

    /** How many times the first amount this is, when it follows that one. */
    private fun share(form: ServingForm): Double? {
        if (leads(form) || form.fields.any { it.isNotBlank() }) return null
        val reference = following[first.unit] ?: return null
        val amount = following[form.unit] ?: return null
        return form.amount / amount * reference / first.amount
    }

    /** What an amount holds, as soon as that is known. */
    fun nutrition(form: ServingForm): Nutrition? =
        runCatching {
                if (leads(form)) form.untouched ?: form.nutrition(null)
                else {
                    val base = nutrition(first) ?: return null
                    form.untouched?.takeIf { first.untouched != null }
                        ?: share(form)?.let { base * it }
                        ?: form.nutrition(base)
                }
            }
            .getOrNull()
            ?.takeIf { n -> runCatching { n.check() }.isSuccess }

    /** The unit whose numbers lead to the empty ones of [form]. */
    fun source(form: ServingForm): ServingForm? = if (leads(form)) null else first

    /** Whether even the calories of [form] are worked out, until something is typed. */
    fun follows(form: ServingForm): Boolean = share(form) != null

    /** The ingredient with the saved units. It fails while there is none. */
    fun food(name: String, note: String, icon: String?): Food {
        val n = checkNotNull(nutrition(first))
        val units = linkedMapOf(first.unit to first.amount)
        val (followers, others) = kept.drop(1).partition { share(it) != null }
        following[first.unit]?.let { reference ->
            for ((unit, amount) in following)
                if ((followers + first).any { sameKind(it.unit, unit) })
                    units.putIfAbsent(unit, amount * first.amount / reference)
        }
        val start = Food(name = name, n = n, units = units, note = note, icon = icon).withPortions()
        return others
            .fold(start) { food, form -> food.withServing(Serving(form.unit, form.amount, checkNotNull(nutrition(form)))) }
            .also { it.check() }
    }

    /** The next unit that a label named and that isn't saved yet. */
    private val next: ServingForm?
        get() = aside.map { it.form }.filter { it.captured }.minByOrNull { it.place }

    /** Puts the open unit aside when something was typed for it. */
    private fun close() {
        open?.takeIf { it.toSave }?.let { aside += Aside(it, changing) }
        open = null
        changing = null
        latest = null
    }

    /** Opens a new unit of a [kind], or one that the person names. */
    fun start(kind: UnitKind?) {
        close()
        open = ServingForm(kind?.units?.first().orEmpty()).also { it.place = places++ }
    }

    /** Opens a saved unit. Its changes count once they are saved. */
    fun change(form: ServingForm) {
        close()
        open = form.copy()
        changing = form
    }

    /** Goes on with something half typed. */
    fun resume(form: ServingForm) {
        val typed = aside.firstOrNull { it.form === form } ?: return
        aside -= typed
        close()
        open = typed.form
        changing = typed.changing
        if (typed.form.captured && !typed.form.changed) labelled(typed.form)?.let(::nutrition)?.let(typed.form::show)
    }

    /** The unit that has the numbers of a [captured][ServingForm.captured] one. */
    private fun labelled(form: ServingForm): ServingForm? =
        (kept + aside.map { it.form }).firstOrNull { it !== form && sameUnit(it.unit, form.like.orEmpty()) }

    /** Closes the open unit and drops what was typed for it. What a label named goes with it, or comes next. */
    fun cancel() {
        val gone = open
        open = null
        changing = null
        if (gone?.scanned == true) aside.removeAll { it.form.captured }
        if (gone?.captured == true) next?.let(::resume)
    }

    /** What the open unit still needs. */
    fun missing(): Missing? {
        val form = open ?: return null
        val label = form.label
        val same = (kept.filter { it !== changing } + aside.map { it.form }).firstOrNull { sameUnit(it.unit, form.unit) }
        return when {
            form.unit.isEmpty() -> Missing(Missing.NAME, "Your unit needs a name.")
            same != null ->
                Missing(
                    if (form.own) Missing.NAME else Missing.NONE,
                    "This ingredient already has " + displayUnit(if (form.own && UnitKind.of(form.unit) == null) same.unit else form.unit) + ".",
                )
            !form.amount.positive() -> Missing(Missing.AMOUNT, "Fill in the amount.")
            form.wrong != null -> form.wrong!!.let { Missing(it, "Check " + fieldName(it) + " for $label.") }
            share(form) != null -> null
            else -> {
                val field = form.empty.firstOrNull { it == 0 || leads(form) }
                when {
                    field == 0 -> Missing(0, "Fill in the calories for $label.")
                    field != null ->
                        Missing(field, "Fill in " + nutrientNames[field] + " for $label. Type 0 if there is none.")
                    nutrition(form) == null -> Missing(Missing.NONE, "Check the numbers for $label.")
                    else -> null
                }
            }
        }
    }

    /** Saves the open unit, or says what it still needs. Then the next one of a label opens. */
    fun keep(): Missing? {
        val form = open ?: return null
        missing()?.let { return it }
        val old = changing
        if (old == null) kept += form
        else {
            // The units that follow the first one also follow it under its new name.
            val amount = following[old.unit]
            if (amount != null && form.unit !in following)
                following =
                    if (sameKind(old.unit, form.unit)) following + (form.unit to equalAmount(following, form.unit)!!)
                    else following.mapKeys { if (it.key == old.unit) form.unit else it.key }
            kept[kept.indexOfFirst { it === old }] = form
        }
        open = null
        changing = null
        val saved = if (form.captured && !form.changed && old == null && labelled(form) === first) follow(form) else form
        form.like = null
        form.scanned = false
        next?.let(::resume)
        latest = saved
        return null
    }

    /** Those of [amounts] that this ingredient has no unit for yet. */
    private fun missingFrom(amounts: List<UnitAmount>): List<UnitAmount> =
        amounts.filter { a -> (kept + aside.map { it.form } + listOfNotNull(open)).none { sameUnit(it.unit, a.unit) } }

    /** Remembers what else a label calls the amount of the open unit. Each of [amounts] opens once the one before it is saved. */
    fun alongside(amounts: List<UnitAmount>) {
        val form = open ?: return
        aside.removeAll { it.form.captured }
        form.scanned = true
        missingFrom(amounts).forEach { same ->
            aside += Aside(ServingForm(same.unit, same.amount).also { it.place = places++; it.like = form.unit }, null)
        }
    }

    /** Lets the saved [form] go on following the first unit, because both are the same amount of food. */
    private fun follow(form: ServingForm): ServingForm {
        val reference = following[first.unit] ?: first.amount
        following = following + (first.unit to reference) + (form.unit to form.amount * reference / first.amount)
        val follower = ServingForm(form.unit, form.amount).also { it.place = form.place }
        kept[kept.lastIndex] = follower
        return follower
    }

    /** What the label also calls the open amount, in the order in which it comes next. */
    internal val upcoming: List<ServingForm>
        get() = if (open?.scanned == true) aside.map { it.form }.filter { it.captured } else emptyList()

    /** Takes the saved unit away that is open. What was worked out from it keeps its numbers. The result undoes it. */
    fun remove(): () -> Unit {
        val gone = changing ?: return {}
        val place = kept.indexOfFirst { it === gone }
        val lead = first
        val earlier = kept.toList()
        val followed = following
        val waiting = aside.toList()
        fun solid(form: ServingForm) = form.copy().also { it.fill(nutrition(form)) }
        val spare = solid(gone)
        val left = if (gone === lead) earlier.drop(1).map(::solid) else earlier.filter { it !== gone }
        if (gone === lead) following = emptyMap()
        open = null
        changing = null
        latest = null
        kept.clear()
        kept += left
        if (gone === lead) {
            val now = earlier.drop(1).zip(left)
            aside.clear()
            aside += waiting.map { a -> Aside(a.form, now.firstOrNull { it.first === a.changing }?.second) }
        }
        return {
            val same = kept.size == left.size && kept.indices.all { kept[it] === left[it] }
            if (gone === lead && same && aside.size == waiting.size) {
                kept.clear()
                kept += earlier
                following = followed
                aside.clear()
                aside += waiting
            } else if (kept.none { sameUnit(it.unit, gone.unit) })
                if (kept.firstOrNull() === lead) kept.add(place.coerceAtMost(kept.size), gone) else kept += spare
            // One that was only opened gives way to what comes back.
            if (open?.toSave == false && changing == null) open = null
        }
    }

    /**
     * Opens the unit that a label for [amount] is about. It can be saved, half typed, or new. A label without a
     * readable amount is about the unit in sight, or about a weight.
     */
    fun openFor(amount: UnitAmount?): ServingForm {
        val typed = open
        if (amount == null) {
            if (typed == null) waiting?.let(::resume) ?: if (kept.isEmpty()) start(UnitKind.WEIGHT) else change(first)
            return open!!
        }
        if (typed != null && sameUnit(typed.unit, amount.unit)) return typed
        val put = aside.firstOrNull { sameUnit(it.form.unit, amount.unit) }?.form
        val saved = kept.firstOrNull { sameUnit(it.unit, amount.unit) }
        when {
            put != null -> resume(put)
            saved != null -> change(saved)
            else -> {
                val kind = UnitKind.of(amount.unit)
                start(kind)
                if (kind == null) open!!.rename(amount.unit) else open!!.choose(amount.unit)
                open!!.set(amount.amount)
            }
        }
        return open!!
    }

    /** Takes over the numbers of the first unit, when the open one is the same serving. */
    fun copyFirst() {
        open?.fill(nutrition(first))
    }

    internal companion object {
        /** A unit that is not saved, and the place in [Kept.kept] of the one that it changes. */
        internal class Typed(val form: ServingForm.Companion.Kept, val changing: Int)

        internal class Kept(
            val following: Map<String, Double>,
            val kept: List<ServingForm.Companion.Kept>,
            val aside: List<Typed>,
            val open: Typed?,
            val places: Int,
        )

        internal fun keep(forms: ServingForms) =
            with(forms) {
                fun typed(form: ServingForm, changing: ServingForm?) =
                    Typed(ServingForm.keep(form), kept.indexOfFirst { it === changing })
                Kept(following, kept.map(ServingForm::keep), aside.map { typed(it.form, it.changing) }, open?.let { typed(it, changing) }, places)
            }

        /** The units of [base] as they were kept. */
        internal fun open(base: Food?, from: Kept) =
            ServingForms(base).apply {
                following = from.following
                kept.clear()
                kept += from.kept.map(ServingForm::open)
                aside += from.aside.map { Aside(ServingForm.open(it.form), kept.getOrNull(it.changing)) }
                open = from.open?.let { ServingForm.open(it.form) }
                changing = from.open?.let { kept.getOrNull(it.changing) }
                places = from.places
            }
    }
}

/** How a sentence names the values in [ServingForm.fields]. */
private val nutrientNames = listOf("the calories", "protein", "carbs", "fat", "fiber")

private fun fieldName(field: Int) =
    nutrientNames.getOrNull(field) ?: More.at(field).title.removePrefix("of which ").replaceFirstChar { it.lowercase() }

/** "mL, fl oz and cup" */
internal fun listed(names: List<String>): String =
    if (names.size < 2) names.joinToString() else names.dropLast(1).joinToString() + " and " + names.last()

/** Marks a source whose numbers were changed by hand. */
internal const val EDITED = " · edited"

/** Whether the numbers of this food come from the lists of MiraFit or from Open Food Facts. */
internal val Food.fromCatalog: Boolean
    get() = listed || note.startsWith(PRODUCT_SOURCE)
