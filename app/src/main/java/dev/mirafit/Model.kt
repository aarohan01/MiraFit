package dev.mirafit

import com.google.gson.Gson
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToLong

fun id() = UUID.randomUUID().toString()

/** For text fields, which cannot hold thousands separators. */
fun Double.f() = String.format(Locale.US, "%.2f", this).trimEnd('0').trimEnd('.')

/** For reading: the same number with thousands separators. */
fun Double.shown() = String.format(Locale.US, "%,.2f", this).trimEnd('0').trimEnd('.')

private val fullDate = DateTimeFormatter.ofPattern("MMM d, yyyy")

private val weekdayDate = DateTimeFormatter.ofPattern("EEE, MMM d")

/** One date style everywhere: Dec 22, 2026. */
fun LocalDate.shown(): String = format(fullDate)

/** A day to choose or log on, such as "Today · Tue, Dec 22". Another year is named too. */
fun LocalDate.named(today: LocalDate = LocalDate.now()): String =
    (if (this == today) "Today · " else "") + format(weekdayDate) + if (year == today.year) "" else ", $year"

fun LocalDateTime.shown(): String =
    toLocalDate().shown() + ", " + format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))

fun whole(x: Double) = String.format(Locale.US, "%,d", x.roundToLong())

fun kcalText(x: Double) = whole(x) + " kcal"

fun Double.positive() = isFinite() && this > 0 && this <= 1e8

fun <T> Set<T>.toggle(x: T) = if (x in this) this - x else this + x

data class Nutrition(
    val kcal: Double = 0.0,
    val protein: Double = 0.0,
    val carbs: Double = 0.0,
    val fat: Double = 0.0,
    val fiber: Double? = null,
    // Absent on older exports. Bits 1, 2, 4 flag missing protein, carbs or fat.
    val missing: Int = 0,
    // What a label says beside these, by the keys of [More]. Absent on older foods, and on what is logged.
    val more: Map<String, Double>? = null,
    // The keys in [more] that not every ingredient of a recipe states.
    val partly: Set<String>? = null,
) {
    val knownProtein
        get() = protein.takeIf { missing and 1 == 0 }

    val knownCarbs
        get() = carbs.takeIf { missing and 2 == 0 }

    val knownFat
        get() = fat.takeIf { missing and 4 == 0 }

    operator fun times(x: Double) =
        Nutrition(kcal * x, protein * x, carbs * x, fat * x, fiber?.times(x), missing, more?.mapValues { it.value * x }, partly)

    operator fun plus(y: Nutrition) = main(y).withMoreOf(listOf(this, y))

    /** The sum without [more]. */
    internal fun main(y: Nutrition) =
        Nutrition(
            kcal + y.kcal,
            protein + y.protein,
            carbs + y.carbs,
            fat + y.fat,
            if (fiber != null && y.fiber != null) fiber + y.fiber else null,
            missing or y.missing,
        )

    /** Compares the main nutrients. The ones in [more] never keep a recipe or an entry from being opened. */
    internal fun matchesSaved(saved: Nutrition): Boolean {
        saved.check()
        fun close(a: Double, b: Double): Boolean {
            val scale = maxOf(kotlin.math.abs(a), kotlin.math.abs(b))
            return kotlin.math.abs(a - b) <= maxOf(1e-9, scale * 1e-12)
        }

        val savedFiber = saved.fiber
        return missing == saved.missing &&
            close(kcal, saved.kcal) &&
            close(protein, saved.protein) &&
            close(carbs, saved.carbs) &&
            close(fat, saved.fat) &&
            if (fiber == null || savedFiber == null) fiber == savedFiber
            else close(fiber, savedFiber)
    }

    fun check() =
        require(
            missing in 0..7 &&
                (listOfNotNull(kcal, protein, carbs, fat, fiber) + more?.values.orEmpty()).all {
                    it.isFinite() && it in 0.0..1e10
                }
        ) {
            "Invalid nutrient amount"
        }
}

fun Iterable<Nutrition>.total() = fold(Nutrition(fiber = 0.0)) { n, y -> n.main(y) }.withMoreOf(toList())

enum class Nutrient(val title: String, val of: (Nutrition) -> Double?) {
    PROTEIN("Protein", { it.knownProtein }),
    CARBS("Carbs", { it.knownCarbs }),
    FAT("Fat", { it.knownFat }),
    FIBER("Fiber", { it.fiber }),
}

