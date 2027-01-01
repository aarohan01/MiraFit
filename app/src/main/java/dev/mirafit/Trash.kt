package dev.mirafit

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.unit.dp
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

/** Where an item went that was put back, for the bar with Undo. */
internal fun Diary.restoredMessage(item: Trashed, today: LocalDate): String =
    item.entry?.let { "Back in " + categories[it.category] + " · " + it.day(today) } ?: "Back in Kitchen"

internal fun Entry.day(today: LocalDate): String {
    val day = LocalDate.parse(date)
    return if (day == today) "Today" else day.named(today)
}

/** The name in short, without the brand and details. */
internal val Food.shortName
    get() = parsedTitle.main

/** Asks before these [foods] leave Kitchen, and says which other recipes use them. */
@Composable
internal fun DeleteFoodDialog(d: Diary, foods: List<Food>, close: () -> Unit, delete: () -> Unit) {
    val one = foods.size == 1
    val recipes =
        remember(d, foods) {
            val going = foods.map { it.key }.toSet()
            foods.flatMap { d.recipesWith(it.key) }.distinctBy { it.key }.filter { it.key !in going }.map { it.shortName }
        }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Delete " + (if (one) foods.single().shortName else "${foods.size} foods") + "?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (recipes.isNotEmpty())
                    Text(
                        if (recipes.size == 1) recipes.single() + (if (one) " uses it and keeps it." else " uses some of them and keeps them.")
                        else "${recipes.size} recipes use ${if (one) "it and keep it" else "some of them and keep them"}: " + recipes.joinToString() + "."
                    )
                Text("Meals you already logged stay as they are.")
                Hint("You can put ${if (one) "it" else "them"} back from Trash for $TRASH_DAYS days.")
            }
        },
        confirmButton = {
            DialogAction({
                close()
                delete()
            }) {
                Removes("Delete")
            }
        },
        dismissButton = { DialogAction(close) { Text("Cancel") } },
    )
}

/**
 * What was deleted in the last [TRASH_DAYS] days. [restore] puts one thing back, and [purge] lets go of the items
 * with these keys for good.
 */
@Composable
internal fun TrashPage(d: Diary, today: LocalDate, restore: (Trashed) -> Unit, purge: (Set<String>) -> Unit) {
    val items = remember(d, today) { d.trashed(today) }
    var question by remember { mutableStateOf<List<Trashed>?>(null) }
    question?.let { chosen -> PurgeDialog(d, chosen, { question = null }) { purge(chosen.map { it.key }.toSet()) } }
    if (items.isEmpty()) {
        Hint("Nothing here. What you delete in the Diary or in Kitchen stays here for $TRASH_DAYS days.")
        return
    }
    Hint("What you delete stays here for $TRASH_DAYS days. It is part of your backup.")
    val (entries, foods) = items.partition { it.entry != null }
    val (recipes, ingredients) = foods.partition { d.food(checkNotNull(it.food)).recipe }
    for ((title, group) in listOf("Diary" to entries, "Recipes" to recipes, "Ingredients" to ingredients)) {
        if (group.isEmpty()) continue
        Panel {
            Heading(title)
            group.forEachIndexed { i, item ->
                if (i > 0) InnerLine()
                key(item.key) { TrashRow(d, item, today, { restore(item) }) { question = listOf(item) } }
            }
        }
    }
    TextAction({ question = items }) { Removes("Empty trash") }
}

@Composable
private fun TrashRow(d: Diary, item: Trashed, today: LocalDate, restore: () -> Unit, purge: () -> Unit) {
    val entry = item.entry
    val f = d.food(item.food ?: checkNotNull(entry).portion.food)
    val left = item.daysLeft(today)
    val days = if (left == 1) "1 day left" else "$left days left"
    val where = entry?.let { d.categories[it.category] + " · " + it.day(today) + " · " + kcalText(it.n.kcal) }
    FoodRow(f, where ?: days, marked = false, more = days.takeIf { where != null }) {
        TextAction(restore, edge = null, padding = PaddingValues(horizontal = 8.dp)) { Text("Restore") }
        EdgeIcon(purge, Edge.END, 5.dp, height = 2.dp) {
            Glyph(R.drawable.ic_trash, "Delete " + f.name + " for good", ROW_ICON, MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun PurgeDialog(d: Diary, items: List<Trashed>, close: () -> Unit, purge: () -> Unit) {
    val all = items.size > 1
    AlertDialog(
        onDismissRequest = close,
        title = { Text(if (all) "Empty trash?" else "Delete for good?") },
        text = {
            val name = items.first().let { d.food(it.food ?: checkNotNull(it.entry).portion.food).shortName }
            Text((if (all) itemCount(items.size) + " will be" else "$name will be") + " gone for good. This can’t be undone.")
        },
        confirmButton = {
            DialogAction({
                close()
                purge()
            }) {
                Removes(if (all) "Empty trash" else "Delete for good")
            }
        },
        dismissButton = { DialogAction(close) { Text("Cancel") } },
    )
}
