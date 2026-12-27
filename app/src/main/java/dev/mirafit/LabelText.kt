package dev.mirafit

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** One column of a label. Nutrients are calories, protein, carbohydrate, fat and fiber. */
data class LabelColumn(
    val title: String,
    val amount: String,
    val unit: String,
    val nutrients: List<String>,
    /** The fields of [More], as in [moreFields]. */
    val more: List<String> = emptyList(),
    /** What else the label calls the same amount, such as ¼ cup and 1 serving. */
    val along: List<UnitAmount> = emptyList(),
)

data class LabelDraft(
    val title: FoodTitle,
    val amount: String,
    val unit: String,
    val nutrients: List<String>,
    /** More than one column was found, so [nutrients] stays empty until one is chosen. */
    val ambiguous: Boolean,
    val columns: List<LabelColumn> = emptyList(),
    val more: List<String> = emptyList(),
    val along: List<UnitAmount> = emptyList(),
) {
    /** In the order of [ServingForm.fields]. */
    internal val fields: List<String>
        get() = nutrients + more

    fun pick(column: LabelColumn) =
        copy(
            amount = column.amount,
            unit = column.unit,
            nutrients = column.nutrients,
            ambiguous = false,
            columns = emptyList(),
            more = column.more,
            along = column.along,
        )
}

/** A recognized line of text. [angle] is its slope in radians. */
data class LabelPiece(
    val text: String,
    val x: Double,
    val y: Double,
    val width: Double,
    val height: Double,
    val angle: Double,
)

/** Builds a piece from the corners of a line: top left, top right, bottom right, bottom left. */
fun labelPiece(text: String, corners: List<Pair<Int, Int>>): LabelPiece {
    val (a, b, c, d) = corners
    fun length(p: Pair<Int, Int>, q: Pair<Int, Int>) =
        hypot((q.first - p.first).toDouble(), (q.second - p.second).toDouble())
    return LabelPiece(
        text,
        corners.sumOf { it.first } / 4.0,
        corners.sumOf { it.second } / 4.0,
        (length(a, b) + length(d, c)) / 2,
        (length(a, d) + length(b, c)) / 2,
        atan2((b.second - a.second).toDouble(), (b.first - a.first).toDouble()),
    )
}

/**
 * Joins the pieces that sit on the same printed row, left to right. The page is straightened first,
 * and each piece is compared with its nearest neighbor, so a tilted or curved label keeps its rows.
 */
fun labelRows(pieces: List<LabelPiece>): String {
    val long = pieces.filter { it.text.length > 3 }.ifEmpty { pieces }.sortedBy { it.angle }
    if (long.isEmpty()) return ""
    var weight = long.sumOf { it.width } / 2
    val tilt = long.first { piece -> (weight - piece.width).also { weight = it } <= 0 }.angle
    val straight =
        pieces.map {
            it.copy(
                x = it.x * cos(tilt) + it.y * sin(tilt),
                y = it.y * cos(tilt) - it.x * sin(tilt),
            )
        }
    val rows = mutableListOf<MutableList<LabelPiece>>()
    for (piece in straight.sortedBy { it.x - it.width / 2 }) {
        fun distance(row: List<LabelPiece>) =
            row.last().let {
                abs(it.y - piece.y) / minOf(it.height, piece.height).coerceAtLeast(1.0)
            }
        val row =
            rows
                .filter { row ->
                    val last = row.last()
                    last.x + last.width / 2 <= piece.x - piece.width / 2 + piece.height &&
                        distance(row) < 0.6
                }
                .minByOrNull(::distance)
        if (row == null) rows.add(mutableListOf(piece)) else row.add(piece)
    }
    return rows
        .sortedBy { row -> row.sumOf { it.y } / row.size }
        .joinToString("\n") { row -> row.joinToString(" ") { it.text } }
}

