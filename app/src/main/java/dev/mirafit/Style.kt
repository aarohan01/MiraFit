package dev.mirafit

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlin.math.*

val preferences = listOf("Light", "Dark", "Follow phone")

/** Buttons, fields, chips, and pictures use 3 dp corners. Cards and dialogs use 6 dp. */
val ControlShape = RoundedCornerShape(3.dp)
val CardShape = RoundedCornerShape(6.dp)

/** A card that rises from the bottom of the screen. */
val BottomSheetShape = CardShape.copy(bottomStart = CornerSize(0.dp), bottomEnd = CornerSize(0.dp))

/** Progress lines and underlines, with the same corners as the bars in Reports. */
val BarShape = RoundedCornerShape(2.dp)

/** The value sits at the right, or moves to its own line when both don't fit. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NameAndValue(name: String, value: String, highlight: Boolean = false) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(
            name,
            Modifier.padding(end = 8.dp),
            fontSize = 15.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            value,
            fontWeight = FontWeight.SemiBold,
            fontSize = 16.sp,
            color =
                if (highlight) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurface,
        )
    }
}

fun grams(x: Double?) = x?.let { (it * 10).roundToLong().div(10.0).shown() + " g" } ?: "Unknown"

fun itemCount(count: Int) = if (count == 1) "1 item" else "$count items"

/** An amount as it is shown, with a [note] on what it leaves out. */
data class Stated(val amount: String, val note: String? = null) {
    override fun toString() = if (note == null) amount else "$amount $note"
}

/** The part that is known, and how many foods leave it out. */
fun KnownAmount.text() =
    if (value == null || complete) Stated(grams(value))
    else Stated(grams(amount), "+ " + itemCount(unknown) + " unknown")

/** "26 g protein", "26 g protein + 1 item unknown", or "Protein unknown". */
fun KnownAmount.proteinText(): String =
    when {
        value == null -> "Protein unknown"
        complete -> grams(amount) + " protein"
        else -> grams(amount) + " protein + " + itemCount(unknown) + " unknown"
    }

/** Nutrition as it is shown, one amount for each nutrient. */
data class NutritionText(val kcal: Double, val amounts: Map<Nutrient, Stated>) {
    fun summary(): String {
        fun part(x: Nutrient) = x.title + " " + amounts.getValue(x)
        return kcalText(kcal) + "  ·  " + part(Nutrient.PROTEIN) + "\n" +
            part(Nutrient.CARBS) + "  ·  " + part(Nutrient.FAT) + "\n" + part(Nutrient.FIBER)
    }
}

fun Iterable<Nutrition>.text() =
    NutritionText(sumOf { it.kcal }, Nutrient.entries.associateWith { known(it).text() })

fun Nutrition.text() = listOf(this).text()

/** Averages use only the days that state the whole amount, and say so when that is not every day. */
fun Report.averageText(): NutritionText? =
    average?.let { n ->
        NutritionText(
            n.kcal,
            Nutrient.entries.associateWith { x ->
                val days = completeDays(x).values
                Stated(
                    grams(if (days.isEmpty()) null else days.average()),
                    if (days.size in 1 until includedDays.size) "(${days.size} of ${includedDays.size} days)" else null,
                )
            },
        )
    }

/** The order of every list of nutrients. Fiber comes right after the carbs, which it is a part of. */
private val listedNutrients = listOf(Nutrient.PROTEIN, Nutrient.CARBS, Nutrient.FIBER, Nutrient.FAT)

/** One line of a list, with the amount at the right and its note below. A [part] of the line above is set in. */
@Composable
fun NutrientRow(name: String, amount: Stated, part: Boolean = false, highlight: Boolean = false) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth()
            .semantics(mergeDescendants = true) {}
            .padding(start = if (part) 16.dp else 0.dp, top = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(name, Modifier.weight(1f), fontSize = 15.sp, lineHeight = 20.sp, color = c.onSurfaceVariant)
        Column(horizontalAlignment = Alignment.End) {
            Text(
                amount.amount,
                fontWeight = if (part) FontWeight.Normal else FontWeight.SemiBold,
                fontSize = 15.sp,
                lineHeight = 20.sp,
                color = if (highlight) c.primary else c.onSurface,
            )
            amount.note?.let { Hint(it) }
        }
    }
}

/** All nutrients, one below the other. The [calories] can be left out where they already stand above it. */
@Composable
fun NutrientList(n: NutritionText, modifier: Modifier = Modifier, calories: Boolean = true) {
    val line = MaterialTheme.colorScheme.outlineVariant
    Column(modifier.fillMaxWidth()) {
        if (calories) NutrientRow("Calories", Stated(kcalText(n.kcal)), highlight = true)
        listedNutrients.forEachIndexed { i, x ->
            if (calories || i > 0) HorizontalDivider(color = line)
            val part = x == Nutrient.FIBER
            NutrientRow(if (part) "of which fiber" else x.title, n.amounts.getValue(x), part)
        }
    }
}

