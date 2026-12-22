package dev.mirafit

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.zIndex
import androidx.compose.ui.window.DialogProperties
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.launch

private const val DAY_MS = 86400000L
private val reportDate = DateTimeFormatter.ofPattern("MMM d, yyyy")

internal enum class ReportPeriod(val label: String) {
    DAY("Day"), WEEK("Week"), MONTH("Month"), THREE_MONTHS("3 mo"), YEAR("Year"), CUSTOM("Custom");

    /** The period that holds [day]. It never runs past [today]. */
    fun dates(day: LocalDate, today: LocalDate, style: ReportDates): Pair<LocalDate, LocalDate> {
        val anchor = minOf(day, today)
        val (start, end) = when (style) {
            ReportDates.ROLLING -> when (this) {
                DAY -> anchor to anchor
                WEEK -> anchor.minusDays(6) to anchor
                MONTH -> anchor.minusDays(29) to anchor
                THREE_MONTHS -> anchor.minusDays(89) to anchor
                // Year draws one bar per month, so it uses twelve whole months.
                YEAR -> anchor.withDayOfMonth(1).minusMonths(11) to range(anchor, 2).second
                CUSTOM -> error("Custom dates are selected by the user")
            }
            ReportDates.CALENDAR -> when (this) {
                DAY -> range(anchor, 0)
                WEEK -> range(anchor, 1)
                MONTH -> range(anchor, 2)
                THREE_MONTHS -> anchor.withDayOfMonth(1).minusMonths(2) to range(anchor, 2).second
                YEAR -> range(anchor, 3)
                CUSTOM -> error("Custom dates are selected by the user")
            }
        }
        return start to minOf(end, today)
    }

    fun advance(day: LocalDate, amount: Long, style: ReportDates): LocalDate = when (this) {
        DAY -> day.plusDays(amount)
        WEEK -> day.plusWeeks(amount)
        MONTH -> if (style == ReportDates.ROLLING) day.plusDays(30 * amount) else day.plusMonths(amount)
        THREE_MONTHS -> if (style == ReportDates.ROLLING) day.plusDays(90 * amount) else day.plusMonths(3 * amount)
        YEAR -> day.plusYears(amount)
        CUSTOM -> day
    }
}

internal enum class ReportDates(val label: String, val explanation: String) {
    ROLLING("Rolling", "Week, Month and 3 mo show the last 7, 30 and 90 days, ending today. Year shows the last 12 months."),
    CALENDAR("Calendar", "Week starts on Monday. Month, 3 mo and Year follow the calendar. The current one stops at today."),
}

internal val Diary.reportDateStyle: ReportDates
    get() = ReportDates.entries.firstOrNull { it.name == reportDates } ?: ReportDates.ROLLING

/**
 * The same days one period earlier, so a period that is still running is compared with the part
 * that has passed. [last] is the final day that counts.
 */
internal fun earlierDates(
    period: ReportPeriod,
    style: ReportDates,
    start: LocalDate,
    last: LocalDate,
): Pair<LocalDate, LocalDate>? {
    val span = ChronoUnit.DAYS.between(start, last)
    if (period == ReportPeriod.DAY || span < 0) return null
    val from = if (period == ReportPeriod.CUSTOM) start.minusDays(span + 1) else period.advance(start, -1, style)
    return from to minOf(from.plusDays(span), start.minusDays(1))
}

internal fun reportDateLabel(period: ReportPeriod, style: ReportDates, start: LocalDate, end: LocalDate): String {
    fun span(from: String, to: String) =
        start.format(DateTimeFormatter.ofPattern(if (start.year == end.year) from else to)) + " – " +
            end.format(DateTimeFormatter.ofPattern(to))
    return when {
        period == ReportPeriod.YEAR && style == ReportDates.CALENDAR -> start.year.toString()
        period == ReportPeriod.YEAR -> span("MMM", "MMM yyyy")
        start == end -> start.format(reportDate)
        else -> span("MMM d", "MMM d, yyyy")
    }
}