fun guessProduct(text: String): FoodTitle {
    val top =
        text
            .substringBefore("Nutrition Facts", text)
            .lines()
            .map { it.trim() }
            .filter {
                it.length in 2..80 &&
                    !it.contains(
                        Regex(
                            "(?i)serving|calories|contains|ingredients|nutrition|% daily|distributed by|per container|^net |^total |^protein |^sodium|^amount per|^dietary |^incl\\.|^vitamin|^saturated|^trans |^cholesterol|^\\d"
                        )
                    )
            }
            .take(4)
    val near = (top.joinToString(" ") + " " + text.take(280)).lowercase()
    val carb = Regex("[ck]arb\\s*master").containsMatchIn(near)
    val brand =
        when {
            carb -> "Kroger CARBmaster"
            "chobani" in near -> "Chobani"
            "fage" in near -> "FAGE"
            "fairlife" in near -> "fairlife"
            else -> ""
        }
    val name =
        when {
            "chocolate" in near && "milk" in near -> "Chocolate Milk"
            "greek" in near && ("yogurt" in near || "yoghurt" in near) -> "Greek Yogurt"
            "chicken" in near && "thigh" in near -> "Chicken Thighs"
            "milk" in near && top.any { it.contains("milk", true) } -> "Milk"
            else ->
                top.firstOrNull { !it.equals(brand, true) && it.any(Char::isLetter) }
                    ?.lowercase()
                    ?.let(::titleWords) ?: ""
        }
    val attrs =
        listOf(
                "Nonfat" to "non[- ]?fat|fat[- ]free|0% fat",
                "Lactose Free" to "lactose[- ]free",
                "Raw" to "\\braw\\b",
                "Skinless" to "skinless",
                "Boneless" to "boneless",
                "Plain" to "\\bplain\\b",
            )
            .filter { Regex(it.second).containsMatchIn(near) }
            .joinToString(", ") { it.first }
    return FoodTitle(name, brand, attrs)
}

private val labelWords =
    listOf(
        "calories",
        "protein",
        "carbohydrate",
        "carbohydrates",
        "dietary",
        "fiber",
        "fibre",
        "saturated",
        "serving",
        "servings",
        "container",
        "total",
        "trans",
        "energy",
        "sodium",
        "cholesterol",
        "sugars",
        "nutrition",
        "vitamin",
        "calcium",
        "potassium",
        "riboflavin",
        "phosphorus",
        "magnesium",
        "pantothenic",
    )

private fun edits(a: String, b: String): Int {
    var row = IntArray(b.length + 1) { it }
    for (i in a.indices) {
        val next = IntArray(b.length + 1)
        next[0] = i + 1
        for (j in b.indices) next[j + 1] =
            minOf(row[j + 1] + 1, next[j] + 1, row[j] + if (a[i] == b[j]) 0 else 1)
        row = next
    }
    return row.last()
}

/** Lowercases label text and repairs the misreadings that recognition makes most often. */
private fun cleanLabel(raw: String): String =
    raw.lowercase()
        .replace('’', '\'')
        .replace(Regex("[‹«≤]"), "<")
        .replace(Regex("""(?<=\d),(?=\d{3}(?!\d))"""), "")
        .replace(Regex("""(?<=\d),(?=\d)"""), ".")
        .replace(Regex("[ \\t]+"), " ")
        // 0g, 1g and 10g are often read as Og, lg and lOg, and 55g as 55q.
        .replace(Regex("""\b[\doil]{1,3}(?= ?g\b)""")) {
            it.value.replace('o', '0').replace(Regex("[il]"), "1")
        }
        .replace(Regex("""\bo(?= ?%|\.\d)|(?<=calories )o\b|(?<=\d)o(?=\d|\b)"""), "0")
        .replace(Regex("""(?<=\d) ?q\b"""), "g")
        .replace(Regex("""\b[a-z][a-z01]{3,}\b""")) { word ->
            val s = word.value
            if (s in labelWords) s
            else
                labelWords.firstOrNull {
                    abs(it.length - s.length) < 2 && edits(s, it) <= if (it.length < 8) 1 else 2
                } ?: s
        }

private const val KCAL = 0
private const val PROTEIN = 1
private const val CARBS = 2
private const val FAT = 3
private const val FIBER = 4

/**
 * Every name that owns the number after it. The five groups follow the order of the nutrients, and
 * names outside them are ignored.
 */
private val nutrientNames =
    Regex(
        listOf(
                """calories from\b[a-z. ]*|(?:poly|mono)[a-z]*\.?(?: ?fat)?""",
                """sat(?:urated|\.)?(?: ?fat)?\b|saturates|trans ?(?:fat)?\b""",
                """(?:low|non|reduced|milk|butter)[- ]?fat\b|fat[- ]free|% ?(?:milk)?fat\b""",
                """cholesterol|sodium|potassium|salt\b|calcium|iron\b|vitamin|starch|caffeine""",
                """(?:total |added |of which )?sugars?(?: alcohols?)?\b|includes?\b|incl\.""",
                """(?:net|other) carb[a-z]*\.?|(?:in)?soluble fib(?:er|re)|erythritol|allulose""",
                """(calories(?! ?(?:a day|per day|diet|per gram|/ ?day))|energy\b)""",
                """(proteins?\b)""",
                """((?:total )?(?:carbohydrates?|carbs?\b\.?))""",
                """(\b(?:to)?t?al fat\b|(?<![a-z][ .-]{1,2})\bfat\b)""",
                """((?:dietary )?fib(?:er|re)\b)""",
            )
            .joinToString("|")
    )

