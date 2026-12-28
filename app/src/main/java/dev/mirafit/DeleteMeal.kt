package dev.mirafit

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** The meals that MiraFit brings along. Their order says which one goes with the hour, so they are only switched off. */
internal val BUILT_IN_MEALS = mealHours.size + 1

/** Whether a [meal] is one that was added, and not the only one in sight. */
internal fun Diary.canDeleteMeal(meal: Int): Boolean =
    meal in BUILT_IN_MEALS..categories.lastIndex && categories.indices.any { it != meal && it !in hidden }

/** Where the food of a [meal] can go: the other meals in sight. */
internal fun Diary.mealsBeside(meal: Int): List<Int> = categories.indices.filter { it != meal && it !in hidden }

/**
 * Deletes a [meal] that was added. Its food moves [to] another meal, also what is in Trash. When only Trash has some,
 * nobody is asked, and it goes to the last meal in sight that MiraFit brought along.
 *
 * Everything knows a meal by its place in [Diary.categories], so all that belongs to the meals behind it moves up with them.
 */
internal fun Diary.deleteMeal(
    meal: Int,
    to: Int? = mealsBeside(meal).let { others -> others.lastOrNull { it < BUILT_IN_MEALS } ?: others.lastOrNull() },
): Diary {
    if (!canDeleteMeal(meal) || to == meal || to !in categories.indices) return this
    fun place(old: Int): Int = if (old > meal) old - 1 else old
    fun moved(e: Entry) = e.copy(category = place(if (e.category == meal) to!! else e.category))
    return copy(
        categories = categories.filterIndexed { i, _ -> i != meal },
        log = log.map(::moved),
        trash = trash?.map { item -> item.entry?.let { item.copy(entry = moved(it)) } ?: item },
        hidden = hidden.filter { it != meal }.map(::place).toSet(),
        mealLooks = looksWithout(meal),
    )
}

/**
 * Where the [meal] that was shown in [seen] is in this diary, or null when it is gone. A change can wait for another one
 * that deletes a meal.
 */
internal fun Diary.placeOf(meal: Int, seen: Diary): Int? =
    if (categories.size >= seen.categories.size) meal
    else categories.lastIndexOf(seen.categories[meal]).takeIf { it >= 0 }

/** Asks where the food of a [meal] goes that will be deleted. A tap on a meal finishes it. */
@Composable
internal fun MoveMealSheet(d: Diary, meal: Int, close: () -> Unit, choose: (Int) -> Unit) {
    val count = d.log.count { it.category == meal }
    AskSheet("Delete " + d.categories[meal] + "?", close) {
        Hint(
            (if (count == 1) "1 food is logged in it. Choose the meal it moves to."
            else "$count foods are logged in it. Choose the meal they move to.") + " Your calories stay the same."
        )
        Column {
            d.mealsBeside(meal).forEach { i ->
                Row(
                    Modifier.fillMaxWidth()
                        .clip(ControlShape)
                        .clickable(role = Role.Button) { choose(i) }
                        .padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MealBadge(d, i)
                    Text(d.categories[i], Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
