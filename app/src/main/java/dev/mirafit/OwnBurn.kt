package dev.mirafit

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

// MiraFit's own count of the burned calories, without any screen: rest by a formula, and activity from single records in
// an order of apps. From the day [Diary.ownFrom] on it is what the Diary, Reports, and the widgets show. Days before it
// keep Health Connect's numbers. The calorie goal goes by it once that was confirmed, see [GoalPlan.own].

/** What the formulas for rest need besides the weight. What was typed goes before what was read from Health Connect. */
data class Body(
    val cm: Double? = null,
    val born: String? = null,
    val sex: String? = null,
    val readCm: Double? = null,
    val readFat: Double? = null,
) {
    internal val height
        get() = cm ?: readCm

    fun check() {
        born?.let { LocalDate.parse(it) }
        require(
            listOfNotNull(cm, readCm).all { it in HEIGHTS } && (readFat == null || readFat in BODY_FATS) &&
                (sex == null || sex == FEMALE || sex == MALE)
        ) {
            "Check your details"
        }
    }
}

internal const val FEMALE = "FEMALE"
internal const val MALE = "MALE"

/** From 3 ft to 8 ft 11 in. */
internal val HEIGHTS = 90.0..272.0
internal val BODY_FATS = 2.0..75.0
internal val OWN_RESTS = 500.0..6000.0

/** How rest is worked out from the day [from] on. Days before the first one of these go by it too. */
data class RestPlan(
    val from: String = "",
    val by: String? = null,
    val own: Double? = null,
    val fat: Double? = null,
) {
    internal val formula
        get() = RestBy.entries.firstOrNull { it.name == by } ?: RestBy.MIFFLIN

    fun check() {
        LocalDate.parse(from)
        require((own == null || own in OWN_RESTS) && (fat == null || fat in BODY_FATS)) { "Check the resting calories" }
    }
}

internal enum class RestBy(val title: String, val needs: String) {
    MIFFLIN("Mifflin-St Jeor", "From weight, height, age and sex"),
    HARRIS("Harris-Benedict (revised)", "From weight, height, age and sex"),
    KATCH("Katch-McArdle", "From weight and body fat"),
    OWN("My own number", "Stays the same when your weight changes"),
}

internal fun Diary.restPlan(day: LocalDate): RestPlan =
    rests.orEmpty().let { all -> all.lastOrNull { it.from <= day.toString() } ?: all.firstOrNull() } ?: RestPlan()

/** Changes how rest is worked out from [today] on. */
internal fun Diary.withRest(today: LocalDate, change: RestPlan.() -> RestPlan): Diary {
    val now = restPlan(today)
    val next = now.change()
    if (next == now) return this
    val from = today.toString()
    return copy(rests = rests.orEmpty().filter { it.from < from } + next.copy(from = from))
}

/** The body fat that counts on a [day]. */
internal fun Diary.fatOn(day: LocalDate): Double? = restPlan(day).fat ?: body?.readFat

/** The chosen formula, or the default until the number that it alone needs is there. */
private fun Diary.usedFormula(day: LocalDate): RestBy {
    val plan = restPlan(day)
    val ready =
        when (plan.formula) {
            RestBy.OWN -> plan.own != null
            RestBy.KATCH -> fatOn(day) != null
            else -> true
        }
    return if (ready) plan.formula else RestBy.MIFFLIN
}

/** The calories of a whole day at rest with a weight of [kg], or null while something for it is missing. */
internal fun Diary.restOn(day: LocalDate, kg: Double?, by: RestBy = usedFormula(day)): Double? {
    if (by == RestBy.OWN) return restPlan(day).own
    if (kg == null) return null
    if (by == RestBy.KATCH) return fatOn(day)?.let { 370 + 21.6 * kg * (1 - it / 100) }
    val cm = body?.height ?: return null
    val age = body.born?.let { ChronoUnit.YEARS.between(LocalDate.parse(it), day) } ?: return null
    val male = (body.sex ?: return null) == MALE
    val rest =
        if (by == RestBy.MIFFLIN) 10 * kg + 6.25 * cm - 5 * age + (if (male) 5 else -161)
        else if (male) 88.362 + 13.397 * kg + 4.799 * cm - 5.677 * age
        else 447.593 + 9.247 * kg + 3.098 * cm - 4.330 * age
    return rest.takeIf { it > 0 }
}