/** [bare] is a lone number without a unit, kept for a later check against the calories. */
private data class Found(val kind: Int, val start: Int, val values: List<String>, val bare: String)

private val gramUnits = listOf("g", "gm", "gram", "grams")

/** Compares grams with the printed percentage, using the current and the previous daily values. */
private fun matchesPercent(kind: Int, value: Double, percent: Double) =
    when (kind) {
        FAT -> listOf(78, 65)
        CARBS -> listOf(275, 300)
        FIBER -> listOf(28, 25)
        PROTEIN -> listOf(50)
        else -> emptyList()
    }.any { abs(value * 100 / it - percent) <= 1 + 50.0 / it }

/** A lost unit leaves "8", or turns the g into another digit, as in "89" or "80" for "8g". */
private fun withoutUnit(number: String): List<String> {
    val shorter =
        number.dropLast(1).trimEnd('.').takeIf { it.isNotEmpty() && number.last() in "09" }
    // Labels never print hundredths of a gram, so "1.59" can only be "1.5g".
    val whole = number.takeIf { shorter == null || it.substringAfter('.', "").length < 2 }
    return listOfNotNull(whole, shorter)
}

private fun gramValues(kind: Int, text: String, unitInName: Boolean): List<String> {
    val all =
        Regex("""(<|less than|under)? ?(?<!\d)(\d{1,3}(?:\.\d+)?)(?!\d) ?(%|[a-z]*)""")
            .findAll(text)
            .toList()
    if (unitInName) return all.filter { it.groupValues[3].isEmpty() }.map { it.groupValues[2] }
    return all.mapIndexedNotNull { i, match ->
        val (_, less, number, unit) = match.groupValues
        val percent =
            all.getOrNull(i + 1)?.groupValues?.takeIf { it[3] == "%" }?.get(2)?.toDoubleOrNull()
        fun fits(value: String) = percent != null && matchesPercent(kind, value.toDouble(), percent)
        when {
            less.isNotEmpty() && number == "1" && (unit in gramUnits || unit.isEmpty()) -> "0.5"
            // Labels print halves only below 5 g, so "15g 2%" is a 1.5 that lost its point.
            unit in gramUnits && kind == FAT && percent != null && !fits(number) ->
                number
                    .takeIf { it.length == 2 && it[0] in "01234" && it[1] == '5' }
                    ?.let { "${it[0]}.5" }
                    ?.takeIf(::fits) ?: number
            unit in gramUnits -> number
            unit.isEmpty() -> withoutUnit(number).filter(::fits).singleOrNull()
            else -> null
        }
    }
}

private fun calorieValues(name: String, text: String): List<String> {
    val all =
        Regex("""(?<!\d)(\d{1,4}(?:\.\d+)?)(?!\d) ?(kcal|cal|kj|%|g\b|mg)?""")
            .findAll(text)
            .toList()
    val named = all.filter { it.groupValues[2] in listOf("kcal", "cal") }
    if (named.isNotEmpty()) return named.map { it.groupValues[1] }
    if (name == "energy" && "kcal" !in text) return emptyList()
    return all.filter { it.groupValues[2].isEmpty() }.map { it.groupValues[1] }
}

private fun findNutrients(s: String): List<Found> {
    val rows = s.lines()
    val found = mutableListOf<Found>()
    var offset = 0
    rows.forEachIndexed { i, row ->
        val names = nutrientNames.findAll(row).toList()
        names.forEachIndexed { n, name ->
            val kind = (KCAL..FIBER).firstOrNull { name.groups[it + 1] != null } ?: -1
            if (kind >= 0) {
                val rest =
                    row.substring(
                        name.range.last + 1,
                        names.getOrNull(n + 1)?.range?.first ?: row.length,
                    )
                val unitInName = Regex("""^\W*\(? ?(?:g|grams?) ?\)""").containsMatchIn(rest)
                fun read(text: String) =
                    if (kind == KCAL) calorieValues(name.value, text)
                    else gramValues(kind, text, unitInName)
                // A value can sit on its own line below its name.
                val below =
                    rows.getOrNull(i + 1)?.takeIf {
                        rest.none(Char::isDigit) && n == names.lastIndex
                    }
                val next =
                    below?.takeIf {
                        Regex("""^\W*\d""").containsMatchIn(it) &&
                            !nutrientNames.containsMatchIn(it)
                    }
                val values = read(rest).ifEmpty { next?.let(::read) ?: emptyList() }
                val bare =
                    Regex("""^\W*(\d+)(?![\d.%]| ?[a-z%])""").find(rest)?.groupValues?.get(1) ?: ""
                found.add(Found(kind, offset + name.range.first, values, bare))
            }
        }
        offset += row.length + 1
    }
    return found
}

