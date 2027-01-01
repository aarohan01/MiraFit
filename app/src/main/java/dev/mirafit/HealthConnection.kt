package dev.mirafit

import android.content.Context
import android.content.pm.PackageManager
import android.health.connect.AggregateRecordsGroupedByPeriodResponse
import android.health.connect.AggregateRecordsRequest
import android.health.connect.AggregateRecordsResponse
import android.health.connect.HealthConnectException
import android.health.connect.HealthConnectManager
import android.health.connect.LocalTimeRangeFilter
import android.health.connect.datatypes.ActiveCaloriesBurnedRecord
import android.health.connect.datatypes.AggregationType
import android.health.connect.datatypes.StepsRecord
import android.health.connect.datatypes.TotalCaloriesBurnedRecord
import android.health.connect.datatypes.WeightRecord
import android.os.Build
import android.os.OutcomeReceiver
import android.os.ext.SdkExtensions
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.Period
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.*

internal enum class HealthMetric(val title: String, val unit: String, permission: String) {
    STEPS("Steps", "", "STEPS"),
    WEIGHT("Weight", " kg", "WEIGHT"),
    ACTIVE("Active calories", " kcal", "ACTIVE_CALORIES_BURNED"),
    TOTAL("Total burned", " kcal", "TOTAL_CALORIES_BURNED"),
    SLEEP("Sleep", "", "SLEEP"),
    WORKOUT("Workout calories", " kcal", "EXERCISE");

    val permission = "android.permission.health.READ_" + permission

    fun value(r: Reading): Double? =
        when (this) {
            STEPS -> r.steps
            WEIGHT -> r.kg
            ACTIVE -> r.active
            TOTAL -> r.burn
            SLEEP -> r.sleepMinutes
            WORKOUT -> r.workoutCalories
        }
}

internal data class HealthSample(val value: Double, val day: LocalDate, val source: String)

internal data class HealthAccess(val available: Boolean, val granted: Set<HealthMetric>) {
    fun canRead(metric: HealthMetric): Boolean =
        available &&
            metric in granted &&
            (metric != HealthMetric.WORKOUT || HealthMetric.ACTIVE in granted)

    val label: String
        get() =
            when {
                !available -> "Unavailable on this device"
                granted.isEmpty() -> "Not connected"
                granted.size < HealthMetric.entries.size -> "Limited access"
                else -> "Connected"
            }
}

internal data class HealthTimeline(
    val access: HealthAccess,
    val samples: Map<HealthMetric, List<HealthSample>> = emptyMap(),
    val failed: Set<HealthMetric> = emptySet(),
    val checkedAt: LocalDateTime? = null,
    /** Metrics with dates that have not been read yet. */
    val pending: Set<HealthMetric> = emptySet(),
    /** The days that MiraFit counted itself and that are not saved in the diary yet, with today. */
    val own: Map<LocalDate, OwnDay> = emptyMap(),
)

internal fun healthAccess(context: Context) =
    HealthAccess(
        context.getSystemService(HealthConnectManager::class.java) != null,
        HealthMetric.entries.filterTo(mutableSetOf()) {
            context.checkSelfPermission(it.permission) == PackageManager.PERMISSION_GRANTED
        },
    )

/**
 * Splits a total-burn read into finished days and today so far. Health Connect fills hours without
 * a reading with resting burn, including hours that have not happened yet.
 */
internal data class BurnRead(
    val finished: Pair<LocalDate, LocalDate>?,
    val soFar: Pair<LocalDateTime, LocalDateTime>?,
)

internal fun burnRead(start: LocalDate, end: LocalDate, now: LocalDateTime): BurnRead {
    val today = now.toLocalDate()
    val lastFinished = minOf(end, today.minusDays(1))
    val midnight = today.atStartOfDay()
    return BurnRead(
        finished = if (start <= lastFinished) start to lastFinished else null,
        soFar = if (today in start..end && now > midnight) midnight to now else null,
    )
}

/**
 * [burnSoFar] stops total burn at the current time for the screens that show live readings. History
 * import leaves it off, because it keeps the first total it saves for a day. [sources] say from which apps steps,
 * sleep, and weight come.
 */
