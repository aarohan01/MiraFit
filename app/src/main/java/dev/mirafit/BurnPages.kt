package dev.mirafit

import android.text.format.DateFormat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The pages behind the lines about burned calories. The names are their titles too. */
internal const val RESTING = "Resting calories"
internal const val BURNED = "Burned calories"
internal const val ACTIVE_FROM = "Active calories and workouts"
internal const val STEPS_FROM = "Steps from"
internal const val SLEEP_FROM = "Sleep from"
internal const val WEIGHT_FROM = "Weight from"

/** The pages about where a reading comes from. */
internal val sourcePages =
    mapOf(
        STEPS_FROM to HealthMetric.STEPS,
        ACTIVE_FROM to HealthMetric.ACTIVE,
        SLEEP_FROM to HealthMetric.SLEEP,
        WEIGHT_FROM to HealthMetric.WEIGHT,
    )

private const val FROM_TODAY = "A change counts from today on. Earlier days keep their numbers."
private const val GOAL_STAYS = "Your calorie goal, Reports, and the widgets still go by Health Connect’s numbers."

// Resting calories

/** What the line in Goals says about rest. */
internal fun Diary.restText(today: LocalDate, kg: Double?): String {
    val by = restPlan(today).formula
    restOn(today, kg)?.let { return by.title + ", " + kcalText(it) + " a day" }
    return when {
        by == RestBy.OWN -> "Type your own number"
        kg == null -> "Needs your weight"
        by == RestBy.KATCH -> "Katch-McArdle needs your body fat"
        else -> "Needs your height, birth date, and sex"
    }
}