/** The apps of a reading: [apps] come first and in this order, any others after them, and those in [off] not at all. */
data class AppOrder(val apps: List<String>? = null, val off: Set<String>? = null) {
    /** Every app in [known] and every one that was put in order, also those that don't count. */
    internal fun all(known: Collection<String>): List<String> =
        apps.orEmpty().distinct().let { first -> first + usualOrder(known.toSet() - first.toSet()) }

    internal fun used(known: Collection<String>): List<String> = all(known).filter { it !in off.orEmpty() }
}

/** The watch first and the phone last, because a phone doesn't come along everywhere. */
internal fun usualOrder(apps: Collection<String>): List<String> =
    apps.sortedWith(
        compareBy({ if (it == ZEPP) 0 else if (isPhone(it)) 2 else 1 }, { SourceNames.app(it).lowercase() }, { it })
    )

internal const val ZEPP = "com.huami.watch.hmwatchmanager"
internal const val THIS_PHONE = "This phone"

private fun isPhone(app: String) = SourceNames.app(app) == THIS_PHONE

/** Where readings come from, from the day [from] on. Without an order a reading is taken as usual. */
data class SourcePlan(
    val from: String = "",
    val steps: AppOrder? = null,
    val active: AppOrder? = null,
    val sleep: AppOrder? = null,
    val weight: AppOrder? = null,
) {
    fun check() {
        LocalDate.parse(from)
    }

    internal operator fun get(metric: HealthMetric): AppOrder? =
        when (metric) {
            HealthMetric.STEPS -> steps
            HealthMetric.ACTIVE, HealthMetric.WORKOUT -> active
            HealthMetric.SLEEP -> sleep
            HealthMetric.WEIGHT -> weight
            HealthMetric.TOTAL -> null
        }
}

/** The order for a [metric] on a [day]. Days before the first plan are read as usual. */
internal fun List<SourcePlan>?.order(day: LocalDate, metric: HealthMetric): AppOrder? =
    orEmpty().lastOrNull { it.from <= day.toString() }?.get(metric)

/** Takes a reading in another [order] from [today] on, or as usual when it is null. */
internal fun Diary.withOrder(today: LocalDate, metric: HealthMetric, order: AppOrder?): Diary {
    val from = today.toString()
    val before = sources.orEmpty().filter { it.from < from }
    val now = sources.orEmpty().lastOrNull { it.from <= from } ?: SourcePlan()
    val next =
        when (metric) {
            HealthMetric.STEPS -> now.copy(steps = order)
            HealthMetric.ACTIVE, HealthMetric.WORKOUT -> now.copy(active = order)
            HealthMetric.SLEEP -> now.copy(sleep = order)
            HealthMetric.WEIGHT -> now.copy(weight = order)
            HealthMetric.TOTAL -> return this
        }
    // Going back to what held yesterday leaves nothing behind.
    val same = next.copy(from = "") == (before.lastOrNull() ?: SourcePlan()).copy(from = "")
    return copy(sources = (if (same) before else before + next.copy(from = from)).ifEmpty { null })
}

/** A workout that the watch wasn't told about, written down afterwards. */
data class AddedWorkout(
    val key: String = id(),
    val day: String = "",
    val start: String = "",
    val minutes: Int = 0,
    val kind: String = "",
    val kcal: Double = 0.0,
) {
    fun check() {
        LocalDate.parse(day)
        LocalTime.parse(start)
        require(key.isNotEmpty() && kind.isNotBlank() && minutes in 1..MOST_MINUTES && kcal in 0.0..MOST_WORKOUT) { "Check the workout" }
    }

    internal fun piece(zone: ZoneId): EnergyPiece {
        val from = LocalDate.parse(day).atTime(LocalTime.parse(start)).atZone(zone).toInstant()
        return EnergyPiece(from, from.plusSeconds(minutes * 60L), ADDED, kcal)
    }
}