/** What several foods add up to when some of them don't state a nutrient. */
data class KnownAmount(val amount: Double, val unknown: Int, val items: Int) {
    val complete
        get() = unknown == 0

    /** Null when no food states it. */
    val value
        get() = amount.takeIf { complete || unknown < items }
}

fun Iterable<Nutrition>.known(nutrient: Nutrient): KnownAmount {
    val amounts = map(nutrient.of)
    return KnownAmount(amounts.sumOf { it ?: 0.0 }, amounts.count { it == null }, amounts.size)
}

data class Portion(
    val food: String = "",
    val amount: Double = 0.0,
    val unit: String = "",
    val edible: Double = 100.0,
) {
    fun of(f: Food): Nutrition {
        require(f.key == food && amount.positive() && edible > 0 && edible <= 100) {
            "Invalid amount or edible %"
        }
        require(unit in f.units) { "Unsupported unit for " + f.name }
        val own = f.servingWith(unit)
        val n = own?.n ?: f.n
        val divisor = own?.amountIn(unit) ?: f.units.getValue(unit)
        return (n * (amount / divisor * edible / 100)).also { it.check() }
    }
}

/** An amount of a food with nutrition of its own, such as 1 cup of a food whose other values are for 100 g. */
data class Serving(val unit: String = "", val amount: Double = 0.0, val n: Nutrition = Nutrition()) {
    /** The same amount in another unit of its kind. */
    internal fun amountIn(other: String): Double =
        if (other == unit) amount else equalAmount(mapOf(unit to amount), other) ?: error("Not a unit of one kind")
}

/** The source of the foods that MiraFit starts with. */
internal const val STARTER_NOTE = "Estimate • check package"

data class Food(
    val key: String = id(),
    val name: String,
    val n: Nutrition,
    // How much of each unit goes with [n]. For the units in [servings] this only leads to a weight.
    val units: Map<String, Double>,
    val parts: List<Portion> = emptyList(),
    val note: String = STARTER_NOTE,
    // Gson maps absent primitive flags in 0.1.0 diaries to false.
    val deleted: Boolean = false,
    // A USDA reference used in the diary or a recipe can exist without a Kitchen listing.
    val catalogOnly: Boolean = false,
    // A built-in icon's name or a photo's id. Without one, the name decides.
    val icon: String? = null,
    // Nutrition typed for units that [n] was not given for. Absent on older diaries.
    val servings: List<Serving>? = null,
    // Keys of the versions before this one, which past meals still use. Absent on foods that were never edited.
    val former: List<String>? = null,
    // The number on its package, so that a scan finds it. Absent on older foods.
    val barcode: String? = null,
    // What it is also called, so that a search finds it. Absent on foods with one name.
    val otherNames: List<String>? = null,
) {
    val recipe
        get() = parts.isNotEmpty()

    /** The amount that [unit] gets its nutrition from, when that is not [n]. */
    internal fun servingWith(unit: String): Serving? = servings?.firstOrNull { sameKind(it.unit, unit) }

    fun check() {
        require(
            key.isNotBlank() &&
                name.isNotBlank() &&
                units.isNotEmpty() &&
                units.all { it.key.isNotBlank() && it.value.positive() }
        ) {
            "Check name and yield"
        }
        n.check()
        servings?.forEachIndexed { i, serving ->
            serving.n.check()
            require(
                serving.amount.positive() &&
                    serving.unit in units &&
                    !sameKind(serving.unit, units.keys.first()) &&
                    servings.take(i).none { sameKind(it.unit, serving.unit) }
            ) {
                "Check the units"
            }
        }
    }
}

data class Entry(
    val key: String = id(),
    val date: String,
    val category: Int,
    val portion: Portion,
    val n: Nutrition,
)

data class Reading(
    val kg: Double? = null,
    val steps: Double? = null,
    val active: Double? = null,
    val burn: Double? = null,
    val source: String = "Manual",
    val weightSource: String? = null,
    val sleepMinutes: Double? = null,
    val sleepSource: String? = null,
    val workoutCalories: Double? = null,
    val workoutSource: String? = null,
    val stepsSource: String? = null,
    val activeSource: String? = null,
    val burnSource: String? = null,
) {
    fun deficit(n: Nutrition) = burn?.minus(n.kcal)
}

/** Something that was deleted on [day] and can still come back: a Diary entry, or a food or recipe of Kitchen. */
data class Trashed(
    val key: String = id(),
    val day: String = "",
    val entry: Entry? = null,
    // The key of a food or recipe. The food itself stays in the diary's foods, marked as deleted.
    val food: String? = null,
    val favorite: Boolean = false,
)

