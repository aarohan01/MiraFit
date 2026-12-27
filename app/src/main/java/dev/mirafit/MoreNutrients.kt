package dev.mirafit

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.dp

/**
 * The nutrients of a label beside the ones of [Nutrition] itself, in the order of a label. [Nutrition.more] holds them
 * by their [key], which must never change. [daily] is the daily value of US labels (21 CFR 101.9), so that an amount
 * can be written as a percentage. A [part] belongs to the line above it. [listed] is the name at Open Food Facts.
 */
enum class More(
    val key: String,
    val title: String,
    val unit: String,
    val daily: Double?,
    internal val listed: String,
    val part: Boolean = false,
) {
    SATURATED("saturatedFat", "Saturated fat", "g", 20.0, "saturated-fat"),
    TRANS("transFat", "Trans fat", "g", null, "trans-fat"),
    POLYUNSATURATED("polyunsaturatedFat", "Polyunsaturated fat", "g", null, "polyunsaturated-fat"),
    MONOUNSATURATED("monounsaturatedFat", "Monounsaturated fat", "g", null, "monounsaturated-fat"),
    CHOLESTEROL("cholesterol", "Cholesterol", "mg", 300.0, "cholesterol"),
    SODIUM("sodium", "Sodium", "mg", 2300.0, "sodium"),
    SUGARS("sugars", "Sugars", "g", null, "sugars"),
    ADDED_SUGARS("addedSugars", "of which added sugars", "g", 50.0, "added-sugars", part = true),
    SUGAR_ALCOHOL("sugarAlcohol", "Sugar alcohol", "g", null, "polyols"),
    VITAMIN_D("vitaminD", "Vitamin D", "mcg", 20.0, "vitamin-d"),
    CALCIUM("calcium", "Calcium", "mg", 1300.0, "calcium"),
    IRON("iron", "Iron", "mg", 18.0, "iron"),
    POTASSIUM("potassium", "Potassium", "mg", 4700.0, "potassium"),
    VITAMIN_A("vitaminA", "Vitamin A", "mcg", 900.0, "vitamin-a"),
    VITAMIN_C("vitaminC", "Vitamin C", "mg", 90.0, "vitamin-c"),
    VITAMIN_E("vitaminE", "Vitamin E", "mg", 15.0, "vitamin-e"),
    VITAMIN_K("vitaminK", "Vitamin K", "mcg", 120.0, "vitamin-k"),
    THIAMIN("thiamin", "Thiamin", "mg", 1.2, "vitamin-b1"),
    RIBOFLAVIN("riboflavin", "Riboflavin", "mg", 1.3, "vitamin-b2"),
    NIACIN("niacin", "Niacin", "mg", 16.0, "vitamin-pp"),
    VITAMIN_B6("vitaminB6", "Vitamin B6", "mg", 1.7, "vitamin-b6"),
    FOLATE("folate", "Folate", "mcg", 400.0, "vitamin-b9"),
    VITAMIN_B12("vitaminB12", "Vitamin B12", "mcg", 2.4, "vitamin-b12"),
    BIOTIN("biotin", "Biotin", "mcg", 30.0, "biotin"),
    PANTOTHENIC_ACID("pantothenicAcid", "Pantothenic acid", "mg", 5.0, "pantothenic-acid"),
    PHOSPHORUS("phosphorus", "Phosphorus", "mg", 1250.0, "phosphorus"),
    IODINE("iodine", "Iodine", "mcg", 150.0, "iodine"),
    MAGNESIUM("magnesium", "Magnesium", "mg", 420.0, "magnesium"),
    ZINC("zinc", "Zinc", "mg", 11.0, "zinc"),
    SELENIUM("selenium", "Selenium", "mcg", 55.0, "selenium"),
    COPPER("copper", "Copper", "mg", 0.9, "copper"),
    MANGANESE("manganese", "Manganese", "mg", 2.3, "manganese"),
    CHROMIUM("chromium", "Chromium", "mcg", 35.0, "chromium"),
    MOLYBDENUM("molybdenum", "Molybdenum", "mcg", 45.0, "molybdenum"),
    CHLORIDE("chloride", "Chloride", "mg", 2300.0, "chloride"),
    CHOLINE("choline", "Choline", "mg", 550.0, "choline");

    /** How [Nutrition.more] names an amount that a label gives only as a percentage of the daily value. */
    internal val percentKey = "$key%"

    /** Its place in the fields of a [ServingForm], behind calories, protein, carbs, fat, and fiber. */
    internal fun field(percent: Boolean): Int = MAIN_FIELDS + 2 * ordinal + if (percent) 1 else 0

    internal companion object {
        /** The nutrient of a [field] behind the main ones. */
        fun at(field: Int): More = entries[(field - MAIN_FIELDS) / 2]

        fun isPercent(field: Int): Boolean = field >= MAIN_FIELDS && (field - MAIN_FIELDS) % 2 == 1

        /** The place where the same nutrient is written the other way. */
        fun twin(field: Int): Int = at(field).field(!isPercent(field))
    }
}

