package dev.mirafit

import android.content.Context
import android.health.connect.HealthConnectException
import android.health.connect.HealthConnectManager
import android.health.connect.datatypes.ActiveCaloriesBurnedRecord
import android.health.connect.datatypes.ExerciseSessionRecord
import android.health.connect.datatypes.SleepSessionRecord
import android.health.connect.datatypes.StepsRecord
import android.health.connect.datatypes.TotalCaloriesBurnedRecord
import android.health.connect.datatypes.WeightRecord
import androidx.compose.runtime.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// Single records of Health Connect, for whatever goes by an order of apps. Its own sums follow its own order, which no
// other app can read or change.

/** Steps, sleep, or weight as the apps wrote them, from the day [start] to [end]. */
internal suspend fun readPieces(context: Context, metric: HealthMetric, start: LocalDate, end: LocalDate): List<EnergyPiece> {
    val manager = checkNotNull(context.getSystemService(HealthConnectManager::class.java))
    val zone = ZoneId.systemDefault()
    // A record belongs to the time it starts at, so one that goes past midnight is found with the day before.
    val from = (if (metric == HealthMetric.WEIGHT) start else start.minusDays(1)).atStartOfDay(zone).toInstant()
    val until = end.plusDays(1).atStartOfDay(zone).toInstant()
    return when (metric) {
        HealthMetric.STEPS ->
            manager.readIntervals(context, StepsRecord::class.java, from, until).map {
                EnergyPiece(it.startTime, it.endTime, it.metadata.dataOrigin.packageName, it.count.toDouble(), it.metadata.lastModifiedTime)
            }
        HealthMetric.SLEEP ->
            manager.readIntervals(context, SleepSessionRecord::class.java, from, until).map {
                EnergyPiece(
                    it.startTime, it.endTime, it.metadata.dataOrigin.packageName,
                    sleepSeconds(it.startTime, it.endTime, it.stages) / 60.0, it.metadata.lastModifiedTime,
                )
            }
        HealthMetric.WEIGHT ->
            manager.readIntervals(context, WeightRecord::class.java, from, until).map {
                EnergyPiece(it.time, it.time, it.metadata.dataOrigin.packageName, it.weight.inGrams / 1000.0, it.metadata.lastModifiedTime)
            }
        else -> emptyList()
    }
}

/** Puts the days that have an order of their own in place of the [usual] readings. */
internal suspend fun inOrder(
    context: Context,
    metric: HealthMetric,
    start: LocalDate,
    end: LocalDate,
    sources: List<SourcePlan>?,
    usual: suspend () -> List<HealthSample>,
): List<HealthSample> {
    val days = generateSequence(start) { it.plusDays(1) }.takeWhile { it <= end }.filter { sources.order(it, metric) != null }.toList()
    if (days.isEmpty()) return usual()
    val own =
        orderedSamples(
            metric, readPieces(context, metric, days.first(), days.last()), days, ZoneId.systemDefault(),
            { sources.order(it, metric)!! }, { healthSource(context, it) },
        )
    return (if (days.first() == start && days.size > end.toEpochDay() - start.toEpochDay()) emptyList() else usual()).filter { it.day !in days } + own
}

/** What the apps wrote about movement from the day [start] to [end]. */
internal suspend fun readMoves(context: Context, start: LocalDate, end: LocalDate): MoveRecords = coroutineScope {
    val manager = context.getSystemService(HealthConnectManager::class.java) ?: return@coroutineScope MoveRecords()
    val access = healthAccess(context)
    val zone = ZoneId.systemDefault()
    val from = start.minusDays(1).atStartOfDay(zone).toInstant()
    val until = end.plusDays(1).atStartOfDay(zone).toInstant()
    suspend fun <T> allowed(metric: HealthMetric, read: suspend (Instant) -> List<T>): List<T> {
        if (!access.canRead(metric)) return emptyList()
        return try {
            read(from)
        } catch (e: HealthConnectException) {
            // The day before can lie outside of what Android allows.
            if (e.errorCode != HealthConnectException.ERROR_SECURITY) throw e
            read(start.atStartOfDay(zone).toInstant())
        }
    }
    val active = async {
        allowed(HealthMetric.ACTIVE) { first ->
            manager.readIntervals(context, ActiveCaloriesBurnedRecord::class.java, first, until).map {
                EnergyPiece(
                    it.startTime, it.endTime, it.metadata.dataOrigin.packageName, it.energy.inCalories / 1000.0,
                    it.metadata.lastModifiedTime,
                )
            }
        }
    }
    val total = async {
        allowed(HealthMetric.TOTAL) { first ->
            manager.readIntervals(context, TotalCaloriesBurnedRecord::class.java, first, until).map {
                EnergyPiece(
                    it.startTime, it.endTime, it.metadata.dataOrigin.packageName, it.energy.inCalories / 1000.0,
                    it.metadata.lastModifiedTime,
                )
            }
        }
    }
    val workouts = async {
        allowed(HealthMetric.WORKOUT) { first ->
            manager.readIntervals(context, ExerciseSessionRecord::class.java, first, until).map {
                RecordedWorkout(it.startTime, it.endTime, it.metadata.dataOrigin.packageName, it.exerciseType)
            }
        }
    }
    val steps = async {
        allowed(HealthMetric.STEPS) { first ->
            manager.readIntervals(context, StepsRecord::class.java, first, until).map {
                EnergyPiece(it.startTime, it.endTime, it.metadata.dataOrigin.packageName, it.count.toDouble(), it.metadata.lastModifiedTime)
            }
        }
    }
    MoveRecords(active.await(), total.await(), workouts.await(), steps.await())
}