data class Diary(
    val version: Int = 1,
    val foods: List<Food>,
    val log: List<Entry> = emptyList(),
    val categories: List<String> =
        listOf("Breakfast", "Morning snack", "Lunch", "Evening snack", "Dinner", "Late snack"),
    val hidden: Set<Int> = emptySet(),
    val favorites: Set<String> = emptySet(),
    val goal: Double = 1800.0,
    val protein: Double = 140.0,
    val complete: Set<String> = emptySet(),
    val health: Map<String, Reading> = emptyMap(),
    val applied: Set<String> = emptySet(),
    val carbohydrateGoal: Double? = null,
    val fatGoal: Double? = null,
    val fiberGoal: Double? = null,
    val diaryHealthLayout: String? = null,
    val hideDiaryWeek: Boolean? = null,
    val excludedReportDays: Set<String>? = null,
    val reportDates: String? = null,
    // What was deleted, oldest first. Absent while there is nothing, and on older diaries.
    val trash: List<Trashed>? = null,
    // The goals of each time, oldest first. Without them [goal] holds for every day.
    val plans: List<GoalPlan>? = null,
    val weightGoal: WeightGoal? = null,
    // Carbs, fat, and fiber follow the calorie goal of the day.
    val macrosFollow: Boolean? = null,
    // The day of the last answer to what the weight says about the burned calories.
    val weightAnswer: String? = null,
    // Days without food on purpose. See [fastedDays].
    val fasts: Set<String>? = null,
    // Whether MiraFit changes the deficit or the date by itself when the weight is off its plan. Otherwise it asks.
    val planSelf: Boolean? = null,
    // The day of the last answer to that question, or of the last change.
    val planAnswer: String? = null,
    // What held before the last change by itself, until it is kept or taken back.
    val planChange: PlanChange? = null,
    // The icons and colors chosen for meals, by their place in [categories]. Absent while all have their first ones.
    val mealLooks: Map<Int, MealLook>? = null,
    // For MiraFit's own count of the burned calories, see OwnBurn.kt. Both lists begin with the oldest.
    val body: Body? = null,
    val rests: List<RestPlan>? = null,
    val sources: List<SourcePlan>? = null,
    val workouts: List<AddedWorkout>? = null,
    // The first day that goes by that count, and the finished days since then. See OwnDays.kt.
    val ownFrom: String? = null,
    val ownDays: Map<String, OwnDay>? = null,
) {
    // Old exports lack these fields. Keep the original calorie and protein targets.
    val carbTarget
        get() = carbohydrateGoal ?: 175.0

    val fatTarget
        get() = fatGoal ?: 60.0

    val fiberTarget
        get() = fiberGoal ?: 30.0

    fun food(key: String) = foods.first { it.key == key }

    /** The food that new meals use for [key], which can be a later version of it. */
    fun latest(key: String): Food? =
        foods.firstOrNull { it.key == key && !it.deleted && !it.catalogOnly }
            ?: foods.lastOrNull { !it.deleted && key in it.former.orEmpty() }

    /** The same amount of the food as it is now. A unit that the food no longer has keeps the earlier version. */
    fun latest(p: Portion): Portion =
        latest(p.food)?.takeIf { it.key != p.food && p.unit in it.units }?.let { p.copy(food = it.key) } ?: p

    fun calc(p: Portion) = p.of(food(p.food))

    /** What an entry keeps. The food stays with it, so [Nutrition.more] is not written down for every meal. */
    internal fun logged(p: Portion) = calc(p).copy(more = null, partly = null)

    /** The nutrition of an entry with [Nutrition.more]. */
    internal fun detailed(e: Entry): Nutrition =
        foods.firstOrNull { it.key == e.portion.food }?.takeIf { it.n.more != null }
            ?.let { f -> runCatching { e.portion.of(f) }.getOrNull() }
            ?.let { e.n.copy(more = it.more, partly = it.partly) } ?: e.n

    fun deleteRecipe(key: String): Diary {
        val target = food(key)
        require(target.recipe && !target.deleted)
        return copy(
            foods = foods.map { if (it.key == key) it.copy(deleted = true) else it },
            favorites = favorites - key,
        ).withoutUnusedFoods().validate()
    }

    /**
     * Leaves out deleted foods that nothing needs any more. The ones that reproduce a logged portion or a saved
     * recipe stay, and so do the ones in the trash and those in [inUse].
     */
    internal fun withoutUnusedFoods(inUse: Set<String> = emptySet()): Diary {
        val needed = inUse.toMutableSet()
        log.forEach { needed += it.portion.food }
        trash?.forEach { item -> listOfNotNull(item.food, item.entry?.portion?.food).forEach { needed += it } }
        val keep = mutableListOf<Food>()
        // Ingredients always precede their parents.
        for (f in foods.asReversed()) {
            // Without the deleted one, a starter that updates bring along would come back.
            if (!f.deleted || f.key in needed || namedMilk.any { it.key == f.key }) {
                keep += f
                f.parts.forEach { needed.add(it.food) }
            }
        }
        return copy(foods = keep.reversed())
    }

    /** Takes a recipe or an ingredient out of Kitchen. Meals and recipes that use it keep it. */
    fun deleteFromKitchen(key: String): Diary {
        val target = food(key)
        if (target.recipe) return deleteRecipe(key)
        require(!target.deleted)
        // A food of the lists can be found and saved again, so it only leaves Kitchen.
        val gone = if (target.listed) target.copy(catalogOnly = true) else target.copy(deleted = true)
        return copy(foods = foods.map { if (it.key == key) gone else it }, favorites = favorites - key).validate()
    }

    fun recipe(
        name: String,
        parts: List<Portion>,
        count: Double,
        unit: String,
        grams: Double?,
        key: String = id(),
    ): Food {
        require(
            parts.isNotEmpty() &&
                count.positive() &&
                unit !in listOf("batch", "g", "oz") &&
                foods.none { it.key == key }
        ) {
            "Add ingredients and a valid yield"
        }
        val units = linkedMapOf(unit to count, "batch" to 1.0)
        if (grams != null) units["g"] = grams
        return Food(key, name.trim(), parts.map { calc(it) }.total(), units, parts, "Saved recipe")
            .withPortions()
            .also { it.check() }
    }

    fun put(date: String, cat: Int, p: Portion, key: String = id()): Diary {
        LocalDate.parse(date)
        require(cat in categories.indices)
        val entry = Entry(key, date, cat, p, logged(p))
        val i = log.indexOfFirst { it.key == key }
        return copy(log = if (i == -1) log + entry else log.toMutableList().also { it[i] = entry })
    }

    fun validate(): Diary {
        require(
            version == 1 &&
                goal.positive() &&
                protein.positive() &&
                carbTarget.positive() &&
                fatTarget.positive() &&
                fiberTarget.positive() &&
                categories.isNotEmpty() &&
                categories.all { it.isNotBlank() }
        )
        require(
            categories.indices.any { it !in hidden } && log.distinctBy { it.key }.size == log.size
        )
        val seen = mutableMapOf<String, Food>()
        foods.forEach { f ->
            f.check()
            require(f.key !in seen)
            if (f.recipe)
                require(f.parts.map { it.of(seen.getValue(it.food)) }.total().matchesSaved(f.n)) {
                    "Invalid or circular recipe"
                }
            seen[f.key] = f
        }
        log.forEach {
            LocalDate.parse(it.date)
            require(
                it.category in categories.indices &&
                    it.portion.of(seen.getValue(it.portion.food)).matchesSaved(it.n)
            )
        }
        validateHealthHistory(health)
        complete.forEach { LocalDate.parse(it) }
        excludedReportDays.orEmpty().forEach { LocalDate.parse(it) }
        plans.orEmpty().forEach { it.check() }
        require(plans.orEmpty().zipWithNext().all { (a, b) -> a.from < b.from }) { "Check the goals" }
        weightGoal?.check()
        weightAnswer?.let { LocalDate.parse(it) }
        fasts.orEmpty().forEach { LocalDate.parse(it) }
        planAnswer?.let { LocalDate.parse(it) }
        planChange?.check()
        body?.check()
        rests.orEmpty().forEach { it.check() }
        sources.orEmpty().forEach { it.check() }
        workouts.orEmpty().forEach { it.check() }
        ownFrom?.let { LocalDate.parse(it) }
        ownDays.orEmpty().forEach { (day, own) ->
            LocalDate.parse(day)
            own.check()
        }
        require(
            rests.orEmpty().zipWithNext().all { (a, b) -> a.from < b.from } &&
                sources.orEmpty().zipWithNext().all { (a, b) -> a.from < b.from } &&
                workouts.orEmpty().distinctBy { it.key }.size == workouts.orEmpty().size
        ) {
            "Check the burned calories"
        }
        return this
    }
}