/** The energy that protein, carbohydrate and fat can account for, with fiber counted or not. */
private fun energyRange(n: List<String>): ClosedFloatingPointRange<Double>? {
    val v = n.map { it.toDoubleOrNull() }
    val most =
        4 * (v[PROTEIN] ?: return null) +
            4 * (v[CARBS] ?: return null) +
            9 * (v[FAT] ?: return null)
    val least = most - 4 * (v[FIBER] ?: 0.0)
    return least * 0.8 - 15..most * 1.15 + 15
}

/** False only when all four values were read and their energy is far from the calories. */
fun caloriesAgree(n: List<String>): Boolean {
    val kcal = n[KCAL].toDoubleOrNull() ?: return true
    return kcal in (energyRange(n) ?: return true)
}

private fun servingBasis(s: String): LabelBasis {
    val metric = Regex("""(\d+(?:\.\d+)?) ?(ml|milliliters?|g|grams?)\b""")
    val rows = s.lines()
    val at = rows.indexOfFirst { Regex("""serving ?size|serv\.? size""").containsMatchIn(it) }
    if (at >= 0) {
        val size = rows[at].substringAfter("size").substringBefore("amount per")
        val own = size.take(nutrientNames.find(size)?.range?.first ?: size.length)
        val next = rows.getOrNull(at + 1)?.takeIf { !nutrientNames.containsMatchIn(it) } ?: ""
        // A label printed sideways across the pack can put the size a few rows further down.
        val near =
            rows.drop(at + 1).take(3).mapNotNull {
                Regex("""\( ?\d+(?:\.\d+)? ?(?:ml|g)\b.*?\)""").find(it)?.value
            }
        val named = householdSizes(own).ifEmpty { if (own.any(Char::isLetterOrDigit)) emptyList() else householdSizes(next) }
        fun basis(amount: String, unit: String) =
            LabelBasis(
                amount,
                unit,
                named.filter { !sameKind(it.unit, unit) && (unit != "g" || it.fits(amount.toDouble())) } + UnitAmount(SERVING, 1.0),
            )
        for (text in listOf(own, next) + near) {
            metric.find(text)?.let {
                return basis(it.groupValues[1], if (it.groupValues[2].startsWith("m")) "ml" else "g")
            }
            // The unit in "(55g)" is often read as a 9.
            Regex("""\( ?(\d+)9 ?\)""").find(text)?.let {
                return basis(it.groupValues[1], "g")
            }
        }
        named.firstOrNull()?.let { return LabelBasis(precise(it.amount), it.unit, listOf(UnitAmount(SERVING, 1.0))) }
    }
    val per = Regex("""\bper (\d+(?:\.\d+)?) ?(ml|g)\b""").find(s) ?: return LabelBasis("", "")
    return LabelBasis(per.groupValues[1], per.groupValues[2])
}

private data class Heading(val title: String, val amount: String?, val unit: String)

private val wholePack = listOf("Per container", "Per package")

/** The column titles, when one row holds more than one. An unknown amount is null. */
private fun headings(s: String, basis: LabelBasis): List<Heading> {
    val servings =
        Regex("""(?<!about |[\d.])(\d+(?:\.\d+)?) servings? per (?:container|package)""")
            .find(s)
            ?.groupValues
            ?.get(1)
            ?.toDoubleOrNull()
    val title = Regex("""\bper (?:(\d+) ?(g|ml)|(?:\d+ )?[a-z]{3,})(?![\p{L}\d])""")
    return s.replace(Regex("""(?<!per )servings? per (?:container|package|pack)"""), "")
        .lines()
        .map { row -> title.findAll(row).distinctBy { it.value }.toList() }
        .firstOrNull { it.size > 1 }
        .orEmpty()
        .map { match ->
            val name = match.value.replaceFirstChar { it.uppercase() }
            val whole = servings?.let { n -> basis.amount.toDoubleOrNull()?.times(n) }
            when {
                match.groupValues[2].isNotEmpty() ->
                    Heading(name, match.groupValues[1], match.groupValues[2])
                name == "Per serving" -> Heading(name, basis.amount, basis.unit)
                name in wholePack && whole != null -> Heading(name, whole.f(), basis.unit)
                else -> Heading(name, null, "")
            }
        }
}

