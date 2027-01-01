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

/** Buttons, fields, chips, and pictures: 3 dp, or what Settings says. */
val ControlShape
    get() = corners.control

/** Cards and dialogs: 6 dp, or what Settings says. */
val CardShape
    get() = corners.card

/** A card that rises from the bottom of the screen. */
val BottomSheetShape
    get() = corners.sheet

/** The main plus button stays this round, whatever Settings says. */
val PlusShape = RoundedCornerShape(12.dp)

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
            fontSize = TextSize.NORMAL,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            value,
            fontWeight = FontWeight.SemiBold,
            fontSize = TextSize.NORMAL,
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
data class NutritionText(
    val kcal: Double,
    val amounts: Map<Nutrient, Stated>,
    val more: List<MoreLine> = emptyList(),
    val moreNote: String? = null,
) {
    /** One line for each, for places that can only show plain text. */
    fun summary(): String =
        kcalText(kcal) + listedNutrients.joinToString("") { "\n" + it.title + " " + amounts.getValue(it) }
}

fun Iterable<Nutrition>.text(): NutritionText {
    val (more, note) = toList().moreText()
    return NutritionText(sumOf { it.kcal }, Nutrient.entries.associateWith { known(it).text() }, more, note)
}

fun Nutrition.text() = listOf(this).text()

/** The order of every list of nutrients. Fiber comes right after the carbs, which it is a part of. */
internal val listedNutrients = listOf(Nutrient.PROTEIN, Nutrient.CARBS, Nutrient.FIBER, Nutrient.FAT)

/** How a list names a nutrient, or the calories when it is null. */
internal val Nutrient?.listName: String
    get() = if (this == null) "Calories" else if (this == Nutrient.FIBER) "of which fiber" else title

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
        Text(name, Modifier.weight(1f), fontSize = TextSize.NORMAL, lineHeight = TextSize.NORMAL_LINE, color = c.onSurfaceVariant)
        Column(horizontalAlignment = Alignment.End) {
            Text(
                amount.amount,
                fontWeight = if (part) FontWeight.Normal else FontWeight.SemiBold,
                fontSize = TextSize.NORMAL,
                lineHeight = TextSize.NORMAL_LINE,
                color = if (highlight) c.primary else c.onSurface,
            )
            amount.note?.let { Hint(it) }
        }
    }
}

/** All nutrients, one below the other, and the additional ones of a label behind a line that opens them. The [calories] can be left out where they already stand above it. */
@Composable
fun NutrientList(n: NutritionText, modifier: Modifier = Modifier, calories: Boolean = true) {
    Column(modifier.fillMaxWidth()) {
        if (calories) NutrientRow(null.listName, Stated(kcalText(n.kcal)), highlight = true)
        listedNutrients.forEachIndexed { i, x ->
            if (calories || i > 0) InnerLine()
            NutrientRow(x.listName, n.amounts.getValue(x), part = x == Nutrient.FIBER)
        }
        MoreList(n)
    }
}

