package dev.mirafit

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.time.LocalDate

/** What was broken in a diary, in words for the person. */
internal data class Repairs(
    /** Still there, with the numbers that were saved for it. */
    val kept: List<String> = emptyList(),
    /** Could not be read at all. */
    val lost: List<String> = emptyList(),
) {
    val any
        get() = kept.isNotEmpty() || lost.isNotEmpty()
}

/** A diary that was read from [json], and [repaired] when parts of it were broken. */
internal class OpenedDiary(val diary: Diary, val repaired: Boolean = false, val repairs: Repairs = Repairs())

/** A diary of a format that this version of MiraFit doesn't know. */
internal class NewerDiary : IllegalArgumentException("Made by a newer MiraFit. Update MiraFit to open it.")

/**
 * Opens a saved diary. A broken part doesn't lock the rest of it: an entry that no longer agrees with its food keeps
 * its own calories and nutrients, and only what can't be read at all is left out. Throws when it is no diary.
 */
internal fun openDiary(json: String): OpenedDiary {
    runCatching { decode(json) }.onSuccess { return OpenedDiary(it) }
    val tree = JsonParser.parseString(json).asJsonObject
    if (tree.get("version")?.let { runCatching { it.asInt }.getOrNull() }.let { it != null && it > 1 }) throw NewerDiary()
    require(tree.has("foods") || tree.has("log")) { "Not a diary" }
    val lost = tree.removeUnreadable()
    val kept = mutableListOf<String>()
    var mended = read(tree).mended(kept, lost)
    if (runCatching { mended.validate() }.isFailure)
        // A setting that no longer makes sense goes back to how it is in a new diary.
        for (key in tree.keySet().toList() - listOf("version", "foods", "log", "categories")) {
            val without = read(tree.deepCopy().apply { remove(key) }).mended(mutableListOf(), mutableListOf())
            if (runCatching { without.validate() }.isFailure) continue
            lost += settingName(key)
            mended = without
            break
        }
    return OpenedDiary(mended.validate(), true, Repairs(kept.distinct(), lost.distinct()))
}

private fun read(tree: JsonElement): Diary = Gson().fromJson(tree, Diary::class.java)

private fun settingName(key: String) = "Setting: " + key.replace(Regex("([A-Z])"), " $1").lowercase()

/** Takes out what doesn't have the form it should, one by one, and says what that was. */
private fun JsonObject.removeUnreadable(): MutableList<String> {
    val lost = mutableListOf<String>()
    if (reads(this)) return lost
    for (key in keySet().toList()) {
        val value = get(key)
        fun fits(part: JsonElement) = reads(JsonObject().apply { add(key, part) })
        if (fits(value)) continue
        when {
            value.isJsonArray -> {
                val parts = value.asJsonArray
                val good = JsonArray()
                for (part in parts)
                    if (fits(JsonArray().apply { add(part) })) good.add(part) else lost += partName(key, part)
                add(key, good)
            }
            value.isJsonObject -> {
                val parts = value.asJsonObject
                for (name in parts.keySet().toList())
                    if (!fits(JsonObject().apply { add(name, parts.get(name)) })) {
                        parts.remove(name)
                        lost += if (key == "health") "Readings of $name" else settingName(key)
                    }
                if (!fits(parts)) remove(key)
            }
            else -> {
                remove(key)
                lost += settingName(key)
            }
        }
    }
    return lost
}

private fun reads(tree: JsonObject): Boolean = runCatching { read(tree) }.isSuccess

private fun partName(key: String, part: JsonElement): String {
    fun text(name: String) =
        runCatching { part.asJsonObject.get(name).asString }.getOrNull()?.takeIf { it.isNotBlank() }
    return when (key) {
        "log" -> "An entry" + text("date")?.let { " of $it" }.orEmpty()
        "foods" -> text("name") ?: "A food"
        "trash" -> "Something in Trash"
        "plans" -> "An earlier goal"
        "workouts" -> "A workout you added"
        else -> settingName(key)
    }
}

/** Gson leaves null where a file has nothing, also in fields that can't be null anywhere else. */
internal fun <T> T?.or(other: T): T = this ?: other

private fun isDay(day: String?): Boolean = runCatching { LocalDate.parse(day) }.isSuccess