/** Finds calories printed large enough to land on the row above or below their name. */
private fun looseCalories(s: String, range: ClosedFloatingPointRange<Double>): String {
    val rows = s.lines()
    val at =
        rows.indexOfFirst { Regex("""calories(?! ?(?:a day|per|from|diet))""").containsMatchIn(it) }
    if (at < 0) return ""
    return listOfNotNull(rows.getOrNull(at - 1), rows.getOrNull(at + 1))
        .flatMap { Regex("""(?<![\d./])\d{1,4}(?![\d./]| ?(?:%|m?g\b|m?l\b|oz))""").findAll(it) }
        .map { it.value }
        .filter { it.toInt() % 5 == 0 && it.toDouble() in range }
        .distinct()
        .singleOrNull() ?: ""
}

fun parseNutrition(raw: String): LabelDraft {
    val s =
        cleanLabel(raw)
            // Footnotes repeat the names with daily limits, or with the milk added to cereal.
            .split(Regex("""calories:? ?2000 2500|calories per gram|amount in cereal"""))
            .first()
    val title = guessProduct(raw)
    val basis = servingBasis(s)
    val found = findNutrients(s)
    val panel = s.indexOf("nutrition facts")
    // The panel comes before any footnote that repeats its names.
    fun <T> first(kind: Int, pick: (Found) -> T?): T? {
        val all = found.filter { it.kind == kind }
        return all.filter { it.start > panel }.firstNotNullOfOrNull(pick)
            ?: all.firstNotNullOfOrNull(pick)
    }
    val values = (0..4).map { kind -> first(kind) { it.values.ifEmpty { null } } ?: emptyList() }
    val more = findMore(s, panel)
    val heads = headings(s, basis)
    val (size, rows) =
        values
            .map { it.size }
            .filter { it > 1 }
            .groupingBy { it }
            .eachCount()
            .maxByOrNull { it.value }
            ?.toPair() ?: (0 to 0)
    val titled = heads.size > 1 && size == heads.size
    val standard = heads.count { it.amount != null || it.title in wholePack } > 1
    if (rows > 1 || titled || standard) {
        val columns =
            List(if (rows > 1 || titled) size else 0) { i ->
                val head = heads.getOrNull(i).takeIf { titled }
                val first = if (i == 0) basis else LabelBasis("", "")
                LabelColumn(
                    head?.title ?: "Column ${i + 1}",
                    head?.amount ?: first.amount,
                    if (head?.amount != null) head.unit else first.unit,
                    values.map { if (it.size == size) it[i] else "" },
                    moreFields(more.mapValues { (_, all) -> all.getOrNull(i).takeIf { all.size == size } }),
                    basis.along.takeIf { head?.title == "Per serving" || head?.amount == null && i == 0 }.orEmpty(),
                )
            }
        return LabelDraft(title, basis.amount, basis.unit, List(5) { "" }, true, columns)
    }
    val read = values.map { it.singleOrNull() ?: "" }.toMutableList()
    val range = energyRange(read)
    if (range != null && read[KCAL].toDoubleOrNull()?.let { it in range } != true) {
        // Cereal lists calories with and without milk. The grams belong to the first, without it.
        val fitting = values[KCAL].firstOrNull { it.toDouble() in range }
        read[KCAL] = fitting ?: looseCalories(s, range).ifEmpty { read[KCAL] }
    }
    // When one value lost its unit, the calories decide between "2g" and "20".
    val lost = listOf(PROTEIN, CARBS, FAT).singleOrNull { read[it].isEmpty() }
    val bare = lost?.let { kind -> first(kind) { it.bare.ifEmpty { null } } }
    if (lost != null && bare != null)
        read[lost] =
            withoutUnit(bare)
                .filter { value ->
                    val energy = energyRange(read.toMutableList().also { it[lost] = value })
                    energy != null && read[KCAL].toDoubleOrNull()?.let { it in energy } == true
                }
                .singleOrNull() ?: ""
    return LabelDraft(title, basis.amount, basis.unit, read, false, more = moreFields(more.mapValues { it.value.first() }), along = basis.along)
}

private val labelNames = listOf("calories|energy", "protein", "carb", "\\bfat\\b", "fib(?:er|re)").map { Regex(it, RegexOption.IGNORE_CASE) }

/** True for the text of a nutrition label. A list of ingredients names fat and protein too, but no calories. */
internal fun looksLikeLabel(text: String): Boolean =
    labelNames[0].containsMatchIn(text) && labelNames.count { it.containsMatchIn(text) } >= 3
