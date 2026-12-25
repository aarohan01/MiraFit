package dev.mirafit

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Edit
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.zIndex
import androidx.compose.ui.window.DialogProperties
import androidx.compose.material.icons.Icons
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.launch

internal const val DAY_MS = 86400000L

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
    ROLLING("Rolling", "The last 7, 30 or 90 days, ending today"),
    CALENDAR("Calendar", "Weeks from Monday, months from the 1st"),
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
        start == end -> start.shown()
        else -> span("MMM d", "MMM d, yyyy")
    }
}

private const val EARLIER_PAGES = 5000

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

private val healthMetrics =
    setOf(HealthMetric.TOTAL, HealthMetric.ACTIVE, HealthMetric.STEPS, HealthMetric.WEIGHT, HealthMetric.SLEEP)
private val nutritionMetrics = setOf(HealthMetric.TOTAL)

/** Chooses between health and nutrition, beside the Reports title. */
@Composable
internal fun ReportSections(section: Int, choose: (Int) -> Unit) =
    Chips(listOf("Health", "Nutrition"), section, flat = true, action = choose)

/** Where Reports was left. It opens there again until the app is closed. */
@Stable
class ReportPlace {
    var section by mutableIntStateOf(0)
    internal var period by mutableStateOf(ReportPeriod.THREE_MONTHS)

    /** The day whose dates are shown, or null for today, whichever day that is by then. */
    internal var day by mutableStateOf<LocalDate?>(null)
    internal var custom by mutableStateOf<Pair<LocalDate, LocalDate>?>(null)
    internal var macro by mutableIntStateOf(0)
    internal var kind by mutableStateOf(GoalKind.CALORIES)

    /** The lines whose graphs are open, in Health and in Nutrition. */
    internal val open = List(2) { mutableStateOf(emptySet<String>()) }

    internal fun toggle(line: String) {
        val lines = open[section]
        lines.value = if (line in lines.value) lines.value - line else lines.value + line
    }
    internal val switches = ChartSwitches()
    internal val sources = SourceChoice()

    /** The section that the page was last scrolled in. */
    internal var scrolled = 0

    /** The week of [day] in Health, for the Diary's Activity card. */
    fun openWeek(day: LocalDate, today: LocalDate) {
        section = 0
        period = ReportPeriod.WEEK
        this.day = day.takeIf { it < today }
    }