/** The page behind Resting calories in Goals. */
@Composable
internal fun RestingPage(
    d: Diary,
    now: ZonedDateTime,
    health: HealthPages,
    open: (String) -> Unit,
    change: ((Diary) -> Diary) -> Unit,
) {
    val today = now.toLocalDate()
    val weights = health.weights(today)
    val weight = remember(d, weights, today) { d.weightNow(today, weights) }
    val plan = d.restPlan(today)
    val body = d.body ?: Body()
    var calendar by remember { mutableStateOf(false) }
    GroupTitle("Work it out with")
    ListCard(inset = 52.dp) {
        for (by in RestBy.entries) add {
            ChoiceRow(
                by.title + if (by == RestBy.MIFFLIN) " (default)" else "",
                by.needs,
                plan.formula == by,
                value = {
                    if (by != RestBy.OWN) d.restOn(today, weight?.kg, by)?.let { Text(kcalText(it), fontWeight = FontWeight.Bold) }
                    else if (plan.formula == by)
                        AmountField(
                            by.title, plan.own?.f().orEmpty(), "kcal",
                            { typed -> typed.toDoubleOrNull()?.takeIf { it in OWN_RESTS }?.roundToInt()?.toString() },
                            64.dp, 40.dp, last = true,
                        ) { typed ->
                            change { it.withRest(today) { copy(own = typed.toDouble()) } }
                        }
                },
            ) {
                change { it.withRest(today) { copy(by = by.name) } }
            }
        }
    }
    CardNote(
        "Calories of a whole day at rest." +
            (if (d.restOn(today, weight?.kg) == null) " " + d.restText(today, weight?.kg) + "." else "") +
            " A change of the formula counts from today on."
    )
    ListCard {
        add { SettingRow(BURNED, "Compare this count with Health Connect, and add a workout") { open(BURNED) } }
    }
    CardNote(GOAL_STAYS)
    GroupTitle("Your details")
    ListCard {
        add {
            ValueRow("Weight", if (weight == null) "No weight yet. Your scale or Manual entries can add one" else "Average of the last 7 days") {
                if (weight != null) Text(kgText(weight.kg), fontWeight = FontWeight.Bold)
            }
        }
        add {
            val inches = body.cm?.let { (it / CM_PER_INCH).roundToInt() }
            fun set(feet: Int?, rest: Int?) = change {
                val old = it.body?.cm?.let { cm -> (cm / CM_PER_INCH).roundToInt() } ?: 0
                val all = (feet ?: (old / 12)) * 12 + (rest ?: (old % 12))
                val cm = (all * CM_PER_INCH).takeIf { high -> high in HEIGHTS } ?: return@change it
                it.copy(body = (it.body ?: Body()).copy(cm = cm))
            }
            fun part(from: IntRange) = { typed: String -> typed.toIntOrNull()?.takeIf { it in from }?.toString() }
            WideValueRow("Height", body.cm?.let { "${it.roundToInt()} cm" } ?: "Not typed yet", 240.dp) {
                AmountField("Height in feet", inches?.div(12)?.toString().orEmpty(), "ft", part(3..8), 40.dp, 18.dp) { set(it.toInt(), null) }
                Spacer(Modifier.width(8.dp))
                AmountField(
                    "And inches", inches?.rem(12)?.toString().orEmpty(), "in",
                    // Inches alone are no height.
                    { typed -> part(0..11)(typed).takeIf { body.cm != null } },
                    40.dp, 18.dp,
                ) {
                    set(null, it.toInt())
                }
            }
        }
        add {
            val born = body.born?.let(LocalDate::parse)
            ValueRow("Birth date", born?.let { "${ChronoUnit.YEARS.between(it, today)} years" } ?: "For your age") {
                TextAction({ calendar = true }, edge = Edge.END) { Text(born?.shown() ?: "Choose", fontWeight = FontWeight.Bold) }
            }
            if (calendar)
                DayCalendar(born ?: today.minusYears(30), today.minusYears(10), { calendar = false }, today.minusYears(110)) { day ->
                    change { it.copy(body = (it.body ?: Body()).copy(born = day.toString())) }
                }
        }
        add {
            val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
            WideValueRow("Sex", "For the formulas", 250.dp) {
                Box(Modifier.width(50.dp + 74.dp * scale)) {
                    Chips(listOf("Female", "Male"), if (body.sex == null) -1 else if (body.sex == MALE) 1 else 0) { i ->
                        change { it.copy(body = (it.body ?: Body()).copy(sex = if (i == 1) MALE else FEMALE)) }
                    }
                }
            }
        }
        add {
            ValueRow("Body fat", "Only for Katch-McArdle") {
                AmountField(
                    "Body fat", plan.fat?.f().orEmpty(), "%",
                    { typed -> if (typed.isBlank()) "" else typed.toDoubleOrNull()?.takeIf { it in BODY_FATS }?.f() },
                    56.dp, 18.dp, last = true,
                ) { typed ->
                    change { it.withRest(today) { copy(fat = typed.toDoubleOrNull()) } }
                }
            }
        }
    }
    CardNote("Typed once, and kept on this phone and in your encrypted backups. The weight follows your scale.")
}

private const val CM_PER_INCH = 2.54

// Where readings come from

private fun AppOrder.text(known: Collection<String>): String =
    used(known).map(SourceNames::app).distinct().mapIndexed { i, name -> if (i > 0 && name == THIS_PHONE) "this phone" else name }.joinToString(", then ")

/** How a reading is taken when nothing else was chosen. */
private fun usualWay(metric: HealthMetric): Pair<String, String> =
    when (metric) {
        HealthMetric.STEPS -> "Same as Health Connect" to "Its own order of apps, and its number. Default"
        HealthMetric.SLEEP -> "The longest record" to "Of all apps that share the same night. Default"
        else -> "Average of the day" to "Of all apps that share a weight. Default"
    }

