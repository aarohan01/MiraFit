package dev.mirafit

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt

private const val DAYS_SHOWN = 7
private const val FOODS_SHOWN = 5

/** How much of a day's bar is left of the goal, when no day is far over it. */
private const val GOAL_PLACE = .85

/** The goals of one day. Calories go by null, like everywhere in Reports. */
internal class DayGoals(private val kcal: Double, private val nutrients: Map<Nutrient, Double>) {
    operator fun get(nutrient: Nutrient?): Double = if (nutrient == null) kcal else nutrients.getValue(nutrient)

    /** How an amount compares with its goal. It takes the colors of the Diary. */
    fun level(amount: Double, nutrient: Nutrient?): Intake = level(amount, get(nutrient), nutrient.isMinimum)
}

/** More protein and fiber than the goal is fine. The other goals are not to be passed. */
private val Nutrient?.isMinimum
    get() = this == Nutrient.PROTEIN || this == Nutrient.FIBER

/** The goals of [day]. Reports ask for them here and nowhere else, so that they can differ from day to day. */
@Suppress("UNUSED_PARAMETER")
internal fun Diary.goalsOn(day: LocalDate): DayGoals =
    DayGoals(
        goal,
        mapOf(
            Nutrient.PROTEIN to protein,
            Nutrient.CARBS to carbTarget,
            Nutrient.FAT to fatTarget,
            Nutrient.FIBER to fiberTarget,
        ),
    )

private fun amountText(amount: Double?, nutrient: Nutrient?) =
    if (nutrient == null) amount?.let(::kcalText) ?: "Unknown" else grams(amount)

/** The days that averages use, or all days with food while none of them is finished. */
private val Report.countedDays: List<String>
    get() = includedDays.ifEmpty { days.keys.toList() }

/** One line of the average day. A [part] belongs to the line above it. */
internal data class AverageRow(
    val name: String,
    val amount: String,
    val goal: String,
    val change: String?,
    val part: Boolean = false,
)

/** The average of every nutrient next to its goal and next to the period [before]. Without a finished day there is none. */
internal fun averageRows(report: Report, before: Report?): List<AverageRow> {
    if (report.includedDays.isEmpty()) return emptyList()
    fun days(from: Report, nutrient: Nutrient?): Map<String, Double> =
        nutrient?.let(from::completeDays) ?: from.includedDays.associateWith { from.days.getValue(it).kcal }
    return (listOf(null) + listedNutrients).map { nutrient ->
        val days = days(report, nutrient)
        val average = if (days.isEmpty()) null else days.values.average()
        val earlier = before?.let { days(it, nutrient).values }
        // The same rule as in the graphs: a few days can't stand for a whole period.
        val difference =
            if (average == null || earlier == null || days.size < 2 || earlier.size < 2 || earlier.size * 2 < days.size) null
            else average - earlier.average()
        val size = difference?.let { if (nutrient == null) whole(abs(it)) else grams(abs(it)) }
        val goal = report.includedDays.map { report.d.goalsOn(LocalDate.parse(it))[nutrient] }.average()
        AverageRow(
            nutrient.listName,
            amountText(average, nutrient),
            "Goal " + amountText(goal, nutrient) +
                if (days.size in 1 until report.includedDays.size) " · ${days.size} of ${report.includedDays.size} days" else "",
            when {
                size == null -> null
                size == "0" || size == "0 g" -> "No change"
                else -> size + if (difference > 0) " more" else " less"
            },
            part = nutrient == Nutrient.FIBER,
        )
    }
}

/** A meal or a [food] with its average on the days that count. [n] holds what was logged of it, spread over those days. */
internal data class Source(
    val name: String,
    val food: Food?,
    val n: List<Nutrition>,
    val amount: Double?,
    val share: Double = 0.0,
)