internal suspend fun loadHealthTimeline(
    context: Context,
    start: LocalDate,
    end: LocalDate,
    metrics: Set<HealthMetric>,
    burnSoFar: Boolean = false,
    sources: List<SourcePlan>? = null,
): HealthTimeline = coroutineScope {
    val access = healthAccess(context)
    val manager =
        context.getSystemService(HealthConnectManager::class.java)
            ?: return@coroutineScope HealthTimeline(access, checkedAt = LocalDateTime.now())
    fun range(from: LocalDateTime, until: LocalDateTime) =
        LocalTimeRangeFilter.Builder().setStartTime(from).setEndTime(until).build()

    suspend fun <T : Any> daily(
        type: AggregationType<T>,
        first: LocalDate = start,
        last: LocalDate = end,
        convert: (T) -> Double,
    ): List<HealthSample> {
        val request =
            AggregateRecordsRequest.Builder<T>(range(first.atStartOfDay(), last.plusDays(1).atStartOfDay()))
                .addAggregationType(type)
                .build()
        val result =
            withTimeout(6000) {
                suspendCancellableCoroutine<List<AggregateRecordsGroupedByPeriodResponse<T>>> {
                    continuation ->
                    manager.aggregateGroupByPeriod(
                        request,
                        Period.ofDays(1),
                        context.mainExecutor,
                        object :
                            OutcomeReceiver<
                                List<AggregateRecordsGroupedByPeriodResponse<T>>,
                                HealthConnectException,
                            > {
                            override fun onResult(
                                response: List<AggregateRecordsGroupedByPeriodResponse<T>>
                            ) {
                                continuation.resume(response)
                            }

                            override fun onError(error: HealthConnectException) {
                                continuation.resumeWithException(error)
                            }
                        },
                    )
                }
            }
        return result.mapNotNull { bucket ->
            val value = bucket.get(type) ?: return@mapNotNull null
            HealthSample(
                convert(value),
                bucket.startTime.toLocalDate(),
                healthSource(
                    context,
                    if (
                        SdkExtensions.getExtensionVersion(Build.VERSION_CODES.UPSIDE_DOWN_CAKE) >=
                            10
                    )
                        bucket.getDataOrigins(type).orEmpty().map { it.packageName }.toSet()
                    else emptySet(),
                ),
            )
        }
    }

    suspend fun <T : Any> single(
        type: AggregationType<T>,
        from: LocalDateTime,
        until: LocalDateTime,
        convert: (T) -> Double,
    ): HealthSample? {
        val request = AggregateRecordsRequest.Builder<T>(range(from, until)).addAggregationType(type).build()
        val result =
            withTimeout(6000) {
                suspendCancellableCoroutine<AggregateRecordsResponse<T>> { continuation ->
                    manager.aggregate(
                        request,
                        context.mainExecutor,
                        object : OutcomeReceiver<AggregateRecordsResponse<T>, HealthConnectException> {
                            override fun onResult(response: AggregateRecordsResponse<T>) {
                                continuation.resume(response)
                            }

                            override fun onError(error: HealthConnectException) {
                                continuation.resumeWithException(error)
                            }
                        },
                    )
                }
            }
        val value = result.get(type) ?: return null
        return HealthSample(
            convert(value),
            from.toLocalDate(),
            healthSource(context, result.getDataOrigins(type).orEmpty().map { it.packageName }.toSet()),
        )
    }

    suspend fun totalBurn(): List<HealthSample> {
        val type = TotalCaloriesBurnedRecord.ENERGY_TOTAL
        if (!burnSoFar) return daily(type) { it.inCalories / 1000.0 }
        val read = burnRead(start, end, LocalDateTime.now())
        val finished = read.finished?.let { (first, last) -> daily(type, first, last) { it.inCalories / 1000.0 } }
        val today = read.soFar?.let { (from, until) -> single(type, from, until) { it.inCalories / 1000.0 } }
        return finished.orEmpty() + listOfNotNull(today)
    }

    val checked =
        metrics
            .filter(access::canRead)
            .map { metric ->
                async {
                    metric to
                        try {
                            Result.success(
                                when (metric) {
                                    HealthMetric.STEPS ->
                                        inOrder(context, metric, start, end, sources) {
                                            daily(StepsRecord.STEPS_COUNT_TOTAL) { it.toDouble() }
                                        }
                                    HealthMetric.WEIGHT ->
                                        inOrder(context, metric, start, end, sources) {
                                            daily(WeightRecord.WEIGHT_AVG) { it.inGrams / 1000.0 }
                                        }
                                    HealthMetric.ACTIVE ->
                                        daily(ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL) {
                                            it.inCalories / 1000.0
                                        }
                                    HealthMetric.TOTAL -> totalBurn()
                                    HealthMetric.SLEEP ->
                                        inOrder(context, metric, start, end, sources) { manager.sleepSamples(context, start, end) }
                                    HealthMetric.WORKOUT ->
                                        manager.workoutSamples(context, start, end)
                                }
                            )
                        } catch (e: TimeoutCancellationException) {
                            Result.failure(e)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Result.failure(e)
                        }
                }
            }
            .awaitAll()
    HealthTimeline(
        access,
        checked.mapNotNull { (metric, result) -> result.getOrNull()?.let { metric to it } }.toMap(),
        checked.filter { (_, result) -> result.isFailure }.map { it.first }.toSet(),
        LocalDateTime.now(),
    )
}

