package dev.mirafit

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.roundToInt

/** A typed goal the way it is saved, or null when it can't be one. */
internal fun targetText(typed: String): String? = typed.toDoubleOrNull()?.f()?.takeIf { it.toDouble().positive() }

/** The same for a goal that is a whole number, and can be left empty. */
internal fun wholeText(typed: String, most: Int): String? =
    if (typed.isBlank()) "" else typed.toDoubleOrNull()?.takeIf { it >= 1 && it <= most }?.roundToInt()?.toString()

/** The calories in the goals for protein, carbs and fat, in that order. */
internal fun DayGoals.macroCalories(): List<Double> = listOf(protein * 4, carbs * 4, fat * 9)

/** Says whether the goals for protein, carbs and fat fit the calorie goal. Less than 2% apart is close enough. */
internal fun DayGoals.macroText(): String {
    val sum = macroCalories().sum()
    val over = sum - kcal
    return "Protein, carbs and fat add up to " + kcalText(sum) +
        if (abs(over) <= kcal * .02) "."
        else ", " + whole(abs(over)) + (if (over > 0) " over" else " under") + " your calorie goal."
}

internal fun kgText(kg: Double) = (kotlin.math.round(kg * 10) / 10).shown() + " kg"

private val thisYear = DateTimeFormatter.ofPattern("MMM d")

/** A date that is still to come. The year is only named when it could be mistaken. */
internal fun LocalDate.ahead(today: LocalDate): String =
    if (this < today.plusMonths(11)) format(thisYear) else shown()

/** An amount that is taken off, or added when it is below zero. */
internal fun signed(less: Double) = (if (less < 0) "+ " else "− ") + whole(abs(less))

/** What the Goals line in Settings says: what to eat, and below it steps and sleep. */
internal fun Diary.goalsText(today: LocalDate): String {
    val plan = planFor(today)
    val others = listOfNotNull(
        plan.steps?.let { whole(it) + " steps" },
        plan.sleep?.let { HealthMetric.SLEEP.display(it) + " sleep" },
    )
    return eatingText(plan, today) + "\n" + others.joinToString().ifEmpty { "No goals for steps and sleep yet" }
}

private fun Diary.eatingText(plan: GoalPlan, today: LocalDate): String =
    when (plan.direction) {
        null -> kcalText(goal) + ", " + grams(protein) + " protein"
        Direction.KEEP -> "Eat what you burn, " + grams(protein) + " protein"
        else ->
            whole(abs(plan.deficit)) + " kcal " + (if (plan.deficit > 0) "deficit" else "extra") + ", " +
                (weightGoal?.let { kgText(it.target) + " by " + LocalDate.parse(it.until).ahead(today) }
                    ?: (grams(protein) + " protein"))
    }

/** How far a day is from its goal for steps or sleep. */
internal fun HealthMetric.goalText(value: Double, goal: Double): String {
    val left = kotlin.math.round(goal) - kotlin.math.round(value)
    // Steps go on all day, and a night is over.
    val (soFar, missing) = if (this == HealthMetric.SLEEP) "" to " short" else " so far" to " to go"
    return display(value) + soFar + ", " + if (left <= 0) "goal met" else display(left) + missing
}

/** How the calorie goal of a day comes about, or null when it was typed. */
internal fun DayGoals.why(today: Boolean): String? {
    if (waiting) return "Without readings of what you burn, the goal stays at your last fixed one."
    val l = ledger ?: return null
    val parts = listOfNotNull(
        if (l.split) whole(l.rest) + " rest + " + whole(l.active) + " active" else whole(l.rest) + " burned",
        if (l.correction != 0.0) signed(l.correction) + " correction" else null,
        if (l.deficit != 0.0) signed(l.deficit) + (if (l.deficit > 0) " deficit" else " extra") else null,
    ).joinToString(" ")
    return parts + when {
        today && l.tonight != null -> "\nAbout " + whole(l.tonight) + " by tonight on a usual day"
        !today && l.usual -> "\nA usual day, because this one has no reading"
        else -> ""
    }
}