/** The lines on the Health Connect page that lead to the pages about sources. */
@Composable
internal fun SourcesCard(d: Diary, today: LocalDate, health: HealthPages, open: (String) -> Unit) {
    LaunchedEffect(today, health.visit) { health.moves.load(today.minusDays(TELLING_DAYS - 1), today, today) }
    val active = health.activeDay(d, today)
    GroupTitle("Where readings come from")
    ListCard {
        for ((page, metric) in sourcePages) add {
            val order = d.sources.order(today, metric)
            val note =
                if (metric == HealthMetric.ACTIVE)
                    (order ?: AppOrder()).text(active?.apps?.keys.orEmpty()).ifEmpty { if (active == null) "The watch first, then the phone" else "No app shares them yet" }
                else if (order == null) usualWay(metric).first
                else order.text(emptySet()).ifEmpty { "My own order" }
            SettingRow(if (metric == HealthMetric.ACTIVE) page else metric.title, note) { open(page) }
        }
    }
    CardNote("Resting calories are worked out in Goals. What you type yourself always goes first.")
}

@Composable
private fun rememberSharing(health: HealthPages, metric: HealthMetric, today: LocalDate): Result<Map<String, Instant>>? {
    val context = LocalContext.current.applicationContext
    return produceState<Result<Map<String, Instant>>?>(null, metric, today, health.visit) {
        val found =
            try {
                Result.success(health.sharing(context, metric, today))
            } catch (e: CancellationException) {
                if (e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                Result.failure(e)
            } catch (e: Exception) {
                Result.failure(e)
            }
        if (found.isSuccess || value == null) value = found
    }.value
}

/** The page about the sources of one reading. */
@Composable
internal fun SourcePage(d: Diary, metric: HealthMetric, now: ZonedDateTime, health: HealthPages, change: ((Diary) -> Diary) -> Unit) {
    val today = now.toLocalDate()
    val order = d.sources.order(today, metric)
    fun set(next: AppOrder?) = change { it.withOrder(today, metric, next) }
    if (metric == HealthMetric.ACTIVE) {
        LaunchedEffect(today, health.visit) { health.moves.load(today.minusDays(TELLING_DAYS - 1), today, today) }
        val active = health.activeDay(d, today)
        GroupTitle("Order of the apps")
        AppList(order ?: AppOrder(), active?.apps, today, if (health.moves.failed) UNREAD else null, ::set)
        CardNote("The first app counts. The next one only fills the minutes when the first has nothing, so nothing counts twice.")
        if (active != null) {
            GroupTitle("Today with this order")
            ActiveParts(active)
            leftOutText(active.leftOut)?.let { CardNote(it) }
        }
        CardNote("$FROM_TODAY $GOAL_STAYS")
        if (order != null) SecondAction("Reset to default") { set(null) }
        return
    }
    val (usual, note) = usualWay(metric)
    ListCard(inset = 52.dp) {
        add { ChoiceRow(usual, note, order == null) { set(null) } }
        add { ChoiceRow("My own order", "You say which app goes first", order != null) { if (order == null) set(AppOrder()) } }
    }
    if (order != null) {
        val apps = rememberSharing(health, metric, today)
        AppList(order, apps?.getOrNull(), today, if (apps?.isFailure == true) UNREAD else null, ::set)
        CardNote(
            when (metric) {
                HealthMetric.STEPS ->
                    "The next app only fills the minutes when the first has nothing. The number can differ from the one in Health Connect."
                HealthMetric.SLEEP -> "A night comes from one app, the first one that has it. Nights aren’t mixed from two apps."
                else -> "A day’s weight comes from the first app that has one. Another scale or app shows up here once it shares a weight."
            }
        )
        SecondAction("Reset to default") { set(null) }
    }
    CardNote(FROM_TODAY)
}

private const val UNREAD = "Health Connect couldn’t be read. Check the permissions, then open this page again."

/** The apps of a reading, the first one on top. [known] says when each last shared something, or is null before that is read. */
@Composable
private fun AppList(order: AppOrder, known: Map<String, Instant>?, today: LocalDate, problem: String?, set: (AppOrder) -> Unit) {
    val apps = order.all(known?.keys.orEmpty())
    if (apps.isEmpty()) {
        ListCard { add { Box(Modifier.padding(16.dp)) { Hint(problem ?: if (known == null) "Looking for apps…" else "No app shares this reading yet.") } } }
        return
    }
    val off = order.off.orEmpty()
    val on = apps.filter { it !in off }
    ListCard(inset = 42.dp) {
        apps.forEachIndexed { i, app ->
            add {
                val name = SourceNames.app(app)
                val used = app !in off
                val quiet = MaterialTheme.colorScheme.onSurfaceVariant
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 58.dp).padding(horizontal = 16.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (used) "${on.indexOf(app) + 1}" else "–", Modifier.width(26.dp), fontWeight = FontWeight.Bold,
                        color = if (used) MaterialTheme.colorScheme.primary else quiet,
                    )
                    Column(Modifier.weight(1f)) {
                        Text(name, fontSize = TextSize.NORMAL, lineHeight = TextSize.NORMAL_LINE, color = if (used) LocalContentColor.current else quiet)
                        Hint(
                            if (!used) "Not used"
                            else known?.get(app)?.let { "Shared " + it.sharedAt(today) } ?: if (known == null) "Looking…" else "Nothing lately"
                        )
                    }
                    if (i > 0)
                        IconButton({ set(order.copy(apps = apps.toMutableList().apply { add(i - 1, removeAt(i)) })) }) {
                            Icon(Icons.Default.KeyboardArrowUp, "Move $name up", tint = MaterialTheme.colorScheme.primary)
                        }
                    Spacer(Modifier.width(4.dp))
                    Switch(
                        used,
                        felt { set(AppOrder(apps, (if (used) off + app else off - app).ifEmpty { null })) },
                        Modifier.semantics { contentDescription = "Use $name" },
                        // The last one stays, or there would be no reading at all.
                        enabled = !used || on.size > 1,
                    )
                }
            }
        }
    }
    if (problem != null) CardNote(problem)
}

