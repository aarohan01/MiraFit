package dev.mirafit

import android.content.Context
import android.health.connect.HealthConnectException
import android.health.connect.HealthConnectManager
import android.health.connect.datatypes.BodyFatRecord
import android.health.connect.datatypes.HeightRecord
import androidx.compose.runtime.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

// The days from Diary.ownFrom on, which MiraFit counts itself. A finished day is saved in the diary, so it never changes
// with a later weight or formula, and a year of them needs no records. Today and days that aren't saved yet are worked
// out from the records that HealthPages has read.

/**
 * What MiraFit counted for a day: the calories of the whole day at [rest], and those of movement. [seen] is the day it was
 * last worked out on. A watch can send a day late, so the first [LATE_DAYS] after it can still change its movement. [rule]
 * is the [COUNT_RULE] it was counted by, or null for the one of 0.7.13 and 0.7.14.
 */
data class OwnDay(val rest: Double = 0.0, val active: Double = 0.0, val seen: String = "", val rule: Int? = null) {
    fun check() {
        LocalDate.parse(seen)
        require(rest.isFinite() && rest > 0 && active.isFinite() && active >= 0) { "Check the burned calories" }
    }
}

internal const val LATE_DAYS = 3L

/** The number of the rules in OwnBurn.kt. Raise it when they change, and every day is counted once more. */
internal const val COUNT_RULE = 2

/** Stands for movement that isn't read yet, while the rest of a new day is known from the day before. */
internal const val NOT_READ = Double.NaN

/** Without the permission for older readings, Health Connect gives the last thirty days. */
internal const val RECENT_DAYS = 29L

/** Whether a [day] goes by MiraFit's own count. */
internal fun Diary.countsOwn(day: LocalDate): Boolean = ownFrom != null && day.toString() >= ownFrom

/** What was typed for a [day] in Manual entries. */
internal fun Diary.typed(metric: HealthMetric, day: LocalDate): Double? =
    health[day.toString()]?.let { savedHealthSample(it, metric, day) }?.takeIf { it.source == TYPED }?.value

/**
 * The calories of a [day] in two parts, from the [rest] of a whole day and the [active] ones. What was typed in Manual
 * entries goes first.
 */
internal fun Diary.ownParts(day: LocalDate, now: ZonedDateTime, rest: Double?, active: Double?): TwoParts {
    val moved = typed(HealthMetric.ACTIVE, day) ?: active
    val total = typed(HealthMetric.TOTAL, day)
    if (total != null) return TwoParts(moved?.takeIf { it <= total }?.let { total - it }, moved, total)
    return TwoParts(rest?.let { it * passedPart(day, now) }, moved)
}

/** MiraFit's count of a [day], as far as it is known. The newest one goes before the one that was saved. */
internal fun HealthTimeline.ownDay(d: Diary, day: LocalDate): OwnDay? = own[day] ?: d.ownDays?.get(day.toString())

/** The total or the active calories of a [day] in MiraFit's own count. */
internal fun HealthTimeline.ownSample(d: Diary, day: LocalDate, metric: HealthMetric, now: ZonedDateTime): HealthSample? {
    if (day > now.toLocalDate()) return null
    val known = ownDay(d, day)
    val parts = d.ownParts(day, now, known?.rest, known?.active?.takeIf { it.isFinite() })
    val value = (if (metric == HealthMetric.TOTAL) parts.total else parts.active) ?: return null
    return HealthSample(value, day, if (d.typed(metric, day) != null) TYPED else "MiraFit")
}

/** The part of the diary that the own count is made of. Nothing else in it makes the count run again. */
internal fun Diary.forCount() =
    Diary(
        foods = emptyList(), health = health, body = body, rests = rests, sources = sources, workouts = workouts,
        ownFrom = ownFrom, ownDays = ownDays,
    )

/** The finished days that MiraFit still has to count, or to count again: by another rule, or because a watch can send them late. */
internal fun Diary.daysToCount(today: LocalDate, history: Boolean): List<LocalDate> {
    val from = maxOf(LocalDate.parse(ownFrom ?: return emptyList()), today.minusDays(if (history) 366 else RECENT_DAYS))
    return generateSequence(today.minusDays(1)) { it.minusDays(1) }.takeWhile { it >= from }
        .filter { day ->
            val counted = ownDays?.get(day.toString()) ?: return@filter true
            counted.rule != COUNT_RULE || LocalDate.parse(counted.seen) <= day.plusDays(LATE_DAYS - 1)
        }
        .toList()
}

/** The days on which [other] has different workouts that were added by hand. */
internal fun Diary.otherWorkouts(other: List<AddedWorkout>?): Set<LocalDate> {
    val (before, after) = other.orEmpty().groupBy { it.day } to workouts.orEmpty().groupBy { it.day }
    return (before.keys + after.keys).filter { before[it] != after[it] }.map(LocalDate::parse).toSet()
}