/** The goals of [day], as far as its readings are known. */
@Composable
internal fun HealthPages.goals(d: Diary, day: LocalDate, now: ZonedDateTime): DayGoals {
    val moves = d.planFor(day).goal == null
    val known = timeline(day.minusDays(USUAL_DAYS), day, if (moves) burnMetrics else emptySet())
    // Today's goal can change with every minute. Other days don't depend on the time.
    val minute = if (moves && day == now.toLocalDate()) now.toEpochSecond() / 60 else 0
    return remember(d, known, day, minute) { d.goalsOn(day, now, known) }
}

/** Reads what the calorie goals of [date] and today are made of. */
@Composable
internal fun LoadGoals(d: Diary, date: LocalDate, now: ZonedDateTime, health: HealthPages) {
    if (!d.goalMoves) return
    val today = now.toLocalDate()
    LaunchedEffect(date, today, health.visit) {
        // The week strip shows the goals of the days before the one that is open.
        for (day in setOf(today, date)) health.load(day.minusDays(USUAL_DAYS + 6), day, burnMetrics)
    }
    // Activity in the Diary keeps today's readings fresh. Without it, this does.
    val fiveMinutes = now.toEpochSecond() / 300
    val opened = remember { fiveMinutes }
    val hidden = d.healthLayout == DiaryHealthLayout.OFF
    LaunchedEffect(fiveMinutes) {
        if (hidden && fiveMinutes != opened) health.load(today, today, burnMetrics, force = true)
    }
}

/** A filled box for an amount, at the right end of its line. [unitWidth] is the room for the [unit] in it. */
@Composable
internal fun AmountField(
    label: String,
    saved: String,
    unit: String,
    tidy: (String) -> String?,
    width: Dp = 84.dp,
    unitWidth: Dp = 20.dp,
    large: Boolean = false,
    last: Boolean = false,
    typing: (String) -> Unit = {},
    save: (String) -> Unit,
) {
    // The box grows with large text, so four digits always fit, and leaves room for the words before it.
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    SavedInput(
        label,
        saved,
        tidy,
        num = true,
        m = Modifier.width(width * scale.coerceAtMost(1.25f) + unitWidth * scale),
        look = FieldLook.CELL,
        textStyle =
            TextStyle(
                fontSize = if (large) TextSize.PAGE else TextSize.NORMAL,
                lineHeight = if (large) TextSize.PAGE_LINE else TextSize.NORMAL_LINE,
                fontWeight = FontWeight.Bold,
            ),
        unit = unit,
        enter = if (last) Enter.CLOSE else Enter.NEXT,
        typing = typing,
        save = save,
    )
}