internal const val MOST_MINUTES = 720
internal const val MOST_WORKOUT = 10_000.0

/** The source of what was added by hand. */
internal const val ADDED = "added"

/**
 * A kind of workout. [met] is how many times the energy of sitting still it takes, from the 2024 Adult Compendium of
 * Physical Activities, and [types] are Health Connect's numbers for it.
 */
internal enum class WorkoutKind(val label: String, val met: Double, vararg val types: Int) {
    INDOOR_CYCLING("Indoor cycling", 6.8, 5),
    CYCLING("Cycling", 7.0, 4),
    WALKING("Walking", 3.8, 53),
    RUNNING("Running", 8.5, 33, 34),
    HIKING("Hiking", 6.0, 21),
    STRENGTH("Strength training", 3.5, 45, 55, 8),
    INTERVALS("Interval training", 7.0, 20, 6),
    ELLIPTICAL("Elliptical", 5.0, 60),
    ROWING("Rowing machine", 5.0, 61),
    STAIRS("Stair machine", 9.3, 59, 44),
    SWIMMING("Swimming", 5.8, 49, 48),
    YOGA("Yoga", 2.3, 57),
    PILATES("Pilates", 2.8, 27),
    BADMINTON("Badminton", 5.5, 1),
    CRICKET("Cricket", 4.8, 9),
    FOOTBALL("Football (soccer)", 7.0, 41),
    TENNIS("Tennis", 6.8, 51),
    TABLE_TENNIS("Table tennis", 4.0, 50),
    BASKETBALL("Basketball", 7.5, 3),
    VOLLEYBALL("Volleyball", 4.0, 52),
    ;

    /** Calories on top of rest. */
    fun kcal(kg: Double, minutes: Int): Double = (met - 1) * kg * minutes / 60

    companion object {
        fun of(type: Int): WorkoutKind? = entries.firstOrNull { type in it.types }

        fun named(name: String): WorkoutKind? = entries.firstOrNull { it.name == name }
    }
}

/** An amount that one app wrote for a stretch of time. [shared] is when Health Connect got it. */
internal data class EnergyPiece(
    val start: Instant,
    val end: Instant,
    val source: String,
    val value: Double,
    val shared: Instant = end,
) {
    val seconds
        get() = Duration.between(start, end).seconds
}

/** A workout that an app recorded. */
internal data class RecordedWorkout(val start: Instant, val end: Instant, val source: String, val type: Int)

/** What the apps wrote about movement in some days. */
internal data class MoveRecords(
    val active: List<EnergyPiece> = emptyList(),
    val total: List<EnergyPiece> = emptyList(),
    val workouts: List<RecordedWorkout> = emptyList(),
    val steps: List<EnergyPiece> = emptyList(),
)

/** The stretches of time that already count. */
private class Covered {
    private val parts = java.util.TreeMap<Long, Long>()

    /** Adds a stretch, and says how much of it was still free. */
    fun add(from: Long, until: Long): Long {
        var start = from
        var end = until
        var taken = 0L
        var next = parts.floorEntry(until)
        while (next != null && next.value >= from) {
            taken += (minOf(until, next.value) - maxOf(from, next.key)).coerceAtLeast(0)
            start = minOf(start, next.key)
            end = maxOf(end, next.value)
            parts.remove(next.key)
            next = parts.floorEntry(until)
        }
        parts[start] = end
        return until - from - taken
    }

    /** Adds a [piece] as far as it lies between [from] and [until], and returns its amount for the time that was free. */
    fun take(piece: EnergyPiece, from: Instant, until: Instant): Double {
        val start = maxOf(piece.start, from).toEpochMilli()
        val end = minOf(piece.end, until).toEpochMilli()
        if (end <= start) return 0.0
        return piece.value * add(start, end) / (piece.end.toEpochMilli() - piece.start.toEpochMilli())
    }
}

