package dev.mirafit

import android.content.Context
import com.google.gson.Gson
import java.util.Locale

/** What is filled in for a recipe. It waits under [draftKey] until the recipe is saved or the draft is discarded. */
data class RecipeDraft(
    val name: String,
    val count: String,
    val weight: String,
    val parts: List<Portion>,
    val foods: List<Food>,
    val icon: String? = null,
    // Typed with commas between them. Absent on drafts of earlier versions, which have the details in the name.
    val details: String? = null,
    val others: String? = null,
)

fun draftKey(base: Food?, replace: Boolean) =
    (base?.key ?: "new") + if (base != null && !replace) "-copy" else ""

/** Where a new recipe or ingredient waits, each in a place of its own. Later ones sort after earlier ones. */
internal fun newDraftKey() = "new-%013d-".format(Locale.ROOT, System.currentTimeMillis()) + id()

/** Where changes to [base] may wait from before it became this version, newest first. */
internal fun formerDraftKeys(base: Food?, replace: Boolean) =
    base?.former.orEmpty().asReversed().map { it + if (replace) "" else "-copy" }

fun draftPrefs(c: Context) = c.getSharedPreferences("recipe-drafts", Context.MODE_PRIVATE)

fun readDraft(c: Context, key: String, d: Diary): RecipeDraft? =
    runCatching {
            val draft =
                Gson().fromJson(draftPrefs(c).getString(key, null), RecipeDraft::class.java)
                    ?: return null
            val included = d.include(draft.foods, draft.parts)
            draft.parts.forEach { included.calc(it) }
            // An ingredient that was edited since then counts as it is now.
            val now = draft.copy(parts = draft.parts.map { d.latest(it) })
            if (now.details != null) now else recipeTitle(now.name).let { now.copy(name = it.main, details = it.traits) }
        }
        .getOrNull()

fun writeDraft(c: Context, key: String, draft: RecipeDraft) {
    draftPrefs(c).edit().putString(key, Gson().toJson(draft)).apply()
}

fun clearDraft(c: Context, key: String) {
    draftPrefs(c).edit().remove(key).apply()
}

/**
 * What the builder starts from: the saved recipe, a copy of it, or an empty one. An estimated weight
 * stays blank, so it follows the ingredients.
 */
internal fun startingDraft(base: Food?, replace: Boolean): RecipeDraft {
    val title = base?.parsedTitle
    return RecipeDraft(
        title?.let { if (replace) it.main else it.main + " copy" }.orEmpty(),
        base?.units?.values?.first()?.f() ?: "1",
        base?.takeIf { !it.weightIsEstimated }?.units?.get("g")?.f().orEmpty(),
        base?.parts.orEmpty(),
        emptyList(),
        base?.icon,
        title?.traits.orEmpty(),
        base?.otherNames.orEmpty().joinToString(", "),
    )
}

internal fun RecipeDraft.differsFrom(start: RecipeDraft) =
    name != start.name || weight != start.weight || parts != start.parts || icon != start.icon ||
        details.orEmpty() != start.details.orEmpty() || others.orEmpty() != start.others.orEmpty()

/** Recipe changes that were left without saving. [base] is null for a new recipe. */
data class UnsavedRecipe(
    val base: Food?,
    val replace: Boolean,
    val draft: RecipeDraft,
    /** Where the draft is kept. */
    val key: String,
)

fun unsavedRecipes(c: Context, d: Diary): List<UnsavedRecipe> =
    draftPrefs(c).all.keys.sortedDescending().mapNotNull { key ->
        val replace = !key.endsWith("-copy")
        val base =
            if (key == "new" || key.startsWith("new-") && key != "new-copy") null
            else d.latest(key.removeSuffix("-copy")) ?: return@mapNotNull null
        readDraft(c, key, d)
            ?.takeIf { it.differsFrom(startingDraft(base, replace)) }
            ?.let { UnsavedRecipe(base, replace && base != null, it, key) }
    }

/** The foods in recipes that are not saved yet, which must not go before those do. */
internal fun draftFoods(c: Context): Set<String> =
    draftPrefs(c).all.values.flatMap { draft ->
        runCatching { Gson().fromJson(draft.toString(), RecipeDraft::class.java).parts.map { it.food } }
            .getOrDefault(emptyList())
    }.toSet()