/** The page behind Goals in Settings. */
@Composable
internal fun GoalsPage(
    d: Diary,
    now: ZonedDateTime,
    health: HealthPages,
    open: (String) -> Unit,
    tell: (String, (Diary) -> Diary) -> Unit,
    change: ((Diary) -> Diary) -> Unit,
) {
    val today = now.toLocalDate()
    val plan = d.planFor(today)
    val goals = health.goals(d, today, now)
    val weights = health.weights(today)
    val weight = remember(d, weights, today) { d.weightNow(today, weights) }
    val follow = d.macrosFollow == true
    val colors = MaterialTheme.colorScheme
    val shades = remember(colors) { colors.threeShades() }
    val macros = goals.macroCalories()
    val others = setOf(HealthMetric.STEPS, HealthMetric.SLEEP)
    LaunchedEffect(today, health.visit) { health.load(today, today, others) }
    val readings = health.timeline(today, today, others)
    /** What stands below the name of a goal for [metric]. */
    fun note(metric: HealthMetric, goal: Double?, every: String): String =
        if (goal == null) "No goal yet" else readings.forDay(d, today, metric)?.let { metric.goalText(it.value, goal) } ?: every
    CalorieGoal(d, today, weight?.kg, { open(PLAN) }, change)
    if (plan.goal == null) {
        val burns = health.timeline(today.minusDays(USUAL_DAYS), today, burnMetrics)
        if (goals.waiting && HealthMetric.TOTAL !in burns.pending) NothingBurned(d) { open(HEALTH) }
    }
    OwnGoalLine(d, goals.ledger, now, health, tell)
    ListCard {
        add {
            ValueRow("Steps", note(HealthMetric.STEPS, plan.steps, "Every day")) {
                AmountField("Steps", plan.steps?.f().orEmpty(), "", { wholeText(it, 100_000) }, 96.dp, 0.dp) { typed ->
                    change { it.withPlan(today) { copy(steps = typed.toDoubleOrNull()) } }
                }
            }
        }
        add {
            WideValueRow("Sleep", note(HealthMetric.SLEEP, plan.sleep, "Every night"), 240.dp) {
                val minutes = plan.sleep?.roundToInt()
                fun set(hours: Int?, rest: Int?) = change {
                    it.withPlan(today) {
                        val old = sleep?.roundToInt() ?: 0
                        copy(sleep = ((hours ?: (old / 60)) * 60 + (rest ?: (old % 60))).takeIf { all -> all > 0 }?.toDouble())
                    }
                }
                fun part(most: Int) = { typed: String ->
                    if (typed.isBlank()) "" else typed.toIntOrNull()?.takeIf { it in 0..most }?.toString()
                }
                AmountField("Sleep hours", minutes?.div(60)?.toString().orEmpty(), "h", part(23), 48.dp, 16.dp) {
                    set(it.toIntOrNull() ?: 0, null)
                }
                Spacer(Modifier.width(8.dp))
                AmountField("Sleep minutes", minutes?.rem(60)?.toString().orEmpty(), "min", part(59), 48.dp, 32.dp) {
                    set(null, it.toIntOrNull() ?: 0)
                }
            }
        }
    }
    ListCard {
        add {
            SwitchRow("Macros follow the calories", "Fat, carbs and fiber set themselves", follow) { on ->
                change { it.copy(macrosFollow = on) }
            }
        }
        if (plan.goal != null)
            add {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth().height(8.dp).clip(BarShape), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        macros.forEachIndexed { i, kcal ->
                            Box(Modifier.weight((kcal / macros.sum()).toFloat().coerceAtLeast(.01f)).fillMaxHeight().background(shades[i]))
                        }
                    }
                    Hint(goals.macroText())
                }
            }
        @Composable
        fun Amount(name: String, shade: Int?, note: String?, field: @Composable RowScope.() -> Unit) {
            CardRow(Modifier.findable(name), room = 7.dp) {
                // The marks belong to the bar above, which only a fixed goal has.
                if (plan.goal != null) {
                    Box(Modifier.size(9.dp).background(shade?.let { shades[it] } ?: Color.Transparent, BarShape))
                    Spacer(Modifier.width(11.dp))
                }
                Words(name, note)
                Spacer(Modifier.width(12.dp))
                field()
            }
        }
        fun share(i: Int) = "${(macros[i] / macros.sum() * 100).roundToInt()}% of calories"
        fun typed(name: String, i: Int?, rule: String, amount: Double, last: Boolean = false, set: Diary.(Double) -> Diary) = add {
            Amount(name, i, if (follow) rule else i?.let(::share)) {
                if (follow) Text(grams(amount), fontWeight = FontWeight.Bold)
                else AmountField("$name (g)", amount.f(), "g", ::targetText, last = last) { text -> change { it.set(text.toDouble()) } }
            }
        }
        add {
            val perKg = weight?.let { ", " + (d.protein / it.kg * 10).roundToInt() / 10.0 + " g per kg" }.orEmpty()
            Amount("Protein", 0, if (follow) "Same every day$perKg" else share(0)) {
                AmountField("Protein (g)", d.protein.f(), "g", ::targetText, last = follow) { text ->
                    change { it.copy(protein = text.toDouble()) }
                }
            }
        }
        typed("Carbs", 1, "What is left", goals.carbs) { copy(carbohydrateGoal = it) }
        typed("Fat", 2, "30% of the calories", goals.fat) { copy(fatGoal = it) }
        typed("Fiber", null, "14 g for every 1,000 kcal", goals.fiber, last = true) { copy(fiberGoal = it) }
    }
    Panel {
        Subheading("What the colors mean")
        Hint("Calories, carbs and fat. Finished days are green up to the goal.")
        Samples(
            Triple("Below 85%", .55f, Intake.OPEN),
            Triple("From 85%", .9f, Intake.APPROACHING),
            Triple("Over goal", 1f, Intake.ABOVE),
        )
        Spacer(Modifier.height(2.dp))
        Hint("Protein and fiber" + if (plan.steps != null || plan.sleep != null) ", steps and sleep" else "")
        Samples(Triple("Still to go", .55f, Intake.BUILDING), Triple("Goal met", 1f, Intake.REACHED), null)
    }
}