private fun Instant.sharedAt(today: LocalDate): String {
    val at = atZone(ZoneId.systemDefault()).toLocalDateTime()
    return if (at.toLocalDate() == today) "today, " + at.clock() else at.toLocalDate().recent(today)
}

/** What each app brings to the active calories of a day, and their sum. */
@Composable
private fun ActiveParts(active: ActiveDay) = ListCard {
    for ((app, kcal) in active.parts) add {
        ValueRow(if (app == ADDED) "Added by you" else SourceNames.app(app)) { Text(kcalText(kcal)) }
    }
    add { ValueRow("Active calories") { Text(kcalText(active.kcal), fontWeight = FontWeight.Bold) } }
}

/** Says why the totals of some apps don't count. */
internal fun leftOutText(leftOut: Map<String, Totals>): String? {
    fun names(kind: Totals) = leftOut.filterValues { it == kind }.keys.map(SourceNames::app).distinct().sorted()
    val rest = names(Totals.WITH_REST)
    val unclear = names(Totals.UNCLEAR)
    fun List<String>.and() = if (size < 2) joinToString("") else dropLast(1).joinToString() + " and " + last()
    return listOfNotNull(
        if (rest.isEmpty()) null
        else rest.and() + (if (rest.size == 1) " isn’t listed, because it only shares" else " aren’t listed, because they only share") +
            " totals with resting calories in them.",
        if (unclear.isEmpty()) null
        else "The total calories of " + unclear.and() + " are left out, because it isn’t clear yet whether resting calories are in them.",
    ).joinToString(" ").ifEmpty { null }
}

// Burned calories

/** What counts as activity on a [day], or null until its records are read. */
@Composable
internal fun HealthPages.activeDay(d: Diary, day: LocalDate, rest: Double? = null): ActiveDay? =
    remember(this, d.sources, d.workouts, day, rest) { derivedStateOf { activity(d, day, rest) } }.value

