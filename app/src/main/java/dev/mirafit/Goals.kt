package dev.mirafit

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import kotlin.math.abs
import kotlin.math.roundToInt

/** A typed goal the way it is saved, or null when it can't be one. */
internal fun targetText(typed: String): String? = typed.toDoubleOrNull()?.f()?.takeIf { it.toDouble().positive() }

/** The calories in the goals for protein, carbs and fat, in that order. */
internal fun Diary.macroCalories(): List<Double> = listOf(protein * 4, carbTarget * 4, fatTarget * 9)

/** Says whether the goals for protein, carbs and fat fit the calorie goal. Less than 2% apart is close enough. */
internal fun Diary.macroText(): String {
    val sum = macroCalories().sum()
    val over = sum - goal
    return "Protein, carbs and fat add up to " + kcalText(sum) +
        if (abs(over) <= goal * .02) "."
        else ", " + whole(abs(over)) + (if (over > 0) " over" else " under") + " your calorie goal."
}

/** The page behind Goals in Settings. */
@Composable
internal fun GoalsPage(d: Diary, change: ((Diary) -> Diary) -> Unit) {
    val primary = MaterialTheme.colorScheme.primary
    val shades = listOf(primary, primary.copy(alpha = .62f), primary.copy(alpha = .36f))
    val macros = d.macroCalories()
    @Composable
    fun Goal(label: String, saved: Double, unit: String, large: Boolean = false, last: Boolean = false, set: Diary.(Double) -> Diary) {
        // The box grows with large text, so four digits always fit, and leaves room for the words before it.
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        SavedInput(
            label,
            saved.f(),
            ::targetText,
            num = true,
            m = Modifier.width((if (large) 128.dp else 84.dp) * scale.coerceAtMost(1.25f)),
            look = FieldLook.COMPACT,
            textStyle =
                TextStyle(
                    fontSize = if (large) 26.sp else 16.sp,
                    lineHeight = if (large) 32.sp else 21.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.End,
                ),
            enter = if (last) Enter.CLOSE else Enter.NEXT,
        ) { typed ->
            change { it.set(typed.toDouble()) }
        }
        Box(Modifier.width((if (large) 40.dp else 20.dp) * scale), contentAlignment = Alignment.CenterEnd) { Hint(unit) }
    }
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { Subheading("Calories") }
            Goal("Calories", d.goal, "kcal", large = true) { copy(goal = it) }
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 3.dp).height(8.dp).clip(BarShape),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            macros.forEachIndexed { i, kcal ->
                Box(Modifier.weight((kcal / macros.sum()).toFloat().coerceAtLeast(.01f)).fillMaxHeight().background(shades[i]))
            }
        }
        Hint(d.macroText())
    }
    ListCard {
        @Composable
        fun Amount(name: String, shade: Int?, field: @Composable () -> Unit) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(9.dp).background(shade?.let { shades[it] } ?: Color.Transparent, BarShape))
                Spacer(Modifier.width(11.dp))
                Column(Modifier.weight(1f)) {
                    Text(name, fontSize = 16.sp, lineHeight = 21.sp)
                    if (shade != null) Hint("${(macros[shade] / macros.sum() * 100).roundToInt()}% of calories")
                }
                field()
            }
        }
        add { Amount("Protein", 0) { Goal("Protein (g)", d.protein, "g") { copy(protein = it) } } }
        add { Amount("Carbs", 1) { Goal("Carbs (g)", d.carbTarget, "g") { copy(carbohydrateGoal = it) } } }
        add { Amount("Fat", 2) { Goal("Fat (g)", d.fatTarget, "g") { copy(fatGoal = it) } } }
        add { Amount("Fiber", null) { Goal("Fiber (g)", d.fiberTarget, "g", last = true) { copy(fiberGoal = it) } } }
    }
    Panel {
        Subheading("What the colors mean")
        Hint("Calories, carbs and fat")
        Samples(
            Triple("Below 85%", .55f, Intake.OPEN),
            Triple("From 85%", .9f, Intake.APPROACHING),
            Triple("Over goal", 1f, Intake.ABOVE),
        )
        Spacer(Modifier.height(2.dp))
        Hint("Protein and fiber")
        Samples(Triple("Still to go", .55f, Intake.BUILDING), Triple("Goal met", 1f, Intake.REACHED), null)
    }
}

/** Bars as in the Diary, each with what its color says. */
@Composable
private fun Samples(vararg samples: Triple<String, Float, Intake>?) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        samples.forEach { sample ->
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                val (text, filled, state) = sample ?: return@Column
                Box(
                    Modifier.fillMaxWidth()
                        .height(6.dp)
                        .clip(BarShape)
                        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = .105f))
                        .clearAndSetSemantics {}
                ) {
                    Box(
                        Modifier.fillMaxHeight().fillMaxWidth(filled).clip(BarShape)
                            .background(intakeColor(state, bar = true))
                    )
                }
                Text(text, fontSize = 13.sp, lineHeight = 17.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
