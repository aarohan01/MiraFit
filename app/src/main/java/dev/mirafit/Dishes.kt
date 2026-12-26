package dev.mirafit

/** How the source of a dish begins, for the table of the USDA and for the British one. See dishes.py. */
private const val FNDDS = "USDA FNDDS · FDC "
private const val COFID = "UK CoFID 2021 · "

/** Whether this comes from the list of Indian dishes. */
internal val Food.dish: Boolean
    get() = note.startsWith(FNDDS) || note.startsWith(COFID)

/** Whether this is a food of the lists that come with MiraFit, which can always be found and saved again. */
internal val Food.listed: Boolean
    get() = key.startsWith("fdc_") || key.startsWith("cofid_")

/** The portion that the table lists first, such as a cup or a roti. The British table has none. */
internal fun Food.household(): Portion? =
    if (!dish) null else units.keys.firstOrNull { UnitKind.of(it) != UnitKind.WEIGHT }?.let { Portion(key, 1.0, it) }

/** Other words that find a dish, by its key. Filled when the dishes are read. */
@Volatile internal var dishWords: Map<String, String> = emptyMap()

/** A line of dishes.tsv: key, name, the nutrition of 100 g, portions with their grams, and other words. */
internal fun fromDish(line: String): Pair<Food, String> {
    val row = line.split('\t')
    require(row.size == 9)
    val portions = row[7].split(';').filter { it.isNotEmpty() }.associate { it.substringBefore('=') to 100 / it.substringAfter('=').toDouble() }
    val food =
        Food(
                row[0],
                row[1],
                Nutrition(row[2].toDouble(), row[3].toDouble(), row[4].toDouble(), row[5].toDouble(), row[6].toDoubleOrNull()),
                mapOf("g" to 100.0) + portions,
                note = if (row[0].startsWith("fdc_")) FNDDS + row[0].removePrefix("fdc_") else COFID + row[0].removePrefix("cofid_"),
                catalogOnly = true,
            )
            .withPortions()
            .also { it.check() }
    return food to row[8]
}
