package dev.mirafit

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** What was chosen for a meal, by the names in [mealIcons] and [mealColors]. Without a choice it keeps its first one. */
data class MealLook(val icon: String? = null, val color: String? = null)

/** An icon for meals. The diary saves its [name], so names must not change. */
internal class MealIcon(val name: String, val label: String, val image: Int)

internal val mealIcons =
    listOf(
        MealIcon("sunrise", "Sunrise", R.drawable.ic_sunrise),
        MealIcon("sun", "Sun", R.drawable.ic_sun),
        MealIcon("sunset", "Sunset", R.drawable.ic_sunset),
        MealIcon("moon", "Moon", R.drawable.ic_moonstar),
        MealIcon("coffee", "Coffee", R.drawable.ic_coffee),
        MealIcon("friedegg", "Fried egg", R.drawable.ic_eggfried),
        MealIcon("croissant", "Croissant", R.drawable.ic_croissant),
        MealIcon("sandwich", "Sandwich", R.drawable.ic_sandwich),
        MealIcon("salad", "Salad", R.drawable.ic_salad),
        MealIcon("soup", "Bowl", R.drawable.ic_soup),
        MealIcon("pot", "Cooking pot", R.drawable.ic_cookingpot),
        MealIcon("utensils", "Knife and fork", R.drawable.ic_utensils),
        MealIcon("pizza", "Pizza", R.drawable.ic_pizza),
        MealIcon("drumstick", "Chicken", R.drawable.ic_drumstick),
        MealIcon("fish", "Fish", R.drawable.ic_fish),
        MealIcon("carrot", "Carrot", R.drawable.ic_carrot),
        MealIcon("apple", "Apple", R.drawable.ic_apple),
        MealIcon("banana", "Banana", R.drawable.ic_banana),
        MealIcon("cookie", "Cookie", R.drawable.ic_cookie),
        MealIcon("cake", "Cake", R.drawable.ic_cakeslice),
        MealIcon("icecream", "Ice cream", R.drawable.ic_icecreamcone),
        MealIcon("drink", "Drink", R.drawable.ic_cupsoda),
        MealIcon("dumbbell", "Dumbbell", R.drawable.ic_dumbbell),
        MealIcon("star", "Star", R.drawable.ic_star),
    )

/** A color for meals, with one shade for dark themes and one for light ones. The diary saves its [name]. */
internal class MealColor(val name: String, val label: String, private val shades: Pair<Color, Color>?) {
    /** The shade for a theme. Without shades it is the main color of the theme. */
    fun on(c: ColorScheme): Color =
        when {
            shades == null -> c.primary
            c.surface.luminance() < .5f -> shades.first
            else -> shades.second
        }
}

private fun shades(dark: Long, light: Long) = Color(dark) to Color(light)

// None of them is a goal color, so that a meal never looks like a remark about it.
internal val mealColors =
    listOf(
        MealColor("theme", "Theme", null),
        MealColor("gold", "Gold", shades(0xFFF4CB4A, 0xFF8A6200)),
        MealColor("orange", "Orange", shades(0xFFFF9D66, 0xFFB24A00)),
        MealColor("red", "Red", shades(0xFFFF8A85, 0xFFC0343A)),
        MealColor("pink", "Pink", shades(0xFFFF94C6, 0xFFB8277A)),
        MealColor("violet", "Violet", shades(0xFFBBA2FF, 0xFF6C44C9)),
        MealColor("blue", "Blue", shades(0xFF7CC0FF, 0xFF1C66C4)),
        MealColor("teal", "Teal", shades(0xFF5AD9D3, 0xFF00747A)),
        MealColor("green", "Green", shades(0xFFA3D65C, 0xFF4A7410)),
        MealColor("brown", "Brown", shades(0xFFDBAA8A, 0xFF84543A)),
    )

private val firstIcons = listOf("sunrise", "apple", "sun", "coffee", "sunset", "moon")

// Meals that are added later have the icons from the start again, but not the same colors.
private val firstColors = listOf("gold", "green", "blue", "brown", "pink", "violet", "teal", "red", "orange")

private fun firstIcon(meal: Int) = firstIcons[meal % firstIcons.size]

private fun firstColor(meal: Int) = firstColors[meal % firstColors.size]

/** The icon of a [meal]. One that this version doesn't know gives way to the first one. */
internal fun Diary.mealIcon(meal: Int): MealIcon {
    val chosen = mealLooks?.get(meal)?.icon
    return mealIcons.firstOrNull { it.name == chosen } ?: mealIcons.first { it.name == firstIcon(meal) }
}

/** The color of a [meal]. One that this version doesn't know gives way to the first one. */
internal fun Diary.mealColor(meal: Int): MealColor {
    val chosen = mealLooks?.get(meal)?.color
    return mealColors.firstOrNull { it.name == chosen } ?: mealColors.first { it.name == firstColor(meal) }
}