/** Calories, protein, carbs, fat, and fiber. */
internal const val MAIN_FIELDS = 5

/** Every nutrient of [More] has one field for its amount and one for its percentage. Only one of them is filled in. */
internal val ALL_FIELDS = MAIN_FIELDS + 2 * More.entries.size

/** How much of a nutrient there is: in its unit, or as a [percent] of the daily value. */
data class MoreAmount(val value: Double, val percent: Boolean = false)

fun Nutrition.moreOf(x: More): MoreAmount? =
    more?.let { m -> m[x.key]?.let { MoreAmount(it) } ?: m[x.percentKey]?.let { MoreAmount(it, percent = true) } }

/** What a sum says about the nutrients of [More]. Unlike with the main ones, a food that is silent doesn't hide the others. */
internal class MoreSum(val x: More, val amount: MoreAmount, val unknown: Int, val partly: Boolean)

/** Adds them up. Where one food has only a percentage, the others are turned into one as well. */
internal fun List<Nutrition>.moreSums(): List<MoreSum> {
    if (all { it.more.isNullOrEmpty() }) return emptyList()
    return More.entries.mapNotNull { x ->
        val known = mapNotNull { it.moreOf(x) }
        if (known.isEmpty()) return@mapNotNull null
        val percent = known.any { it.percent } && x.daily != null
        val sum = known.sumOf { if (percent && !it.percent) it.value / x.daily!! * 100 else it.value }
        MoreSum(x, MoreAmount(sum, percent), size - known.size, any { x.key in it.partly.orEmpty() })
    }
}

/** This with what [all] say about the nutrients of [More] together. */
internal fun Nutrition.withMoreOf(all: List<Nutrition>): Nutrition {
    val sums = all.moreSums()
    return copy(
        more = sums.associate { (if (it.amount.percent) it.x.percentKey else it.x.key) to it.amount.value }.ifEmpty { null },
        partly = sums.filter { it.partly || it.unknown > 0 }.mapTo(linkedSetOf()) { it.x.key }.ifEmpty { null },
    )
}

/** A nutrient of [More] as a list shows it. */
data class MoreLine(val title: String, val stated: Stated, val part: Boolean)

/** "270 mg", "2.5 mcg", or "25% DV" */
internal fun MoreAmount.shown(unit: String): String {
    val places = if (value >= 100 || percent) 1.0 else if (value >= 10) 10.0 else 100.0
    val number = if (value > 0 && value * places < .5) "<" + (1 / places).shown() else (kotlin.math.round(value * places) / places).shown()
    return if (percent) "$number% DV" else "$number $unit"
}

/** The nutrients of [More] that at least one of these foods states, and a note that goes for all of them. */
internal fun List<Nutrition>.moreText(): Pair<List<MoreLine>, String?> {
    val sums = moreSums()
    val notes = sums.map { if (it.unknown > 0) "+ " + itemCount(it.unknown) + " unknown" else if (it.partly) "+ some ingredients unknown" else null }
    // The same note on every line is said once.
    val common = notes.distinct().singleOrNull()
    return sums.mapIndexed { i, it ->
        MoreLine(it.x.title, Stated(it.amount.shown(it.x.unit), notes[i].takeIf { common == null }), it.x.part)
    } to common
}

/** The line that opens and closes the nutrients of [More]. */
@Composable
internal fun MoreTitle(open: Boolean, count: Int, toggle: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth()
            .clickable(onClickLabel = if (open) "Hide additional nutrients" else "Show additional nutrients", role = Role.Button, onClick = toggle)
            .heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Additional nutrients", Modifier.weight(1f), fontSize = TextSize.NORMAL, lineHeight = TextSize.NORMAL_LINE, color = c.primary, fontFamily = dmMedium)
        if (count > 0) Hint(count.toString())
        Icon(
            if (open) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
            null,
            Modifier.overhang(Edge.END, 6.dp),
            tint = c.onSurfaceVariant,
        )
    }
}

/** Below the main nutrients: closed at first, and only with what is known. */
@Composable
internal fun MoreList(n: NutritionText) {
    if (n.more.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    val line = MaterialTheme.colorScheme.outlineVariant
    HorizontalDivider(color = line)
    MoreTitle(open, n.more.size) { open = !open }
    Fold(open) {
        Column(Modifier.semantics { testTag = "Additional nutrients" }) {
            n.more.forEachIndexed { i, x ->
                if (i > 0) HorizontalDivider(color = line)
                NutrientRow(x.title, x.stated, part = x.part)
            }
            listOfNotNull(
                n.moreNote,
                "DV is the daily value on US labels.".takeIf { n.more.any { it.stated.amount.endsWith("DV") } },
            ).forEach { Hint(it) }
        }
    }
}