/** What brings the calories or a [nutrient], the most first. What doesn't state the nutrient comes last. */
internal fun Report.sources(nutrient: Nutrient?, foods: Boolean): List<Source> {
    val counted = countedDays.toSet()
    fun source(name: String, food: Food?, entries: List<Entry>): Source {
        val n = entries.map { it.n * (1.0 / counted.size) }
        return Source(name, food, n, if (nutrient == null) n.sumOf { it.kcal } else n.known(nutrient).value)
    }
    val eaten = entries.filter { it.date in counted }
    val sources =
        if (foods)
            // The versions of an edited food are one food. So are quick entries with the same name.
            eaten
                .groupBy { e -> d.food(e.portion.food).let { if (it.note == "Quick add") it.name to true else (d.latest(it.key) ?: it).key to false } }
                .map { (key, entries) ->
                    val food = if (key.second) d.food(entries.last().portion.food) else d.food(key.first)
                    source(food.name, food, entries)
                }
        else eaten.groupBy { it.category }.map { (category, entries) -> source(d.categories[category], null, entries) }
    val total = sources.sumOf { it.amount ?: 0.0 }
    return sources
        .map { it.copy(share = if (total > 0) (it.amount ?: 0.0) / total else 0.0) }
        .sortedWith(compareBy<Source> { it.amount == null }.thenByDescending { it.amount })
}

/** How a day went against its calorie goal. */
internal fun dayText(kcal: Double, goals: DayGoals, today: Boolean, counts: Boolean): String {
    val over = kcal - goals[null]
    return when {
        today -> "So far"
        !counts -> "Not counted"
        abs(over) < .5 -> "On your goal"
        over > 0 -> kcalText(over) + " over"
        else -> kcalText(-over) + " under"
    }
}

/** Which sources the report shows, and by which nutrient. It stays while periods and pages change. */
@Stable
internal class SourceChoice {
    var foods by mutableStateOf(false)
    var nutrient by mutableStateOf<Nutrient?>(null)
}

/** What stands above the graphs of Nutrition: the average day, what it came from, and the days one by one. */
@Composable
internal fun NutritionCards(
    report: Report,
    before: Report?,
    burned: Map<LocalDate, Double>,
    choice: SourceChoice,
    save: (Diary) -> Unit,
    openDay: (LocalDate) -> Unit,
) {
    AverageCard(report, before)
    if (report.entries.isEmpty()) return
    SourcesCard(report, choice)
    if (report.start != report.end) DaysCard(report, burned, save, openDay)
    else if (report.start < report.today) Panel { CountSwitch(report, report.start, save) }
}

/** A name with its [below] on the left, and an amount with its [change] on the right. */
@Composable
private fun AverageLine(row: AverageRow) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth()
            .semantics(mergeDescendants = true) {}
            .padding(start = if (row.part) 16.dp else 0.dp, top = 7.dp, bottom = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(row.name, fontSize = 15.sp, lineHeight = 20.sp)
            Text(row.goal, fontSize = 13.sp, lineHeight = 17.sp, color = c.onSurfaceVariant)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                row.amount,
                fontWeight = if (row.part) FontWeight.Normal else FontWeight.SemiBold,
                fontSize = 15.sp,
                lineHeight = 20.sp,
            )
            row.change?.let { Text(it, fontSize = 13.sp, lineHeight = 17.sp, color = c.onSurfaceVariant) }
        }
    }
}

@Composable
private fun AverageCard(report: Report, before: Report?) {
    val day = report.start.takeIf { it == report.end }
    // A single day is no average. It shows what was eaten, also while it is not over.
    val rows =
        remember(report, before) {
            if (day == null) averageRows(report, before)
            else {
                val goals = report.d.goalsOn(day)
                val n = report.entries.map { it.n }
                (listOf(null) + listedNutrients).map { x ->
                    val known = x?.let { n.known(it) }
                    AverageRow(
                        x.listName,
                        amountText(if (known == null) n.sumOf { it.kcal } else known.value, x),
                        "Goal " + amountText(goals[x], x),
                        known?.text()?.note,
                        part = x == Nutrient.FIBER,
                    )
                }
            }
        }
    Panel(Modifier.semantics { testTag = "Daily average" }) {
        Column {
            Heading(if (day == null) "Daily average" else "Nutrients")
            when {
                day == report.today -> Hint("So far today")
                day != null -> {}
                report.includedDays.isEmpty() -> Hint("Past days with food count here. Today counts once it is over.")
                else ->
                    Hint(
                        (if (report.includedDays.size == 1) "1 full day" else "${report.includedDays.size} full days") +
                            if (rows.any { it.change != null }) ", next to the period before" else ""
                    )
            }
        }
        if (if (day == null) report.includedDays.isEmpty() else report.entries.isEmpty()) {
            if (day != null) Hint("No food on this day.")
            return@Panel
        }
        Column {
            rows.forEachIndexed { i, row ->
                if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                AverageLine(row)
            }
        }
    }
}