/** With an order for steps, an app stays out of the time that one before it recorded, and out of this much before and after. */
internal const val APART_MINUTES = 15L

/** For calories, an app stays out of each block in which one before it recorded something. Zepp's steps come in such blocks. */
internal const val BLOCK_MINUTES = 10L

/** A longer record of steps is a sum, and doesn't tell when someone walked. */
private const val LONGEST_WALK = 2 * 3600L

private fun List<EnergyPiece>.walks() = filter { it.value > 0 && it.seconds <= LONGEST_WALK }

// From when until when a record holds the other apps back, in milliseconds.

private fun withMinutesAround(piece: EnergyPiece): Pair<Long, Long> =
    Duration.ofMinutes(APART_MINUTES).toMillis().let { piece.start.toEpochMilli() - it to piece.end.toEpochMilli() + it }

private fun inWholeBlocks(piece: EnergyPiece): Pair<Long, Long> {
    val block = Duration.ofMinutes(BLOCK_MINUTES).toMillis()
    return Math.floorDiv(piece.start.toEpochMilli(), block) * block to -Math.floorDiv(-piece.end.toEpochMilli(), block) * block
}

/** What counts of a record of an app. [kind] is the place of its list among those of the app, from 0 on. */
private class Counted(val app: String, val kind: Int, val value: Double)

private fun List<Counted>.byApp(): Map<String, Double> = groupingBy { it.app }.fold(0.0) { sum, next -> sum + next.value }

/**
 * Counts every moment between [from] and [until] once. What was [added] by hand comes first and holds for its own minutes.
 * Then comes each of the [apps] with its kinds of records, the first ones first. Two apps cut the same walk into different
 * times, so a record holds the apps after it back for all the time that [reach] gives it.
 */
private fun countApart(
    added: List<EnergyPiece>,
    apps: List<List<List<EnergyPiece>>>,
    from: Instant,
    until: Instant,
    reach: (EnergyPiece) -> Pair<Long, Long>,
): List<Counted> {
    val taken = Covered()
    fun count(pieces: List<EnergyPiece>, kind: Int = 0) =
        pieces.filter { it.end > from && it.start < until }.sortedBy { it.start }.map { Counted(it.source, kind, taken.take(it, from, until)) }
    return count(added) +
        apps.flatMap { kinds ->
            // Zero is nothing recorded, such as from a watch that lies on a table.
            val records = kinds.map { all -> all.filter { it.value > 0 } }
            val counted = records.flatMapIndexed { kind, pieces -> count(pieces, kind) }
            for (piece in records.flatten()) reach(piece).let { (start, end) -> taken.add(start, end) }
            counted
        }
}

// Calories from steps. To change what a step takes, change one of these two numbers and raise COUNT_RULE in OwnDays.kt.

/** What walking takes on top of rest, in joules for each kilogram and meter: the average of 18 studies, 2.4 ± 0.4. */
internal const val WALKING = 2.4

/** How long a step is, as a part of the height. */
internal const val STEP_LENGTH = .414

/** The calories of one step on top of rest. An adult of average size stands in for a weight or a height that is missing. */
internal fun stepKcal(kg: Double?, cm: Double?): Double = WALKING * (kg ?: 70.0) * STEP_LENGTH * (cm ?: 170.0) / 100 / 4184

/** Google Fit. It passes on the steps of the phone and the watch, so they are there already. */
private const val COPIES_STEPS = "com.google.android.apps.fitness"

/** What an app's records of total calories hold. */
internal enum class Totals {
    /** Only movement, although they are called total. They count as activity. */
    MOVEMENT,
    WITH_REST,
    UNCLEAR,
}

/** Shorter records are rounded too much to compare them with rest. */
private const val TELLING_SECONDS = 180L