private fun Diary.mended(kept: MutableList<String>, lost: MutableList<String>): Diary {
    val new = seed()
    val meals =
        categories.or(emptyList())
            .mapIndexed { i, name -> name.or("").ifBlank { "Meal ${i + 1}" } }
            .ifEmpty { new.categories }
    val good = linkedMapOf<String, Food>()
    fun whole(f: Food) =
        runCatching {
            f.check()
            require(f.key !in good)
            if (f.recipe) require(f.parts.map { it.of(good.getValue(it.food)) }.total().matchesSaved(f.n))
        }.isSuccess
    for (f in foods.or(new.foods)) {
        val name = runCatching { f.name.or("") }.getOrDefault("").ifBlank { "A food without a name" }
        if (runCatching { f == good[f.key] }.getOrDefault(false)) continue
        // A recipe that no longer adds up stays as a food with the numbers it had.
        val next = listOf({ f.whole() }, { f.whole().copy(parts = emptyList()) }, { f.whole().copy(parts = emptyList(), servings = null) })
            .firstNotNullOfOrNull { version -> runCatching(version).getOrNull()?.takeIf(::whole) }
        if (next == null) lost += name
        else {
            good[next.key] = next
            if (runCatching { next != f.whole() }.getOrDefault(true)) kept += name
        }
    }
    val alone = mutableListOf<Food>()
    val keys = mutableSetOf<String>()
    fun mended(e: Entry): Entry? {
        val day = LocalDate.parse(e.date)
        val n = e.n.also { it.check() }
        val food = runCatching { good.getValue(e.portion.food) }.getOrNull()
        val agrees = food != null && runCatching { e.portion.of(food).matchesSaved(n) }.getOrDefault(false)
        val meal = e.category.coerceIn(meals.indices)
        val key = e.key.or("").ifBlank { id() }.let { if (it in keys) id() else it }
        keys += key
        if (agrees && meal == e.category && key == e.key) return e
        kept += listOf(food?.name ?: "A food", day.shown(), meals[meal], kcalText(n.kcal)).joinToString(" · ")
        if (agrees) return e.copy(key = key, category = meal)
        val own =
            Food(
                name = food?.name ?: "Food from " + day.shown(),
                n = n,
                units = mapOf("portion" to 1.0),
                note = "Quick add",
                deleted = true,
            )
        own.check()
        alone += own
        return Entry(key, e.date, meal, own.standard(), n)
    }
    val entries =
        log.or(emptyList()).mapNotNull { e ->
            runCatching { mended(e) }.getOrNull().also {
                if (it == null) lost += "An entry" + runCatching { " of " + e.date.or("") }.getOrDefault("").removeSuffix(" of ")
            }
        }
    val readings =
        health.or(emptyMap()).filter { (day, reading) ->
            runCatching { validateHealthHistory(mapOf(day to reading)) }.isSuccess.also { if (!it) lost += "Readings of $day" }
        }
    fun amount(value: Double, usual: Double, name: String) =
        if (value.positive()) value else usual.also { lost += "The goal for $name" }
    val earlier = mutableListOf<GoalPlan>()
    for (plan in plans.orEmpty())
        if (runCatching { plan.check() }.isSuccess && earlier.lastOrNull().let { it == null || it.from < plan.from }) earlier += plan
        else lost += "An earlier goal"
    /** Keeps what is whole and comes after the one before it. */
    fun <T : Any> List<T>.inOrder(name: String, from: (T) -> String, check: (T) -> Unit): List<T> =
        fold(emptyList()) { good, next ->
            val fits = runCatching { check(next); good.isEmpty() || from(good.last()) < from(next) }.getOrDefault(false)
            if (fits) good + next else good.also { lost += name }
        }
    // Only what can be broken is named here, so that everything else in the diary stays as it is.
    return copy(
        foods = good.values + alone,
        log = entries,
        categories = meals,
        hidden = hidden.or(emptySet()).filter { it in meals.indices }.toSet().takeIf { it.size < meals.size }.orEmpty(),
        favorites = favorites.or(emptySet()),
        goal = amount(goal, new.goal, "calories"),
        protein = amount(protein, new.protein, "protein"),
        complete = complete.or(emptySet()).filter(::isDay).toSet(),
        health = readings,
        applied = applied.or(emptySet()),
        carbohydrateGoal = carbohydrateGoal?.takeIf { it.positive() },
        fatGoal = fatGoal?.takeIf { it.positive() },
        fiberGoal = fiberGoal?.takeIf { it.positive() },
        excludedReportDays = excludedReportDays?.filter(::isDay)?.toSet(),
        trash = trash?.filter { item -> runCatching { item.key.length + item.day.length }.isSuccess },
        plans = plans?.let { earlier },
        weightGoal = weightGoal?.takeIf { goal -> runCatching { goal.check() }.isSuccess },
        weightAnswer = weightAnswer?.takeIf(::isDay),
        fasts = fasts?.filter(::isDay)?.toSet(),
        planAnswer = planAnswer?.takeIf(::isDay),
        planChange = planChange?.takeIf { change -> runCatching { change.check() }.isSuccess },
        mealLooks = mealLooks?.filter { (meal, look) -> meal in meals.indices && look.or(MealLook()) != MealLook() }?.ifEmpty { null },
        body = body?.takeIf { own -> runCatching { own.check() }.isSuccess },
        rests = rests?.inOrder("Setting: resting calories", { it.from }) { it.check() },
        sources = sources?.inOrder("Setting: sources", { it.from }) { it.check() },
        workouts = workouts?.filter { own -> runCatching { own.check() }.isSuccess.also { if (!it) lost += "A workout you added" } }?.distinctBy { it.key },
        ownFrom = ownFrom?.takeIf(::isDay),
        ownDays = ownDays?.filter { (day, own) -> isDay(day) && runCatching { own.check() }.isSuccess }?.ifEmpty { null },
    )
}