/** Offers to let the goal go by MiraFit's own count, as long as it still goes by Health Connect's. */
@Composable
private fun OwnGoalLine(d: Diary, old: Ledger?, now: ZonedDateTime, health: HealthPages, tell: (String, (Diary) -> Diary) -> Unit) {
    val today = now.toLocalDate()
    var asks by remember { mutableStateOf(false) }
    val switched = remember(d, today) { if (d.canUseOwnGoal(today)) d.withOwnGoal(today) else null }
    val new = switched?.let { health.goals(it, today, now).ledger }
    if (new != null)
        ListCard { add { SettingRow("Use MiraFit’s count", "Your goal still goes by Health Connect’s calories") { asks = true } } }
    Passing(new.takeIf { asks }) { ledger ->
        GoalStep(old, ledger, { asks = false }) {
            asks = false
            tell("Your goal now goes by MiraFit’s count") { it.withOwnGoal(today) }
        }
    }
}

/** The weights of the last two months, read when a page needs them. */
@Composable
internal fun HealthPages.weights(today: LocalDate): HealthTimeline {
    val from = today.minusDays(60)
    LaunchedEffect(today, visit) { load(from, today, setOf(HealthMetric.WEIGHT)) }
    return timeline(from, today, setOf(HealthMetric.WEIGHT))
}

/** The calorie goal is either typed or goes by the weight. Only what belongs to the choice stands below it. */
@Composable
private fun CalorieGoal(
    d: Diary,
    today: LocalDate,
    now: Double?,
    open: () -> Unit,
    change: ((Diary) -> Diary) -> Unit,
) {
    val typed = d.planFor(today).goal
    // The first time, By weight has to know the direction. Until then the typed goal holds.
    var asking by remember(typed == null) { mutableStateOf(false) }
    val fixed = typed != null && !asking
    ListCard {
        add {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Subheading("Calorie goal")
                Chips(listOf("Fixed", "By weight"), if (fixed) 0 else 1) { i ->
                    asking = i == 1 && !d.hadGoalByWeight(today)
                    if (!asking) change { if (i == 0) it.withFixedGoal(today) else it.withGoalByWeight(today, now) }
                }
                Hint(if (fixed) "The same number every day." else "It follows what you burn each day, to bring you to the weight you want.")
            }
        }
        when {
            typed == null -> add { WeightGoalLine(d, today, now, open) }
            asking ->
                add {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Do you want to lose, keep, or gain weight?")
                        Chips(Direction.entries.map { it.label }, -1) { i ->
                            change { it.withDirection(today, now, Direction.entries[i]) }
                        }
                        Hint("Until you choose, your goal stays at " + kcalText(typed) + ".")
                    }
                }
            else ->
                add {
                    BoxWithConstraints {
                        // Beside the large number a narrow screen has no room for the word. The card says it already.
                        val room = maxWidth >= 280.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
                        ValueRow(if (room) "Calories" else "") {
                            AmountField("Calories", typed.f(), "kcal", ::targetText, 128.dp, 40.dp, large = true) { text ->
                                change { it.withPlan(today) { copy(goal = text.toDouble()) } }
                            }
                        }
                    }
                }
        }
    }
}

/** The name of the two answers below a weight goal. */
internal const val OFF_THE_PLAN = "When you’re off the plan"

