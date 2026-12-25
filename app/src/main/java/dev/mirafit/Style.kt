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

/** The part that is known, and how many foods leave it out. */
fun KnownAmount.text(): String =
    if (value == null || complete) grams(value) else grams(amount) + " + " + itemCount(unknown) + " unknown"

/** "26 g protein", "26 g protein + 1 item unknown", or "Protein unknown". */
fun KnownAmount.proteinText(): String =
    when {
        value == null -> "Protein unknown"
        complete -> grams(amount) + " protein"
        else -> grams(amount) + " protein + " + itemCount(unknown) + " unknown"
    }

/** Nutrition as it is shown, one text for each nutrient. */
data class NutritionText(val kcal: Double, val amounts: Map<Nutrient, String>) {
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
                if (days.isEmpty()) "Unknown"
                else grams(days.average()) +
                    if (days.size < includedDays.size) " (${days.size} of ${includedDays.size} days)" else ""
            },
        )
    }

@Composable
fun Nutrients(n: NutritionText, title: String = "Nutrition", boxed: Boolean = true) {
    val box =
        if (boxed) Modifier.clip(ControlShape).background(MaterialTheme.colorScheme.background).padding(14.dp)
        else Modifier
    Column(
        Modifier.fillMaxWidth().semantics { testTag = title }.then(box),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Text(title, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        NameAndValue("Calories", kcalText(n.kcal), true)
        n.amounts.forEach { (nutrient, amount) -> NameAndValue(nutrient.title, amount) }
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
            .height(if (large) 9.dp else 6.dp)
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

@Composable
fun Measure(
    name: String,
    known: KnownAmount,
    target: Double,
    minimum: Boolean,
    modifier: Modifier,
) {
    val amount = known.value
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(name, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 18.sp)
        IntakeLine(amount, target, name, minimum)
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
            lineHeight = 17.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (amount != null && !known.complete)
            Text(
                "+ " + itemCount(known.unknown) + " unknown",
                fontSize = 13.sp,
                lineHeight = 17.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
    }
}

@Composable
fun Overview(d: Diary, foods: List<Nutrition>) {
    val n = foods.total()
    val left = d.goal - n.kcal
    val state = level(n.kcal, d.goal)
    val tint = intakeColor(state)
    Panel {
        // Both names share a line, and so do both amounts.
        Column {
            Liner {
                Box(Modifier.weight(1f)) {
                    Hint(if (left < 0) "Calories over goal" else "Calories remaining")
                }
                Hint("Daily goal")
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
                    kcalText(d.goal),
                    Modifier.alignByBaseline(),
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
        IntakeLine(n.kcal, d.goal, "Calories", large = true)
        Liner {
            Text(
                if (abs(left) < 0.000001) "Goal reached" else kcalText(n.kcal) + " eaten",
                Modifier.weight(1f),
                color = if (n.kcal > 0) tint else MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
            )
            Hint("${(n.kcal/d.goal*100).roundToInt()}%")
        }
        HorizontalDivider(
            Modifier.padding(vertical = 3.dp),
            color = MaterialTheme.colorScheme.outlineVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            Measure("Protein", foods.known(Nutrient.PROTEIN), d.protein, true, Modifier.weight(1f))
            Measure("Carbs", foods.known(Nutrient.CARBS), d.carbTarget, false, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            Measure("Fat", foods.known(Nutrient.FAT), d.fatTarget, false, Modifier.weight(1f))
            Measure("Fiber", foods.known(Nutrient.FIBER), d.fiberTarget, true, Modifier.weight(1f))
        }
    }
}