/** Gives a meal an [icon] and a [color]. The first ones of the meal are not saved, and neither is an empty choice. */
internal fun Diary.withMealLook(
    meal: Int,
    icon: String = mealIcon(meal).name,
    color: String = mealColor(meal).name,
): Diary {
    if (meal !in categories.indices) return this
    val look = MealLook(icon.takeIf { it != firstIcon(meal) }, color.takeIf { it != firstColor(meal) })
    val others = mealLooks.orEmpty() - meal
    return copy(mealLooks = (if (look == MealLook()) others else others + (meal to look)).ifEmpty { null })
}

/**
 * What was chosen for the meals when the one at [gone] is deleted. The ones behind it move up, where another icon and
 * color come first, so theirs are written down to stay as they are.
 */
internal fun Diary.looksWithout(gone: Int): Map<Int, MealLook>? =
    categories.indices.filter { it != gone }.mapNotNull { old ->
        val chosen = mealLooks?.get(old)
        if (old < gone) return@mapNotNull chosen?.let { old to it }
        val new = old - 1
        val look =
            MealLook(
                (chosen?.icon ?: firstIcon(old)).takeIf { it != firstIcon(new) },
                (chosen?.color ?: firstColor(old)).takeIf { it != firstColor(new) },
            )
        if (look == MealLook()) null else new to look
    }.toMap().ifEmpty { null }

/** The meal with its first icon and color. */
internal fun Diary.withFirstMealLook(meal: Int): Diary = withMealLook(meal, firstIcon(meal), firstColor(meal))

/** How strong the box behind the icon of a meal is. */
internal const val MEAL_BOX = .11f

@Composable
internal fun MealBadge(d: Diary, meal: Int, modifier: Modifier = Modifier) {
    val tint = d.mealColor(meal).on(MaterialTheme.colorScheme)
    Box(
        modifier.size(38.dp).background(tint.copy(alpha = MEAL_BOX), ControlShape),
        contentAlignment = Alignment.Center,
    ) {
        Glyph(d.mealIcon(meal).image, tint = tint)
    }
}

/**
 * The icons and colors for a meal. Each tap counts at once, and the sheet stays open for the other choice. A meal that
 * was added can be deleted here too.
 */
@Composable
internal fun MealLookSheet(d: Diary, meal: Int, close: () -> Unit, delete: () -> Unit, change: ((Diary) -> Diary) -> Unit) {
    val c = MaterialTheme.colorScheme
    val icon = d.mealIcon(meal)
    val color = d.mealColor(meal)
    val tint = color.on(c)
    AskSheet("Icon for " + d.categories[meal], close) {
        Subheading("Color")
        // As many as the icons below, so that the boxes line up. Large text needs the room of two for the names.
        InColumns(mealColors, if (LocalDensity.current.fontScale > 1.2f) 3 else 6) { choice, m ->
            val on = choice === color
            Column(
                m.clip(ControlShape)
                    .then(if (on) Modifier.border(1.5.dp, c.primary, ControlShape) else Modifier)
                    .clickable(role = Role.RadioButton) { change { it.withMealLook(meal, color = choice.name) } }
                    .semantics(mergeDescendants = true) { selected = on }
                    // The line of the name has empty space of its own below.
                    .padding(top = 8.dp, bottom = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(Modifier.size(26.dp).background(choice.on(c), CircleShape))
                Text(
                    choice.label,
                    color = if (on) c.onSurface else c.onSurfaceVariant,
                    fontSize = TextSize.TINY,
                    lineHeight = TextSize.TINY_LINE,
                    fontWeight = if (on) FontWeight.Bold else null,
                    maxLines = 1,
                )
            }
        }
        Subheading("Icon")
        InColumns(mealIcons, 6) { choice, m ->
            val on = choice === icon
            Box(
                m.height(46.dp)
                    .clip(ControlShape)
                    .background(c.surfaceVariant)
                    .then(if (on) Modifier.border(1.5.dp, c.primary, ControlShape) else Modifier)
                    .clickable(role = Role.RadioButton) { change { it.withMealLook(meal, icon = choice.name) } }
                    .semantics { selected = on },
                contentAlignment = Alignment.Center,
            ) {
                Glyph(choice.image, choice.label, 23, tint)
            }
        }
        // Always there, so that the first choice doesn't move the others away from the finger.
        TextAction({ change { it.withFirstMealLook(meal) } }, enabled = d.mealLooks?.get(meal) != null) {
            Text("Use the first icon and color")
        }
        if (meal >= BUILT_IN_MEALS) {
            val can = d.canDeleteMeal(meal)
            InnerLine()
            TextAction(delete, enabled = can) { Removes("Delete meal", can) }
            if (!can) Hint("One meal always stays in the Diary. Switch on another one first.")
        }
    }
}

/** Rows of equally wide choices. */
@Composable
private fun <T> InColumns(choices: List<T>, columns: Int, choice: @Composable (T, Modifier) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        choices.chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { choice(it, Modifier.weight(1f)) }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** Makes the badge of the meal called [name] a button that opens its icons and colors. */
internal fun Modifier.changesMealLook(name: String, open: () -> Unit): Modifier =
    clip(ControlShape).clickable(role = Role.Button, onClick = open).semantics { contentDescription = "Change icon of $name" }
