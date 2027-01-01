package dev.mirafit

import android.content.Context
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.LocalDate

// Selecting several foods: those of a day in the Diary, to copy, move or delete them together or to make a recipe of
// them, and the saved ones in Kitchen.

/** The foods of a list that are selected, by their [keys], and the way to select others. */
internal class Picks(val keys: Set<String> = emptySet(), val choose: (Set<String>) -> Unit = {}) {
    val on
        get() = keys.isNotEmpty()

    fun toggle(key: String) = choose(keys.toggle(key))

    /** Selects all of a meal, or none of it when all of it is selected already. */
    fun toggle(meal: List<Entry>) {
        val all = meal.map { it.key }.toSet()
        choose(if (keys.containsAll(all)) keys - all else keys + all)
    }

    fun count(meal: List<Entry>) = meal.count { it.key in keys }
}

/** "1 food" or "3 foods", and how many of them were [done] something with, such as "3 foods copied". */
internal fun foods(n: Int, done: String) = (if (n == 1) "Food" else "$n foods") + " " + done

/**
 * The touch of a row that can be selected by its [key]. A long press selects it, and from then on a tap does too. Until
 * then, a tap opens it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Modifier.pickable(picks: Picks, key: String, open: () -> Unit): Modifier {
    val haptics = LocalHaptics.current
    val chosen = key in picks.keys
    return combinedClickable(
        onClickLabel = if (!picks.on) null else if (chosen) "Deselect" else "Select",
        onLongClickLabel = if (chosen) "Deselect" else "Select",
        onLongClick = {
            haptics.play(Feel.HELD)
            picks.toggle(key)
        },
        hapticFeedbackEnabled = false,
    ) {
        if (!picks.on) open()
        else {
            haptics.play(if (chosen) Feel.OFF else Feel.ON)
            picks.toggle(key)
        }
    }
        .semantics { if (picks.on) selected = chosen }
}

/** What can be done with [picked] foods of the Diary. */
@Composable
internal fun DiaryBar(
    picked: List<Entry>,
    close: () -> Unit,
    transfer: (copy: Boolean) -> Unit,
    delete: () -> Unit,
    makeRecipe: () -> Unit,
) {
    val n = picked.map { it.n }
    SelectBar(picked.size, kcalText(n.sumOf { it.kcal }) + " · " + n.known(Nutrient.PROTEIN).proteinText(), close) {
        BarAction(R.drawable.ic_copy, "Copy") { transfer(true) }
        BarAction(R.drawable.ic_moveto, "Move") { transfer(false) }
        BarAction(R.drawable.ic_trash, "Delete", removes = true, delete)
        BarAction(R.drawable.ic_cookingpot, "Make recipe", click = makeRecipe)
    }
}

/** What can be done with [picked] foods of Kitchen. [like] marks all as favorites, or none when all of them are. */
@Composable
internal fun KitchenBar(d: Diary, picked: List<Food>, close: () -> Unit, like: (Boolean) -> Unit, delete: () -> Unit) {
    val liked = picked.all { it.key in d.favorites }
    SelectBar(picked.size, "", close) {
        BarAction(if (liked) R.drawable.ic_heartfilled else R.drawable.ic_heart, if (liked) "Unfavorite" else "Favorite") { like(!liked) }
        BarAction(R.drawable.ic_trash, "Delete", removes = true, delete)
    }
}

/**
 * What can be done with [count] selected foods, about which it [says] more. The [actions] are each a [BarAction]. It
 * takes the place of the tabs, so that nobody leaves by accident.
 */
@Composable
internal fun SelectBar(count: Int, says: String, close: () -> Unit, actions: @Composable RowScope.() -> Unit) {
    BackHandler(onBack = close)
    Surface(Modifier.semantics { testTag = "selected foods" }, color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("$count selected", Modifier.semantics { liveRegion = LiveRegionMode.Polite }, fontWeight = FontWeight.Bold)
                Box(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                    Hint(says)
                }
                EdgeIcon(close, Edge.END, 6.dp, height = 6.dp) { Cross("Stop selecting") }
            }
            Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, bottom = 6.dp)) {
                actions()
            }
        }
    }
}

internal fun Diary.transferEntries(entries: List<Entry>, date: LocalDate, category: Int, duplicate: Boolean): Diary {
    val there = log.map { it.key }.toSet()
    return entries.filter { it.key in there }.fold(this) { d, e -> d.transferEntry(e, date, category, duplicate) }
}

internal fun Diary.trashEntries(keys: Set<String>, today: LocalDate): Diary =
    log.filter { it.key in keys }.fold(this) { d, e -> d.trashEntry(e, today) }

/**
 * What was eaten, as the ingredients of a recipe. A recipe holds each food once, so the amounts of a food that was
 * logged more than once are added up, in the unit of the first. A food that was edited since counts as it is now.
 */
internal fun Diary.ingredientsOf(entries: List<Entry>): List<Portion> =
    entries.map { latest(it.portion) }.groupBy { it.food }.values.map { same ->
        val first = same.first()
        val units = food(first.food).units
        first.copy(
            amount = same.sumOf { p ->
                val amount = if (p.unit == first.unit) p.amount else p.amount * units.getValue(first.unit) / units.getValue(p.unit)
                amount * p.edible / first.edible
            }
        )
    }

/**
 * The whole [recipe] in place of the foods with these [keys], or null when none of them is there any more. From several
 * meals, it goes to the one with most of their calories.
 */
internal fun Diary.replacedWith(recipe: Food, keys: Set<String>): Diary? {
    val gone = log.filter { it.key in keys }
    val meal = gone.groupBy { it.date to it.category }.values.maxByOrNull { all -> all.sumOf { it.n.kcal } } ?: return null
    val p = recipe.units["g"]?.let { Portion(recipe.key, it, "g") } ?: Portion(recipe.key, 1.0, "batch")
    val first = meal.first()
    val entry = Entry(date = first.date, category = first.category, portion = p, n = logged(p))
    return copy(log = log.mapNotNull { if (it.key == first.key) entry else it.takeIf { e -> e.key !in keys } })
}

/** Opens a new recipe with the [entries] filled in. Its draft has a place of its own, so another new recipe stays as it is. */
internal fun AppPlace.makeRecipe(c: Context, d: Diary, entries: List<Entry>) {
    val draft = newDraftKey()
    writeDraft(c, draft, startingDraft(null, false).copy(parts = d.ingredientsOf(entries)))
    newRecipe(draft, entries.map { it.key }.toSet())
}