/** A row that opens what is behind it: a [name] with its amount, and a bar below both. */
@Composable
private fun OpeningRow(
    name: @Composable RowScope.() -> Unit,
    amount: String,
    label: String,
    open: Boolean,
    toggle: () -> Unit,
    quiet: Boolean = false,
    share: String? = null,
    bar: @Composable () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth()
            .clickable(role = Role.Button, onClickLabel = if (open) "Close $label" else "Open $label", onClick = toggle)
            .padding(vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Liner {
            name()
            Text(
                amount,
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp,
                color = if (quiet) c.onSurfaceVariant else c.onSurface,
            )
            // The shares line up below each other, whatever their length.
            if (share != null)
                Text(
                    share,
                    Modifier.width(40.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)),
                    color = c.onSurfaceVariant,
                    fontSize = 14.sp,
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    softWrap = false,
                )
            Icon(
                if (open) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                null,
                Modifier.size(20.dp).overhang(Edge.END, 4.dp),
                tint = c.onSurfaceVariant,
            )
        }
        bar()
    }
}

/** A bar of [part] of the width. A small line marks the [goal] on it. */
@Composable
private fun ShareBar(part: Double, color: Color, goal: Double? = null) {
    val c = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth().height(if (goal == null) 6.dp else 12.dp), contentAlignment = Alignment.CenterStart) {
        Box(Modifier.fillMaxWidth().height(6.dp).clip(BarShape).background(c.onSurface.copy(alpha = .105f)))
        if (part > 0)
            Box(Modifier.fillMaxWidth(part.toFloat().coerceIn(.01f, 1f)).height(6.dp).clip(BarShape).background(color))
        if (goal != null)
            Row(Modifier.fillMaxSize()) {
                Spacer(Modifier.weight(goal.toFloat().coerceIn(.01f, .99f)))
                Box(Modifier.width(2.dp).fillMaxHeight().background(c.onSurfaceVariant))
                Spacer(Modifier.weight(1 - goal.toFloat().coerceIn(.01f, .99f)))
            }
    }
}

@Composable
private fun SourcesCard(report: Report, choice: SourceChoice) {
    val nutrient = choice.nutrient
    val sources = remember(report, nutrient, choice.foods) { report.sources(nutrient, choice.foods) }
    var open by remember(report.start, report.end, choice.foods) { mutableStateOf<String?>(null) }
    var all by remember(report.start, report.end, choice.foods) { mutableStateOf(false) }
    val most = sources.maxOfOrNull { it.amount ?: 0.0 } ?: 0.0
    Panel(Modifier.semantics { testTag = "Sources" }) {
        val title = if (choice.foods) "By food" else "By meal"
        val tabs = @Composable { Chips(listOf("Meals", "Foods"), if (choice.foods) 1 else 0, flat = true) { choice.foods = it == 1 } }
        if (LocalDensity.current.fontScale > 1.2f) {
            Heading(title)
            tabs()
        } else
            Liner {
                Box(Modifier.weight(1f)) { Heading(title) }
                Box(Modifier.width(150.dp)) { tabs() }
            }
        val nutrients = listOf(null) + Nutrient.entries
        Chips(nutrients.map { it?.title ?: "Calories" }, nutrients.indexOf(nutrient)) { choice.nutrient = nutrients[it] }
        if (report.countedDays.size > 1) Hint("A day on average")
        Column {
            (if (all || !choice.foods) sources else sources.take(FOODS_SHOWN)).forEachIndexed { i, source ->
                if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                val id = source.food?.key ?: source.name
                key(id) {
                    OpeningRow(
                        name = {
                            if (source.food != null) FoodName(source.food, Modifier.weight(1f))
                            else Text(source.name, Modifier.weight(1f), fontSize = 15.sp, lineHeight = 20.sp)
                        },
                        amount = amountText(source.amount, nutrient),
                        label = source.name,
                        open = open == id,
                        toggle = { open = if (open == id) null else id },
                        share = if (source.amount == null) "" else (source.share * 100).roundToInt().toString() + "%",
                    ) {
                        ShareBar(if (most > 0) (source.amount ?: 0.0) / most else 0.0, intakeColor(Intake.OPEN, bar = true))
                    }
                    if (open == id) NutrientList(source.n.text(), Modifier.padding(bottom = 6.dp))
                }
            }
        }
        if (choice.foods && sources.size > FOODS_SHOWN)
            TextAction({ all = !all }) { Text(if (all) "Show fewer foods" else "Show all ${sources.size} foods") }
    }
}

