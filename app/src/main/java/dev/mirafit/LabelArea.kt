package dev.mirafit

import kotlin.math.cos
import kotlin.math.sin

/** Where the nutrition table is on a photo: a box around [x] and [y], turned by [angle]. [line] is the height of its text. */
data class LabelArea(val x: Double, val y: Double, val width: Double, val height: Double, val angle: Double, val line: Double)

/** The words that a line of the table has, each group once. */
private val tableWords =
    listOf(
            "calories|energy|kcal",
            "protein",
            "carbohydrate|carb\\b",
            "\\bfat\\b",
            "fib(?:er|re)",
            "sugar",
            "sodium|\\bsalt\\b",
            "cholesterol",
            "nutrition",
            "serving",
            "daily value",
            "vitamin|calcium|\\biron\\b|potassium",
        )
        .map { Regex(it, RegexOption.IGNORE_CASE) }

/** A piece on the straightened photo, by its edges. */
private class Edges(val piece: LabelPiece, val left: Double, val top: Double, val right: Double, val bottom: Double) {
    fun near(other: Edges, line: Double) =
        maxOf(left - other.right, other.left - right) <= 8 * line && maxOf(top - other.bottom, other.top - bottom) <= 4 * line
}

/** Finds the table among all text on a photo, so that a second, closer look can leave out what is around it. */
fun labelArea(pieces: List<LabelPiece>): LabelArea? {
    fun words(p: LabelPiece) = tableWords.indices.filter { tableWords[it].containsMatchIn(p.text) }
    val named = pieces.filter { words(it).isNotEmpty() }
    if (named.size < 3) return null
    val tilt = middle(named, { it.angle }, { it.width })
    val line = middle(named, { it.height }, { 1.0 })
    val (c, s) = cos(tilt) to sin(tilt)
    fun edges(p: LabelPiece): Edges {
        val (x, y) = p.x * c + p.y * s to p.y * c - p.x * s
        return Edges(p, x - p.width / 2, y - p.height / 2, x + p.width / 2, y + p.height / 2)
    }
    // A claim on the front, such as "20g protein", is far from the table, so only what stands together counts.
    val left = named.map(::edges).toMutableList()
    val groups = mutableListOf<List<Edges>>()
    while (left.isNotEmpty()) {
        val group = mutableListOf(left.removeAt(0))
        var i = 0
        while (i < group.size) {
            val at = group[i++]
            val more = left.filter { it.near(at, line) }
            left.removeAll(more)
            group += more
        }
        groups += group
    }
    fun kinds(group: List<Edges>) = group.flatMap { words(it.piece) }.distinct().size
    val table = groups.maxBy(::kinds).takeIf { kinds(it) >= 3 } ?: return null
    val (x0, y0) = table.minOf { it.left } to table.minOf { it.top }
    val (x1, y1) = table.maxOf { it.right } to table.maxOf { it.bottom }
    // The amounts can stand in columns of their own, further to the right.
    val reach = x1 + maxOf(x1 - x0, 12 * line)
    val amounts =
        pieces.map(::edges).filter {
            it.piece.text.any(Char::isDigit) && it.bottom > y0 - line && it.top < y1 + line && it.left > x0 && it.left < reach
        }
    val edge = 2 * line
    val (l, t) = x0 - edge to y0 - edge
    val (r, b) = maxOf(x1, amounts.maxOfOrNull { it.right } ?: x1) + edge to y1 + edge
    val (x, y) = (l + r) / 2 to (t + b) / 2
    return LabelArea(x * c - y * s, x * s + y * c, r - l, b - t, tilt, line)
}

/** The value in the middle, where a piece counts as much as [weight] says. */
private fun middle(pieces: List<LabelPiece>, value: (LabelPiece) -> Double, weight: (LabelPiece) -> Double): Double {
    val sorted = pieces.sortedBy(value)
    var rest = sorted.sumOf(weight) / 2
    return value(sorted.first { p -> (weight(p).also { rest -= it }) >= 0 && rest <= 0 })
}

/** How much a reading of a label is worth: the main values first, then whether they fit, and the amount they are for. */
private fun worth(text: String): Int {
    val draft = parseNutrition(text)
    val readings = draft.columns.map { it.nutrients to it.more }.ifEmpty { listOf(draft.nutrients to draft.more) }
    return readings.maxOf { (main, more) ->
        val known = main.count { it.isNotEmpty() }
        // Four values that don't fit are worth less than three, because one of them is wrong.
        val sure = if (main.take(4).any { it.isEmpty() }) 0 else if (caloriesAgree(main)) 15 else -15
        known * 10 + sure + minOf(more.count { it.isNotEmpty() }, 9)
    } + if (draft.amount.isNotEmpty()) 8 else 0
}

/**
 * Two readings of the same photo: [whole] is all of it, and [close] only the table. The better one counts. The other
 * follows below it when that adds a value that fits, since the first value of each name is used.
 */
internal fun betterLabel(whole: String, close: String): String {
    val (best, other) = if (worth(close) >= worth(whole)) close to whole else whole to close
    val both = best + "\n\n" + other
    return if (worth(both) > worth(best)) both else best
}
