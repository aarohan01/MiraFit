package dev.mirafit

import java.time.LocalDate

/** The amount to start from: usually 100 g, or one of what people count, such as an egg or a cup. */
fun Food.standard(): Portion {
    val u = units.keys.first()
    return when {
        !recipe -> Portion(key, if (u in listOf("g", "ml")) units.getValue(u) else 1.0, u)
        u in unitChoices() -> Portion(key, 1.0, u)
        "g" in units -> Portion(key, 100.0, "g")
        else -> Portion(key, 1.0, "batch")
    }
}

fun Diary.addMeal(day: LocalDate, category: Int, parts: List<Portion>): Diary {
    require(parts.isNotEmpty() && category in categories.indices)
    val items =
        parts.map { Entry(date = day.toString(), category = category, portion = it, n = calc(it)) }
    return copy(log = log + items)
}

fun Diary.repeat(day: LocalDate, category: Int? = null): Diary {
    val prev = day.minusDays(1).toString()
    val copied = log.filter { it.date == prev && (category == null || it.category == category) }
    require(copied.isNotEmpty())
    return copy(log = log + copied.map { it.copy(key = id(), date = day.toString()) })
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
    val recent = log.asReversed().map { it.portion.food }.distinct()
    val used =
        if (cat != null) log.filter { it.category == cat }.map { it.portion.food }
        else
            log.map { it.portion.food } +
                foods.filter { it.recipe && !it.deleted }.flatMap { r -> r.parts.map { it.food } }
    val counts = used.groupingBy { it }.eachCount()
    val starters =
        if (cat == null) emptyList()
        else if (cat < 2) listOf("cup", "egg", "bowl", "apple", "milk")
        else listOf("gravy", "rice", "plate", "tikka", "bowl")
    val pool = foods.filterNot { it.deleted }.matched(query)
    if (query.isNotBlank() && filter == 0) return pool
    return when (filter) {
        1 -> {
            val index = pool.associateBy { it.key }
            recent.mapNotNull { index[it] }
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

/**
 * Refresh active dependent recipes without changing any logged or retained version. An unknown new
 * gram basis cannot be substituted safely; retain that old reference.
 */
fun Diary.reviseForFuture(original: Food?, version: Food): Diary {
    if (original == null) return revise(null, version)
    require(original.recipe && version.recipe)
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
                            p.unit == old.units.keys.first() -> replacement.units.keys.first()
                            else -> return@map p
                        }
                    changed = true
                    p.copy(food = replacement.key, unit = unit)
                }
            if (changed) {
                val historical = parent.units["g"]
                val g =
                    if (parent.weightIsEstimated)
                        next.estimatedWeight(parts)
                    else historical
                val refreshed =
                    next
                        .recipe(
                            parent.name,
                            parts,
                            parent.units.values.first(),
                            parent.units.keys.first(),
                            g,
                        )
                        .copy(note = parent.note, icon = parent.icon)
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
        if (next.foods.any { it.key == key && !it.deleted }) next = next.deleteRecipe(key)
    }
    return next.copy(foods = next.foods.withRecipeWeights()).validate()
}