/** The weight goal in short. A tap opens it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WeightGoalLine(d: Diary, today: LocalDate, now: Double?, open: () -> Unit) {
    val plan = d.planFor(today)
    val goal = d.weightGoal
    val losing = plan.deficit > 0
    val daily = whole(abs(plan.deficit)) + " kcal " + if (losing) "deficit a day" else "extra a day"
    Column(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Change the plan", onClick = open)
            .semantics { testTag = "Plan" }
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Hint(PLAN)
                Heading(
                    when {
                        plan.direction == Direction.KEEP -> "Keep your weight"
                        goal == null -> daily.replaceFirstChar(Char::uppercase)
                        now != null && goal.reached(now) -> "You reached " + kgText(goal.target)
                        else -> kgText(goal.target) + " by " + LocalDate.parse(goal.until).ahead(today)
                    }
                )
            }
            LeadsOn()
        }
        when {
            plan.direction == Direction.KEEP -> Hint("Your calorie goal is what you burn.")
            goal == null -> Hint("About " + perWeek(plan.deficit) + " a week. Add a target weight and a date.")
            else -> {
                val all = abs(goal.kg - goal.target)
                val done = (if (goal.losing) goal.kg - (now ?: goal.kg) else (now ?: goal.kg) - goal.kg).coerceAtLeast(0.0)
                Box(
                    Modifier.fillMaxWidth().height(6.dp).clip(BarShape)
                        .background(MaterialTheme.colorScheme.track)
                ) {
                    Box(
                        Modifier.fillMaxHeight().fillMaxWidth((done / all).coerceIn(0.0, 1.0).toFloat()).clip(BarShape)
                            .background(MaterialTheme.colorScheme.primary)
                    )
                }
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Hint((kotlin.math.round(done * 10) / 10).shown() + " of " + kgText(all) + if (goal.losing) " lost" else " gained")
                    Hint(daily)
                }
            }
        }
    }
}

/** Says that the goal can't follow what is burned yet, and leads to where that can be changed. */
@Composable
private fun NothingBurned(d: Diary, open: () -> Unit) =
    ListCard {
        add { SettingRow("No burned calories yet", "Until they arrive, the goal stays at " + kcalText(d.goal), warning = true, open = open) }
    }

/** What a deficit of [kcal] a day comes to in a week. */
internal fun perWeek(kcal: Double) = (abs(kcal) * 7 / KCAL_PER_KG).shown() + " kg"

/** The parts that add up to the goal of a day, each with its name. */
internal fun Ledger.parts(today: Boolean): List<Pair<String, String>> {
    val usualDay = if (usual) ", usual day" else ""
    return listOfNotNull(
        if (!split) "Burned" + (if (today) ", usual day" else usualDay) to whole(rest)
        else "Rest" + (if (today) ", whole day" else usualDay) to whole(rest),
        if (split) "Active" + (if (today) " so far" else usualDay) to "+ " + whole(active) else null,
        if (correction != 0.0) "Correction from your weight" to signed(correction) else null,
        if (deficit != 0.0) (if (deficit > 0) "Deficit" else "Extra") to signed(deficit) else null,
    )
}

/** The sum behind the goal of a day, one part on each line. */
@Composable
internal fun LedgerLines(l: Ledger, today: Boolean) {
    val c = MaterialTheme.colorScheme
    @Composable
    fun Line(name: String, amount: String, sum: Boolean = false) {
        Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
            Text(
                name,
                Modifier.weight(1f).padding(end = 8.dp),
                fontSize = TextSize.SMALL,
                lineHeight = TextSize.SMALL_LINE,
                fontWeight = if (sum) FontWeight.Bold else null,
                color = if (sum) c.onSurface else c.onSurfaceVariant,
            )
            Text(amount, fontSize = TextSize.SMALL, lineHeight = TextSize.SMALL_LINE, fontWeight = FontWeight.Bold)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        l.parts(today).forEach { (name, amount) -> Line(name, amount) }
        InnerLine()
        Line("Daily goal", kcalText(l.goal), sum = true)
    }
}

