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

val preferences = listOf("Light", "Dark", "System")

val ControlShape = RoundedCornerShape(8.dp)

@Composable
fun NameAndValue(name: String, value: String, highlight: Boolean = false) {
    Liner {
        Text(
            name,
            Modifier.weight(1f),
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

fun grams(x: Double?) = x?.let { (it * 10).roundToLong().div(10.0).f() + " g" } ?: "Unknown"

@Composable
fun Nutrients(n: Nutrition, title: String = "Nutrition") {
    Column(
        Modifier.fillMaxWidth()
            .semantics { testTag = title }
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.background)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Text(title, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        NameAndValue("Calories", n.kcal.roundToInt().toString() + " kcal", true)
        NameAndValue("Protein", grams(n.knownProtein))
        NameAndValue("Carbohydrates", grams(n.knownCarbs))
        NameAndValue("Fat", grams(n.knownFat))
        NameAndValue("Fiber", grams(n.fiber))
    }
}

enum class Intake {
    OPEN,
    APPROACHING,
    ABOVE,
    BUILDING,
    REACHED,
}

// Limits stay green up to the target, so being on track never looks like a warning.
// Up to 10% over is orange; beyond that is red.
fun level(value: Double, goal: Double, minimum: Boolean = false): Intake {
    val ratio = value / goal
    return when {
        minimum && ratio >= 1.0 - 1e-9 -> Intake.REACHED
        minimum -> Intake.BUILDING
        ratio > 1.1 + 1e-9 -> Intake.ABOVE
        ratio > 1.0 + 1e-9 -> Intake.APPROACHING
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
            value == null -> "Missing data"
            minimum && value >= goal -> "Goal reached"
            state == Intake.ABOVE -> "Over target"
            state == Intake.APPROACHING -> "Slightly over target"
            else -> "In progress"
        }
    Box(
        Modifier.fillMaxWidth()
            .height(if (large) 9.dp else 6.dp)
            .clip(CircleShape)
            .background(track)
            .semantics {
                contentDescription = name + " progress"
                stateDescription = description
                progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
            }
    ) {
        if (fill > 0)
            Box(Modifier.fillMaxHeight().fillMaxWidth(fill).clip(CircleShape).background(color))
    }
}

// Sum of the known values, and how many items had no value. A single quick add or
// a food without fiber data no longer hides the rest of the day.
data class Partial(val known: Double?, val unknown: Int)

fun List<Nutrition>.partial(pick: (Nutrition) -> Double?): Partial {
    if (isEmpty()) return Partial(0.0, 0)
    val values = map(pick)
    val unknown = values.count { it == null }
    return Partial(if (unknown == size) null else values.filterNotNull().sum(), unknown)
}

@Composable
fun Measure(
    name: String,
    amount: Double?,
    target: Double,
    minimum: Boolean,
    modifier: Modifier,
    unknown: Int = 0,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(name, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 18.sp)
        IntakeLine(amount, target, name, minimum)
        Text(
            if (amount == null) "Missing data"
            else
                // Non-breaking spaces keep each number with its unit when the line wraps.
                (grams(amount) +
                        " · " +
                        when {
                            amount < target -> grams(target - amount) + " left"
                            minimum || amount == target -> "Goal met"
                            else -> grams(amount - target) + " over"
                        })
                    .replace(" g", "\u00A0g") + if (unknown > 0) "\n+ $unknown unknown" else "",
            fontSize = 13.sp,
            lineHeight = 17.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun Overview(d: Diary, n: Nutrition, items: List<Nutrition> = listOf(n)) {
    val protein = items.partial { it.knownProtein }
    val carbs = items.partial { it.knownCarbs }
    val fat = items.partial { it.knownFat }
    val fiber = items.partial { it.fiber }
    val left = d.goal - n.kcal
    val state = level(n.kcal, d.goal)
    val tint = intakeColor(state)
    Panel {
        Liner {
            Column(Modifier.weight(1f)) {
                Hint(if (left < 0) "Calories over goal" else "Calories remaining")
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        abs(left).roundToInt().toString(),
                        fontSize = 36.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-1.2).sp,
                        lineHeight = 41.sp,
                    )
                    Text(
                        " kcal",
                        Modifier.padding(bottom = 3.dp),
                        fontSize = 15.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Hint("Daily goal")
                Text(
                    d.goal.f() + " kcal",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    lineHeight = 30.sp,
                )
            }
        }
        IntakeLine(n.kcal, d.goal, "Calories", large = true)
        Liner {
            Text(
                when {
                    abs(left) < 0.000001 -> "Goal reached"
                    left < 0 -> n.kcal.roundToInt().toString() + " kcal eaten"
                    else -> n.kcal.roundToInt().toString() + " kcal eaten"
                },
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
            Measure("Protein", protein.known, d.protein, true, Modifier.weight(1f), protein.unknown)
            Measure(
                "Carbohydrates",
                carbs.known,
                d.carbTarget,
                false,
                Modifier.weight(1f),
                carbs.unknown,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            Measure("Fat", fat.known, d.fatTarget, false, Modifier.weight(1f), fat.unknown)
            Measure("Fiber", fiber.known, d.fiberTarget, true, Modifier.weight(1f), fiber.unknown)
        }
    }
}
