package dev.mirafit

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.roundToInt

private fun LocalDate.show(pattern: String) = format(DateTimeFormatter.ofPattern(pattern))

fun rangeLabel(a: LocalDate, b: LocalDate, period: Int = -1): String =
    when {
        a == b -> a.show("EEE, MMM d, yyyy")
        period == 2 -> a.show("MMMM yyyy")
        a.year == b.year && a.month == b.month -> a.show("MMM d") + " – " + b.dayOfMonth + ", " + a.year
        a.year == b.year -> a.show("MMM d") + " – " + b.show("MMM d") + ", " + a.year
        else -> a.show("MMM d, yyyy") + " – " + b.show("MMM d, yyyy")
    }

fun Nutrition.line() =
    whole(kcal) +
        " kcal · " +
        grams(knownProtein) +
        " protein · " +
        grams(knownCarbs) +
        " carbs · " +
        grams(knownFat) +
        " fat"

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun PickDate(initial: LocalDate, close: () -> Unit, pick: (LocalDate) -> Unit) {
    val state = rememberDatePickerState(initialSelectedDateMillis = initial.toEpochDay() * 86400000L)
    DatePickerDialog(
        onDismissRequest = close,
        confirmButton = {
            TextButton({
                state.selectedDateMillis?.let { pick(LocalDate.ofEpochDay(it / 86400000L)) }
                close()
            }) {
                Text("Select")
            }
        },
        dismissButton = { TextButton(close) { Text("Cancel") } },
    ) {
        DatePicker(state)
    }
}

@Composable
private fun Charts(d: Diary, a: LocalDate, b: LocalDate) {
    val days = (0..(b.toEpochDay() - a.toEpochDay())).map { a.plusDays(it) }
    val r = remember(d, a, b) { Report(d, a, b) }
    val entries = remember(r) { r.entries.groupBy { it.date } }
    fun faded(day: LocalDate) = day.toString() !in d.complete

    val calories =
        days.map { ChartPoint(it, r.days[it.toString()]?.kcal, faded(it)) }.weekly()
    ChartPanel(
        "Calories",
        r.average?.let { "Avg " + whole(it.kcal) } ?: "No complete days",
        "Bars are daily intake; faded bars are days not marked complete. Dashed line: goal " +
            whole(d.goal) +
            " kcal.",
    ) {
        BarChart(
            calories,
            "Daily calories for " + rangeLabel(a, b),
            d.goal,
            whole(d.goal),
        )
    }

    val protein =
        days
            .map { day ->
                val items = entries[day.toString()]?.map { it.n }
                ChartPoint(day, items?.partial { it.knownProtein }?.known, faded(day))
            }
            .weekly()
    val metGoal = r.done.count { (r.days[it]?.knownProtein ?: 0.0) >= d.protein }
    ChartPanel(
        "Protein",
        if (r.done.isEmpty()) "No complete days" else "Goal met $metGoal of ${r.done.size}",
        "Dashed line: goal " + d.protein.f() + " g.",
    ) {
        BarChart(protein, "Daily protein for " + rangeLabel(a, b), d.protein, d.protein.f() + " g")
    }

    val burn = days.map { d.health[it.toString()]?.burn }
    if (burn.any { it != null }) {
        val today = LocalDate.now()
        val balance =
            days.mapNotNull { day ->
                val k = day.toString()
                val out = d.health[k]?.burn
                val eaten = r.days[k]?.kcal
                if (out != null && eaten != null && k in d.complete && day < today) out - eaten
                else null
            }
        ChartPanel(
            "Eaten vs burned",
            balance
                .takeIf { it.isNotEmpty() }
                ?.average()
                ?.let { (if (it >= 0) "Avg deficit " else "Avg surplus ") + whole(abs(it)) }
                ?: "Needs complete days",
            "Bars: calories eaten. Orange line: total calories burned from Health readings.",
        ) {
            val points = days.map { ChartPoint(it, r.days[it.toString()]?.kcal, faded(it)) }
            if (points.size > 92)
                BarChart(points.weekly(), "Calories eaten and burned", overlay = null)
            else BarChart(points, "Calories eaten and burned for " + rangeLabel(a, b), overlay = burn)
        }
    }

    val readings =
        d.health.mapNotNull { (k, v) -> v.kg?.let { LocalDate.parse(k) to it } }.toMap()
    val weights = days.map { ChartPoint(it, readings[it]) }
    if (weights.any { it.value != null }) {
        val inRange = weights.mapNotNull { it.value }
        val change = inRange.last() - inRange.first()
        val lastReading = weights.last { it.value != null }.day
        ChartPanel(
            "Weight",
            decimal(inRange.last()) +
                " kg" +
                if (inRange.size > 1) (if (change > 0) " · +" else " · ") + decimal(change) + " kg"
                else "",
            "Dots: weigh-ins. Line: 7-day average of the readings available.",
        ) {
            if (days.size > 92) {
                val weekly = weights.weekly()
                LineChart(weekly, weekly.map { it.value }, "Weight by week", " kg")
            } else
                LineChart(
                    weights,
                    days.map { if (it <= lastReading) trailingAverage(readings, it) else null },
                    "Weight readings and 7-day average for " + rangeLabel(a, b),
                    " kg",
                )
        }
    }

    val steps = days.map { ChartPoint(it, d.health[it.toString()]?.steps) }
    if (steps.any { it.value != null }) {
        val known = steps.mapNotNull { it.value }
        ChartPanel("Steps", "Avg " + whole(known.average()), null) {
            BarChart(steps.weekly(), "Daily steps for " + rangeLabel(a, b))
        }
    }
}