/** The page behind the weight goal: the target, the date, and the deficit that follows from both. */
@Composable
internal fun PlanPage(
    d: Diary,
    now: ZonedDateTime,
    health: HealthPages,
    open: (String) -> Unit,
    tell: (String, (Diary) -> Diary) -> Unit,
    change: ((Diary) -> Diary) -> Unit,
) {
    val today = now.toLocalDate()
    val plan = d.planFor(today)
    // A fixed calorie goal has no use for this page.
    val direction = plan.direction ?: return
    val weights = health.weights(today)
    val weight = remember(d, weights, today) { d.weightNow(today, weights) }
    val kg = weight?.kg
    LaunchedEffect(today, health.visit) { health.load(today.minusDays(USUAL_DAYS), today, burnMetrics) }
    val burns = health.timeline(today.minusDays(USUAL_DAYS), today, burnMetrics)
    val usual = remember(d, burns, today) { GoalDays(d, burns, now).usual(today) }
    var wrongSide by remember(direction) { mutableStateOf(false) }
    var tooMuch by remember(direction) { mutableStateOf(false) }
    var calendar by remember { mutableStateOf(false) }
    val sign = LocalSaveSign.current
    Panel {
        Chips(Direction.entries.map { it.label }, direction.ordinal) { i ->
            val turn = { it: Diary -> it.withDirection(today, kg, Direction.entries[i]) }
            // The target belongs to the old direction. Nothing else here would say that it is gone.
            if (d.weightGoal != null && turn(d).weightGoal == null) tell("Target weight removed", turn) else change(turn)
        }
        Hint(
            when (direction) {
                Direction.LOSE -> "Your calorie goal is what you burn, minus the deficit."
                Direction.KEEP -> "Your calorie goal is what you burn."
                Direction.GAIN -> "Your calorie goal is what you burn, plus the extra."
            }
        )
    }
    if (usual == null && HealthMetric.TOTAL !in burns.pending)
        NothingBurned(d) { open(HEALTH) }
    ListCard {
        add {
            if (kg == null)
                ValueRow("Weight now", "Type it once, or connect a scale") {
                    AmountField("Weight now", "", "kg", ::weightText, 84.dp, 34.dp) { typed ->
                        change { it.recordWeight(today, typed.toDouble()) }
                    }
                }
            else
                ValueRow(
                    "Weight now",
                    if (weight.last > today.minusDays(7)) "Average of the last 7 days" else "From " + weight.last.shown(),
                ) {
                    Text(kgText(kg), fontWeight = FontWeight.Bold)
                }
        }
        if (direction != Direction.KEEP) {
            val losing = direction == Direction.LOSE
            val goal = d.weightGoal
            if (kg != null) {
                add {
                    fun fits(typed: String) = weightText(typed)?.takeIf { (it.toDouble() < kg) == losing && it.toDouble() != kg }
                    ValueRow(
                        "Target weight",
                        if (wrongSide) (if (losing) "Below " else "Above ") + kgText(kg) else if (goal == null) "If you like" else null,
                    ) {
                        AmountField(
                            "Target weight",
                            goal?.target?.f().orEmpty(),
                            "kg",
                            { if (it.isBlank()) "" else fits(it) },
                            84.dp,
                            34.dp,
                            last = true,
                            typing = { wrongSide = weightText(it) != null && fits(it) == null },
                        ) { typed ->
                            change {
                                if (typed.isEmpty()) it.copy(weightGoal = null) else it.withTarget(today, kg, typed.toDouble())
                            }
                        }
                    }
                }
                add {
                    val until = goal?.let { LocalDate.parse(it.until) }
                    when {
                        goal == null || until == null -> ValueRow("Reach it by", "Type a target weight first") {}
                        goal.reached(kg) -> ValueRow("You reached it", "Choose Keep, or type a new target weight") {}
                        else ->
                            ValueRow(
                                "Reach it by",
                                when {
                                    until <= today -> "This day has passed. Pick a new one"
                                    abs(plan.deficit) >= MOST_DEFICIT -> "The soonest, at " + kcalText(MOST_DEFICIT) + " a day"
                                    else -> null
                                },
                            ) {
                                TextAction({ calendar = true }, edge = Edge.END) { Text(until.shown(), fontWeight = FontWeight.Bold) }
                            }
                    }
                    if (calendar && until != null)
                        DayCalendar(maxOf(until, today.plusDays(1)), close = { calendar = false }, first = today.plusDays(1)) { day ->
                            sign.expect()
                            change { it.withUntil(today, kg, day) }
                        }
                }
            }
            add {
                val name = if (losing) "Deficit a day" else "Extra a day"
                fun deficit(typed: String) = if (losing) typed.toDouble() else -typed.toDouble()
                /** A deficit moves the target, which has to stay a weight that somebody can have. */
                fun fits(typed: String) =
                    goal == null || kg == null || !goal.ahead(today, kg) || goal.targetWith(today, kg, deficit(typed)) != null
                fun tidy(typed: String) = wholeText(typed, MOST_DEFICIT.toInt())?.ifEmpty { null }
                ValueRow(name, if (tooMuch) "Too much until this date" else null) {
                    AmountField(
                        name,
                        abs(plan.deficit).f(),
                        "kcal",
                        { typed -> tidy(typed)?.takeIf(::fits) },
                        84.dp,
                        34.dp,
                        last = true,
                        typing = { typed -> tooMuch = tidy(typed)?.let(::fits) == false },
                    ) { typed ->
                        change { it.withDeficit(today, kg, deficit(typed)) }
                    }
                }
            }
        }
    }
    if (direction != Direction.KEEP) {
        val eat = usual?.let { it.total - plan.correction - plan.deficit }
        val goal = d.weightGoal?.takeIf { kg != null && it.ahead(today, kg) }
        CardNote(
            "About " + perWeek(plan.deficit) + " a week" +
                (eat?.let { ", and about " + kcalText(it.coerceAtLeast(0.0)) + " to eat on a usual day" }.orEmpty()) + "." +
                when {
                    goal == null -> ""
                    direction == Direction.LOSE -> " The deficit comes from the target and the date. Change it, and the target follows."
                    else -> " The extra comes from the target and the date. Change it, and the target follows."
                }
        )
        paceWarning(plan.deficit, eat, goal?.target)?.let { Box(Modifier.padding(horizontal = 16.dp)) { Problem(it) } }
        if (d.weightGoal != null) {
            GroupTitle(OFF_THE_PLAN)
            ListCard {
                add {
                    ChoiceRow("Ask me", "Once a week, with a new deficit or a later date to choose from", d.planSelf != true) {
                        change { it.copy(planSelf = null) }
                    }
                }
                add {
                    ChoiceRow("Adjust by itself", "Once a week, and you can take it back", d.planSelf == true) {
                        change { it.copy(planSelf = true) }
                    }
                }
            }
            CardNote(
                "Only when your average weight was more than 0.5 kg off for two weeks. If catching up takes more than " +
                    "$FASTEST kg a week, the date moves instead."
            )
        }
    }
}