internal fun savedHealthSample(
    reading: Reading,
    metric: HealthMetric,
    day: LocalDate,
): HealthSample? {
    val value = metric.value(reading) ?: return null
    val savedSource = when (metric) {
        HealthMetric.WEIGHT -> reading.weightSource ?: reading.source
        HealthMetric.SLEEP -> reading.sleepSource ?: reading.source
        HealthMetric.WORKOUT -> reading.workoutSource ?: reading.source
        HealthMetric.STEPS -> reading.stepsSource ?: reading.source
        HealthMetric.ACTIVE -> reading.activeSource ?: reading.source
        HealthMetric.TOTAL -> reading.burnSource ?: reading.source
    }
    val source =
        when {
            savedSource.endsWith("earlier values") -> "MiraFit"
            savedSource.startsWith("Health Connect") -> "Health Connect"
            else -> SourceNames.inText(savedSource)
        }
    return HealthSample(value, day, source)
}

/** The reading of a day: what was typed for it, then what is synced now, then what was imported. */
internal fun chosenSample(saved: HealthSample?, synced: HealthSample?): HealthSample? =
    if (saved?.source == TYPED) saved else synced ?: saved

/** The source of readings that were typed by hand. */
internal const val TYPED = "Manual"

internal fun HealthTimeline.missing(metric: HealthMetric): String =
    when {
        !access.available -> "Health Connect unavailable"
        !access.canRead(metric) -> "Permission needed"
        checkedAt == null || metric in pending -> "Checking for readings…"
        metric in failed -> "Couldn’t read data"
        metric == HealthMetric.SLEEP -> "No sleep synced"
        else -> "No readings"
    }

internal fun HealthMetric.display(value: Double): String =
    if (this == HealthMetric.SLEEP) {
        val minutes = kotlin.math.round(value).toInt()
        if (minutes < 60) minutes.toString() + "m"
        else (minutes / 60).toString() + "h " + (minutes % 60) + "m"
    } else if (this == HealthMetric.WEIGHT) value.f() + unit
    else whole(value) + unit

/**
 * Says that Health Connect has no sleep from last night, although it could be read. A blank reading alone
 * doesn't tell whether MiraFit or the app of the watch is behind.
 */
internal fun HealthTimeline.lateSleep(today: LocalDate): String? {
    val nights = samples[HealthMetric.SLEEP] ?: return null
    if (HealthMetric.SLEEP in failed || HealthMetric.SLEEP in pending) return null
    val newest = nights.maxByOrNull { it.day }
        ?: return "Health Connect has no sleep from the last $SYNCED_DAYS days. Check in your watch app that it shares sleep."
    if (newest.day >= today) return null
    return "Health Connect has no sleep from last night yet. The newest is ${newest.day.named(today)}, " +
        "from ${newest.source}. Sync the watch with its own app, then press Sync now."
}

private const val SYNCED_DAYS = 30L

private val syncedMetrics = HealthMetric.entries.toSet() - HealthMetric.WORKOUT

/** When the readings of the last weeks were read, as far as it is known. */
@Composable
internal fun HealthPages.syncedAt(today: LocalDate): LocalDateTime? =
    timeline(today.minusDays(SYNCED_DAYS - 1), today, syncedMetrics).checkedAt?.takeIf { it > LocalDateTime.MIN }

/** The link to Health Connect: its state, syncing, import, and permissions. */
@Composable
internal fun HealthConnection(history: Map<String, Reading>, setup: HealthSetup, pages: HealthPages) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var settingsError by remember { mutableStateOf(false) }
    var syncing by remember { mutableStateOf(false) }
    val today = LocalDate.now()
    val from = today.minusDays(SYNCED_DAYS - 1)
    val recent = pages.timeline(from, today, syncedMetrics)
    val access = setup.access
    val need = setup.need(history)
    val ready = setup.step == null
    fun sync() {
        scope.launch {
            syncing = true
            try {
                pages.load(from, today, syncedMetrics, force = true)
            } finally {
                syncing = false
            }
        }
    }
    Panel {
        Heading("Connection")
        Column {
            Text(access.label, fontWeight = FontWeight.Bold)
            pages.syncedAt(today)?.let { Hint("Last synced " + it.shown()) }
        }
        if (need == HealthNeed.ACCESS) Hint("Access is off for " + missingNames(setup.missing) + ".")
        if (recent.failed.isNotEmpty())
            Hint(
                "Could not read " + recent.failed.joinToString { it.title.lowercase() } +
                    ". Check the permissions, then sync again."
            )
        if (history[today.toString()]?.sleepMinutes == null) recent.lateSleep(today)?.let { Hint(it) }
        if (access.available) {
            val syncText = if (syncing) "Syncing…" else "Sync now"
            if (need == HealthNeed.NONE) {
                Action(syncText, !syncing, ::sync)
                SecondAction(need.action, ready, click = setup::connect)
            } else {
                Action(need.action, ready, setup::connect)
                if (access.granted.isNotEmpty()) SecondAction(syncText, !syncing, click = ::sync)
            }
            SecondAction("Manage permissions") { settingsError = !openHealthPermissions(context) }
            if (settingsError) Hint("Open Health Connect in Android Settings to change access.")
            Hint("Import fills in missing days and keeps the readings you already saved or typed.")
        }
    }
}
