package dev.mirafit

import android.content.Context
import android.health.connect.HealthConnectException
import android.health.connect.HealthConnectManager
import android.health.connect.ReadRecordsRequestUsingFilters
import android.health.connect.ReadRecordsResponse
import android.health.connect.TimeInstantRangeFilter
import android.health.connect.datatypes.ActiveCaloriesBurnedRecord
import android.health.connect.datatypes.ExerciseSessionRecord
import android.health.connect.datatypes.Record
import android.health.connect.datatypes.SleepSessionRecord
import android.health.connect.datatypes.SleepSessionRecord.StageType.*
import android.os.OutcomeReceiver
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout

/** Health Connect gives no more records than this at once. */
private const val MOST_RECORDS = 5000

internal data class HealthInterval(
    val start: Instant,
    val end: Instant,
    val source: String,
    val value: Double? = null,
) {
    val seconds
        get() = Duration.between(start, end).seconds
}

// Separate naps and sessions survive. For overlapping copies, prefer the longest record.
private fun distinctSessions(windows: List<HealthInterval>): List<HealthInterval> {
    val accepted = mutableListOf<HealthInterval>()
    var latestEnd = Instant.MIN
    for (window in
        windows
            .filter { it.end > it.start }
            .sortedWith(
                compareBy<HealthInterval> { it.start }
                    .thenByDescending { it.seconds }
                    .thenBy { it.source }
            )) {
        if (window.start >= latestEnd) {
            accepted += window
            latestEnd = window.end
        } else {
            if (window.seconds > accepted.last().seconds) accepted[accepted.lastIndex] = window
            latestEnd = maxOf(latestEnd, window.end)
        }
    }
    return accepted
}

internal fun sleepByWakeDay(
    sessions: List<HealthInterval>,
    zone: ZoneId,
): Map<LocalDate, List<HealthInterval>> =
    distinctSessions(sessions).groupBy { it.end.atZone(zone).toLocalDate() }

internal fun workoutEnergyByDay(
    workouts: List<HealthInterval>,
    energy: List<HealthInterval>,
    zone: ZoneId,
): Map<LocalDate, List<HealthInterval>> {
    val bySource = energy.groupBy { it.source }
    return distinctSessions(workouts)
        .groupBy { it.start.atZone(zone).toLocalDate() }
        .mapValues { (_, sessions) ->
            sessions
                .mapNotNull { workout ->
                    // Daily or differently sourced active energy cannot stand in for a workout.
                    val matching =
                        distinctSessions(
                            bySource[workout.source].orEmpty().filter {
                                it.value != null &&
                                    it.start >= workout.start &&
                                    it.end <= workout.end
                            }
                        )
                    // Close the gaps only when the samples cover essentially the whole session.
                    if (
                        matching.sumOf { it.seconds } < workout.seconds - 90 ||
                            matching.isEmpty() ||
                            matching.sumOf { it.seconds } * 100 < workout.seconds * 90
                    )
                        null
                    else workout.copy(value = matching.sumOf { it.value!! })
                }
                .takeIf { it.size == sessions.size }
                .orEmpty()
        }
        .filterValues { it.isNotEmpty() }
}

internal suspend fun <T : Record> HealthConnectManager.readRecordPage(
    context: Context,
    request: ReadRecordsRequestUsingFilters<T>,
): ReadRecordsResponse<T> =
    suspendCancellableCoroutine { continuation ->
        readRecords(
            request,
            context.mainExecutor,
            object : OutcomeReceiver<ReadRecordsResponse<T>, HealthConnectException> {
                override fun onResult(result: ReadRecordsResponse<T>) = continuation.resume(result)

                override fun onError(error: HealthConnectException) =
                    continuation.resumeWithException(error)
            },
        )
    }

internal suspend fun <T : Record> HealthConnectManager.readIntervals(
    context: Context,
    type: Class<T>,
    start: Instant,
    end: Instant,
): List<T> =
    withTimeout(15000) {
        val range = TimeInstantRangeFilter.Builder().setStartTime(start).setEndTime(end).build()
        val records = mutableListOf<T>()
        var token = -1L
        do {
            val req = ReadRecordsRequestUsingFilters.Builder(type).setTimeRangeFilter(range).setPageSize(MOST_RECORDS)
            if (token != -1L) req.setPageToken(token)
            val response = readRecordPage(context, req.build())
            records.addAll(response.records)
            val next = response.nextPageToken
            require(next == -1L || next != token) { "Health Connect pagination did not advance" }
            token = next
        } while (token != -1L)
        records
    }

