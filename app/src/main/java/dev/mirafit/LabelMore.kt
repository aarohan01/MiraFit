package dev.mirafit

import kotlin.math.abs

/** The size of a serving as a label says it: the [amount] of a [unit], and what else is the same, such as ¼ cup. */
internal data class LabelBasis(val amount: String, val unit: String, val along: List<UnitAmount> = emptyList())

private const val NUMBER = """(\d+ \d/\d|\d+ ?[¼⅓½⅔¾⅛]|[¼⅓½⅔¾⅛]|\d/\d|\d+(?:\.\d+)?)"""

private val volumes =
    listOf(
        "cup" to """cups?\b""",
        "tbsp" to """(?:tbsps?|tbs|tablespoons?)\b""",
        "tsp" to """(?:tsps?|teaspoons?)\b""",
        "fl oz" to """(?:fl\.? ?oz|fluid ounces?)\b""",
    ).map { (unit, words) -> unit to Regex("$NUMBER ?$words") }

private val signs = mapOf('¼' to 0.25, '⅓' to 1.0 / 3, '½' to 0.5, '⅔' to 2.0 / 3, '¾' to 0.75, '⅛' to 0.125)

/** "1 1/2", "¼", or "2" as a number. */
private fun measured(text: String): Double? {
    val whole = Regex("""^(\d+)(?= ?[¼⅓½⅔¾⅛]| \d/)""").find(text)?.value
    val rest = text.drop(whole?.length ?: 0).trim()
    val part =
        signs[rest.singleOrNull()]
            ?: if ('/' in rest) rest.split('/').map { it.toDouble() }.let { (a, b) -> a / b } else rest.toDoubleOrNull()
    val sum = (whole?.toDouble() ?: 0.0) + (part ?: return null)
    // 0.33 cup means a third.
    return (measures.firstOrNull { abs(it - sum) < .005 } ?: sum).takeIf { it.positive() }
}

// Words behind a number that are no unit to count in.
private val noUnits =
    setOf(
        "about", "amount", "and", "approx", "calories", "container", "daily", "dry", "for", "gram", "grams", "kcal", "makes", "milliliter",
        "milliliters", "mix", "ounce", "ounces", "package", "per", "prepared", "serving", "servings", "size", "value",
    )

/** One of what a label counts: cookie for cookies, and glass for glasses. */
internal fun oneOf(word: String): String =
    when {
        word.length < 4 || word.endsWith("ss") || !word.endsWith("s") -> word
        word.endsWith("ies") && word !in otherIes -> word.dropLast(3) + "y"
        listOf("ches", "shes", "sses", "xes").any { word.endsWith(it) } -> word.dropLast(2)
        else -> word.dropLast(1)
    }

/** The cup, spoon, or number of pieces that a serving size names, in words cleaned by [parseNutrition]. */
internal fun householdSizes(size: String): List<UnitAmount> {
    volumes.forEach { (unit, words) ->
        words.find(size)?.let { match -> return listOfNotNull(measured(match.groupValues[1])?.let { UnitAmount(unit, it) }) }
    }
    val counted = Regex("""(?<![\d./])$NUMBER ((?:[a-z][a-z'-]* ?){1,4})""").findAll(size)
    return counted.mapNotNull { match ->
        // Of "2 fun size bars", the last word is what is counted.
        val word = match.groupValues[2].trim().split(' ').last().trim('-', '\'')
        val amount = measured(match.groupValues[1])
        if (amount == null || amount > 200 || word.length < 3 || word in noUnits || word.none { it in "aeiouy" }) null
        else UnitAmount(UnitKind.named(oneOf(word)), amount)
    }.take(1).toList()
}

/** Whether so much of a food can weigh so little or so much. A lost "/" turns 1/4 cup into 14 cups. */
internal fun UnitAmount.fits(grams: Double): Boolean {
    val ml = equalAmount(mapOf(unit to amount), "ml") ?: return true
    return grams / ml in 0.02..3.0
}

private val names: List<Pair<More, String>> =
    listOf(
        More.SATURATED to """sat(?:urated|\.)?(?: ?fat)?\b|saturates\b""",
        More.TRANS to """trans\b(?: ?fat)?""",
        More.POLYUNSATURATED to """poly ?-?unsat[a-z]*\.?(?: ?fat)?""",
        More.MONOUNSATURATED to """mono ?-?unsat[a-z]*\.?(?: ?fat)?""",
        More.CHOLESTEROL to """cholest(?:erol|\.)?""",
        More.SODIUM to """sodium\b""",
        More.SUGAR_ALCOHOL to """sugar alcohols?\b|polyols?\b""",
        More.ADDED_SUGARS to """added sugars?\b""",
        More.SUGARS to """(?:total |of which )?sugars?\b""",
        More.VITAMIN_B12 to """(?:vitamin|vit\.?) ?b ?-?(?:12|i2|l2)\b|cobalamin""",
        More.VITAMIN_B6 to """(?:vitamin|vit\.?) ?b ?-?6\b""",
        More.THIAMIN to """thiamine?\b|(?:vitamin|vit\.?) ?b ?-?1\b""",
        More.RIBOFLAVIN to """riboflavin|(?:vitamin|vit\.?) ?b ?-?2\b""",
        More.NIACIN to """niacin|(?:vitamin|vit\.?) ?b ?-?3\b""",
        More.PANTOTHENIC_ACID to """pantothenic(?: acid)?|pantothenate|(?:vitamin|vit\.?) ?b ?-?5\b""",
        More.VITAMIN_A to """(?:vitamin|vit\.?) ?a\b""",
        More.VITAMIN_C to """(?:vitamin|vit\.?) ?c\b""",
        More.VITAMIN_D to """(?:vitamin|vit\.?) ?d\b""",
        More.VITAMIN_E to """(?:vitamin|vit\.?) ?e\b""",
        More.VITAMIN_K to """(?:vitamin|vit\.?) ?k\b""",
        More.CALCIUM to """calcium\b""",
        More.IRON to """iron\b""",
        More.POTASSIUM to """potas(?:sium|\.)""",
        More.FOLATE to """folate|folic acid|folacin""",
        More.BIOTIN to """biotin""",
        More.PHOSPHORUS to """phosphorus|phosphorous""",
        More.IODINE to """iodine""",
        More.MAGNESIUM to """magnesium""",
        More.ZINC to """zinc\b""",
        More.SELENIUM to """selenium""",
        More.COPPER to """copper\b""",
        More.MANGANESE to """manganese""",
        More.CHROMIUM to """chromium""",
        More.MOLYBDENUM to """molybdenum""",
        More.CHLORIDE to """chloride""",
        More.CHOLINE to """choline""",
    )