internal fun Diary.canNameMeal(name: String): Boolean = name.isNotBlank() && name !in categories

internal fun Diary.withMealName(meal: Int, name: String): Diary =
    if (meal !in categories.indices || !canNameMeal(name)) this
    else copy(categories = categories.toMutableList().also { it[meal] = name })

/** Hides a meal or shows it again. The last one in sight stays. */
internal fun Diary.withMealToggled(meal: Int): Diary {
    val next = hidden.toggle(meal)
    return if (categories.indices.all { it in next }) this else copy(hidden = next)
}

internal fun validateHealthHistory(health: Map<String, Reading>) {
    health.forEach { (day, reading) ->
        LocalDate.parse(day)
        require(
            listOfNotNull(
                reading.kg, reading.steps, reading.active, reading.burn,
                reading.sleepMinutes, reading.workoutCalories,
            ).all {
                it.isFinite() && it >= 0
            }
        )
    }
}

fun encode(d: Diary) = Gson().toJson(d)

fun decode(s: String) = Gson().fromJson(s, Diary::class.java).whole().validate()

/** Without a list of ingredients or a source it has empty ones, because Gson leaves null in their place. */
internal fun Food.whole(): Food =
    if (listOf<Any?>(parts, note).none { it == null }) this else copy(parts = parts.or(emptyList()), note = note.or(""))