@Composable
private fun Compare(title: String, current: Nutrition?, previous: Nutrition?, now: String, then: String) {
    Panel {
        Heading(title)
        Hint("Complete days only · matched elapsed dates")
        @Composable
        fun row(name: String, a: String, b: String, bold: Boolean = false) {
            Row {
                Text(name, Modifier.weight(1.3f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(a, Modifier.weight(1f), fontWeight = if (bold) FontWeight.Bold else null)
                Text(b, Modifier.weight(1f), fontWeight = if (bold) FontWeight.Bold else null)
            }
        }
        row("", now, then, true)
        fun kcal(n: Nutrition?) = n?.let { whole(it.kcal) } ?: "—"
        fun g(n: Nutrition?, pick: (Nutrition) -> Double?) = n?.let { grams(pick(it)) } ?: "—"
        row("Calories", kcal(current), kcal(previous))
        row("Protein", g(current) { it.knownProtein }, g(previous) { it.knownProtein })
        row("Carbs", g(current) { it.knownCarbs }, g(previous) { it.knownCarbs })
        row("Fat", g(current) { it.knownFat }, g(previous) { it.knownFat })
    }
}

@Composable
fun Reports(d: Diary, initial: LocalDate) {
    var day by remember { mutableStateOf(initial) }
    var period by remember { mutableIntStateOf(1) }
    var from by remember { mutableStateOf(initial.minusDays(29)) }
    var to by remember { mutableStateOf(initial) }
    var picking by remember { mutableStateOf("") }
    Chips(listOf("Day", "Week", "Month", "Custom"), period) { period = it }
    fun move(x: Long) {
        day =
            when (period) {
                0 -> day.plusDays(x)
                1 -> day.plusWeeks(x)
                else -> day.plusMonths(x)
            }
    }
    val (a, b) = if (period == 3) from to to else range(day, period)
    if (period == 3) {
        Liner {
            OutlinedButton({ picking = "from" }, Modifier.weight(1f), shape = ControlShape) {
                Text("From " + from.show("MMM d, yyyy"))
            }
            OutlinedButton({ picking = "to" }, Modifier.weight(1f), shape = ControlShape) {
                Text("To " + to.show("MMM d, yyyy"))
            }
        }
        when (picking) {
            "from" -> PickDate(from, { picking = "" }) { from = it }
            "to" -> PickDate(to, { picking = "" }) { to = it }
        }
        if (b < a) {
            Hint("The start date is after the end date.")
            return
        }
    } else
        Liner {
            IconButton({ move(-1) }) { Icon(Icons.Default.KeyboardArrowLeft, "Earlier") }
            TextButton({ day = LocalDate.now() }, Modifier.weight(1f)) {
                Text(rangeLabel(a, b, period), fontWeight = FontWeight.SemiBold)
            }
            IconButton({ move(1) }) { Icon(Icons.Default.KeyboardArrowRight, "Later") }
        }
    val r = Report(d, a, b)
    if (a != b) Charts(d, a, b)
    Panel {
        Nutrients(r.totals, "Period total")
        Hint("${r.days.size} logged days · ${r.done.size} marked complete")
        r.average?.let { Nutrients(it, "Average per complete day") }
            ?: Hint("Mark a day complete in Diary to include it in the average.")
    }
    if (period == 1 || period == 2) {
        val last = if (period == 1) a.minusWeeks(1) else a.minusMonths(1)
        val stop = if (LocalDate.now() in a..b) LocalDate.now() else b
        val nDays = java.time.temporal.ChronoUnit.DAYS.between(a, stop)
        val current = Report(d, a, stop)
        val previous = Report(d, last, minOf(last.plusDays(nDays), a.minusDays(1)))
        Compare(
            "Daily averages",
            current.average,
            previous.average,
            if (period == 1) "This week" else "This month",
            if (period == 1) "Last week" else "Last month",
        )
    }
    Panel {
        Heading("By meal")
        d.categories.forEachIndexed { i, s ->
            val n = r.byCategory(i)
            if (n.kcal <= 0 && i in d.hidden) return@forEachIndexed
            Row {
                Text(s, Modifier.weight(1f), fontWeight = FontWeight.Medium)
                Text(
                    if (r.totals.kcal > 0) (100 * n.kcal / r.totals.kcal).roundToInt().toString() + "%"
                    else "—",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Hint(n.line())
        }
    }
    Panel {
        Heading("By day")
        val keys =
            (r.days.keys + d.health.keys.filter { it in a.toString()..b.toString() })
                .sortedDescending()
        var all by remember(a, b) { mutableStateOf(false) }
        keys.take(if (all) keys.size else 7).forEach { dayKey ->
            val n = r.days[dayKey]
            Text(
                LocalDate.parse(dayKey).show("EEE, MMM d") +
                    if (dayKey in d.complete) " · complete" else " · partial",
                fontWeight = FontWeight.Medium,
            )
            Hint(n?.line() ?: "No meals")
            d.health[dayKey]?.let { v ->
                Hint(
                    "Weight ${v.kg?.f()?:"—"} kg · Steps ${v.steps?.f()?:"—"} · Total burn ${v.burn?.f()?:"—"} kcal"
                )
                if (
                    n != null && dayKey in d.complete && LocalDate.parse(dayKey) < LocalDate.now()
                )
                    v.deficit(n)?.let {
                        Hint(
                            if (it >= 0) "Estimated deficit ${whole(it)} kcal"
                            else "Estimated surplus ${whole(-it)} kcal"
                        )
                    }
            }
        }
        if (keys.size > 7)
            TextButton({ all = !all }) {
                Text(if (all) "Show fewer days" else "Show all ${keys.size} days")
            }
    }
    Panel {
        Heading("Foods & recipes")
        val foods =
            r.entries
                .groupBy { it.portion.food }
                .mapValues { it.value.map { e -> e.n }.total() }
                .entries
                .sortedByDescending { it.value.kcal }
        var all by remember(a, b) { mutableStateOf(false) }
        foods.take(if (all) foods.size else 10).forEach { (k, n) ->
            FoodName(d.food(k))
            Hint(n.line())
        }
        if (foods.size > 10)
            TextButton({ all = !all }) {
                Text(if (all) "Show top 10" else "Show all ${foods.size}")
            }
        if (foods.isEmpty()) Hint("No meals in this period")
    }
}
