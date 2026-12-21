package dev.mirafit

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

private const val DAY_MS = 86400000L
private val reportDate = DateTimeFormatter.ofPattern("MMM d, yyyy")

private enum class ReportPeriod(val label: String) {
    DAY("Day"), WEEK("Week"), MONTH("Month"), YEAR("Year"), CUSTOM("Custom");

    fun advance(day: LocalDate, amount: Long): LocalDate =
        when (this) {
            DAY -> day.plusDays(amount)
            WEEK -> day.plusWeeks(amount)
            MONTH -> day.plusMonths(amount)
            YEAR -> day.plusYears(amount)
            CUSTOM -> day
        }
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Reports(
    d: Diary,
    initial: LocalDate,
    today: LocalDate,
    save: (Diary) -> Unit,
    openHealth: () -> Unit,
) {
    var day by remember { mutableStateOf(initial) }
    var period by remember { mutableStateOf(ReportPeriod.WEEK) }
    var section by remember { mutableIntStateOf(0) }
    var custom by remember { mutableStateOf(initial.minusDays(29) to initial) }
    var picking by remember { mutableStateOf(false) }
    Chips(listOf("Nutrition", "Weight", "Activity"), section, flat = true) { section = it }
    Chips(ReportPeriod.entries.map { it.label }, period.ordinal, flat = true) { index ->
        val selected = ReportPeriod.entries[index]
        if (selected == ReportPeriod.CUSTOM) picking = true else period = selected
    }
    val (start, end) = if (period == ReportPeriod.CUSTOM) custom else range(day, period.ordinal)
    fun move(amount: Long) {
        day = period.advance(day, amount)
    }
    Liner {
        if (period != ReportPeriod.CUSTOM)
            IconButton({ move(-1) }) { Icon(Icons.Default.KeyboardArrowLeft, "Earlier") }
        TextButton(
            { if (period == ReportPeriod.CUSTOM) picking = true else day = today },
            Modifier.weight(1f),
        ) {
            Text(
                if (period == ReportPeriod.YEAR) start.year.toString()
                else if (start == end) start.format(reportDate)
                else
                    start.format(DateTimeFormatter.ofPattern("MMM d")) +
                        " – " +
                        end.format(reportDate)
            )
        }
        if (period != ReportPeriod.CUSTOM) IconButton({ move(1) }) { Icon(Icons.Default.KeyboardArrowRight, "Later") }
    }
    if (picking) {
        val picker =
            rememberDateRangePickerState(
                initialSelectedStartDateMillis = custom.first.toEpochDay() * DAY_MS,
                initialSelectedEndDateMillis = custom.second.toEpochDay() * DAY_MS,
            )
        val first = picker.selectedStartDateMillis?.let { LocalDate.ofEpochDay(it / DAY_MS) }
        val last = picker.selectedEndDateMillis?.let { LocalDate.ofEpochDay(it / DAY_MS) }
        val maxSpan = first != null && last != null && ChronoUnit.DAYS.between(first, last) >= 366
        DatePickerDialog(
            onDismissRequest = { picking = false },
            confirmButton = {
                TextButton(
                    {
                        custom = first!! to last!!
                        period = ReportPeriod.CUSTOM
                        picking = false
                    },
                    enabled = first != null && last != null && !maxSpan,
                ) {
                    Text("Apply dates")
                }
            },
            dismissButton = { TextButton({ picking = false }) { Text("Cancel") } },
        ) {
            DateRangePicker(
                picker,
                title = { Text(if (maxSpan) "Choose up to 366 days" else "Report dates") },
            )
        }
    }
    val report = remember(d, start, end, today) { Report(d, start, end, today) }
    when (section) {
        0 -> NutritionReports(report, period, save)
        1 -> WeightReports(d, start, end, day, save, openHealth)
        else -> ActivityReports(d, start, end, openHealth)
    }
}

internal fun reportHealthSeries(
    diary: Diary,
    timeline: HealthTimeline,
    metric: HealthMetric,
    start: LocalDate,
    end: LocalDate,
): List<ChartValue> {
    val live = timeline.samples[metric].orEmpty().associateBy { it.day }
    val saved =
        diary.health.entries
            .mapNotNull { (key, reading) ->
                val date = LocalDate.parse(key)
                if (date !in start..end) null
                else savedHealthSample(reading, metric, date)?.let { date to it }
            }
            .toMap()
    return (saved.keys + live.keys)
        .filter { it in start..end }
        .sorted()
        .mapNotNull { date ->
            val local = saved[date]
            val sample =
                if (metric in setOf(HealthMetric.WEIGHT, HealthMetric.SLEEP) && local?.source == "Manual") local
                else live[date] ?: local
            sample?.let {
                val detail =
                    when {
                        metric == HealthMetric.TOTAL && date == LocalDate.now() ->
                            it.source + " · so far"
                        metric == HealthMetric.WORKOUT -> it.source + " · session estimate"
                        else -> it.source
                    }
                ChartValue(date, it.value, detail)
            }
        }
}

internal fun weeklyWeightTrend(
    weights: List<ChartValue>,
    start: LocalDate,
    end: LocalDate,
): List<ChartValue> {
    val ordered = weights.sortedBy { it.day }
    return ordered
        .filter { it.day in start..end }
        .mapNotNull { point ->
            val week = ordered.filter { it.day in point.day.minusDays(6)..point.day }
            if (week.size < 2) null
            else
                ChartValue(
                    point.day,
                    week.map { it.value }.average(),
                    week.size.toString() + " weigh-ins in 7 days",
                )
        }
}

internal fun Diary.recordWeight(day: LocalDate, kg: Double): Diary {
    require(kg.isFinite() && kg > 0 && kg <= 1000)
    val key = day.toString()
    val existing = health[key] ?: Reading()
    return copy(health = health + (key to existing.copy(kg = kg, weightSource = "Manual")))
}

@Composable
private fun NutritionReports(report: Report, period: ReportPeriod, save: (Diary) -> Unit) {
    val d = report.d
    val start = report.start
    val end = report.end
    val c = MaterialTheme.colorScheme
    val today = report.today
    val todayKey = today.toString()
    val includedDays = report.includedDays.toSet()
    fun foodPoints(metric: (Nutrition) -> Double?): List<ChartValue> =
        report.days.mapNotNull { (date, amounts) ->
            metric(amounts)?.let {
                ChartValue(
                    LocalDate.parse(date),
                    it,
                    when {
                        date in includedDays -> "Included in averages"
                        date < todayKey -> "Excluded from averages"
                        else -> "Day in progress"
                    },
                )
            }
        }

    val kcal: (Double) -> String = { chartInteger(it) + " kcal" }
    ReportChart(
        "Calorie intake",
        start,
        end,
        listOf(ChartTrack("Intake", foodPoints { it.kcal }, c.primary, bars = true)),
        kcal,
        "Log a meal to see daily calories.",
        target = d.goal,
        targetName = "Current calorie goal",
    )
    ReportChart(
        "Protein",
        start,
        end,
        listOf(ChartTrack("Protein", foodPoints { it.knownProtein }, c.primary, bars = true)),
        { it.f() + " g" },
        "No protein data for these dates.",
        target = d.protein,
        targetName = "Current protein goal",
    )
    var macro by remember { mutableIntStateOf(0) }
    val macros = listOf("Carbs", "Fat", "Fiber")
    Chips(macros, macro) { macro = it }
    val macroPoints = foodPoints {
        when (macro) {
            0 -> it.knownCarbs
            1 -> it.knownFat
            else -> it.fiber
        }
    }
    ReportChart(
        macros[macro] + " trend",
        start,
        end,
        listOf(ChartTrack(macros[macro], macroPoints, c.primary, bars = true)),
        { it.f() + " g" },
        "No values for these dates.",
    )

    val timeline = rememberHealthTimeline(start, end, setOf(HealthMetric.TOTAL))
    val burned =
        reportHealthSeries(d, timeline, HealthMetric.TOTAL, start, end).filter {
            it.day.toString() in includedDays
        }
    val compared =
        burned.mapNotNull { burn ->
            report.days[burn.day.toString()]?.let { ChartValue(burn.day, it.kcal) }
        }
    val dates = compared.map { it.day }.toSet()
    ReportChart(
        "Intake & total burn",
        start,
        end,
        listOf(
            ChartTrack("Intake", compared, c.primary, bars = true),
            ChartTrack("Total burn", burned.filter { it.day in dates }, c.tertiary, bars = true),
        ),
        kcal,
        "Shows included past days with a total burn reading.",
    )

    Panel {
        Nutrients(report.totals, "Period total")
        Hint(
            report.days.size.toString() + " logged days · " + includedDays.size + " in averages"
        )
        report.average?.let {
            Nutrients(it, "Average per included day")
            Hint(
                "Protein goal reached on " +
                    includedDays.count { (report.days[it]?.knownProtein ?: 0.0) >= d.protein } +
                    " included days"
            )
        } ?: Hint("Past days with food logged are included automatically unless you exclude them.")
    }
    if (period in setOf(ReportPeriod.WEEK, ReportPeriod.MONTH, ReportPeriod.YEAR)) {
        val last = period.advance(start, -1)
        val stop = minOf(end, today.minusDays(1))
        val span = ChronoUnit.DAYS.between(start, stop)
        val previous = if (span >= 0) {
            Report(d, last, minOf(last.plusDays(span), start.minusDays(1)), today)
        } else null
        Panel {
            Heading("Daily averages")
            Hint("Included past days · matched elapsed dates")
            Text("Selected · " + (report.average?.summary() ?: "No included days"))
            Text("Previous · " + (previous?.average?.summary() ?: "No included days"))
        }
    }
    Panel {
        Heading("By meal")
        d.categories.forEachIndexed { i, name ->
            val n = report.byCategory(i)
            NameAndValue(name, chartInteger(n.kcal) + " kcal")
            if (n.kcal > 0.0) Hint(n.summary())
        }
    }
    Panel {
        Heading("By day")
        val savedDays = d.health.keys.filter { it in start.toString()..end.toString() }
        val dates = (report.days.keys + savedDays).sortedDescending()
        if (dates.isEmpty()) Hint("No days with readings or meals in this period.")
        dates.forEach { date ->
            val n = report.days[date]
            Text(
                date +
                    when {
                        date in includedDays -> " · included"
                        n != null && date < todayKey -> " · excluded"
                        n != null -> " · in progress"
                        else -> ""
                    }
            )
            Hint(n?.summary() ?: "No meals")
            if (n != null && date < todayKey) {
                val included = date in includedDays
                TextButton({ save(d.includeDayInReports(date, !included)) }) {
                    Text(if (included) "Exclude from averages" else "Include in averages")
                }
            }
            d.health[date]?.let { reading ->
                val values =
                    listOfNotNull(
                        reading.kg?.let { "Weight " + it.f() + " kg" },
                        reading.steps?.let { "Steps " + it.f() },
                        reading.burn?.let { "Total burn " + it.f() + " kcal" },
                    )
                if (values.isNotEmpty()) Hint(values.joinToString(" · "))
                if (n != null && date in includedDays)
                    reading.deficit(n)?.let { difference ->
                        Hint(
                            if (difference >= 0) "Estimated deficit " + difference.f() + " kcal"
                            else "Estimated surplus " + (-difference).f() + " kcal"
                        )
                    }
            }
        }
    }
    if (report.entries.isNotEmpty())
        Panel {
            Heading("Foods & recipes")
            report.entries
                .groupBy { it.portion.food }
                .mapValues { it.value.map { entry -> entry.n }.total() }
                .entries
                .sortedByDescending { it.value.kcal }
                .forEach { (k, n) ->
                    FoodName(d.food(k))
                    Hint(n.summary())
                }
        }
}

@Composable
private fun WeightReports(
    d: Diary,
    start: LocalDate,
    end: LocalDate,
    anchor: LocalDate,
    save: (Diary) -> Unit,
    openHealth: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val timeline = rememberHealthTimeline(start.minusDays(6), end, setOf(HealthMetric.WEIGHT))
    val all = reportHealthSeries(d, timeline, HealthMetric.WEIGHT, start.minusDays(6), end)
    val readings = all.filter { it.day >= start }
    val trend = weeklyWeightTrend(all, start, end)
    var edit by remember { mutableStateOf<LocalDate?>(null) }
    var expanded by remember(start, end) { mutableStateOf(false) }
    edit?.let { chosen ->
        WeightEntry(chosen, all, { edit = null }) { date, kg ->
            save(d.recordWeight(date, kg))
            edit = null
        }
        return
    }
    val latest = readings.lastOrNull()
    Panel {
        Liner {
            Column(Modifier.weight(1f)) {
                Text("Latest in this period", style = MaterialTheme.typography.labelMedium)
                Text(
                    latest?.let { it.value.f() + " kg" } ?: "—",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                latest?.let { Hint(it.day.format(reportDate) + " · " + it.detail.orEmpty()) }
            }
            TextButton({ edit = minOf(anchor.coerceIn(start, end), LocalDate.now()) }) {
                Text("Log weight")
            }
        }
        trend.lastOrNull()?.let { Hint("7-day trend · " + it.value.f() + " kg") }
    }
    ReportChart(
        "Weight trend",
        start,
        end,
        listOf(
            ChartTrack("Weight", readings, c.primary),
            ChartTrack("7-day average", trend, c.tertiary),
        ),
        { it.f() + " kg" },
        "Log a weight or connect a scale through Health Connect.",
        scaleFromZero = false,
    )
    Panel {
        Heading("Weigh-ins")
        if (readings.isEmpty()) Hint(timeline.missing(HealthMetric.WEIGHT))
        readings.asReversed().take(if (expanded) readings.size else 8).forEach { point ->
            Liner {
                Column(Modifier.weight(1f)) {
                    NameAndValue(point.day.format(reportDate), point.value.f() + " kg")
                    point.detail?.let { Hint(it) }
                }
                TextButton({ edit = point.day }) { Text("Edit") }
            }
        }
        if (readings.size > 8)
            TextButton({ expanded = !expanded }) {
                Text(if (expanded) "Show recent" else "Show all weigh-ins")
            }
        TextButton(openHealth) { Text("Open Health") }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WeightEntry(
    first: LocalDate,
    readings: List<ChartValue>,
    close: () -> Unit,
    save: (LocalDate, Double) -> Unit,
) {
    var day by remember { mutableStateOf(first) }
    var text by
        remember(day) {
            mutableStateOf(readings.firstOrNull { it.day == day }?.value?.f().orEmpty())
        }
    val weight = text.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 && it <= 1000 }
    var calendar by remember { mutableStateOf(false) }
    BackHandler(!calendar, close)
    Panel {
        Heading("Log weight")
        TextButton({ calendar = true }) { Text(day.format(reportDate)) }
        Input("Weight (kg)", text, true) { text = it }
        Action("Save weight", weight != null) { save(day, weight!!) }
        TextButton(close) { Text("Cancel") }
    }
    if (calendar) {
        val picker = rememberDatePickerState(initialSelectedDateMillis = day.toEpochDay() * DAY_MS)
        val date = picker.selectedDateMillis?.let { LocalDate.ofEpochDay(it / DAY_MS) }
        DatePickerDialog(
            onDismissRequest = { calendar = false },
            confirmButton = {
                TextButton(
                    {
                        day = date!!
                        calendar = false
                    },
                    enabled = date != null && date <= LocalDate.now(),
                ) {
                    Text("Select")
                }
            },
            dismissButton = { TextButton({ calendar = false }) { Text("Cancel") } },
        ) {
            DatePicker(picker)
        }
    }
}

@Composable
private fun ActivityReports(d: Diary, start: LocalDate, end: LocalDate, openHealth: () -> Unit) {
    val metrics = listOf(
        HealthMetric.STEPS, HealthMetric.SLEEP, HealthMetric.ACTIVE, HealthMetric.WORKOUT, HealthMetric.TOTAL,
    )
    val timeline = rememberHealthTimeline(start, end, metrics.toSet())
    val c = MaterialTheme.colorScheme
    metrics.forEachIndexed { index, metric ->
        val points = reportHealthSeries(d, timeline, metric, start, end)
        val title = if (metric == HealthMetric.TOTAL) "Total burned" else metric.title
        ReportChart(
            title,
            start,
            end,
            listOf(
                ChartTrack(title, points, if (index % 2 == 0) c.primary else c.tertiary, bars = true)
            ),
            metric::display,
            timeline.missing(metric),
        )
    }
    TextButton(openHealth) { Text("Open Health") }
}