internal fun HealthPages.activity(d: Diary, day: LocalDate, rest: Double?): ActiveDay? =
    moves.around(day)?.let { records ->
        activeOn(
            day, records, d.sources.order(day, HealthMetric.ACTIVE), d.workouts.orEmpty().filter { it.day == day.toString() },
            rest ?: SOME_REST, ZoneId.systemDefault(),
        )
    }

/** Reads the weight and the records that the own count of a [day] needs, and today's again every five minutes. */
@Composable
private fun HealthPages.LoadOwnBurn(day: LocalDate, now: ZonedDateTime, settled: Boolean = true) {
    val today = now.toLocalDate()
    val fiveMinutes = if (day == today) now.toEpochSecond() / 300 else 0
    val opened = remember(day) { fiveMinutes }
    LaunchedEffect(day, settled, visit, fiveMinutes) {
        if (!settled) return@LaunchedEffect
        load(day.minusDays(60), day, setOf(HealthMetric.WEIGHT))
        moves.load(day.minusDays(TELLING_DAYS - 1), day, today, force = fiveMinutes != opened)
    }
}

/** The weight that counts for a [day], by the readings of the days before it. */
@Composable
private fun HealthPages.weightOn(d: Diary, day: LocalDate): Double? {
    val weights = timeline(day.minusDays(60), day, setOf(HealthMetric.WEIGHT))
    return remember(d.health, weights, day) { d.weightNow(day, weights)?.kg }
}

/** One line in Activity with MiraFit's own count. It is there once rest can be worked out. */
@Composable
internal fun OwnBurnLine(d: Diary, day: LocalDate, now: ZonedDateTime, health: HealthPages, settled: Boolean, open: () -> Unit) {
    // Without the details for it, nothing is read for it either.
    if (day > now.toLocalDate() || d.restOn(day, 70.0) == null) return
    health.LoadOwnBurn(day, now, settled)
    val kg = health.weightOn(d, day)
    val rest = d.restOn(day, kg) ?: return
    val own = d.ownBurn(day, now, kg, health.activeDay(d, day, rest)?.kcal)
    HorizontalDivider()
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Open burned calories", onClick = open).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("MiraFit’s own count", fontSize = TextSize.NORMAL, lineHeight = TextSize.NORMAL_LINE)
            Hint(
                if (own.rest != null && own.active != null)
                    whole(own.rest) + " resting + " + whole(own.active) + " active = " + kcalText(own.total ?: 0.0)
                else if (health.moves.failed) "Health Connect couldn’t be read"
                else "Counting…"
            )
        }
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.overhang(Edge.END, 6.dp).size(20.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** MiraFit's count and Health Connect's beside each other. */
@Composable
private fun Compared(own: TwoParts, usual: TwoParts) {
    @Composable
    fun Line(name: String, one: String, two: String, title: Boolean = false, bold: Boolean = false) =
        Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            val size = if (title) TextSize.SMALL else TextSize.NORMAL
            val height = if (title) TextSize.SMALL_LINE else TextSize.NORMAL_LINE
            val quiet = MaterialTheme.colorScheme.onSurfaceVariant
            val weight = if (bold) FontWeight.Bold else null
            Text(name, Modifier.weight(1f), fontSize = size, lineHeight = height, fontWeight = weight)
            Text(one, Modifier.weight(1f), fontSize = size, lineHeight = height, fontWeight = weight, textAlign = TextAlign.End,
                color = if (title) MaterialTheme.colorScheme.primary else LocalContentColor.current)
            Text(two, Modifier.weight(1.2f), fontSize = size, lineHeight = height, fontWeight = weight, textAlign = TextAlign.End, color = quiet)
        }
    fun amount(value: Double?) = value?.let(::whole) ?: "—"
    Column {
        Line("kcal", "MiraFit", "Health Connect", title = true)
        Line("Resting", amount(own.rest), amount(usual.rest))
        Line("Active", amount(own.active), amount(usual.active))
        Line("Total", amount(own.total), amount(usual.total), bold = true)
    }
}

