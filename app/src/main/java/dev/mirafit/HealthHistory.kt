package dev.mirafit

import android.content.Context
import android.content.pm.PackageManager
import android.health.connect.HealthConnectManager
import android.health.connect.ReadRecordsRequestUsingFilters
import android.health.connect.datatypes.*
import android.health.connect.datatypes.Record
import android.os.Build
import android.os.ext.SdkExtensions
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.*

internal const val HISTORY_PERMISSION = "android.permission.health.READ_HEALTH_DATA_HISTORY"

internal fun healthHistoryAvailable(context: Context): Boolean =
    (Build.VERSION.SDK_INT >= 35 ||
        SdkExtensions.getExtensionVersion(Build.VERSION_CODES.UPSIDE_DOWN_CAKE) >= 13) &&
        runCatching { context.packageManager.getPermissionInfo(HISTORY_PERMISSION, 0) }.isSuccess

internal fun hasHealthHistoryAccess(context: Context): Boolean =
    context.checkSelfPermission(HISTORY_PERMISSION) == PackageManager.PERMISSION_GRANTED

private val HealthMetric.recordType: Class<out Record>
    get() = when (this) {
        HealthMetric.STEPS -> StepsRecord::class.java
        HealthMetric.WEIGHT -> WeightRecord::class.java
        HealthMetric.ACTIVE -> ActiveCaloriesBurnedRecord::class.java
        HealthMetric.TOTAL -> TotalCaloriesBurnedRecord::class.java
        HealthMetric.SLEEP -> SleepSessionRecord::class.java
        HealthMetric.WORKOUT -> ExerciseSessionRecord::class.java
    }

internal data class HealthHistoryPreview(
    val samples: Map<LocalDate, Map<HealthMetric, HealthSample>>,
    val unread: Set<HealthMetric>,
)

/**
 * Reads the finished days before [today], because an import keeps the first value it saves and today's
 * readings are still growing. [ready] runs before each read and can wait until reading is allowed.
 */
internal suspend fun readHealthHistory(
    context: Context,
    today: LocalDate,
    ready: suspend () -> Unit = {},
    sources: List<SourcePlan>? = null,
    progress: (LocalDate, LocalDate) -> Unit,
): HealthHistoryPreview = coroutineScope {
    val manager = checkNotNull(context.getSystemService(HealthConnectManager::class.java))
    val access = healthAccess(context)
    val metrics = HealthMetric.entries.filterTo(mutableSetOf(), access::canRead)
    require(metrics.isNotEmpty()) { "Allow at least one metric in Health Connect." }
    val historyGranted = hasHealthHistoryAccess(context)
    val zone = ZoneId.systemDefault()
    val unread = mutableSetOf<HealthMetric>()
    val lastFinished = today.minusDays(1)
    ready()
    // An unbounded, ascending one-record query lets the provider apply the
    // actual permission boundary, including grants made before this update.
    val firstDays = metrics.map { metric ->
        async {
            metric to try {
                val request = ReadRecordsRequestUsingFilters.Builder(metric.recordType).setPageSize(1)
                    .build()
                val first = withTimeout(8000) {
                    manager.readRecordPage(context, request).records.firstOrNull()
                }
                val start = when (first) {
                    is InstantRecord -> first.time
                    is IntervalRecord -> first.startTime
                    else -> null
                }
                Result.success(start?.atZone(zone)?.toLocalDate())
            } catch (e: TimeoutCancellationException) {
                Result.failure(e)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
    }.awaitAll()
    val fallback = today.minusDays(29)
    val earliest = firstDays.mapNotNull { (metric, result) ->
        result.getOrElse { unread += metric; fallback }
    }.minOrNull()
    val samples = sortedMapOf<LocalDate, MutableMap<HealthMetric, HealthSample>>()
    if (earliest == null || earliest > lastFinished)
        return@coroutineScope HealthHistoryPreview(samples, unread)

    // Begin with recent dates so a denied older-range read never loses recent data.
    var end = lastFinished
    while (end >= earliest) {
        val start = maxOf(earliest, end.minusDays(29))
        progress(start, end)
        ready()
        val timeline = loadHealthTimeline(context, start, end, metrics, sources = sources)
        val retry = if (timeline.failed.isNotEmpty()) {
            val retryStart = if (!historyGranted && start == earliest)
                minOf(end, start.plusDays(2)) else start
            ready()
            loadHealthTimeline(context, retryStart, end, timeline.failed, sources = sources)
        } else null
        unread += retry?.failed.orEmpty()
        for ((metric, values) in timeline.samples + retry?.samples.orEmpty()) {
            values.forEach { sample ->
                samples.getOrPut(sample.day) { mutableMapOf() }[metric] = sample
            }
        }
        end = start.minusDays(1)
    }
    HealthHistoryPreview(samples, unread)
}

internal fun mergeHealthHistory(
    previous: Map<String, Reading>,
    history: HealthHistoryPreview,
): Map<String, Reading> = buildMap {
    for ((date, metrics) in history.samples) {
        val key = date.toString()
        val old = previous[key]
        val base = old ?: Reading(source = "Health Connect")
        val steps = metrics[HealthMetric.STEPS]
        val weight = metrics[HealthMetric.WEIGHT]
        val active = metrics[HealthMetric.ACTIVE]
        val total = metrics[HealthMetric.TOTAL]
        val sleep = metrics[HealthMetric.SLEEP]
        val workout = metrics[HealthMetric.WORKOUT]
        val merged = base.copy(
            kg = base.kg ?: weight?.value,
            steps = base.steps ?: steps?.value,
            active = base.active ?: active?.value,
            burn = base.burn ?: total?.value,
            sleepMinutes = base.sleepMinutes ?: sleep?.value,
            workoutCalories = base.workoutCalories ?: workout?.value,
            weightSource = if (base.kg == null) weight?.source else base.weightSource,
            stepsSource = if (base.steps == null) steps?.source else base.stepsSource,
            activeSource = if (base.active == null) active?.source else base.activeSource,
            burnSource = if (base.burn == null) total?.source else base.burnSource,
            sleepSource = if (base.sleepMinutes == null) sleep?.source else base.sleepSource,
            workoutSource = if (base.workoutCalories == null) workout?.source else base.workoutSource,
        )
        if (merged != old) put(key, merged)
    }
}