@Composable
fun Nutrients(n: NutritionText, title: String = "Nutrition", boxed: Boolean = true) {
    val box =
        if (boxed) Modifier.clip(ControlShape).background(MaterialTheme.colorScheme.background).padding(14.dp)
        else Modifier
    Column(Modifier.fillMaxWidth().semantics { testTag = title }.then(box)) {
        Text(title, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        NutrientList(n)
    }
}

enum class Intake {
    OPEN,
    APPROACHING,
    ABOVE,
    BUILDING,
    REACHED,
}

fun level(value: Double, goal: Double, minimum: Boolean = false): Intake {
    val ratio = value / goal
    return when {
        minimum && ratio >= 1.0 - 1e-9 -> Intake.REACHED
        minimum -> Intake.BUILDING
        ratio > 1.0 + 1e-9 -> Intake.ABOVE
        ratio >= .85 - 1e-9 -> Intake.APPROACHING
        else -> Intake.OPEN
    }
}

@Composable
fun intakeColor(state: Intake, bar: Boolean = false): Color =
    intakeShade(state, MaterialTheme.colorScheme.surface.luminance() < .5, bar)

// Thin progress indicators use vivid orange. Keep the higher-contrast shade for small text.
fun intakeShade(state: Intake, dark: Boolean, bar: Boolean): Color {
    return when (state) {
        Intake.OPEN,
        Intake.REACHED -> if (dark) Color(0xFF48D89B) else Color(0xFF006445)
        Intake.APPROACHING,
        Intake.BUILDING ->
            when {
                dark -> Color(0xFFFFAC50)
                bar -> Color(0xFFEB6000)
                else -> Color(0xFF943D02)
            }
        Intake.ABOVE -> if (dark) Color(0xFFFF6D75) else Color(0xFFAE2439)
    }
}

@Composable
fun IntakeLine(
    value: Double?,
    goal: Double,
    name: String,
    minimum: Boolean = false,
    large: Boolean = false,
    height: Dp = if (large) 9.dp else 6.dp,
) {
    val fraction = ((value ?: 0.0) / goal).toFloat().coerceIn(0f, 1f)
    val fill = smoothProgress(fraction)
    val state = level(value ?: 0.0, goal, minimum)
    val color = intakeColor(state, bar = true)
    val track =
        if (color == Color(0xFFEB6000)) Color(0xFFF4F4F4)
        else MaterialTheme.colorScheme.onSurface.copy(alpha = .105f)
    val description =
        when {
            value == null -> "Unknown"
            value > goal && !minimum -> "Over target"
            minimum && value >= goal -> "Goal reached"
            !minimum && value >= goal * .85 -> "Near target"
            else -> "In progress"
        }
    Box(
        Modifier.fillMaxWidth()
            .height(height)
            .clip(BarShape)
            .background(track)
            .semantics {
                contentDescription = name + " progress"
                stateDescription = description
                progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
            }
    ) {
        if (fill > 0)
            Box(Modifier.fillMaxHeight().fillMaxWidth(fill).clip(BarShape).background(color))
    }
}

/** A nutrient with its goal: the amount at the right of the name, and the bar below both. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Measure(name: String, known: KnownAmount, target: Double, minimum: Boolean) {
    val amount = known.value
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                name,
                Modifier.padding(end = 8.dp),
                fontWeight = FontWeight.Medium,
                fontSize = 14.sp,
                lineHeight = 18.sp,
            )
            Text(
                if (amount == null) "Unknown"
                else
                    grams(amount) +
                        " · " +
                        when {
                            amount < target -> grams(target - amount) + " left"
                            minimum || amount == target -> "Goal met"
                            else -> grams(amount - target) + " over"
                        },
                fontSize = 13.sp,
                lineHeight = 18.sp,
                color = quiet,
            )
        }
        IntakeLine(amount, target, name, minimum)
        if (amount != null && !known.complete)
            Text("+ " + itemCount(known.unknown) + " unknown", fontSize = 13.sp, lineHeight = 17.sp, color = quiet)
    }
}

/** What was eaten on a day beside its [goals]. Those of [today] can still change, and say how. */
@Composable
internal fun Overview(goals: DayGoals, foods: List<Nutrition>, today: Boolean) {
    val n = foods.total()
    val left = goals.kcal - n.kcal
    val state = level(n.kcal, goals.kcal)
    val tint = intakeColor(state)
    Panel {
        // Both names share a line, and so do both amounts.
        Column {
            Liner {
                Box(Modifier.weight(1f)) {
                    Hint(if (left < 0) "Calories over goal" else "Calories remaining")
                }
                Hint(if (today && goals.ledger != null) "Goal now" else "Daily goal")
            }
            Row(Modifier.fillMaxWidth()) {
                Row(Modifier.weight(1f).alignByBaseline()) {
                    Text(
                        whole(abs(left)),
                        Modifier.alignByBaseline(),
                        fontSize = 36.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-1.2).sp,
                        lineHeight = 41.sp,
                    )
                    Text(
                        " kcal",
                        Modifier.alignByBaseline(),
                        fontSize = 15.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    kcalText(goals.kcal),
                    Modifier.alignByBaseline(),
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
        IntakeLine(n.kcal, goals.kcal, "Calories", large = true)
        Liner {
            Text(
                if (abs(left) < 0.000001) "Goal reached" else kcalText(n.kcal) + " eaten",
                Modifier.weight(1f),
                color = if (n.kcal > 0) tint else MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
            )
            Hint("${(n.kcal / goals.kcal * 100).roundToInt()}%")
        }
        goals.why(today)?.let { Hint(it) }
        HorizontalDivider(
            Modifier.padding(vertical = 3.dp),
            color = MaterialTheme.colorScheme.outlineVariant,
        )
        Measure("Protein", foods.known(Nutrient.PROTEIN), goals.protein, true)
        Measure("Carbs", foods.known(Nutrient.CARBS), goals.carbs, false)
        Measure("Fat", foods.known(Nutrient.FAT), goals.fat, false)
        Measure("Fiber", foods.known(Nutrient.FIBER), goals.fiber, true)
    }
}