/** A typed weight the way it is saved, or null when it can't be one. */
internal fun weightText(typed: String): String? = typed.toDoubleOrNull()?.takeIf { it in WEIGHTS }?.f()

/** A target below this is too light for almost every adult, however tall. */
private const val LIGHT = 40.0

/** Says when a plan is harder than is good. [eat] is what it leaves to eat on a usual day, and [target] the weight by its date. */
internal fun paceWarning(deficit: Double, eat: Double?, target: Double? = null): String? {
    val reason = when {
        deficit <= 0 ->
            return if (-deficit * 7 / KCAL_PER_KG <= FASTEST) null
            else "That is gaining faster than $FASTEST kg a week. Pick " + (if (target == null) "" else "a later date or ") + "less extra a day."
        target != null && target < LIGHT ->
            return "Below " + kgText(LIGHT) + " is underweight for almost every adult. Pick a higher target or a smaller deficit."
        eat != null && eat < 1200 -> "That leaves less than 1,200 kcal to eat."
        deficit * 7 / KCAL_PER_KG > FASTEST -> "That is faster than $FASTEST kg a week."
        else -> return null
    }
    return reason + if (target == null) " Pick a smaller deficit." else " Pick a later date or a smaller deficit."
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
                        .background(MaterialTheme.colorScheme.track)
                        .clearAndSetSemantics {}
                ) {
                    Box(
                        Modifier.fillMaxHeight().fillMaxWidth(filled).clip(BarShape)
                            .background(intakeColor(state, bar = true))
                    )
                }
                Text(text, fontSize = TextSize.SMALL, lineHeight = TextSize.SMALL_LINE, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
