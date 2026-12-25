package dev.mirafit

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** The page with what was deleted. */
internal const val TRASH = "Trash"

/** How long something that was deleted can come back. */
internal const val TRASH_DAYS = 30

internal val Diary.trashCount: Int
    get() = trash.orEmpty().size

/** How many days are left until it is gone for good. */
internal fun Trashed.daysLeft(today: LocalDate): Int {
    val since = runCatching { LocalDate.parse(day) }.getOrNull() ?: return 0
    return (TRASH_DAYS - ChronoUnit.DAYS.between(since, today)).coerceIn(0, TRASH_DAYS.toLong()).toInt()
}

/** What can still come back, last deleted first. */
internal fun Diary.trashed(today: LocalDate): List<Trashed> =
    trash.orEmpty().filter { it.daysLeft(today) > 0 && canRestore(it) }.asReversed()

private fun Diary.canRestore(item: Trashed): Boolean {
    val entry = item.entry
    if ((entry == null) == (item.food == null)) return false
    val food = foods.firstOrNull { it.key == (item.food ?: entry?.portion?.food) } ?: return false
    // A USDA food can be back in Kitchen because it was found and saved again.
    if (entry == null) return food.deleted || food.catalogOnly
    return runCatching {
        LocalDate.parse(entry.date)
        entry.category in categories.indices && entry.portion.of(food).matchesSaved(entry.n)
    }.getOrDefault(false)
}

/** Lets go of what has been in the trash for long enough. Foods in [inUse] stay, for a recipe that isn't saved yet. */
internal fun Diary.tidyTrash(today: LocalDate, inUse: Set<String> = emptySet()): Diary {
    val left = trashed(today)
    return if (left.size == trashCount) this
    else copy(trash = left.asReversed().ifEmpty { null }).withoutUnusedFoods(inUse)
}

internal fun Diary.trashEntry(entry: Entry, today: LocalDate): Diary =
    copy(
        log = log.filterNot { it.key == entry.key },
        trash = trash.orEmpty() + Trashed(day = today.toString(), entry = entry),
    )

/** Takes a recipe or an ingredient out of Kitchen and keeps it in the trash. */
internal fun Diary.trashFood(key: String, today: LocalDate): Diary =
    copy(
        trash = trash.orEmpty().filterNot { it.food == key } +
            Trashed(day = today.toString(), food = key, favorite = key in favorites)
    ).deleteFromKitchen(key)

/** Puts an entry back on its own day and meal, or a food back in Kitchen with its heart. */
internal fun Diary.restore(item: Trashed): Diary {
    val without = copy(trash = trash.orEmpty().filterNot { it.key == item.key }.ifEmpty { null })
    item.entry?.let { entry ->
        val back = if (log.any { it.key == entry.key }) entry.copy(key = id()) else entry
        return without.copy(log = log + back)
    }
    val food = food(checkNotNull(item.food)).copy(deleted = false, catalogOnly = false)
    val next =
        without.copy(
            foods = foods.map { if (it.key == food.key) food else it },
            favorites = if (item.favorite) favorites + food.key else favorites,
        )
    // An ingredient that was edited in the meantime counts with its new numbers, as in every other recipe.
    val parts = food.parts.map(next::latest)
    return if (parts == food.parts) next else next.reviseForFuture(food, next.remade(food, parts))
}

/** Lets go of the items with these [keys] now. Meals and recipes that use such a food keep it. */
internal fun Diary.deleteForGood(keys: Set<String>, inUse: Set<String> = emptySet()): Diary =
    copy(trash = trash.orEmpty().filterNot { it.key in keys }.ifEmpty { null }).withoutUnusedFoods(inUse)