private const val EARLIER_PAGES = 5000
private const val DAYS_SHOWN = 7

/** Report periods as pages, oldest first. The last page ends today. */
internal data class ReportPages(
    val period: ReportPeriod,
    val style: ReportDates,
    val base: LocalDate,
    val today: LocalDate,
    val custom: Pair<LocalDate, LocalDate>,
) {
    private val single = period == ReportPeriod.CUSTOM

    /** The page that holds [base]. */
    val first = if (single) 0 else EARLIER_PAGES
    val count = first + 1 + if (single) 0 else generateSequence(0) { it + 1 }.first { later ->
        period.dates(period.advance(base, later.toLong(), style), today, style).second >= today
    }

    fun day(page: Int): LocalDate =
        if (single) base else minOf(period.advance(base, (page - first).toLong(), style), today)

    fun dates(page: Int): Pair<LocalDate, LocalDate> =
        if (single) custom else period.dates(day(page), today, style)
}

private val trendMetrics =
    setOf(HealthMetric.TOTAL, HealthMetric.ACTIVE, HealthMetric.STEPS, HealthMetric.WEIGHT, HealthMetric.SLEEP)
private val nutritionMetrics = setOf(HealthMetric.TOTAL)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Reports(
    d: Diary,
    initial: LocalDate,
    today: LocalDate,
    save: (Diary) -> Unit,
    openHealth: () -> Unit,
    scroll: ScrollState,
    fromActivity: Boolean = false,
) {
    val style = d.reportDateStyle
    // The Reports tab opens on today. The Diary's Activity heading opens the day it was showing.
    var base by remember { mutableStateOf(if (fromActivity) minOf(initial, today) else today) }
    var returns by remember { mutableIntStateOf(0) }
    var period by remember { mutableStateOf(if (fromActivity) ReportPeriod.WEEK else ReportPeriod.THREE_MONTHS) }
    var section by remember { mutableIntStateOf(0) }
    var custom by remember { mutableStateOf(base.minusDays(29) to base) }
    var picking by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var macro by remember { mutableIntStateOf(0) }
    var burnFocus by remember { mutableStateOf<String?>(null) }
    var view by remember { mutableStateOf(ChartView.BOTH) }
    val weightEdit = remember { mutableStateOf<LocalDate?>(null) }
    val pages = remember(period, style, base, today, custom) { ReportPages(period, style, base, today, custom) }
    val pager = remember(pages, returns) { PagerState(pages.first) { pages.count } }
    val health = rememberHealthPages()
    val scope = rememberCoroutineScope()
    val slide = LocalMotion.current.value == Motion.SUBTLE
    val (start, end) = pages.dates(pager.currentPage)
    val turn: (Boolean) -> Unit = { earlier ->
        val page = pager.targetPage + if (earlier) -1 else 1
        weightEdit.value = null
        if (page in 0 until pages.count) scope.launch {
            if (slide) pager.animateScrollToPage(page, animationSpec = tween(320, easing = FastOutSlowInEasing))
            else pager.scrollToPage(page)
        }
    }
    val swiped by rememberUpdatedState(turn)
    // Read this page first, then its neighbours, so they slide in with their charts filled.
    LaunchedEffect(pages, pager.settledPage, section, health.visit) {
        for (page in listOf(pager.settledPage, pager.settledPage - 1, pager.settledPage + 1)) {
            if (page !in 0 until pages.count) continue
            val (from, until) = pages.dates(page)
            health.load(from.minusDays(6), until, if (section == 0) trendMetrics else nutritionMetrics)
        }
        // Custom dates have no neighbouring page, so read the days they are compared with.
        if (period == ReportPeriod.CUSTOM && section == 0)
            earlierDates(period, style, custom.first, custom.second)?.let { (from, until) ->
                health.load(from, until, trendMetrics)
            }
    }
    val density = LocalDensity.current
    // Where the period and dates sit in the scrolling page, below its own 8 dp of padding.
    var headerTop by remember { mutableFloatStateOf(Float.MAX_VALUE) }
    Column(
        Modifier.fillMaxWidth().zIndex(1f)
            // Same finger directions as the Diary: right goes back in time.
            .horizontalSwipe(Unit) { right -> swiped(right) },
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Liner {
            Box(Modifier.weight(1f)) {
                Chips(listOf("Trends", "Nutrition"), section, flat = true) {
                    weightEdit.value = null
                    section = it
                }
            }
            Box {
                IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, "Report options") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text("Custom range") }, {
                        menu = false
                        picking = true
                    })
                }
            }
        }
        val presets = ReportPeriod.entries.dropLast(1)
        // The period and dates stay at the top while the charts scroll beneath them.
        Column(
            Modifier.fillMaxWidth().zIndex(1f)
                .onPlaced { headerTop = it.positionInParent().y + with(density) { 8.dp.toPx() } }
                .graphicsLayer { translationY = (scroll.value - headerTop).coerceAtLeast(0f) }
                .background(MaterialTheme.colorScheme.background)
                .semantics { testTag = "Report dates bar" },
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Chips(presets.map { it.label }, presets.indexOf(period), flat = true) {
                weightEdit.value = null
                base = pages.day(pager.currentPage)
                period = presets[it]
            }
            Liner {
                if (period != ReportPeriod.CUSTOM)
                    IconButton({ turn(true) }) { Icon(Icons.Default.KeyboardArrowLeft, "Earlier") }
                TextButton(
                    {
                        if (period == ReportPeriod.CUSTOM) picking = true
                        else {
                            weightEdit.value = null
                            base = today
                            returns++
                        }
                    },
                    Modifier.weight(1f),
                ) {
                    Text(reportDateLabel(period, style, start, end))
                }
                if (period != ReportPeriod.CUSTOM)
                    IconButton({ turn(false) }, enabled = end < today) {
                        Icon(Icons.Default.KeyboardArrowRight, "Later")
                    }
            }
        }
        if (picking) {
            ReportDateDialog(custom, today, { picking = false }) { first, last ->
                custom = first to last
                period = ReportPeriod.CUSTOM
                picking = false
            }
        }
        if (averageKind(period, start, end) != AverageKind.NONE) {
            Box(Modifier.semantics { testTag = "Report averages" }) {
                Chips(ChartView.entries.map { it.label }, view.ordinal) { view = ChartView.entries[it] }
            }
        }
    }
    key(pager) {
        HorizontalPager(
            pager,
            Modifier.fillMaxWidth().semantics { testTag = "Report pages" },
            pageSpacing = 16.dp,
            verticalAlignment = Alignment.Top,
            userScrollEnabled = period != ReportPeriod.CUSTOM && weightEdit.value == null,
            flingBehavior =
                if (slide) PagerDefaults.flingBehavior(pager, snapPositionalThreshold = .3f)
                else PagerDefaults.flingBehavior(pager, snapAnimationSpec = snap(), snapPositionalThreshold = .3f),
        ) { page ->
            val (from, until) = pages.dates(page)
            // One day has no average, so it always shows its reading.
            val shownView = if (averageKind(period, from, until) == AverageKind.NONE) ChartView.DAILY else view
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (section == 0) {
                    TrendReports(d, from, until, today, pages.day(page), period, style, health, shownView, weightEdit,
                        burnFocus, { burnFocus = it }, save, openHealth)
                } else {
                    val report = remember(d, from, until, today) { Report(d, from, until, today) }
                    NutritionReports(report, period, style, health, shownView, macro, { macro = it }, save)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReportDateDialog(
    initial: Pair<LocalDate, LocalDate>,
    today: LocalDate,
    close: () -> Unit,
    apply: (LocalDate, LocalDate) -> Unit,
) {
    val picker = rememberDateRangePickerState(
        initialSelectedStartDateMillis = initial.first.toEpochDay() * DAY_MS,
        initialSelectedEndDateMillis = initial.second.toEpochDay() * DAY_MS,
        selectableDates = remember(today) {
            object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis < (today.toEpochDay() + 1) * DAY_MS
                override fun isSelectableYear(year: Int) = year <= today.year
            }
        },
    )
    val first = picker.selectedStartDateMillis?.let { LocalDate.ofEpochDay(Math.floorDiv(it, DAY_MS)) }
    val last = picker.selectedEndDateMillis?.let { LocalDate.ofEpochDay(Math.floorDiv(it, DAY_MS)) }
    val tooLong = first != null && last != null && ChronoUnit.DAYS.between(first, last) >= 366
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints(Modifier.padding(horizontal = 16.dp, vertical = 20.dp)) {
            Surface(
                modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth().heightIn(max = minOf(maxHeight, 640.dp)),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
            ) {
                Column {
                    Column(Modifier.padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 12.dp)) {
                        Liner {
                            Box(Modifier.weight(1f)) { Heading("Report dates") }
                            val calendar = picker.displayMode == DisplayMode.Picker
                            IconButton({ picker.displayMode = if (calendar) DisplayMode.Input else DisplayMode.Picker }) {
                                Icon(if (calendar) Icons.Default.Edit else Icons.Default.DateRange,
                                    if (calendar) "Type dates" else "Show calendar")
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            Column(Modifier.weight(1f)) {
                                Hint("From")
                                Text(first?.format(reportDate) ?: "Select start")
                            }
                            Column(Modifier.weight(1f)) {
                                Hint("To")
                                Text(last?.format(reportDate) ?: "Select end")
                            }
                        }
                        if (tooLong) Text("Choose up to 366 days", color = MaterialTheme.colorScheme.error)
                    }
                    HorizontalDivider()
                    DateRangePicker(
                        picker,
                        modifier = Modifier.weight(1f, fill = false),
                        title = null,
                        headline = null,
                        showModeToggle = false,
                        colors = DatePickerDefaults.colors(containerColor = MaterialTheme.colorScheme.surface),
                    )
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(close) { Text("Cancel") }
                        TextButton({ apply(checkNotNull(first), checkNotNull(last)) },
                            enabled = first != null && last != null && last <= today && !tooLong) { Text("Apply dates") }
                    }
                }
            }
        }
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
    val keys = start.toString()..end.toString()
    val saved =
        diary.health.entries
            .mapNotNull { (key, reading) ->
                if (key !in keys) return@mapNotNull null
                val date = LocalDate.parse(key)
                savedHealthSample(reading, metric, date)?.let { date to it }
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

internal enum class ChartView(val label: String) { DAILY("Daily"), AVERAGE("Average"), BOTH("Both") }

internal enum class AverageKind { NONE, FLAT, MOVING }

/** One number suits a short period. A 7-day line shows the direction of a long one. */
internal fun averageKind(period: ReportPeriod, start: LocalDate, end: LocalDate, weight: Boolean = false): AverageKind {
    val days = ChronoUnit.DAYS.between(start, end) + 1
    return when (period) {
        ReportPeriod.DAY -> AverageKind.NONE
        ReportPeriod.WEEK -> AverageKind.FLAT
        // Daily weight moves around too much for one number to describe a month.
        ReportPeriod.MONTH -> if (weight) AverageKind.MOVING else AverageKind.FLAT
        ReportPeriod.THREE_MONTHS, ReportPeriod.YEAR -> AverageKind.MOVING
        ReportPeriod.CUSTOM -> when {
            days == 1L -> AverageKind.NONE
            days <= 7 || days <= 31 && !weight -> AverageKind.FLAT
            else -> AverageKind.MOVING
        }
    }
}

/** Averages the readings of each day and the six before it. Needs two readings in that window. */
internal fun movingAverage(
    points: List<ChartValue>,
    start: LocalDate,
    end: LocalDate,
    detail: (Int) -> String = { "Average of $it days" },
): List<ChartValue> {
    val ordered = points.sortedBy { it.day }
    var first = 0
    return ordered.mapIndexedNotNull { index, point ->
        while (ordered[first].day < point.day.minusDays(6)) first++
        val week = ordered.subList(first, index + 1)
        if (week.size < 2 || point.day !in start..end) null
        else ChartValue(point.day, week.sumOf { it.value } / week.size, detail(week.size))
    }
}

internal fun weeklyWeightTrend(
    weights: List<ChartValue>,
    start: LocalDate,
    end: LocalDate,
): List<ChartValue> = movingAverage(weights, start, end) { "$it weigh-ins in 7 days" }

/** [points] may start six days early, so the first moving averages have a full window. */
internal fun chartAverage(
    kind: AverageKind,
    points: List<ChartValue>,
    start: LocalDate,
    end: LocalDate,
): ChartAverage? = when (kind) {
    AverageKind.NONE -> null
    AverageKind.FLAT -> points.filter { it.day in start..end }.takeIf { it.size >= 2 }
        ?.let { days -> ChartAverage(flat = days.sumOf { it.value } / days.size) }
    AverageKind.MOVING -> movingAverage(points, start, end).takeIf { it.isNotEmpty() }
        ?.let { ChartAverage(line = it) }
}

internal fun Diary.recordWeight(day: LocalDate, kg: Double): Diary {
    require(kg.isFinite() && kg > 0 && kg <= 1000)
    val key = day.toString()
    val existing = health[key] ?: Reading()
    return copy(health = health + (key to existing.copy(kg = kg, weightSource = "Manual")))
}

@Composable
private fun NutritionReports(
    report: Report,
    period: ReportPeriod,
    style: ReportDates,
    health: HealthPages,
    view: ChartView,
    macro: Int,
    chooseMacro: (Int) -> Unit,
    save: (Diary) -> Unit,
) {
    val d = report.d
    val start = report.start
    val end = report.end
    val c = MaterialTheme.colorScheme
    val today = report.today
    val todayKey = today.toString()
    val includedDays = report.includedDays.toSet()
    val kind = averageKind(period, start, end)
    val monthly = period == ReportPeriod.YEAR
    val monthLabels = monthly || period == ReportPeriod.THREE_MONTHS
    val wide = remember(report) { Report(d, start.minusDays(6), end, today) }
    fun included(metric: (Nutrition) -> Double?): List<ChartValue> =
        wide.includedDays.mapNotNull { date ->
            metric(wide.days.getValue(date))?.let { ChartValue(LocalDate.parse(date), it) }
        }
    fun foodPoints(metric: (Nutrition) -> Double?): List<ChartValue> =
        if (monthly) monthlyHealthAverage(included(metric).filter { it.day >= start })
        else report.days.mapNotNull { (date, amounts) ->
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
    val previous = remember(report, period, style) {
        earlierDates(period, style, start, minOf(end, today.minusDays(1)))
            ?.let { (from, until) -> Report(d, from, until, today) }
    }
    fun summary(metric: (Nutrition) -> Double?): ChartSummary? =
        if (kind == AverageKind.NONE) null
        else chartSummary(
            included(metric).filter { it.day >= start },
            previous?.let { earlier ->
                earlier.includedDays.mapNotNull { date ->
                    metric(earlier.days.getValue(date))?.let { ChartValue(LocalDate.parse(date), it) }
                }
            },
        )
    @Composable
    fun FoodChart(
        title: String,
        name: String,
        empty: String,
        label: (Double) -> String,
        target: Double? = null,
        targetName: String = "",
        metric: (Nutrition) -> Double?,
    ) = ReportChart(
        title, start, end,
        listOf(ChartTrack(name, foodPoints(metric), c.primary, bars = true,
            average = chartAverage(kind, included(metric), start, end), summary = summary(metric))),
        label,
        if (monthly && report.days.isNotEmpty()) "Monthly averages use completed, included days." else empty,
        target = target,
        targetName = targetName,
        monthLabels = monthLabels,
        monthlyValues = monthly,
        subtitle = if (monthly) "Daily average by month" else null,
        view = view,
    )

    val kcal: (Double) -> String = { chartInteger(it) + " kcal" }
    val grams: (Double) -> String = { it.f() + " g" }
    FoodChart("Calorie intake", "Intake", "Log a meal to see daily calories.", kcal,
        d.goal, "Current calorie goal") { it.kcal }
    FoodChart("Protein", "Protein", "No protein data for these dates.", grams,
        d.protein, "Current protein goal") { it.knownProtein }
    val macros = listOf("Carbs", "Fat", "Fiber")
    Chips(macros, macro, action = chooseMacro)
    FoodChart(macros[macro] + " trend", macros[macro], "No values for these dates.", grams) {
        when (macro) {
            0 -> it.knownCarbs
            1 -> it.knownFat
            else -> it.fiber
        }
    }

    val from = start.minusDays(6)
    val timeline = health.timeline(from, end, nutritionMetrics)
    val includedWide = wide.includedDays.toSet()
    val burned = remember(d, timeline.samples, from, end) {
        reportHealthSeries(d, timeline, HealthMetric.TOTAL, from, end)
    }.filter { it.day.toString() in includedWide }
    val compared = burned.map { burn -> ChartValue(burn.day, wide.days.getValue(burn.day.toString()).kcal) }
    fun shown(points: List<ChartValue>): List<ChartValue> =
        points.filter { it.day >= start }.let { if (monthly) monthlyHealthAverage(it) else it }
    ReportChart(
        "Intake & total burn",
        start,
        end,
        listOf(
            ChartTrack("Intake", shown(compared), c.primary, bars = true,
                average = chartAverage(kind, compared, start, end)),
            ChartTrack("Total burn", shown(burned), c.tertiary, bars = true,
                average = chartAverage(kind, burned, start, end)),
        ),
        kcal,
        "Shows included past days with a total burn reading.",
        monthLabels = monthLabels,
        monthlyValues = monthly,
        subtitle = if (monthly) "Daily average by month" else null,
        view = view,
        loading = HealthMetric.TOTAL in timeline.pending,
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
    if (period in setOf(ReportPeriod.WEEK, ReportPeriod.MONTH, ReportPeriod.THREE_MONTHS, ReportPeriod.YEAR)) {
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
        var all by remember(start, end) { mutableStateOf(false) }
        (if (all) dates else dates.take(DAYS_SHOWN)).forEach { date ->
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
        if (dates.size > DAYS_SHOWN)
            TextButton({ all = !all }) { Text(if (all) "Show fewer days" else "Show all ${dates.size} days") }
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
    timeline: HealthTimeline,
    monthLabels: Boolean,
    period: ReportPeriod,
    view: ChartView,
    summary: ChartSummary?,
    editing: MutableState<LocalDate?>,
    save: (Diary) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val all = remember(d, timeline.samples[HealthMetric.WEIGHT], start, end) {
        reportHealthSeries(d, timeline, HealthMetric.WEIGHT, start.minusDays(6), end)
    }
    val readings = all.filter { it.day >= start }
    val kind = averageKind(period, start, end, weight = true)
    val trend = if (kind == AverageKind.MOVING) weeklyWeightTrend(all, start, end) else emptyList()
    val average = if (kind == AverageKind.MOVING) trend.takeIf { it.isNotEmpty() }?.let { ChartAverage(line = it) }
        else chartAverage(kind, all, start, end)
    var edit by editing
    var expanded by remember(start, end) { mutableStateOf(false) }
    edit?.let { chosen ->
        WeightEntry(chosen, all, { edit = null }) { date, kg ->
            save(d.recordWeight(date, kg))
            edit = null
        }
        return
    }
    ReportChart(
        "Weight trend",
        start,
        end,
        listOf(
            ChartTrack("Weight", readings, c.primary, average = average, summary = summary),
        ),
        { it.f() + " kg" },
        "Log a weight or connect a scale through Health Connect.",
        scaleFromZero = false,
        monthLabels = monthLabels,
        view = view,
        averageUnit = "",
        loading = HealthMetric.WEIGHT in timeline.pending,
    )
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
        trend.lastOrNull()?.let { Hint("7-day average · " + it.value.f() + " kg") }
        if (readings.isNotEmpty()) {
            TextButton({ expanded = !expanded }) { Text(if (expanded) "Hide weigh-ins" else "Show weigh-ins") }
            if (expanded)
                readings.asReversed().forEach { point ->
                    Liner {
                        Column(Modifier.weight(1f)) {
                            NameAndValue(point.day.format(reportDate), point.value.f() + " kg")
                            point.detail?.let { Hint(it) }
                        }
                        TextButton({ edit = point.day }) { Text("Edit") }
                    }
                }
        }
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

private fun monthlyHealthAverage(points: List<ChartValue>): List<ChartValue> =
    points.groupBy { it.day.withDayOfMonth(1) }.map { (month, values) ->
        val count = values.size
        ChartValue(month, values.map { it.value }.average(), if (count == 1) "1 recorded day" else "$count recorded days")
    }

@Composable
private fun TrendReports(
    d: Diary,
    start: LocalDate,
    end: LocalDate,
    today: LocalDate,
    anchor: LocalDate,
    period: ReportPeriod,
    style: ReportDates,
    health: HealthPages,
    view: ChartView,
    weightEdit: MutableState<LocalDate?>,
    burnFocus: String?,
    focusBurn: (String?) -> Unit,
    save: (Diary) -> Unit,
    openHealth: () -> Unit,
) {
    val from = start.minusDays(6)
    val timeline = health.timeline(from, end, trendMetrics)
    val monthly = period == ReportPeriod.YEAR
    val monthLabels = monthly || period == ReportPeriod.THREE_MONTHS
    val kind = averageKind(period, start, end)
    // Six earlier days feed the first moving averages. Each metric is prepared once it arrives.
    val series = trendMetrics.associateWith { metric ->
        remember(d, timeline.samples[metric], from, end) { reportHealthSeries(d, timeline, metric, from, end) }
    }
    fun values(metric: HealthMetric): List<ChartValue> = series.getValue(metric).filter { it.day >= start }
    // Today is unfinished, except for sleep, which ended this morning.
    fun finished(metric: HealthMetric): List<ChartValue> =
        series.getValue(metric).filter { it.day < today || metric == HealthMetric.SLEEP }
    fun average(metric: HealthMetric): ChartAverage? = chartAverage(kind, finished(metric), start, end)
    // Sleep counts today, so its earlier dates run one day longer.
    val earlier = earlierDates(period, style, start, end)
    val before = earlier?.let { (first, last) -> health.timeline(first, last, trendMetrics) }
    val earlierSeries = trendMetrics.associateWith { metric ->
        remember(d, before?.samples?.get(metric), earlier) {
            if (before == null || earlier == null) emptyList()
            else reportHealthSeries(d, before, metric, earlier.first, earlier.second)
        }
    }
    fun summary(metric: HealthMetric, amount: ((Double) -> String)? = null): ChartSummary? {
        if (kind == AverageKind.NONE) return null
        val stop = if (metric == HealthMetric.SLEEP) end else minOf(end, today.minusDays(1))
        val until = earlierDates(period, style, start, stop)?.second
        return chartSummary(
            finished(metric).filter { it.day >= start },
            if (until == null || before == null || metric in before.pending) null
            else earlierSeries.getValue(metric).filter { it.day <= until },
            amount,
        )
    }
    val total = values(HealthMetric.TOTAL)
    val active = values(HealthMetric.ACTIVE)
    val completedTotal = total.filter { it.day < today }
    val completedActive = active.filter { it.day < today }
    val displayedTotal = if (monthly) monthlyHealthAverage(completedTotal) else total
    val totalsByDate = displayedTotal.associateBy { it.day }
    val totalDates = completedTotal.groupBy { it.day.withDayOfMonth(1) }
    val activeDates = completedActive.groupBy { it.day.withDayOfMonth(1) }
    val displayedActive = (if (monthly) monthlyHealthAverage(completedActive) else active).map { point ->
        val totalPoint = totalsByDate[point.day] ?: return@map point
        val unlikeSamples = monthly && totalDates[point.day]?.map { it.day } != activeDates[point.day]?.map { it.day }
        if (point.value <= totalPoint.value && !unlikeSamples) point
        else point.copy(markerOnly = true, detail = listOfNotNull(point.detail, "Separate reading").joinToString(" · "))
    }
    val steps = values(HealthMetric.STEPS)
    ReportChart(
        "Steps", start, end,
        listOf(ChartTrack("Steps", if (monthly) monthlyHealthAverage(steps.filter { it.day < today }) else steps,
            MaterialTheme.colorScheme.primary, bars = true, average = average(HealthMetric.STEPS),
            summary = summary(HealthMetric.STEPS))),
        HealthMetric.STEPS::display, timeline.missing(HealthMetric.STEPS),
        monthLabels = monthLabels, monthlyValues = monthly,
        subtitle = if (monthly) "Daily average by month" else null,
        view = view,
        loading = HealthMetric.STEPS in timeline.pending,
    )
    ReportChart(
        "Calories burned", start, end,
        listOf(
            ChartTrack("Total", displayedTotal, BurnPassiveColor, bars = true, average = average(HealthMetric.TOTAL),
                summary = summary(HealthMetric.TOTAL)),
            // Beside the total, only the total's average is shown.
            ChartTrack("Active", displayedActive, BurnActiveColor, bars = true,
                average = if (burnFocus == null) null else average(HealthMetric.ACTIVE),
                summary = if (burnFocus == null) null else summary(HealthMetric.ACTIVE)),
        ),
        HealthMetric.TOTAL::display,
        timeline.missing(HealthMetric.TOTAL),
        monthLabels = monthLabels,
        monthlyValues = monthly,
        overlayBars = true,
        focus = burnFocus,
        onFocus = focusBurn,
        subtitle = if (monthly) "Daily average by month" else null,
        view = view,
        loading = HealthMetric.TOTAL in timeline.pending || HealthMetric.ACTIVE in timeline.pending,
    )
    WeightReports(d, start, end, anchor, timeline, monthLabels, period, view,
        summary(HealthMetric.WEIGHT) { it.f() + " kg" }, weightEdit, save)
    val sleep = values(HealthMetric.SLEEP)
    ReportChart(
        "Sleep", start, end,
        listOf(ChartTrack("Sleep", if (monthly) monthlyHealthAverage(sleep) else sleep,
            MaterialTheme.colorScheme.tertiary, bars = true, average = average(HealthMetric.SLEEP),
            summary = summary(HealthMetric.SLEEP, HealthMetric.SLEEP::display))),
        HealthMetric.SLEEP::display, timeline.missing(HealthMetric.SLEEP),
        monthLabels = monthLabels, monthlyValues = monthly,
        subtitle = if (monthly) "Average sleep by month" else "By wake date",
        view = view,
        averageUnit = " a night",
        loading = HealthMetric.SLEEP in timeline.pending,
    )
    TextButton(openHealth) { Text("Open Health") }
}