/** The averages of the days that both counts have, and how many those are. */
internal data class UsualDays(val own: TwoParts, val usual: TwoParts, val days: Int)

internal fun averages(days: List<Pair<TwoParts, TwoParts>>): UsualDays? {
    fun TwoParts.whole() = rest != null && active != null && total != null
    val both = days.filter { (own, usual) -> own.whole() && usual.whole() }
    if (both.isEmpty()) return null
    fun of(part: (Pair<TwoParts, TwoParts>) -> TwoParts) =
        TwoParts(both.map { part(it).rest!! }.average(), both.map { part(it).active!! }.average(), both.map { part(it).total!! }.average())
    return UsualDays(of { it.first }, of { it.second }, both.size)
}

/** The page that compares both counts for a day, and keeps workouts that no app recorded. */
@Composable
internal fun BurnedPage(
    d: Diary,
    shown: LocalDate,
    now: ZonedDateTime,
    health: HealthPages,
    open: (String) -> Unit,
    tell: (String, (Diary) -> Diary) -> Unit,
) {
    val today = now.toLocalDate()
    var chosen by rememberSaveable(shown) { mutableStateOf(shown.toString()) }
    val day = minOf(LocalDate.parse(chosen), today)
    var editing by remember { mutableStateOf<AddedWorkout?>(null) }
    LaunchedEffect(day, health.visit) { health.load(day, day, burnMetrics) }
    health.LoadOwnBurn(day, now)
    val kg = health.weightOn(d, day)
    val rest = d.restOn(day, kg)
    val active = health.activeDay(d, day, rest)
    val usual = health.timeline(day, day, burnMetrics).usualBurn(d, day)
    DateStrip(day, today) { chosen = minOf(it, today).toString() }
    Panel {
        Compared(d.ownBurn(day, now, kg, active?.kcal), usual)
        if (day == today) Hint("So far today. Rest grows evenly through the day.")
        if (health.moves.failed) Hint("Health Connect couldn’t be read. Check the permissions.")
    }
    if (rest == null)
        ListCard { add { SettingRow(RESTING, d.restText(day, kg)) { open(RESTING) } } }
    CardNote(GOAL_STAYS)
    if (active != null) {
        GroupTitle("Where active comes from")
        ActiveParts(active)
        leftOutText(active.leftOut)?.let { CardNote(it) }
    }
    GroupTitle("Workouts")
    ListCard {
        val added = d.workouts.orEmpty().filter { it.day == day.toString() }.sortedBy { it.start }
        for (one in active?.workouts.orEmpty()) add {
            val zone = ZoneId.systemDefault()
            ValueRow(
                WorkoutKind.of(one.workout.type)?.label ?: "Workout",
                one.workout.start.atZone(zone).toLocalTime().short() + " to " + one.workout.end.atZone(zone).toLocalTime().short() +
                    ", " + SourceNames.app(one.workout.source),
            ) {
                Text(kcalText(one.kcal))
            }
        }
        for (one in added) add {
            val start = LocalTime.parse(one.start)
            SettingRow(
                one.title + ", " + kcalText(one.kcal),
                start.short() + " to " + start.plusMinutes(one.minutes.toLong()).short() + ", added by you",
            ) {
                editing = one
            }
        }
        add {
            SettingRow("Add a workout", "One that your watch didn’t record") { editing = AddedWorkout(key = "", day = day.toString()) }
        }
    }
    CardNote("A workout you add replaces what your apps have for those minutes.")
    Averages(d, now, health)
    Passing(editing) { workout ->
        WorkoutSheet(d, workout, kg, now, health, { editing = null }) { next ->
            editing = null
            if (next == null) tell("Workout deleted") { it.copy(workouts = it.workouts.orEmpty().filter { one -> one.key != workout.key }.ifEmpty { null }) }
            else if (workout.key.isEmpty()) tell("Workout added") { it.copy(workouts = it.workouts.orEmpty() + next) }
            else if (next != workout) tell("Workout changed") { it.copy(workouts = it.workouts.orEmpty().map { one -> if (one.key == next.key) next else one }) }
        }
    }
}