/** Lets a past day with food count in the averages, or leaves it out. */
@Composable
private fun CountSwitch(report: Report, day: LocalDate, save: (Diary) -> Unit) {
    val counts = day.toString() in report.includedDays
    Row(
        Modifier.fillMaxWidth()
            .toggleable(counts, role = Role.Switch) { save(report.d.includeDayInReports(day.toString(), it)) }
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Count in averages", Modifier.weight(1f), fontSize = 15.sp, lineHeight = 20.sp)
        Switch(counts, null)
    }
}

@Composable
private fun DaysCard(report: Report, burned: Map<LocalDate, Double>, save: (Diary) -> Unit, openDay: (LocalDate) -> Unit) {
    val d = report.d
    val days = remember(report) { report.days.keys.sortedDescending().map(LocalDate::parse) }
    var open by remember(report.start, report.end) { mutableStateOf<LocalDate?>(null) }
    var all by remember(report.start, report.end) { mutableStateOf(false) }
    // One scale for all days, so their bars can be compared.
    val scale =
        remember(report) {
            days.maxOf { maxOf(d.goalsOn(it)[null] / GOAL_PLACE, report.days.getValue(it.toString()).kcal) }
        }
    val goals = remember(report) { days.map { d.goalsOn(it)[null] }.distinct() }
    Panel(Modifier.semantics { testTag = "Days" }) {
        Liner {
            Box(Modifier.weight(1f)) { Heading("Days") }
            Hint("Line = goal" + if (goals.size == 1) ", " + kcalText(goals.single()) else "")
        }
        Column {
            (if (all) days else days.take(DAYS_SHOWN)).forEachIndexed { i, day ->
                if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                key(day) {
                    val n = report.days.getValue(day.toString())
                    val goal = d.goalsOn(day)
                    val today = day == report.today
                    val counts = day.toString() in report.includedDays
                    val foods = remember(report, day) { report.entries.filter { it.date == day.toString() }.map { it.n } }
                    val name = if (today) "Today" else day.named(report.today)
                    OpeningRow(
                        name = { Text(name, Modifier.weight(1f), fontSize = 15.sp, lineHeight = 20.sp) },
                        amount = kcalText(n.kcal),
                        label = name,
                        open = open == day,
                        toggle = { open = if (open == day) null else day },
                        quiet = !counts && !today,
                    ) {
                        ShareBar(n.kcal / scale, intakeColor(goal.level(n.kcal, null), bar = true), goal[null] / scale)
                        Hint(dayText(n.kcal, goal, today, counts) + " · " + foods.known(Nutrient.PROTEIN).proteinText())
                    }
                    if (open == day)
                        Column(Modifier.padding(bottom = 6.dp)) {
                            val line = MaterialTheme.colorScheme.outlineVariant
                            NutrientList(foods.text(), calories = false)
                            burned[day]?.let { burn ->
                                HorizontalDivider(color = line)
                                NutrientRow(if (today) "Burned so far" else "Burned", Stated(kcalText(burn)))
                                if (!today) {
                                    HorizontalDivider(color = line)
                                    val left = burn - n.kcal
                                    NutrientRow(if (left >= 0) "Deficit" else "Surplus", Stated(kcalText(abs(left))))
                                }
                            }
                            if (!today) {
                                HorizontalDivider(color = line)
                                CountSwitch(report, day, save)
                            }
                            TextAction({ openDay(day) }) { Text("Open in Diary") }
                        }
                }
            }
        }
        if (days.size > DAYS_SHOWN)
            TextAction({ all = !all }) { Text(if (all) "Show fewer days" else "Show all ${days.size} days") }
    }
}