/** Starts the own count [today] when there is none yet, and keeps the finished [days]. */
internal fun Diary.withOwnDays(today: LocalDate, days: Map<LocalDate, OwnDay>): Diary {
    val from = ownFrom ?: today.toString()
    val fresh = days.filterKeys { it < today && it.toString() >= from }.mapKeys { it.key.toString() }
    return copy(ownFrom = from, ownDays = (ownDays.orEmpty() + fresh).ifEmpty { null })
}

/** What is still missing for the count, in the order in which it is asked for. Empty when it can be worked out. */
internal fun Diary.missingDetails(today: LocalDate): List<String> =
    if (restOn(today, 70.0) != null) emptyList()
    else listOfNotNull("height".takeIf { body?.height == null }, "birth date".takeIf { body?.born == null }, "sex".takeIf { body?.sex == null })

/** "height, birth date, and sex". */
internal fun List<String>.listed(): String =
    when (size) {
        0, 1 -> joinToString("")
        2 -> joinToString(" and ")
        else -> dropLast(1).joinToString() + ", and " + last()
    }

// Height and body fat from Health Connect. Both are asked for together with the other readings, or in About me. They are
// no metrics, because only the newest one counts.

internal const val HEIGHT_PERMISSION = "android.permission.health.READ_HEIGHT"
internal const val FAT_PERMISSION = "android.permission.health.READ_BODY_FAT"
internal val bodyPermissions = listOf(HEIGHT_PERMISSION, FAT_PERMISSION)

internal fun canRead(context: Context, permission: String): Boolean =
    context.checkSelfPermission(permission) == android.content.pm.PackageManager.PERMISSION_GRANTED

/** The newest height in centimeters and body fat in percent that an app shared. */
internal data class BodyRead(val cm: Double? = null, val fat: Double? = null)

internal suspend fun readBody(context: Context): BodyRead {
    val manager = context.getSystemService(HealthConnectManager::class.java) ?: return BodyRead()
    suspend fun <T : android.health.connect.datatypes.InstantRecord> newest(permission: String, type: Class<T>): T? {
        if (!canRead(context, permission)) return null
        val now = Instant.now()
        // A height is often years old. Without the permission for older readings, only the last weeks can be asked for.
        val starts = listOfNotNull(Instant.EPOCH.takeIf { hasHealthHistoryAccess(context) }, now.minus(RECENT_DAYS, ChronoUnit.DAYS))
        for (start in starts)
            try {
                return manager.readIntervals(context, type, start, now).maxByOrNull { it.time }
            } catch (e: HealthConnectException) {
                if (start == starts.last()) return null
            } catch (e: CancellationException) {
                if (e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                return null
            }
        return null
    }
    return BodyRead(
        newest(HEIGHT_PERMISSION, HeightRecord::class.java)?.let { it.height.inMeters * 100 }?.takeIf { it in HEIGHTS },
        newest(FAT_PERMISSION, BodyFatRecord::class.java)?.percentage?.value?.takeIf { it in BODY_FATS },
    )
}

/** Takes over what was [read]. What is missing there stays as it was. */
internal fun Diary.withBodyRead(read: BodyRead): Diary {
    val old = body ?: Body()
    val next = old.copy(readCm = read.cm ?: old.readCm, readFat = read.fat ?: old.readFat)
    return if (next == old) this else copy(body = next)
}

/**
 * Keeps the own count going while the app is open: reads what it needs, starts it on the first day it can be worked out,
 * and saves the days that are over. A goal by weight goes over to it once today's count is there. Nothing here is asked for or told, so it changes the diary only when it has to.
 */
@Composable
internal fun KeepOwnCount(
    d: Diary,
    now: ZonedDateTime,
    health: HealthPages,
    free: () -> Boolean = { true },
    change: ((Diary) -> Diary) -> Unit,
) {
    val today = now.toLocalDate()
    val context = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val kept = remember(d.health, d.body, d.rests, d.sources, d.workouts, d.ownFrom, d.ownDays) { d.forCount() }
    val fiveMinutes = now.toEpochSecond() / 300
    val opened = remember { fiveMinutes }
    var workouts by remember { mutableStateOf(d.workouts) }
    LaunchedEffect(health.visit) {
        val read = health.body(context)
        snapshotFlow(free).first { it }
        if (kept.withBodyRead(read) != kept) change { it.withBodyRead(read) }
    }
    val goalWaits = d.needsOwnGoal(today)
    LaunchedEffect(health.visit, today, fiveMinutes, kept, goalWaits) {
        // A workout that was added to an older day makes that one count again.
        val again = kept.otherWorkouts(workouts)
        val days = health.count(kept, today, again, force = fiveMinutes != opened) ?: return@LaunchedEffect
        workouts = kept.workouts
        if (kept.withOwnDays(today, days) == kept && !goalWaits) return@LaunchedEffect
        snapshotFlow(free).first { it }
        change { it.withOwnDays(today, days).withOwnGoalIfCounted(today) }
    }
}