/** Both counts on a usual day, by the finished days of the last two weeks. */
@Composable
private fun Averages(d: Diary, now: ZonedDateTime, health: HealthPages) {
    val today = now.toLocalDate()
    var usual by remember { mutableStateOf<UsualDays?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(today, health.visit, d.health, d.sources, d.workouts, d.rests, d.body) {
        val first = today.minusDays(USUAL_DAYS)
        health.load(first, today, burnMetrics)
        health.load(first.minusDays(60), today, setOf(HealthMetric.WEIGHT))
        health.moves.load(first.minusDays(TELLING_DAYS - 1), today, today)
        val burns = health.readings(first, today, burnMetrics)
        val weights = health.readings(first.minusDays(60), today, setOf(HealthMetric.WEIGHT))
        usual =
            withContext(Dispatchers.Default) {
                averages(
                    (1..USUAL_DAYS).map { today.minusDays(it) }.map { day ->
                        val kg = d.weightNow(day, weights)?.kg
                        d.ownBurn(day, now, kg, health.activity(d, day, d.restOn(day, kg))?.kcal) to burns.usualBurn(d, day)
                    }
                )
            }
        failed = health.moves.failed
    }
    val days = usual ?: return
    GroupTitle("A usual day")
    Panel {
        Compared(days.own, days.usual)
        Hint(
            (if (days.days == 1) "1 finished day" else "Average of ${days.days} finished days") + " of the last $USUAL_DAYS." +
                if (failed) " Some couldn’t be read." else ""
        )
    }
}

private val AddedWorkout.title
    get() = WorkoutKind.named(kind)?.label ?: "Workout"

internal fun LocalTime.short(): String = format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))

/** What a minute of a [kind] took the last time an app recorded one, when it went on for five minutes or more. */
internal fun HealthPages.lastPace(d: Diary, kind: WorkoutKind, today: LocalDate, rest: Double?): Double? =
    generateSequence(today) { it.minusDays(1) }.takeWhile { it > today.minusDays(28) && moves.knows(it) }
        .filter { moves.hasWorkout(it, kind) }
        .flatMap { day -> activity(d, day, rest)?.workouts.orEmpty().sortedByDescending { it.workout.start } }
        .firstOrNull { it.workout.type in kind.types && it.minutes >= 5 && it.kcal > 0 }
        ?.let { it.kcal / it.minutes }

private val CountedWorkout.minutes
    get() = ChronoUnit.SECONDS.between(workout.start, workout.end) / 60.0