internal fun sleepSeconds(start: Instant, end: Instant, stages: List<SleepSessionRecord.Stage>): Long {
    val length = Duration.between(start, end).seconds.coerceAtLeast(0)
    val sleepStages = setOf(STAGE_TYPE_SLEEPING, STAGE_TYPE_SLEEPING_LIGHT, STAGE_TYPE_SLEEPING_DEEP, STAGE_TYPE_SLEEPING_REM)
    val awakeStages = setOf(STAGE_TYPE_AWAKE, STAGE_TYPE_AWAKE_IN_BED, STAGE_TYPE_AWAKE_OUT_OF_BED)
    fun covered(types: Set<Int>): Long {
        var coveredUntil = start
        var seconds = 0L
        stages.filter { it.type in types }.sortedBy { it.startTime }.forEach { stage ->
            val from = maxOf(stage.startTime, coveredUntil)
            val until = minOf(stage.endTime, end)
            if (until > from) {
                seconds += Duration.between(from, until).seconds
                coveredUntil = until
            }
        }
        return seconds
    }
    val asleep = covered(sleepStages)
    return if (asleep > 0) asleep else length - covered(awakeStages)
}

internal suspend fun HealthConnectManager.sleepSamples(
    context: Context,
    start: LocalDate,
    end: LocalDate,
): List<HealthSample> {
    val zone = ZoneId.systemDefault()
    val from = start.minusDays(1).atStartOfDay(zone).toInstant()
    val until = end.plusDays(1).atStartOfDay(zone).toInstant()
    val records = try {
        readIntervals(context, SleepSessionRecord::class.java, from, until)
    } catch (error: HealthConnectException) {
        if (error.errorCode != HealthConnectException.ERROR_SECURITY || hasHealthHistoryAccess(context)) throw error
        // The previous evening can be outside the provider’s allowed history.
        val request = ReadRecordsRequestUsingFilters.Builder(SleepSessionRecord::class.java).setPageSize(1).build()
        val first = withTimeout(8000) { readRecordPage(context, request).records.firstOrNull() }
            ?: return emptyList()
        val readableFrom = maxOf(from, first.startTime)
        if (readableFrom >= until) return emptyList()
        if (readableFrom == from) throw error
        readIntervals(context, SleepSessionRecord::class.java, readableFrom, until)
    }
    val sessions =
        records.map { record ->
            val seconds = sleepSeconds(record.startTime, record.endTime, record.stages)
            HealthInterval(
                record.startTime,
                record.endTime,
                record.metadata.dataOrigin.packageName,
                seconds / 60.0,
            )
        }
    return dailySamples(sleepByWakeDay(sessions, zone), context, start, end)
}

internal suspend fun HealthConnectManager.workoutSamples(
    context: Context,
    start: LocalDate,
    end: LocalDate,
): List<HealthSample> = coroutineScope {
    val zone = ZoneId.systemDefault()
    val from = start.atStartOfDay(zone).toInstant()
    val to = end.plusDays(2).atStartOfDay(zone).toInstant()
    val workouts = async { readIntervals(context, ExerciseSessionRecord::class.java, from, to) }
    val active = async { readIntervals(context, ActiveCaloriesBurnedRecord::class.java, from, to) }
    val windows =
        workouts.await().map {
            HealthInterval(it.startTime, it.endTime, it.metadata.dataOrigin.packageName)
        }
    val energy =
        active.await().map {
            HealthInterval(
                it.startTime,
                it.endTime,
                it.metadata.dataOrigin.packageName,
                it.energy.inCalories / 1000.0,
            )
        }
    dailySamples(workoutEnergyByDay(windows, energy, zone), context, start, end)
}

private fun dailySamples(
    days: Map<LocalDate, List<HealthInterval>>,
    context: Context,
    start: LocalDate,
    end: LocalDate,
): List<HealthSample> =
    days.mapNotNull { (day, values) ->
        if (day !in start..end) null
        else
            HealthSample(
                values.sumOf { it.value ?: 0.0 },
                day,
                healthSource(context, values.map { it.source }.toSet()),
            )
    }