@Composable
fun Nutrients(n: NutritionText, title: String = "Nutrition", boxed: Boolean = true) {
    val box =
        if (boxed) Modifier.clip(ControlShape).background(MaterialTheme.colorScheme.background).padding(14.dp)
        else Modifier
    Column(Modifier.fillMaxWidth().semantics { testTag = title }.then(box)) {
        Text(title, fontWeight = FontWeight.Bold, fontSize = TextSize.NORMAL)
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

/** How a [value] stands to its [goal]. A day that is [finished] below its limit kept to it, however close it came. */
fun level(value: Double, goal: Double, minimum: Boolean = false, finished: Boolean = false): Intake {
    val ratio = value / goal
    return when {
        minimum && ratio >= 1.0 - 1e-9 -> Intake.REACHED
        minimum -> Intake.BUILDING
        ratio > 1.0 + 1e-9 -> Intake.ABOVE
        !finished && ratio >= .85 - 1e-9 -> Intake.APPROACHING
        else -> Intake.OPEN
    }
}

/** The orange of a thin bar on a light theme. */
internal val BarOrange = Color(0xFFEB6000)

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
                bar -> BarOrange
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
    finished: Boolean = false,
) {
    val fraction = ((value ?: 0.0) / goal).toFloat().coerceIn(0f, 1f)
    val fill = smoothProgress(name, fraction)
    val state = level(value ?: 0.0, goal, minimum, finished)
    val color = fadingColor(intakeColor(state, bar = true))
    val track = MaterialTheme.colorScheme.track
    val description =
        when {
            value == null -> "Unknown"
            value > goal && !minimum -> "Over target"
            minimum && value >= goal -> "Goal reached"
            !minimum && finished -> "Within target"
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
    finished: Boolean = false,
) {
    val amount = known.value
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(name, fontWeight = FontWeight.Medium, fontSize = TextSize.SMALL, lineHeight = TextSize.SMALL_LINE)
        IntakeLine(amount, target, name, minimum, finished = finished)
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
            fontSize = TextSize.SMALL,
            lineHeight = TextSize.SMALL_LINE,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (amount != null && !known.complete)
            Text(
                "+ " + itemCount(known.unknown) + " unknown",
                fontSize = TextSize.SMALL,
                lineHeight = TextSize.SMALL_LINE,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
    }
}

/**
 * What was eaten on a day beside its goals. A tap on the daily goal opens and closes [sum], which says how it comes
 * about. Without [toggle] there is nothing to say. On a [finished] day nothing is close to its goal any more.
 */
@Composable
fun Overview(
    d: Diary,
    foods: List<Nutrition>,
    open: Boolean = false,
    toggle: (() -> Unit)? = null,
    finished: Boolean = false,
    sum: @Composable () -> Unit = {},
) {
    val n = foods.total()
    val left = d.goal - n.kcal
    val state = level(n.kcal, d.goal, finished = finished)
    val tint = fadingColor(intakeColor(state))
    Panel {
        Box {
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
                        Counting(left) {
                            Text(
                                whole(abs(it)),
                                Modifier.alignByBaseline(),
                                fontSize = TextSize.HUGE,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-1.2).sp,
                                lineHeight = TextSize.HUGE_LINE,
                            )
                        }
                        Text(
                            " kcal",
                            Modifier.alignByBaseline(),
                            fontSize = TextSize.NORMAL,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Counting(d.goal) {
                        Text(
                            kcalText(it),
                            Modifier.alignByBaseline(),
                            fontSize = TextSize.NORMAL,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
            // The goal and its name are one place to tap, over both lines. Nothing on the card points to it.
            if (toggle != null)
                Row(Modifier.matchParentSize(), horizontalArrangement = Arrangement.End) {
                    Box(
                        Modifier.fillMaxWidth(.45f)
                            .fillMaxHeight()
                            .clickable(null, null, role = Role.Button, onClick = toggle)
                            .semantics {
                                contentDescription = "How the daily goal adds up"
                                stateDescription = if (open) "Open" else "Closed"
                            }
                    )
                }
        }
        IntakeLine(n.kcal, d.goal, "Calories", large = true, finished = finished)
        Column {
            Liner {
                Text(
                    if (abs(left) < 0.000001) "Goal reached" else kcalText(n.kcal) + " eaten",
                    Modifier.weight(1f),
                    color = if (n.kcal > 0) tint else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = TextSize.SMALL,
                    fontWeight = FontWeight.Medium,
                )
                Counting(n.kcal / d.goal * 100) { Hint("${it.roundToInt()}%") }
            }
            Fold(open && toggle != null) {
                Spacer(Modifier.height(9.dp))
                sum()
            }
        }
        Box(Modifier.padding(vertical = 3.dp)) { InnerLine() }
        Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            Measure("Protein", foods.known(Nutrient.PROTEIN), d.protein, true, Modifier.weight(1f), finished)
            Measure("Carbs", foods.known(Nutrient.CARBS), d.carbTarget, false, Modifier.weight(1f), finished)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            Measure("Fat", foods.known(Nutrient.FAT), d.fatTarget, false, Modifier.weight(1f), finished)
            Measure("Fiber", foods.known(Nutrient.FIBER), d.fiberTarget, true, Modifier.weight(1f), finished)
        }
    }
}