/** Asks for a workout that no app recorded, or changes one. [done] gets null to delete it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WorkoutSheet(
    d: Diary,
    workout: AddedWorkout,
    kg: Double?,
    now: ZonedDateTime,
    health: HealthPages,
    close: () -> Unit,
    done: (AddedWorkout?) -> Unit,
) {
    val new = workout.key.isEmpty()
    val today = now.toLocalDate()
    val day = LocalDate.parse(workout.day)
    var kind by remember { mutableStateOf(WorkoutKind.named(workout.kind)) }
    var start by remember { mutableStateOf(workout.start.ifEmpty { null }?.let(LocalTime::parse)) }
    var minutes by remember { mutableStateOf(workout.minutes.takeIf { it > 0 }?.toString().orEmpty()) }
    // Until calories are typed, they follow the kind and the minutes.
    var typed by remember { mutableStateOf(if (new) null else workout.kcal.f()) }
    var choosing by remember { mutableStateOf(false) }
    var clock by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { health.moves.load(today.minusDays(27), today, today) }
    val rest = d.restOn(today, kg)
    val pace = kind?.let { one -> remember(one) { derivedStateOf { health.lastPace(d, one, today, rest) } }.value }
    val long = minutes.toIntOrNull()?.takeIf { it in 1..MOST_MINUTES }
    val worked = kind?.let { one -> long?.let { pace?.times(it) ?: kg?.let { weight -> one.kcal(weight, long) } } }
    val kcal = typed?.toDoubleOrNull() ?: worked.takeIf { typed == null }
    val end = start?.let { begin -> long?.let { day.atTime(begin).plusMinutes(it.toLong()) } }
    val late = end != null && end > now.toLocalDateTime()
    val over = end != null && end.toLocalDate() > day && !late
    AskSheet(if (new) "Add a workout" else "Change the workout", close) {
        ListCard {
            add {
                ValueRow("Kind") {
                    Box {
                        TextAction({ choosing = true }, edge = Edge.END) { Text(kind?.label ?: "Choose", fontWeight = FontWeight.Bold) }
                        DropdownMenu(choosing, { choosing = false }) {
                            for (one in WorkoutKind.entries) DropdownMenuItem({ Text(one.label) }, { kind = one; choosing = false })
                        }
                    }
                }
            }
            add {
                ValueRow("Start", day.named(today)) {
                    TextAction({ clock = true }, edge = Edge.END) { Text(start?.short() ?: "Choose", fontWeight = FontWeight.Bold) }
                }
            }
        }
        Liner {
            Input("Minutes", minutes, true, Modifier.weight(1f)) { minutes = it }
            Input("Calories", typed ?: worked?.roundToInt()?.toString().orEmpty(), true, Modifier.weight(1f), enter = Enter.CLOSE) { typed = it }
        }
        Hint(
            when {
                late -> "This would end after now."
                over -> "This goes past midnight. Add the part after midnight to the next day."
                minutes.isNotEmpty() && long == null -> "Type whole minutes, up to $MOST_MINUTES."
                typed != null && (kcal == null || kcal !in 0.0..MOST_WORKOUT) -> "Check the calories."
                typed != null -> "The calories are the ones you typed, without rest."
                kind == null || long == null -> "MiraFit works out the calories from the kind and the minutes. You can change them."
                pace != null -> "Like your last " + kind!!.label.lowercase() + ", " + ((pace * 10).roundToInt() / 10.0).f() + " kcal a minute."
                kg != null -> "Estimated from your weight and how hard this usually is, without rest."
                else -> "Type the calories. Without a weight they can’t be worked out."
            }
        )
        val fits = kind != null && start != null && long != null && kcal != null && kcal in 0.0..MOST_WORKOUT && !late && !over
        Action(if (new) "Add" else "Save", fits) {
            done(
                workout.copy(
                    key = workout.key.ifEmpty { id() }, kind = kind!!.name,
                    start = start!!.truncatedTo(ChronoUnit.MINUTES).toString(), minutes = long!!, kcal = kotlin.math.round(kcal!!),
                )
            )
        }
        if (!new) SecondAction("Delete workout") { done(null) }
    }
    if (clock) {
        val at = start ?: now.toLocalTime().minusHours(1).takeIf { day == today && now.hour > 0 } ?: LocalTime.of(18, 0)
        val picker = rememberTimePickerState(at.hour, at.minute, DateFormat.is24HourFormat(LocalContext.current))
        AlertDialog(
            onDismissRequest = { clock = false },
            title = { Text("Start") },
            text = {
                val colors = MaterialTheme.colorScheme
                TimeInput(
                    picker,
                    colors =
                        TimePickerDefaults.colors(
                            periodSelectorSelectedContainerColor = colors.primaryContainer,
                            periodSelectorSelectedContentColor = colors.onPrimaryContainer,
                        ),
                )
            },
            confirmButton = { DialogAction({ start = LocalTime.of(picker.hour, picker.minute); clock = false }) { Text("Select") } },
            dismissButton = { DialogAction({ clock = false }) { Text("Cancel") } },
        )
    }
}
