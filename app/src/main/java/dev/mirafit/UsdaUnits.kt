package dev.mirafit

import android.content.Context
import kotlin.math.abs

// Cups, spoons, pieces, and servings of the foods that the USDA lists, for foods that were saved without them.

/** The units of a line of usda.tsv or dishes.tsv, such as "cup=158;slice=14", for the nutrition of 100 g. */
internal fun unitsOf(listed: String): Map<String, Double> =
    listed.split(';').filter { it.isNotEmpty() }.associate { it.substringBefore('=') to 100 / it.substringAfter('=').toDouble() }

/**
 * The foods that come with MiraFit and that the USDA lists too, by their FDC ID. Left out are those that it doesn't list
 * as the same food, such as spices that it only measured whole, and those that are counted by volume already.
 */
private val starterIds =
    mapOf(
        "thigh" to "173627",
        "roast" to "172388",
        "breast" to "171077",
        "egg" to "173424",
        "rice" to "168878",
        "dry" to "168877",
        "oats" to "173904",
        "atta" to "168893",
        "toor" to "172436",
        "chana" to "173756",
        "chick" to "173757",
        "moong" to "174256",
        "dahi" to "171284",
        "apple" to "171688",
        "pine" to "167767",
        "banana" to "173944",
        "ghee" to "173412",
        "onion" to "170000",
        "tomato" to "170457",
        "potato" to "170026",
        "garlic" to "169230",
        "ginger" to "169231",
        "lemon" to "167747",
        "chilli" to "170932",
        "fresh" to "170497",
        "turmeric" to "172231",
        "pepper" to "170931",
        "sugar" to "169655",
        "salt" to "173468",
    )

/** The units that older versions gave to some of these foods already. */
private val earlier = setOf("small apple", "medium apple", "large apple", "small banana", "medium banana", "large banana", "egg")

private val Food.usdaId: String?
    get() =
        when {
            recipe || dish -> null
            key.startsWith("fdc_") -> key.removePrefix("fdc_")
            note == STARTER_NOTE -> starterIds[key]
            else -> null
        }

/** Whether the weights of its units come from the USDA. */
internal val Food.measured: Boolean
    get() = usdaId != null

/** Whether nothing but a weight is known. Who has another unit chose it, or has those of the USDA. */
private val Food.onlyWeighed: Boolean
    get() = "g" in units && units.keys.all { UnitKind.of(it) == UnitKind.WEIGHT || it in earlier }

/** Each food that lacks the units of the USDA, with the FDC ID that they stand under. */
internal fun Diary.lackingUnits(): Map<String, String> {
    val own = foods.filter { it.onlyWeighed }.mapNotNull { f -> f.usdaId?.let { f.key to it } }.toMap()
    if (own.isEmpty()) return own
    val names = foods.associate { it.key to it.name }
    // One that was changed is a food of its own. It is still the same while it has the same name. Once the earlier one,
    // which meals and recipes keep, has its units, the changed one is left as it is, so a unit that was taken out stays out.
    val changed =
        foods.filter { it.key !in own && !it.recipe && it.onlyWeighed }
            .mapNotNull { f -> f.former.orEmpty().firstOrNull { it in own && names[it] == f.name }?.let { f.key to own.getValue(it) } }
    return own + changed
}

/** Adds the units that [listed] has for an FDC ID. Every unit that a food had stays as it is, and so does its nutrition. */
internal fun Diary.withUnits(lacking: Map<String, String>, listed: Map<String, Map<String, Double>>): Diary =
    copy(
        foods =
            foods.map { f ->
                val units = lacking[f.key]?.let(listed::get)
                if (units.isNullOrEmpty()) f
                else {
                    val share = f.units.getValue("g") / 100
                    // An egg is the large egg of the USDA already.
                    val new = units.mapValues { it.value * share }.filter { (_, amount) -> f.units.none { it.key != "g" && abs(it.value - amount) < .01 * amount } }
                    f.copy(units = LinkedHashMap(f.units).apply { new.forEach { (unit, amount) -> putIfAbsent(unit, amount) } }).withPortions()
                }
            }
    )

/** FDC IDs that were looked up and have no units, so that the list isn't read for them again. */
@Volatile private var without: Set<String> = emptySet()

/** [catalogUpdate] with the units of the USDA. It reads the list only when a food lacks them. */
internal fun Diary.catalogUpdate(c: Context): Diary {
    val updated = catalogUpdate()
    val lacking = updated.lackingUnits().filterValues { it !in without }
    if (lacking.isEmpty()) return updated
    val ids = lacking.values.toSet()
    val listed =
        runCatching {
                c.assets.open("usda.tsv").bufferedReader().useLines { lines ->
                    lines.filter { it.substringBefore('\t') in ids }
                        .associate { it.substringBefore('\t') to unitsOf(it.substringAfterLast('\t')) }
                }
            }
            .getOrElse { return updated }
    without = without + ids.filter { listed[it].isNullOrEmpty() }
    return updated.withUnits(lacking, listed)
}