/** The same for the diary, so that what a file leaves out is empty instead of a fault later on. */
private fun Diary.whole(): Diary {
    val named = foods.map { it.whole() }
    if (named == foods && listOf<Any?>(log, categories, hidden, favorites, complete, health, applied).none { it == null }) return this
    return copy(
        foods = named,
        log = log.or(emptyList()),
        categories = categories.or(emptyList()),
        hidden = hidden.or(emptySet()),
        favorites = favorites.or(emptySet()),
        complete = complete.or(emptySet()),
        health = health.or(emptyMap()),
        applied = applied.or(emptySet()),
    )
}

fun range(day: LocalDate, mode: Int): Pair<LocalDate, LocalDate> {
    val start =
        when (mode) {
            1 -> day.minusDays(day.dayOfWeek.value - 1L)
            2 -> day.withDayOfMonth(1)
            3 -> day.withDayOfYear(1)
            else -> day
        }
    return start to
        when (mode) {
            1 -> start.plusDays(6)
            2 -> start.plusMonths(1).minusDays(1)
            3 -> start.plusYears(1).minusDays(1)
            else -> day
        }
}

internal fun Diary.includedReportDay(day: String, today: String): Boolean =
    day < today && day !in excludedReportDays.orEmpty()

internal fun Diary.reportableDays(today: LocalDate): Set<String> =
    (log.map { it.date } + fastedDays()).filterTo(sortedSetOf()) { includedReportDay(it, today.toString()) }

internal fun Diary.includeDayInReports(day: String, include: Boolean): Diary {
    val excluded = excludedReportDays.orEmpty()
    val updated = if (include) excluded - day else excluded + day
    return copy(excludedReportDays = updated.ifEmpty { null })
}

class Report(
    val d: Diary,
    val start: LocalDate,
    val end: LocalDate,
    val today: LocalDate = LocalDate.now(),
) {
    val entries = d.log.filter { it.date in start.toString()..end.toString() }
    val totals = entries.map { it.n }.total()
    val fasted = d.fastedDays().filterTo(sortedSetOf()) { it in start.toString()..end.toString() }
    val days =
        entries.groupBy { it.date }.mapValues { it.value.map { e -> e.n }.total() } +
            fasted.associateWith { Nutrition(fiber = 0.0) }
    val includedDays = days.keys.filter { d.includedReportDay(it, today.toString()) }
    val average =
        if (includedDays.isEmpty()) null
        else includedDays.map(days::getValue).total() * (1.0 / includedDays.size)

    private val foods = entries.groupBy({ it.date }, { it.n }) + fasted.associateWith { emptyList() }
    private val known = Nutrient.entries.associateWith { x -> foods.mapValues { it.value.known(x) } }

    /** The amount the day's foods state. One food without it does not hide the others. */
    fun known(date: String, nutrient: Nutrient): KnownAmount? = known.getValue(nutrient)[date]

    /** Included days whose foods all state this nutrient. Only these can give a true average. */
    fun completeDays(nutrient: Nutrient): Map<String, Double> =
        includedDays.mapNotNull { date ->
            known(date, nutrient)?.takeIf { it.complete }?.let { date to it.amount }
        }.toMap()
}
