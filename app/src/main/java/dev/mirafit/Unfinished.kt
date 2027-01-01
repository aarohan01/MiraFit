package dev.mirafit

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.google.gson.Gson

// Recipes and ingredients that were left before they were saved. They wait on this phone, and Kitchen lists them.

/**
 * What is filled in for an ingredient. With [replace] it changes the saved [base], and otherwise [base] is what it
 * started from. [scanned] is what a scan said about it.
 */
internal class IngredientDraft(
    val base: Food?,
    val replace: Boolean,
    val scanned: Scanned?,
    val fields: KeptIngredient,
)

internal fun ingredientDrafts(c: Context): SharedPreferences = c.getSharedPreferences("ingredient-drafts", Context.MODE_PRIVATE)

internal fun readIngredient(c: Context, key: String): IngredientDraft? =
    runCatching {
            val text = ingredientDrafts(c).getString(key, null) ?: return null
            // Opens its units once, so that a draft that can't be read is left out of the list too.
            Gson().fromJson(text, IngredientDraft::class.java).also { ServingForms.open(it.base, it.fields.forms) }
        }
        .getOrNull()

internal fun writeIngredient(c: Context, key: String, draft: IngredientDraft) {
    ingredientDrafts(c).edit().putString(key, Gson().toJson(draft)).apply()
}

internal fun clearIngredient(c: Context, key: String) {
    ingredientDrafts(c).edit().remove(key).apply()
}

/** An ingredient that was left without saving. [base] is the saved one as it is now when the draft changes it. */
internal class UnsavedIngredient(val key: String, val base: Food?, val draft: IngredientDraft)

internal fun unsavedIngredients(c: Context, d: Diary): List<UnsavedIngredient> =
    ingredientDrafts(c).all.keys.sortedDescending().mapNotNull { key ->
        val draft = readIngredient(c, key) ?: return@mapNotNull null
        val base = draft.base
        if (!draft.replace || base == null) UnsavedIngredient(key, base, draft)
        // One that left Kitchen takes its changes along, until it comes back from Trash.
        else if (d.foods.any { it.key == base.key && it.deleted } && d.latest(base.key) == null) null
        else UnsavedIngredient(key, d.latest(base.key) ?: base, draft)
    }

/** What the bar at the bottom says about unsaved things, which are no part of the diary. Its button [act]s. */
internal class Aside(val says: String, val button: String, val act: () -> Unit)

/** What to say about the page in view when it is left: nothing when nothing is filled in. */
internal fun AppPlace.leavesBehind(c: Context): Aside? {
    val key = form.draft ?: draftKey(food, form.replace)
    fun kept(drop: () -> Unit) = Aside("Kept in Kitchen, not saved yet", "Discard", drop)
    return when {
        page == RECIPE_FORM && key in draftPrefs(c) -> kept { clearDraft(c, key) }
        page == FOOD_FORM && key in ingredientDrafts(c) -> kept { clearIngredient(c, key) }
        else -> null
    }
}

/** A line of [NotSavedYet]: what it will be as far as it is filled in, and what can be done with it. */
internal class Unfinished(val key: String, val food: Food, val note: String, val open: () -> Unit, val remove: () -> Unit, val restore: () -> Unit)

/** Counts the changes to these drafts, which can also come from a page or from the bar at the bottom. */
@Composable
private fun rememberChanges(prefs: SharedPreferences): Int {
    var changes by remember { mutableIntStateOf(0) }
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> changes++ }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return changes
}

private fun count(n: Int, one: String) = if (n == 1) "1 $one" else "$n ${one}s"

/** A food that only shows what a draft says so far. */
private fun sketch(key: String, name: String, icon: String?, recipe: Boolean) =
    Food(
        key,
        name,
        Nutrition(),
        mapOf("g" to 100.0),
        // Only a food with ingredients is a recipe, and a draft can still be without any.
        if (recipe) listOf(Portion(key, 1.0, "g")) else emptyList(),
        icon = icon,
    )

/** The recipes that are not saved yet, on top of the saved ones. */
@Composable
internal fun UnsavedRecipes(d: Diary, say: (Aside) -> Unit, open: (UnsavedRecipe) -> Unit) {
    val c = LocalContext.current
    val changes = rememberChanges(remember { draftPrefs(c) })
    val drafts = remember(d, changes) { unsavedRecipes(c, d) }
    NotSavedYet(
        drafts.map { item ->
            val parts = count(item.draft.parts.size, "ingredient")
            Unfinished(
                item.key,
                sketch(item.key, recipeName(item.draft.name.ifBlank { "New recipe" }, item.draft.details.orEmpty()), item.draft.icon, true),
                if (item.replace) "Changes · $parts" else parts,
                { open(item) },
                { clearDraft(c, item.key) },
                { writeDraft(c, item.key, item.draft) },
            )
        },
        "recipe",
        say,
    )
}

/** The same for ingredients. */
@Composable
internal fun UnsavedIngredients(d: Diary, say: (Aside) -> Unit, open: (UnsavedIngredient) -> Unit) {
    val c = LocalContext.current
    val changes = rememberChanges(remember { ingredientDrafts(c) })
    val drafts = remember(d, changes) { unsavedIngredients(c, d) }
    NotSavedYet(
        drafts.map { item ->
            val fields = item.draft.fields
            val units = if (fields.units == 0) "No unit yet" else count(fields.units, "unit")
            Unfinished(
                item.key,
                sketch(item.key, if (noName(fields.name)) "New ingredient." else formatLabel(fields.name, fields.brand, fields.details).stored(), fields.icon, false),
                if (item.draft.replace) "Changes · $units" else units,
                { open(item) },
                { clearIngredient(c, item.key) },
                { writeIngredient(c, item.key, item.draft) },
            )
        },
        "ingredient",
        say,
    )
}

/**
 * What was left without saving, on top of a list in Kitchen. One has a row like those below it. Several stay folded
 * behind one line, so that they don't push the list down. [kind] is what each of them is.
 */
@Composable
internal fun NotSavedYet(items: List<Unfinished>, kind: String, say: (Aside) -> Unit) {
    if (items.isEmpty()) return
    var open by remember { mutableStateOf(false) }

    @Composable
    fun Line(item: Unfinished, note: String) =
        SwipeRow(
            remove = {
                item.remove()
                say(Aside("Unsaved $kind deleted", "Undo", item.restore))
            },
        ) {
            FoodRow(item.food, note, Modifier.padding(LocalRowRoom.current), marked = false) {
                TextAction(item.open, edge = Edge.END) { Text("Continue") }
            }
        }
    CompositionLocalProvider(LocalRowRoom provides PaddingValues(horizontal = 16.dp, vertical = 9.dp)) {
        CardShell {
            if (items.size == 1) key(items.single().key) { Line(items.single(), "Not saved yet · " + items.single().note) }
            else Column {
                Row(
                    Modifier.fillMaxWidth()
                        .clickable(onClickLabel = if (open) "Close" else "Open") { open = !open }
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 16.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Not saved yet", Modifier.weight(1f), fontWeight = FontWeight.Bold)
                    Hint(count(items.size, kind))
                    Unfolds(open)
                }
                Fold(open) {
                    items.forEach { item ->
                        key(item.key) {
                            CardLine()
                            Line(item, item.note)
                        }
                    }
                }
            }
        }
    }
}