    /** Health up to today, for the weight on the home screen. */
    fun openHealth() {
        section = 0
        if (period == ReportPeriod.CUSTOM) period = ReportPeriod.THREE_MONTHS
        day = null
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Reports(
    d: Diary,
    now: ZonedDateTime,
    save: (Diary) -> Unit,
    change: ((Diary) -> Diary) -> Unit,
    openHealth: () -> Unit,
    openDay: (LocalDate) -> Unit,
    scroll: ScrollState,
    place: ReportPlace,
) {
    val today = now.toLocalDate()
    val style = d.reportDateStyle
    val section = place.section
    var base by remember { mutableStateOf(place.day ?: today) }
    var returns by remember { mutableIntStateOf(0) }
    var period by place::period
    var macro by place::macro
    val custom = place.custom ?: (base.minusDays(29) to base)
    var picking by remember { mutableStateOf(false) }
    val switches = place.switches
    val weightEdit = remember(section) { mutableStateOf<LocalDate?>(null) }
    val pages = remember(period, style, base, today, custom) { ReportPages(period, style, base, today, custom) }
    val pager = remember(pages, returns) { PagerState(pages.first) { pages.count } }
    val health = rememberHealthPages()
    val scope = rememberCoroutineScope()
    val slide = LocalMotion.current.value == Motion.SUBTLE
    LaunchedEffect(section) {
        if (section != place.scrolled) scroll.scrollTo(0)
        place.scrolled = section
    }
    val shownDay by rememberUpdatedState { pages.day(pager.currentPage).takeIf { it < today } }
    DisposableEffect(place) { onDispose { if (place.period != ReportPeriod.CUSTOM) place.day = shownDay() } }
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
            health.load(from.minusDays(6), until, if (section == 0) healthMetrics else nutritionMetrics)
            if (section == 1 && d.goalMoves) health.load(from.minusDays(USUAL_DAYS), until, burnMetrics)
        }
        // Custom dates have no neighbouring page, so read the days they are compared with.
        if (period == ReportPeriod.CUSTOM && section == 0)
            earlierDates(period, style, custom.first, custom.second)?.let { (from, until) ->
                health.load(from, until, healthMetrics)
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
                    StepIcon(false, "Earlier") { turn(true) }
                // The calendar stands right beside the dates, and both are centered between the arrows.
                Row(
                    Modifier.weight(1f),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(40.dp).clip(ControlShape)
                            .clickable(role = Role.Button) { picking = true }
                            .padding(end = 6.dp),
                        contentAlignment = Alignment.CenterEnd,
                    ) {
                        Glyph(R.drawable.ic_calendardays, "Custom range", 17, MaterialTheme.colorScheme.primary)
                    }
                    TextAction(
                        {
                            if (period == ReportPeriod.CUSTOM) picking = true
                            else {
                                weightEdit.value = null
                                base = today
                                returns++
                            }
                        },
                        Modifier.weight(1f, fill = false),
                        edge = null,
                        padding = PaddingValues(start = 2.dp, end = 12.dp),
                    ) {
                        Text(reportDateLabel(period, style, start, end))
                    }
                }
                if (period != ReportPeriod.CUSTOM)
                    StepIcon(true, "Later", end < today) { turn(false) }
            }
        }
        if (picking) {
            ReportDateDialog(custom, today, { picking = false }) { first, last ->
                place.custom = first to last
                period = ReportPeriod.CUSTOM
                picking = false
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
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (section == 0) {
                    HealthReports(d, from, until, today, pages.day(page), period, style, health, switches, weightEdit, save, place) {
                        if (until == today) WeightQuestion(d, now, health, change)
                    }
                    DaysMet(d, now, until, place.kind, { place.kind = it }, health, change)
                    TextAction(openHealth) { Text("Open Health Connect") }
                } else {
                    val report = remember(d, from, until, today) { Report(d, from, until, today) }
                    NutritionReports(report, period, style, health, switches, macro, { macro = it }, place.sources, save, openDay, place)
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
                shape = CardShape,
                color = MaterialTheme.colorScheme.surface,
            ) {
                Column {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        Liner {
                            Box(Modifier.weight(1f)) { Heading("Report dates") }
                            val calendar = picker.displayMode == DisplayMode.Picker
                            EdgeIcon(
                                { picker.displayMode = if (calendar) DisplayMode.Input else DisplayMode.Picker },
                                Edge.END,
                                3.dp,
                            ) {
                                Icon(if (calendar) Icons.Default.Edit else Icons.Default.DateRange,
                                    if (calendar) "Type dates" else "Show calendar")
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            Column(Modifier.weight(1f)) {
                                Hint("From")
                                Text(first?.shown() ?: "Select start")
                            }
                            Column(Modifier.weight(1f)) {
                                Hint("To")
                                Text(last?.shown() ?: "Select end")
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
                        DialogAction(close) { Text("Cancel") }
                        DialogAction({ apply(checkNotNull(first), checkNotNull(last)) },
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
            chosenSample(saved[date], live[date])?.let {
                val running =
                    it.source != TYPED && metric in setOf(HealthMetric.STEPS, HealthMetric.ACTIVE, HealthMetric.TOTAL)
                ChartValue(date, it.value, it.source, note = SO_FAR.takeIf { running && date == LocalDate.now() })
            }
        }
}

/** Marks today's amounts, which still grow. */
private const val SO_FAR = "so far"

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
): List<ChartValue> {
    val ordered = points.sortedBy { it.day }
    var first = 0
    return ordered.mapIndexedNotNull { index, point ->
        while (ordered[first].day < point.day.minusDays(6)) first++
        val week = ordered.subList(first, index + 1)
        if (week.size < 2 || point.day !in start..end) null
        else ChartValue(point.day, week.sumOf { it.value } / week.size)
    }
}

/** [points] may start six days early, so the first moving averages have a full window. */
internal fun chartAverage(
    kind: AverageKind,
    points: List<ChartValue>,
    start: LocalDate,
    end: LocalDate,
): ChartAverage? {
    val days = points.filter { it.day in start..end }
    if (kind == AverageKind.NONE || days.size < 2) return null
    return ChartAverage(
        days.sumOf { it.value } / days.size,
        if (kind == AverageKind.MOVING) movingAverage(points, start, end) else emptyList(),
    )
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
    switches: ChartSwitches,
    macro: Int,
    chooseMacro: (Int) -> Unit,
    sources: SourceChoice,
    save: (Diary) -> Unit,
    openDay: (LocalDate) -> Unit,
    place: ReportPlace,
) {
    val d = report.d
    val start = report.start
    val end = report.end
    val c = MaterialTheme.colorScheme
    val dark = c.surface.luminance() < .5
    val today = report.today
    val todayKey = today.toString()
    val includedDays = report.includedDays.toSet()
    val kind = averageKind(period, start, end)
    val monthly = period == ReportPeriod.YEAR
    val monthLabels = monthly || period == ReportPeriod.THREE_MONTHS
    val wide = remember(report) { Report(d, start.minusDays(6), end, today) }
    // Calories are always known. Another nutrient averages only the days that state all of it.
    fun included(from: Report, nutrient: Nutrient?): List<ChartValue> =
        (nutrient?.let(from::completeDays) ?: from.includedDays.associateWith { from.days.getValue(it).kcal })
            .map { (date, amount) -> ChartValue(LocalDate.parse(date), amount) }
    fun foodPoints(nutrient: Nutrient?): List<ChartValue> =
        if (monthly) monthlyHealthAverage(included(wide, nutrient).filter { it.day >= start })
        else report.days.mapNotNull { (date, amounts) ->
            val known = nutrient?.let { report.known(date, it) }
            val value = (if (nutrient == null) amounts.kcal else known?.value) ?: return@mapNotNull null
            val unknown = known?.unknown ?: 0
            ChartValue(
                LocalDate.parse(date),
                value,
                note = when {
                    date >= todayKey -> SO_FAR
                    date !in includedDays -> "excluded"
                    date in report.fasted -> "fasted"
                    unknown > 0 -> itemCount(unknown) + " unknown"
                    else -> null
                },
            )
        }
    val previous = remember(report, period, style) {
        earlierDates(period, style, start, minOf(end, today.minusDays(1)))
            ?.let { (from, until) -> Report(d, from, until, today) }
    }
    fun summary(nutrient: Nutrient?): ChartSummary? =
        if (kind == AverageKind.NONE) null
        else chartSummary(
            included(wide, nutrient).filter { it.day >= start },
            previous?.let { included(it, nutrient) },
        )
    val burns = health.timeline(start.minusDays(USUAL_DAYS), end, if (d.goalMoves) burnMetrics else emptySet())
    val goals = remember(d, burns, today) { GoalDays(d, burns, ZonedDateTime.now()) }
    val months = remember(report) { report.includedDays.map(LocalDate::parse).groupBy { it.withDayOfMonth(1) } }
    // The bar of a month is an average of its days, and so is the goal beside it.
    fun goal(day: LocalDate, nutrient: Nutrient?): Double =
        if (monthly) (months[day] ?: listOf(day)).map { goals.on(it)[nutrient] }.average() else goals.on(day)[nutrient]
    @Composable
    fun FoodChart(
        title: String,
        name: String,
        empty: String,
        label: (Double) -> String,
        nutrient: Nutrient? = null,
        card: Boolean = true,
        choices: (@Composable () -> Unit)? = null,
    ) = ReportChart(
        title, start, end,
        listOf(ChartTrack(name, foodPoints(nutrient), c.primary, bars = true,
            average = chartAverage(kind, included(wide, nutrient), start, end), summary = summary(nutrient),
            // The same colors as the bars at the top of the Diary.
            tint = { intakeShade(level(it.value, goal(it.day, nutrient), goals.on(it.day).isLeast(nutrient)), dark, bar = true) })),
        label,
        if (monthly && report.days.isNotEmpty()) "Monthly averages use completed, included days." else empty,
        target = { goal(it, nutrient) },
        monthLabels = monthLabels,
        monthlyValues = monthly,
        subtitle = if (monthly) "Daily average by month" else null,
        switches = switches,
        card = card,
        choices = choices,
    )
    @Composable
    fun Food(nutrient: Nutrient?, card: Boolean, choices: (@Composable () -> Unit)? = null) =
        if (nutrient == null) FoodChart("Calorie intake", "Intake", "Log a meal to see daily calories.", ::kcalText, card = card, choices = choices)
        else FoodChart(nutrient.title, nutrient.title, "No values for these dates.", ::grams, nutrient, card, choices)

    val from = start.minusDays(6)
    val timeline = health.timeline(from, end, nutritionMetrics)
    val everyBurn = remember(d, timeline.samples, from, end) {
        reportHealthSeries(d, timeline, HealthMetric.TOTAL, from, end)
    }
    // The numbers come first, and the graphs follow them.
    val graphs = { nutrient: Nutrient? ->
        val small = smallGraph(included(wide, nutrient), start, end, c.primary)
        val graph: @Composable () -> Unit = { Food(nutrient, card = false) }
        small to graph
    }
    NutritionCards(report, previous, goals, everyBurn.associate { it.day to it.value }, sources, save, openDay,
        graphs.takeIf { Draft.reports == 2 }, place.open[1].value, place::toggle)

    if (Draft.reports == 0) {
        FoodChart("Calorie intake", "Intake", "Log a meal to see daily calories.", ::kcalText)
        FoodChart("Protein", "Protein", "No protein data for these dates.", ::grams,
            Nutrient.PROTEIN)
        val macros = listOf(Nutrient.CARBS, Nutrient.FAT, Nutrient.FIBER)
        Chips(macros.map { it.title }, macro, action = chooseMacro)
        macros[macro].let {
            FoodChart(it.title + " trend", it.title, "No values for these dates.", ::grams, nutrient = it)
        }
    } else if (Draft.reports == 1) {
        var chosen by remember { mutableIntStateOf(0) }
        val nutrients = listOf(null) + Nutrient.entries
        Food(nutrients[chosen], card = true) {
            Chips(nutrients.map { it?.title ?: "Calories" }, chosen) { chosen = it }
        }
    }

    val includedWide = wide.includedDays.toSet()
    val burned = everyBurn.filter { it.day.toString() in includedWide }
    val compared = burned.map { burn -> ChartValue(burn.day, wide.days.getValue(burn.day.toString()).kcal) }
    fun shown(points: List<ChartValue>): List<ChartValue> =
        points.filter { it.day >= start }.let { if (monthly) monthlyHealthAverage(it) else it }
    ReportChart(
        "Intake & total burned",
        start,
        end,
        listOf(
            ChartTrack("Intake", shown(compared), c.primary, bars = true,
                average = chartAverage(kind, compared, start, end)),
            ChartTrack("Total burned", shown(burned), c.tertiary, bars = true,
                average = chartAverage(kind, burned, start, end)),
        ),
        ::kcalText,
        "Shows included past days with a total burned reading.",
        monthLabels = monthLabels,
        monthlyValues = monthly,
        subtitle = if (monthly) "Daily average by month" else null,
        switches = switches,
        loading = HealthMetric.TOTAL in timeline.pending,
    )
}

@Composable
private fun Frame(card: Boolean, body: @Composable ColumnScope.() -> Unit) =
    if (card) Panel(body = body) else Column(verticalArrangement = Arrangement.spacedBy(9.dp), content = body)

@Composable
private fun WeightReports(
    d: Diary,
    start: LocalDate,
    end: LocalDate,
    today: LocalDate,
    anchor: LocalDate,
    health: HealthPages,
    timeline: HealthTimeline,
    monthLabels: Boolean,
    period: ReportPeriod,
    switches: ChartSwitches,
    summary: ChartSummary?,
    editing: MutableState<LocalDate?>,
    save: (Diary) -> Unit,
    card: Boolean = true,
    question: @Composable () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val all = remember(d, timeline.samples[HealthMetric.WEIGHT], start, end) {
        reportHealthSeries(d, timeline, HealthMetric.WEIGHT, start.minusDays(6), end)
    }
    val readings = all.filter { it.day >= start }
    val kind = averageKind(period, start, end, weight = true)
    val average = chartAverage(kind, all, start, end)
    var edit by editing
    var expanded by remember(start, end) { mutableStateOf(false) }
    val plan = remember(d, start, end, today) {
        d.plannedWeights(today).filter { (day) -> day in start..end }.map { (day, kg) -> ChartValue(day, kg) }
    }
    // How far the plan is speaks of today, so it stands only where today is.
    val progress = if (end == today) d.planText(today, d.weightNow(today, health.weights(today))?.kg) else null
    edit?.let { chosen ->
        WeightEntry(chosen, all, { edit = null }) { date, kg ->
            save(d.recordWeight(date, kg))
            edit = null
        }
        return
    }
    ReportChart(
        "Weight",
        start,
        end,
        listOf(
            ChartTrack("Weight", readings, c.primary, average = average, summary = summary),
        ),
        { it.f() + " kg" },
        "Log a weight or connect a scale through Health Connect.",
        reference = if (plan.isEmpty()) null else ChartGuide("Plan", plan),
        scaleFromZero = false,
        monthLabels = monthLabels,
        subtitle = progress,
        switches = switches,
        loading = HealthMetric.WEIGHT in timeline.pending,
        card = card,
    )
    question()
    val latest = readings.lastOrNull()
    if (!card) HorizontalDivider(color = c.outlineVariant)
    Frame(card) {
        Liner {
            Column(Modifier.weight(1f)) {
                Text("Latest in this period", style = MaterialTheme.typography.labelMedium)
                Text(
                    latest?.let { it.value.f() + " kg" } ?: "—",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                latest?.let { Hint(listOfNotNull(it.day.shown(), it.source).joinToString(" · ")) }
            }
            TextAction({ edit = minOf(anchor.coerceIn(start, end), LocalDate.now()) }, edge = Edge.END) {
                Text("Log weight")
            }
        }
        if (readings.isNotEmpty()) {
            TextAction({ expanded = !expanded }) { Text(if (expanded) "Hide weigh-ins" else "Show weigh-ins") }
            if (expanded)
                readings.asReversed().forEach { point ->
                    Liner {
                        Column(Modifier.weight(1f)) {
                            NameAndValue(point.day.shown(), point.value.f() + " kg")
                            point.source?.let { Hint(it) }
                        }
                        TextAction({ edit = point.day }, edge = Edge.END) { Text("Edit") }
                    }
                }
        }
    }
}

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
        TextAction({ calendar = true }) { Text(day.named()) }
        val field = remember { FocusRequester() }
        Input("Weight (kg)", text, true, Modifier.fillMaxWidth().focusRequester(field), enter = Enter.CLOSE) {
            text = it
        }
        StartTyping(field)
        Action("Save weight", weight != null) { save(day, weight!!) }
        TextAction(close) { Text("Cancel") }
    }
    if (calendar) DayCalendar(day, LocalDate.now(), { calendar = false }) { day = it }
}

private fun monthlyHealthAverage(points: List<ChartValue>): List<ChartValue> =
    points.groupBy { it.day.withDayOfMonth(1) }.map { (month, values) ->
        val count = values.size
        ChartValue(month, values.map { it.value }.average(), note = if (count == 1) "1 day" else "$count days")
    }

@Composable
private fun HealthReports(
    d: Diary,
    start: LocalDate,
    end: LocalDate,
    today: LocalDate,
    anchor: LocalDate,
    period: ReportPeriod,
    style: ReportDates,
    health: HealthPages,
    switches: ChartSwitches,
    weightEdit: MutableState<LocalDate?>,
    save: (Diary) -> Unit,
    place: ReportPlace,
    weightQuestion: @Composable () -> Unit,
) {
    val lines = Draft.reports > 0
    val from = start.minusDays(6)
    val timeline = health.timeline(from, end, healthMetrics)
    val monthly = period == ReportPeriod.YEAR
    val monthLabels = monthly || period == ReportPeriod.THREE_MONTHS
    val kind = averageKind(period, start, end)
    // Six earlier days feed the first moving averages. Each metric is prepared once it arrives.
    val series = healthMetrics.associateWith { metric ->
        remember(d, timeline.samples[metric], from, end) { reportHealthSeries(d, timeline, metric, from, end) }
    }
    fun values(metric: HealthMetric): List<ChartValue> = series.getValue(metric).filter { it.day >= start }
    // Today is unfinished, except for sleep, which ended this morning.
    fun finished(metric: HealthMetric): List<ChartValue> =
        series.getValue(metric).filter { it.day < today || metric == HealthMetric.SLEEP }
    fun average(metric: HealthMetric): ChartAverage? = chartAverage(kind, finished(metric), start, end)
    // Sleep counts today, so its earlier dates run one day longer.
    val earlier = earlierDates(period, style, start, end)
    val before = earlier?.let { (first, last) -> health.timeline(first, last, healthMetrics) }
    val earlierSeries = healthMetrics.associateWith { metric ->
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
        else point.copy(markerOnly = true)
    }
    val steps = values(HealthMetric.STEPS)
    fun plan(day: LocalDate) = d.planFor(if (monthly) minOf(day.plusMonths(1).minusDays(1), today) else day)
    val stepsChart = @Composable { ReportChart(
        "Steps", start, end,
        listOf(ChartTrack("Steps", if (monthly) monthlyHealthAverage(steps.filter { it.day < today }) else steps,
            MaterialTheme.colorScheme.primary, bars = true, average = average(HealthMetric.STEPS),
            summary = summary(HealthMetric.STEPS))),
        HealthMetric.STEPS::display, timeline.missing(HealthMetric.STEPS),
        monthLabels = monthLabels, monthlyValues = monthly,
        subtitle = if (monthly) "Daily average by month" else null,
        switches = switches,
        target = { plan(it).steps },
        loading = HealthMetric.STEPS in timeline.pending,
        card = !lines,
    ) }
    val burnChart = @Composable { ReportChart(
        "Calories burned", start, end,
        listOf(
            ChartTrack("Total", displayedTotal, BurnPassiveColor, bars = true, average = average(HealthMetric.TOTAL),
                summary = summary(HealthMetric.TOTAL)),
            ChartTrack("Active", displayedActive, BurnActiveColor, bars = true,
                average = average(HealthMetric.ACTIVE),
                summary = summary(HealthMetric.ACTIVE)),
        ),
        HealthMetric.TOTAL::display,
        timeline.missing(HealthMetric.TOTAL),
        monthLabels = monthLabels,
        monthlyValues = monthly,
        overlayBars = true,
        subtitle = if (monthly) "Daily average by month" else null,
        switches = switches,
        loading = HealthMetric.TOTAL in timeline.pending || HealthMetric.ACTIVE in timeline.pending,
        card = !lines,
    ) }
    val sleep = values(HealthMetric.SLEEP)
    val sleepChart = @Composable { ReportChart(
        "Sleep", start, end,
        listOf(ChartTrack("Sleep", if (monthly) monthlyHealthAverage(sleep) else sleep,
            MaterialTheme.colorScheme.tertiary, bars = true, average = average(HealthMetric.SLEEP),
            summary = summary(HealthMetric.SLEEP, HealthMetric.SLEEP::display))),
        HealthMetric.SLEEP::display, timeline.missing(HealthMetric.SLEEP),
        monthLabels = monthLabels, monthlyValues = monthly,
        subtitle = if (monthly) "Average sleep by month" else "By the day you woke up",
        switches = switches,
        target = { plan(it).sleep },
        loading = HealthMetric.SLEEP in timeline.pending,
        card = !lines,
    ) }
    val weightChart = @Composable {
        WeightReports(d, start, end, today, anchor, health, timeline, monthLabels, period, switches,
            summary(HealthMetric.WEIGHT) { it.f() + " kg" }, weightEdit, save, !lines) { if (!lines) weightQuestion() }
    }
    if (!lines) {
        stepsChart()
        burnChart()
        sleepChart()
        weightChart()
        return
    }
    val c = MaterialTheme.colorScheme
    val single = kind == AverageKind.NONE
    val now = d.weightNow(today, health.weights(today))?.kg
    fun line(name: String, metric: HealthMetric, goal: String, color: Color, amount: ((Double) -> String)? = null, graph: @Composable () -> Unit): OpeningLine {
        val points = if (single) values(metric) else finished(metric).filter { it.day >= start }
        val period = summary(metric, amount)
        val value = if (single) points.lastOrNull()?.value else period?.average ?: points.lastOrNull()?.value
        return OpeningLine(
            AverageRow(name, value?.let { if (metric == HealthMetric.WEIGHT) kgText(it) else metric.display(it) } ?: "—", goal, period?.short()),
            smallGraph(points, start, end, color, line = metric == HealthMetric.WEIGHT).takeIf { Draft.reports == 2 && !single },
            graph,
        )
    }
    val plan = d.planFor(minOf(end, today))
    val moved = d.weightGoal?.takeIf { end == today }?.let { d.planText(today, now) }
    Panel {
        Column {
            Heading(if (single) "Readings" else "Daily average")
            Hint(if (single) (if (end == today) "So far today" else end.shown()) else "Next to the period before")
        }
        OpeningLines(
            listOf(
                line("Steps", HealthMetric.STEPS, plan.steps?.let { "Goal " + whole(it) } ?: "No goal", c.primary, graph = stepsChart),
                line("Calories burned", HealthMetric.TOTAL,
                    (summary(HealthMetric.ACTIVE)?.average ?: active.lastOrNull()?.value)?.let { kcalText(it) + " active" } ?: "Total",
                    BurnPassiveColor, graph = burnChart),
                line("Sleep", HealthMetric.SLEEP, plan.sleep?.let { "Goal " + HealthMetric.SLEEP.display(it) } ?: "No goal",
                    c.tertiary, HealthMetric.SLEEP::display, sleepChart),
                line("Weight", HealthMetric.WEIGHT, moved?.replace(Regex(" since [^,]*"), "") ?: d.weightGoal?.let { "Goal " + kgText(it.target) } ?: "No goal",
                    c.primary, { it.f() + " kg" }, weightChart),
            ),
            place.open[0].value,
            place::toggle,
        )
    }
    weightQuestion()
}
