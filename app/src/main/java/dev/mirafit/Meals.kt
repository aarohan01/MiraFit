package dev.mirafit

import java.time.LocalDate
import kotlin.math.abs

/** The amount to start from: usually 100 g, or one of what people count, such as an egg or a cup. */
fun Food.standard(): Portion {
    household()?.let { return it }
    val u = units.keys.first()
    return when {
        !recipe -> Portion(key, if (u in listOf("g", "ml")) units.getValue(u) else 1.0, u)
        u in unitChoices() -> Portion(key, 1.0, u)
        "g" in units -> Portion(key, 100.0, "g")
        else -> Portion(key, 1.0, "batch")
    }
}

/** The hours at which the next meal of the day begins. */
internal val mealHours = listOf(10, 12, 16, 18, 22)

/** The meal that goes with an [hour] of the day, or the first one in sight when that is hidden. */
internal fun Diary.mealAt(hour: Int): Int {
    val suggested = mealHours.count { hour >= it }
    return suggested.takeIf { it in categories.indices && it !in hidden } ?: categories.indices.first { it !in hidden }
}

fun Diary.addMeal(day: LocalDate, category: Int, parts: List<Portion>): Diary {
    require(parts.isNotEmpty() && category in categories.indices)
    val items =
        parts.map { Entry(date = day.toString(), category = category, portion = it, n = logged(it)) }
    return copy(log = log + items)
}

fun Diary.repeat(day: LocalDate, category: Int? = null): Diary {
    val prev = day.minusDays(1).toString()
    val copied = log.filter { it.date == prev && (category == null || it.category == category) }
    require(copied.isNotEmpty())
    return copy(
        log =
            log +
                copied.map { e ->
                    // A new meal uses a food as it is now, also when it was edited since yesterday.
                    val p = latest(e.portion)
                    e.copy(key = id(), date = day.toString(), portion = p, n = if (p == e.portion) e.n else logged(p))
                }
    )
}

fun Diary.quick(
    day: LocalDate,
    category: Int,
    name: String,
    calories: Double,
    protein: Double?,
): Diary {
    require(calories.positive())
    val n =
        Nutrition(
            kcal = calories,
            protein = protein ?: 0.0,
            missing = if (protein == null) 7 else 6,
        )
    val item =
        Food(
            name = name.trim().ifEmpty { "Quick calories" },
            n = n,
            units = mapOf("portion" to 1.0),
            note = "Quick add",
            deleted = true,
        )
    item.check()
    return copy(foods = foods + item).put(day.toString(), category, item.standard())
}

fun Diary.revise(original: Food?, version: Food): Diary {
    val updated = copy(foods = foods + version)
    if (original == null) return updated
    require(original.recipe && version.recipe)
    return updated
        .copy(favorites = if (original.key in favorites) favorites + version.key else favorites)
        .deleteRecipe(original.key)
}

/** Foods to offer for the meal [cat], or for a recipe when it is null. */
fun Diary.suggestions(cat: Int?, query: String, filter: Int): List<Food> {
    val replaced = foods.filterNot { it.deleted }.flatMap { it.former.orEmpty() }.toSet()
    // A USDA food that was edited stands here only as the edited one.
    val offered = foods.filterNot { it.deleted || it.catalogOnly && it.key in replaced }
    // Meals logged with an earlier version count for the food as it is now.
    val now = mutableMapOf<String, String>()
    offered.forEach { f -> f.former?.forEach { now[it] = f.key } }
    offered.forEach { now[it.key] = it.key }
    val used =
        if (cat != null) log.filter { it.category == cat }.map { it.portion.food }
        else
            log.map { it.portion.food } +
                foods.filter { it.recipe && !it.deleted }.flatMap { r -> r.parts.map { it.food } }
    val counts = used.mapNotNull { now[it] }.groupingBy { it }.eachCount()
    val starters =
        if (cat == null) emptyList()
        else if (cat < 2) listOf("cup", "egg", "bowl", "apple", "milk")
        else listOf("gravy", "rice", "plate", "tikka", "bowl")
    val pool = offered.matched(query)
    if (query.isNotBlank() && filter == 0) return pool
    return when (filter) {
        1 -> {
            val index = pool.associateBy { it.key }
            log.asReversed().mapNotNull { now[it.portion.food] }.distinct().mapNotNull { index[it] }
        }
        2 -> pool.filter { it.recipe }.asReversed()
        3 -> pool.filter { it.key in favorites }
        else ->
            pool.sortedWith(
                compareByDescending<Food> { counts[it.key] ?: 0 }
                    .thenBy { starters.indexOf(it.key).let { j -> if (j < 0) 100 else j } }
                    .thenByDescending { it.key in favorites }
            )
    }
}