/**
 * The parts of [file] that are missing in [known], which is the same diary as this version of MiraFit understands it.
 * They would be left out, because a newer MiraFit has added them.
 */
internal fun unknownParts(file: JsonElement, known: JsonElement, path: String = ""): Set<String> =
    when {
        file.isJsonObject && known.isJsonObject ->
            file.asJsonObject.entrySet().filter { !it.value.isJsonNull }.flatMapTo(mutableSetOf()) { (name, part) ->
                val same = known.asJsonObject.get(name)
                val here = if (path.isEmpty()) name else "$path.$name"
                if (same == null) setOf(here) else unknownParts(part, same, here)
            }
        file.isJsonArray && known.isJsonArray && file.asJsonArray.size() == known.asJsonArray.size() ->
            file.asJsonArray.zip(known.asJsonArray).flatMapTo(mutableSetOf()) { (part, same) -> unknownParts(part, same, path) }
        else -> emptySet()
    }

/** What this version of MiraFit doesn't know in the diary [json]. */
internal fun unknownParts(json: String): Set<String> =
    runCatching {
        val tree = JsonParser.parseString(json).asJsonObject.also { BACKUP_EXTRAS.forEach(it::remove) }
        tree.removeUnreadable()
        unknownParts(tree, Gson().toJsonTree(read(tree)))
    }.getOrDefault(emptySet())

private fun repairPrefs(c: Context) = c.getSharedPreferences("DiaryRepair", Context.MODE_PRIVATE)

/** Remembers what was repaired until the person has seen it. A widget can be the first to find it. */
internal fun noteRepairs(c: Context, repairs: Repairs) {
    if (repairs.any) repairPrefs(c).edit().putString("repairs", Gson().toJson(repairs)).commit()
}

internal fun notedRepairs(c: Context): Repairs? =
    repairPrefs(c).getString("repairs", null)?.let { runCatching { Gson().fromJson(it, Repairs::class.java) }.getOrNull() }

internal fun forgetRepairs(c: Context) = repairPrefs(c).edit().clear().apply()

private const val NAMED_REPAIRS = 6

/** A few names below each other, and how many more there are. */
private fun List<String>.inShort(): String =
    take(NAMED_REPAIRS).joinToString("\n") { "• $it" } + if (size > NAMED_REPAIRS) "\nand ${size - NAMED_REPAIRS} more" else ""

/** What was broken, for a question or a message about it. */
@Composable
internal fun RepairText(repairs: Repairs) {
    if (repairs.kept.isNotEmpty()) {
        Text("These no longer agreed with their food. They keep the calories and nutrients that were saved:")
        Hint(repairs.kept.inShort())
    }
    if (repairs.lost.isNotEmpty()) {
        Text("These could not be read and are left out:")
        Hint(repairs.lost.inShort())
    }
}

/** Says once what was repaired when the diary was opened. */
@Composable
internal fun RepairDialog(repairs: Repairs, close: () -> Unit) =
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Part of your diary was damaged") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("MiraFit repaired it, and everything else is as it was.")
                RepairText(repairs)
                Text("The diary from before the repair stays under $COPIES in Settings, Backup, for $COPY_DAYS days.")
            }
        },
        confirmButton = { DialogAction(close) { Text("OK") } },
    )