/**
 * Whether the total calories of one app are only movement. With rest in them no record could be far below rest, which is
 * [rest] for a whole day. The [day] itself says it first, in case the app has changed what it writes, and then [around].
 */
internal fun totalsOf(day: List<EnergyPiece>, around: List<EnergyPiece>, rest: Double): Totals {
    fun List<EnergyPiece>.telling() = filter { it.seconds >= TELLING_SECONDS }
    fun List<EnergyPiece>.low() = count { it.value / it.seconds < .7 * rest / 86400 }
    // Nobody moves for half a day without an easy minute, so that much time has rest in it.
    fun List<EnergyPiece>.restIn() =
        low() == 0 && Covered().let { covered -> sumOf { covered.add(it.start.epochSecond, it.end.epochSecond) } } > 43_200
    val own = day.telling()
    val all = around.telling()
    return when {
        own.low() >= 3 -> Totals.MOVEMENT
        own.restIn() -> Totals.WITH_REST
        all.low() >= 3 && all.low() * 10 >= all.size -> Totals.MOVEMENT
        all.restIn() -> Totals.WITH_REST
        else -> Totals.UNCLEAR
    }
}

/** A recorded workout with the calories that count for it. */
internal data class CountedWorkout(val workout: RecordedWorkout, val kcal: Double)

/** The activity of a day by app, in the order in which they count. */
internal data class ActiveDay(
    val parts: Map<String, Double>,
    /** How much of each part was worked out from steps. */
    val fromSteps: Map<String, Double> = emptyMap(),
    val workouts: List<CountedWorkout> = emptyList(),
    /** Every app that could count, and when it last shared something. */
    val apps: Map<String, Instant> = emptyMap(),
    /** Apps whose totals are left out, because rest is in them or it can't be told. */
    val leftOut: Map<String, Totals> = emptyMap(),
) {
    val kcal
        get() = parts.values.sum()
}

/** What rest is taken for while there is no own number, only to read the records. */
internal const val SOME_REST = 1400.0

/**
 * Works out the activity of [day]. First comes what was [added] by hand, then each app in its [order]: its active
 * calories, its totals when they are only movement, and for its other steps [perStep] calories each. A watch shares
 * calories only for longer walks, but all of its steps. [records] also hold the days before, which tell what the totals of
 * an app are.
 */
internal fun activeOn(
    day: LocalDate,
    records: MoveRecords,
    order: AppOrder?,
    added: List<AddedWorkout>,
    rest: Double,
    zone: ZoneId,
    perStep: Double,
): ActiveDay {
    val from = day.atStartOfDay(zone).toInstant()
    val until = day.plusDays(1).atStartOfDay(zone).toInstant()
    val total = records.total.groupBy { it.source }
    val kinds = total.mapValues { (_, pieces) -> totalsOf(pieces.filter { it.end > from && it.start < until }, pieces, rest) }
    val steps = records.steps.walks().groupBy { it.source } - COPIES_STEPS
    // The phone works its calories out from its steps, but for the same weight for everybody. They only stand in for steps
    // that can't be read.
    val active = records.active.groupBy { it.source }.filterKeys { !isPhone(it) || it !in steps }
    val movement = total.filterKeys { kinds[it] == Totals.MOVEMENT }
    val apps = active.keys + movement.keys + steps.keys
    val used = (order ?: AppOrder()).used(apps).filter { it in apps }
    val own = added.map { it.piece(zone) }
    val walked = steps.mapValues { (_, pieces) -> pieces.map { it.copy(value = it.value * perStep) } }
    val kindsOfRecords = listOf(active, movement, walked)
    val moves = used.map { app -> kindsOfRecords.map { it[app].orEmpty() } }
    fun count(from: Instant, until: Instant) = countApart(own, moves, from, until, ::inWholeBlocks)
    val counted = count(from, until)
    val place = used.withIndex().associate { (i, app) -> app to i }
    val workouts =
        records.workouts
            .filter { it.source in place && it.start >= from && it.start < until }
            .sortedBy { place.getValue(it.source) }
            .fold(emptyList<RecordedWorkout>()) { all, next ->
                // A copy from another app, or one that was added instead, isn't a second workout.
                val twice = all.any { it.start < next.end && next.start < it.end } ||
                    own.any { it.start < next.end && next.start < it.end }
                if (twice) all else all + next
            }
            .sortedBy { it.start }
            .map { workout -> CountedWorkout(workout, count(workout.start, workout.end).sumOf { it.value }) }
    return ActiveDay(
        counted.byApp(),
        counted.filter { it.kind == kindsOfRecords.indexOf(walked) && it.app != ADDED }.byApp(),
        workouts,
        apps.associateWith { app -> listOf(active, movement, steps).flatMap { it[app].orEmpty() }.maxOf { it.shared } },
        kinds.filterValues { it != Totals.MOVEMENT }.filterKeys { app -> app !in active.keys || kinds[app] == Totals.UNCLEAR },
    )
}