/** [key] and every recipe that uses it, directly or through another recipe. */
internal fun Diary.dependents(key: String): Set<String> {
    val found = mutableSetOf(key)
    // Ingredients always precede their parents.
    foods.forEach { f -> if (f.parts.any { it.food in found }) found += f.key }
    return found
}

data class Contribution(
    val food: Food,
    val portion: Portion,
    val kcal: Double,
    val share: Double,
    val scale: Double,
)

fun Diary.breakdown(f: Food, scale: Double) =
    f.parts.map { p ->
        val item = food(p.food)
        val amount = calc(p).kcal
        Contribution(
            item,
            p.copy(amount = p.amount * scale),
            amount * scale,
            if (f.n.kcal > 0) amount / f.n.kcal else 0.0,
            scale * p.amount / item.units.getValue(p.unit) * p.edible / 100.0,
        )
    }

/** Marks a food as the one that comes after [earlier], so it keeps that one's place in the lists. */
private fun Food.after(earlier: Food) = copy(former = (earlier.former.orEmpty() + earlier.key).distinct())

/** Whether [version] says the same as this food about every unit that this one has. It can have more of them. */
private fun Food.agreesWith(version: Food): Boolean =
    version.n == n &&
        version.units.keys.first() == units.keys.first() &&
        units.all { (unit, amount) -> version.units[unit]?.let { abs(it - amount) <= 1e-9 * amount } == true } &&
        version.servings.orEmpty().containsAll(servings.orEmpty())

/**
 * Saves an ingredient that was edited. A new name, picture, source, or unit goes on the saved ingredient itself.
 * New numbers count from now on: meals of the past keep the old ones.
 */
fun Diary.editIngredient(original: Food, version: Food): Diary {
    require(!original.recipe && !version.recipe && !food(original.key).deleted)
    // MiraFit names its own starters and the foods of its lists, so those become ingredients of one's own with a new name.
    val named = original.listed || original.note == version.note && original.note == STARTER_NOTE
    val sameTitle =
        version.name == original.name && version.note == original.note && version.icon == original.icon &&
            version.otherNames == original.otherNames
    if (!original.agreesWith(version) || named && !sameTitle) return reviseForFuture(original, version)
    val changed =
        original.copy(
            name = version.name,
            note = version.note,
            icon = version.icon,
            units = original.units + version.units.filterKeys { it !in original.units },
            servings = version.servings,
            barcode = version.barcode,
            otherNames = version.otherNames,
        )
    return copy(foods = foods.map { if (it.key == original.key) changed else it }).validate()
}

/** [recipe] with other [parts], as a food of its own. Everything else about it stays. */
internal fun Diary.remade(recipe: Food, parts: List<Portion>): Food =
    recipe(
        recipe.name,
        parts,
        recipe.units.values.first(),
        recipe.units.keys.first(),
        if (recipe.weightIsEstimated) estimatedWeight(parts) else recipe.units["g"],
    ).copy(note = recipe.note, icon = recipe.icon, otherNames = recipe.otherNames)

/** The recipes in Kitchen that have [key] as an ingredient. */
internal fun Diary.recipesWith(key: String): List<Food> =
    foods.filter { r -> r.recipe && !r.deleted && r.parts.any { it.food == key } }

/**
 * Refresh active dependent recipes without changing any logged or retained version. An unknown new
 * gram basis cannot be substituted safely; retain that old reference.
 */
fun Diary.reviseForFuture(original: Food?, revised: Food): Diary {
    if (original == null) return revise(null, revised)
    require(original.recipe == revised.recipe)
    val version = revised.after(original)
    val nextVersions = linkedMapOf(original.key to version)
    var next =
        copy(
            foods = foods + version,
            favorites = if (original.key in favorites) favorites + version.key else favorites,
        )
    foods
        .filter { it.recipe && !it.deleted && it.key != original.key }
        .forEach { parent ->
            var changed = false
            val parts =
                parent.parts.map { p ->
                    val replacement = nextVersions[p.food] ?: return@map p
                    val old = food(p.food)
                    val unit =
                        when {
                            p.unit in replacement.units -> p.unit
                            !old.recipe -> return@map p
                            p.unit == old.units.keys.first() -> replacement.units.keys.first()
                            else -> return@map p
                        }
                    changed = true
                    p.copy(food = replacement.key, unit = unit)
                }
            if (changed) {
                val refreshed = next.remade(parent, parts).after(parent)
                nextVersions[parent.key] = refreshed
                next =
                    next.copy(
                        foods = next.foods + refreshed,
                        favorites =
                            if (parent.key in next.favorites) next.favorites + refreshed.key
                            else next.favorites,
                    )
            }
        }
    nextVersions.keys.reversed().forEach { key ->
        if (next.foods.any { it.key == key && !it.deleted }) next = next.deleteFromKitchen(key)
    }
    return next.copy(foods = next.foods.withRecipeWeights()).validate()
}
