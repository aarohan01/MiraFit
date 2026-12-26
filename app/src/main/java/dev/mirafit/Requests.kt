package dev.mirafit

import com.google.gson.Gson
import java.time.LocalDate

data class Request(
    val id: String = "",
    val op: String = "",
    val date: String = "",
    val category: String = "",
    val target: String = "",
    val expected: Entry? = null,
    val parts: List<Portion> = emptyList(),
    val name: String = "",
    val count: Double = 1.0,
    val unit: String = "serving",
    val grams: Double? = null,
    val nutrition: Nutrition? = null,
    val source: String = "",
)

fun request(json: String): Request {
    require(json.length in 2..24000)
    return Gson().fromJson(json, Request::class.java).also {
        require(it.id.matches(Regex("[A-Za-z0-9_-]{6,80}")))
    }
}

/** Whether this is still the entry that a request was made for. The nutrition only counts when the request has it. */
private fun Entry.isStill(expected: Entry): Boolean =
    key == expected.key &&
        date == expected.date &&
        category == expected.category &&
        portion == expected.portion &&
        n == expected.n.or(n)

fun Diary.applyRequest(r: Request): Diary {
    if (r.id in applied) return this
    // A correction replaces what is there, so it has to say what that was.
    if (r.op in setOf("correct", "remove"))
        require(r.expected != null && log.find { it.key == r.target }?.isStill(r.expected) == true) { "Entry changed since export" }
    else require(r.expected == null) { "Only an entry that is there can be expected" }
    if (r.op in listOf("log", "correct", "recipe")) {
        require(r.parts.none { food(it.food).deleted }) { "A food in it was deleted" }
    }
    val result =
        when (r.op) {
            "log",
            "correct" -> {
                require(r.parts.size in 1..40)
                val cat = categories.indexOf(r.category)
                require(cat >= 0) { "Unknown category" }
                // An entry that is already on a later day can be corrected there.
                require(LocalDate.parse(r.date) <= LocalDate.now() || log.any { it.key == r.target && it.date == r.date }) {
                    "That day is still to come"
                }
                if (r.op == "correct") {
                    require(log.any { it.key == r.target })
                    put(r.date, cat, r.parts.single(), r.target)
                } else
                    r.parts.foldIndexed(this) { i, d, p ->
                        val key = "req_" + r.id + "_" + i
                        require(log.none { it.key == key })
                        d.put(r.date, cat, p, key)
                    }
            }
            "recipe" ->
                copy(
                    foods = (foods + recipe(r.name, r.parts, r.count, r.unit, r.grams, "req_" + r.id))
                        .withRecipeWeights()
                )
            "food" -> {
                require(r.source.isNotBlank() && r.nutrition != null)
                val f =
                    Food(
                        "req_" + r.id,
                        r.name,
                        r.nutrition,
                        mapOf(r.unit to r.count),
                        note = r.source,
                    )
                        .withPortions()
                copy(foods = foods + f)
            }
            "remove" -> {
                trashEntry(log.first { it.key == r.target }, LocalDate.now())
            }
            else -> error("Unsupported operation")
        }
    return result.copy(applied = applied + r.id).validate()
}

fun Diary.describe(r: Request): String {
    val old = log.find { it.key == r.target }
    val new = applyRequest(r)
    return when {
        new === this -> "Already applied"
        r.op == "recipe" || r.op == "food" ->
            r.op +
                " · " +
                r.name +
                " · " +
                kcalText(new.foods.last().n.kcal) +
                " in total" +
                "\n" +
                r.count.shown() +
                " " +
                r.unit +
                (r.grams?.let { " · " + it.shown() + " g" } ?: "") +
                (if (r.op == "recipe")
                    "\n" + r.parts.joinToString("\n") { food(it.food).name + " · " + it.label() }
                else "\n" + r.source + "\n" + new.foods.last().n.text().summary())
        r.op == "remove" ->
            "Remove " +
                food(old!!.portion.food).name +
                " · " +
                old.portion.label() +
                " on " +
                LocalDate.parse(old.date).shown() +
                " from " +
                categories[old.category]
        else ->
            (if (r.op == "correct" && old != null)
                "Replace " +
                    food(old.portion.food).name +
                    " · " +
                    old.portion.label() +
                    " · " +
                    LocalDate.parse(old.date).shown() +
                    " · " +
                    categories[old.category] +
                    "\n"
            else "") +
                r.op +
                " · " +
                runCatching { LocalDate.parse(r.date).shown() }.getOrDefault(r.date) +
                " · " +
                r.category +
                "\n" +
                r.parts.joinToString("\n") {
                    food(it.food).name + " · " + it.label() + " · " + kcalText(calc(it).kcal)
                }
    }
}