/** What a day burned in two parts, as far as they are known. */
internal data class TwoParts(val rest: Double?, val active: Double?, val total: Double? = if (rest == null || active == null) null else rest + active)

/** The part of a [day] that has passed. */
internal fun passedPart(day: LocalDate, now: ZonedDateTime): Double {
    val from = day.atStartOfDay(now.zone).toInstant()
    val until = day.plusDays(1).atStartOfDay(now.zone).toInstant()
    return (Duration.between(from, now.toInstant()).seconds.toDouble() / Duration.between(from, until).seconds).coerceIn(0.0, 1.0)
}

/** MiraFit's own numbers for a [day] with a weight of [kg]. */
internal fun Diary.ownBurn(day: LocalDate, now: ZonedDateTime, kg: Double?, active: Double?): TwoParts =
    ownParts(day, now, restOn(day, kg), active)

/** Health Connect's numbers for a [day], where rest is what the total has beyond the activity. */
internal fun HealthTimeline.usualBurn(d: Diary, day: LocalDate): TwoParts {
    val total = readDay(d, day, HealthMetric.TOTAL)?.value
    val active = readDay(d, day, HealthMetric.ACTIVE)?.value
    return TwoParts(if (total != null && active != null && active <= total) total - active else null, active, total)
}

/** Steps, sleep, or weight of the days from [start] to [end] in an [order] of apps. */
internal fun orderedSamples(
    metric: HealthMetric,
    pieces: List<EnergyPiece>,
    days: List<LocalDate>,
    zone: ZoneId,
    order: (LocalDate) -> AppOrder,
    name: (Set<String>) -> String,
): List<HealthSample> {
    val bySource = pieces.groupBy { it.source }
    return days.mapNotNull { day ->
        val from = day.atStartOfDay(zone).toInstant()
        val until = day.plusDays(1).atStartOfDay(zone).toInstant()
        val apps = order(day).used(bySource.keys)
        if (metric == HealthMetric.STEPS) {
            val counted =
                countApart(emptyList(), apps.map { listOf(bySource[it].orEmpty()) }, from, until, ::withMinutesAround).byApp().filterValues { it > 0 }
            return@mapNotNull if (counted.isEmpty()) null else HealthSample(kotlin.math.round(counted.values.sum()), day, name(counted.keys))
        }
        // A night and a weight come from one app, the first one that has something for the day.
        for (app in apps) {
            val own = bySource[app].orEmpty()
            if (metric == HealthMetric.SLEEP) {
                val nights = sleepByWakeDay(own.map { HealthInterval(it.start, it.end, app, it.value) }, zone)[day] ?: continue
                return@mapNotNull HealthSample(nights.sumOf { it.value ?: 0.0 }, day, name(setOf(app)))
            }
            val weights = own.filter { it.start >= from && it.start < until }
            if (weights.isNotEmpty()) return@mapNotNull HealthSample(weights.map { it.value }.average(), day, name(setOf(app)))
        }
        null
    }
}