/** What the totals of an app are is told by this many days, the day itself included. */
internal const val TELLING_DAYS = 7L

/** The records of each day, kept while MiraFit is open. [read] asks Health Connect for a few days. */
@Stable
internal class MoveDays(
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    /** Shows what was read, at once or together with other readings. */
    private val arrive: (() -> Unit) -> Unit = { it() },
    var read: suspend (LocalDate, LocalDate) -> MoveRecords,
) {
    private val days = mutableStateMapOf<LocalDate, MoveRecords>()
    private val visits = mutableMapOf<LocalDate, Int>()
    private val lock = Mutex()
    private var visit = 0
    private var coming = 0

    /** The last read did not work, so some days can be missing or old. */
    var failed by mutableStateOf(false)
        private set

    /** A watch can send the last days again, and the access can be another one. */
    fun resume() {
        visit++
    }

    fun forget() {
        days.clear()
        visits.clear()
    }

    fun knows(day: LocalDate) = day in days

    /** Whether a [day] was read in this visit, and everything that was read is in. */
    fun fresh(day: LocalDate) = visits[day] == visit && day in days && coming == 0

    fun hasWorkout(day: LocalDate, kind: WorkoutKind) = days[day]?.workouts.orEmpty().any { it.type in kind.types }

    /** Reads the days that are missing, and the last three and the [late] ones once in each visit. [force] reads the last day again. */
    suspend fun load(
        start: LocalDate,
        end: LocalDate,
        today: LocalDate,
        force: Boolean = false,
        late: Collection<LocalDate> = emptyList(),
    ) = lock.withLock {
        val last = minOf(end, today)
        val now = visit
        val wanted =
            generateSequence(last) { it.minusDays(1) }.takeWhile { it >= start }
                .filter { it !in visits || force && it == last || (it > today.minusDays(3) || it in late) && visits[it] != now }.toList()
        // A week at a time and the newest first, because that is what is looked at.
        for (part in wanted.chunked(7)) {
            val (from, until) = part.last() to part.first()
            val records =
                try {
                    read(from, until)
                } catch (e: CancellationException) {
                    // A read that takes too long ends the same way, but the page is still there.
                    if (e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                    failed = true
                    return@withLock
                } catch (_: Exception) {
                    failed = true
                    return@withLock
                }
            failed = false
            val read = part.associateWith { records.ofDay(it, zone()) }
            part.forEach { visits[it] = now }
            coming++
            arrive {
                days.putAll(read)
                coming--
            }
        }
    }

    /** Everything known about the week that ends with [day], for [activeOn]. */
    fun around(day: LocalDate): MoveRecords? {
        if (day !in days) return null
        val known = (0 until TELLING_DAYS).mapNotNull { days[day.minusDays(it)] }
        // What goes past midnight is in both days.
        return MoveRecords(
            known.flatMap { it.active }.distinct(),
            known.flatMap { it.total }.distinct(),
            known.flatMap { it.workouts }.distinct(),
            known.flatMap { it.steps }.distinct(),
        )
    }

    private fun MoveRecords.ofDay(day: LocalDate, zone: ZoneId): MoveRecords {
        val from = day.atStartOfDay(zone).toInstant()
        val until = day.plusDays(1).atStartOfDay(zone).toInstant()
        return MoveRecords(
            active.filter { it.end > from && it.start < until },
            total.filter { it.end > from && it.start < until },
            workouts.filter { it.end > from && it.start < until },
            steps.filter { it.end > from && it.start < until },
        )
    }
}

/** The apps that shared a [metric] lately, with the time of the last one. */
internal suspend fun sharingApps(context: Context, metric: HealthMetric, today: LocalDate): Map<String, Instant> =
    // There are many records of steps, and every app that counts them does so every day.
    readPieces(context, metric, today.minusDays(if (metric == HealthMetric.STEPS) 6 else 29), today)
        .groupBy { it.source }.mapValues { (_, pieces) -> pieces.maxOf { it.shared } }