private val moreNames = Regex(names.joinToString("|") { "(" + it.second + ")" })

/** The main nutrients, which end what belongs to the name before them. */
private val mainNames = Regex("""calories|energy\b|proteins?\b|carb|(?:total |dietary )?(?:fat\b|fib(?:er|re)\b)""")

private val inGrams = mapOf("g" to 1.0, "mg" to 1e-3, "mcg" to 1e-6)

private val amounts = Regex("""(<|less than|under)? ?(?<![\d.])(\d+(?:\.\d+)?) ?(mcg|meg|mog|µg|μg|ug|mg|rng|g\b|iu\b|%)?""")

/** The amounts behind a name, one for each column, in the unit of [x]. Without any, the percentages. */
private fun read(x: More, text: String): List<MoreAmount> {
    val found = amounts.findAll(text.replace(Regex("""\bo(?= ?m?[ceo]?g\b|(?= ?%))"""), "0")).toList()
    fun number(match: MatchResult) = match.groupValues[2].toDouble() * if (match.groupValues[1].isEmpty()) 1.0 else 0.5
    val percents = found.filter { it.groupValues[3] == "%" }
    val stated =
        found.mapIndexedNotNull { i, match ->
            val unit =
                when (match.groupValues[3]) {
                    "g" -> "g"
                    "mg", "rng" -> "mg"
                    "mcg", "meg", "mog", "µg", "μg", "ug" -> "mcg"
                    else -> return@mapIndexedNotNull null
                }
            val value = number(match) * inGrams.getValue(unit) / inGrams.getValue(x.unit)
            val percent = found.getOrNull(i + 1)?.takeIf { it.groupValues[3] == "%" }?.let(::number)
            MoreAmount(withPoint(x, value, percent))
        }
    return stated.ifEmpty { if (x.daily == null) emptyList() else percents.map { MoreAmount(number(it), percent = true) } }
}

/** A lost point makes 25 mcg of 2.5 mcg, which the percentage beside it tells. */
private fun withPoint(x: More, value: Double, percent: Double?): Double {
    if (x.daily == null || percent == null || percent < 4) return value
    fun share(v: Double) = v / x.daily * 100 / percent
    return if (share(value) !in .2..5.0 && share(value / 10) in .6..1.6) value / 10 else value
}

/** What a label says about the nutrients of [More]. The [text] is cleaned, and what comes after [panel] counts first. */
internal fun findMore(text: String, panel: Int): Map<More, List<MoreAmount>> {
    val rows = text.lines()
    val found = mutableListOf<Triple<Int, More, List<MoreAmount>>>()
    var offset = 0
    rows.forEachIndexed { i, row ->
        val all = moreNames.findAll(row).toList()
        val ends = (all.map { it.range.first } + mainNames.findAll(row).map { it.range.first }).sorted()
        all.forEach { name ->
            val x = names[name.groupValues.drop(1).indexOfFirst { it.isNotEmpty() }].first
            val rest = row.substring(name.range.last + 1, ends.firstOrNull { it > name.range.last } ?: row.length)
            // "Includes 10g added sugars 20%" says the amount before the name.
            val before =
                if (x != More.ADDED_SUGARS) null
                else Regex("""incl(?:udes?|\.)? ?(.*)$""").find(row.take(name.range.first))?.groupValues?.get(1)?.let { read(x, it) }
            val below = rows.getOrNull(i + 1)?.takeIf {
                rest.none(Char::isDigit) && rest.none { c -> c == ',' } && name === all.last() && Regex("""^\W*\d""").containsMatchIn(it) &&
                    !moreNames.containsMatchIn(it) && !mainNames.containsMatchIn(it)
            }
            val values = before?.ifEmpty { null } ?: read(x, rest).ifEmpty { below?.let { read(x, it) }.orEmpty() }
            if (values.isNotEmpty()) found += Triple(offset + name.range.first, x, values)
        }
        offset += row.length + 1
    }
    return found.sortedBy { it.first < panel }.distinctBy { it.second }.associate { it.second to it.third }
}

/** These as the fields of a [ServingForm] behind the main ones, or none when nothing was read. */
internal fun moreFields(amounts: Map<More, MoreAmount?>): List<String> =
    if (amounts.values.all { it == null }) emptyList()
    else MutableList(ALL_FIELDS - MAIN_FIELDS) { "" }.also { fields ->
        amounts.forEach { (x, amount) -> if (amount != null) fields[x.field(amount.percent) - MAIN_FIELDS] = precise(kotlin.math.round(amount.value * 1e4) / 1e4) }
    }
