package dev.mirafit

import android.content.Context
import android.content.Intent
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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.Period
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.*

internal enum class HealthMetric(val title: String, val unit: String, permission: String) {
    STEPS("Steps", "", "STEPS"),
    WEIGHT("Weight", " kg", "WEIGHT"),
    ACTIVE("Active calories", " kcal", "ACTIVE_CALORIES_BURNED"),
    TOTAL("Total calories", " kcal", "TOTAL_CALORIES_BURNED"),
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
)

internal fun healthAccess(context: Context) =
    HealthAccess(
        context.getSystemService(HealthConnectManager::class.java) != null,
        HealthMetric.entries.filterTo(mutableSetOf()) {
            context.checkSelfPermission(it.permission) == PackageManager.PERMISSION_GRANTED
        },
    )

internal fun healthSource(context: Context, packages: Set<String>): String =
    packages
        .map { name ->
            when (name) {
                "com.huami.watch.hmwatchmanager" -> "Zepp"
                "com.etekcity.vesyncplatform" -> "VeSync"
                "com.sec.android.app.shealth" -> "Samsung Health"
                "com.google.android.apps.fitness" -> "Google Fit"
                else ->
                    runCatching {
                            val manager = context.packageManager
                            manager
                                .getApplicationLabel(manager.getApplicationInfo(name, 0))
                                .toString()
                        }
                        .getOrDefault(name)
            }
        }
        .distinct()
        .sorted()
        .joinToString()
        .ifEmpty { "Health Connect" }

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
 * import leaves it off, because it keeps the first total it saves for a day.
 */
internal suspend fun loadHealthTimeline(
    context: Context,
    start: LocalDate,
    end: LocalDate,
    metrics: Set<HealthMetric>,
    burnSoFar: Boolean = false,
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
                                        daily(StepsRecord.STEPS_COUNT_TOTAL) { it.toDouble() }
                                    HealthMetric.WEIGHT ->
                                        daily(WeightRecord.WEIGHT_AVG) { it.inGrams / 1000.0 }
                                    HealthMetric.ACTIVE ->
                                        daily(ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL) {
                                            it.inCalories / 1000.0
                                        }
                                    HealthMetric.TOTAL -> totalBurn()
                                    HealthMetric.SLEEP -> manager.sleepSamples(context, start, end)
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
            else -> savedSource.replace("com.etekcity.vesyncplatform", "VeSync")
        }
    return HealthSample(value, day, source)
}

internal fun lastSavedMetric(
    history: Map<String, Reading>,
    metric: HealthMetric,
    today: LocalDate,
): HealthSample? =
    history.entries
        .asSequence()
        .mapNotNull { (day, reading) ->
            val date = LocalDate.parse(day)
            if (date.isAfter(today)) null else savedHealthSample(reading, metric, date)
        }
        .maxByOrNull { it.day }

/** Live readings for a screen. Reads recent days alone when Android denies the older ones. */
private suspend fun readHealthTimeline(
    context: Context,
    start: LocalDate,
    end: LocalDate,
    metrics: Set<HealthMetric>,
): HealthTimeline {
    val timeline = loadHealthTimeline(context, start, end, metrics, burnSoFar = true)
    val recent = LocalDate.now().minusDays(29)
    if (timeline.failed.isEmpty() || start >= recent || end < recent || hasHealthHistoryAccess(context))
        return timeline
    val retry = loadHealthTimeline(context, recent, end, timeline.failed, burnSoFar = true)
    return timeline.copy(samples = timeline.samples + retry.samples, failed = retry.failed)
}

/**
 * Keeps the readings of report pages, so a page that slides in already has its charts. Returning to
 * the app reads them again, and the earlier readings stay on screen until the new ones arrive.
 */
@Stable
internal class HealthPages(private val context: Context) {
    private data class Range(val start: LocalDate, val end: LocalDate, val metrics: Set<HealthMetric>)

    private val saved = mutableStateMapOf<Range, Pair<Int, HealthTimeline>>()
    private var access by mutableStateOf(healthAccess(context))
    var visit by mutableIntStateOf(0)
        private set

    fun resume() {
        val current = healthAccess(context)
        if (current != access) saved.clear()
        access = current
        visit++
    }

    suspend fun load(start: LocalDate, end: LocalDate, metrics: Set<HealthMetric>) {
        if (metrics.none(access::canRead)) return
        val range = Range(start, end, metrics)
        val reading = visit
        val known = saved[range]
        val recent = known?.second?.checkedAt?.isAfter(LocalDateTime.now().minusMinutes(1)) == true
        if (known?.first == reading && recent) return
        saved[range] = reading to readHealthTimeline(context, start, end, metrics)
    }

    @Composable
    fun timeline(start: LocalDate, end: LocalDate, metrics: Set<HealthMetric>): HealthTimeline {
        LaunchedEffect(start, end, metrics, visit) { load(start, end, metrics) }
        return saved[Range(start, end, metrics)]?.second ?: remember(access, metrics) {
            HealthTimeline(
                access,
                checkedAt = if (metrics.none(access::canRead)) LocalDateTime.now() else null,
            )
        }
    }
}

@Composable
internal fun rememberHealthPages(): HealthPages {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val pages = remember(context) { HealthPages(context) }
    DisposableEffect(owner, pages) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) pages.resume()
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    return pages
}

@Composable
internal fun rememberHealthTimeline(
    start: LocalDate,
    end: LocalDate,
    metrics: Set<HealthMetric>,
    refresh: Int = 0,
): HealthTimeline {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var resume by remember { mutableIntStateOf(0) }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resume++
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    val access = remember(context, refresh, resume) { healthAccess(context) }
    val waiting =
        remember(access, metrics, refresh, resume) {
            HealthTimeline(
                access,
                checkedAt = if (metrics.none(access::canRead)) LocalDateTime.now() else null,
            )
        }
    if (waiting.checkedAt != null) return waiting
    return key(start, end, metrics, access) {
        produceState(waiting, refresh, resume) {
            value = waiting
            value = readHealthTimeline(context, start, end, metrics)
        }.value
    }
}

internal fun HealthTimeline.missing(metric: HealthMetric): String =
    when {
        !access.available -> "Health Connect unavailable"
        !access.canRead(metric) -> "Permission needed"
        checkedAt == null -> "Checking for readings…"
        metric in failed -> "Couldn’t read data"
        metric == HealthMetric.SLEEP -> "No sleep synced"
        metric == HealthMetric.WORKOUT -> "No workout calorie data"
        else -> "No readings"
    }

internal fun HealthMetric.display(value: Double): String =
    if (this == HealthMetric.SLEEP) {
        val minutes = kotlin.math.round(value).toInt()
        if (minutes < 60) minutes.toString() + "m"
        else (minutes / 60).toString() + "h " + (minutes % 60) + "m"
    } else if (this == HealthMetric.WEIGHT) value.f() + unit
    else java.text.NumberFormat.getIntegerInstance().format(value) + unit

@Composable
internal fun HealthConnection(history: Map<String, Reading>) {
    val context = LocalContext.current
    val now = LocalDate.now()
    var refresh by remember { mutableIntStateOf(0) }
    var settingsError by remember { mutableStateOf(false) }
    val current =
        rememberHealthTimeline(now.minusDays(29), now, HealthMetric.entries.toSet(), refresh)
    val connection = current.access
    val requestPermissions =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            refresh++
        }
    Panel {
        Heading("Health Connect")
        Text(connection.label, fontWeight = FontWeight.Bold)
        Hint(
            current.checkedAt
                ?.format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT))
                ?.let { "Last checked " + it } ?: "Checking access and readings…"
        )
        Liner {
            TextButton(
                {
                    settingsError = false
                    val manage =
                        Intent(HealthConnectManager.ACTION_MANAGE_HEALTH_PERMISSIONS)
                            .putExtra(Intent.EXTRA_PACKAGE_NAME, context.packageName)
                    runCatching { context.startActivity(manage) }
                        .onFailure {
                            if (connection.granted.size < HealthMetric.entries.size)
                                requestPermissions.launch(
                                    HealthMetric.entries.map { it.permission }.toTypedArray()
                                )
                            else settingsError = true
                        }
                },
                enabled = connection.available,
                modifier = Modifier.weight(1f),
            ) {
                Text("Manage permissions")
            }
            TextButton({ refresh++ }, enabled = current.checkedAt != null) { Text("Refresh") }
        }
        if (settingsError) Hint("Open Health Connect in Android Settings to change access.")
        HealthMetric.entries.forEach { metric ->
            HorizontalDivider()
            val live = current.samples[metric]?.maxByOrNull { it.day }
            val saved = remember(history, metric, now) { lastSavedMetric(history, metric, now) }
            val sample = listOfNotNull(live, saved).maxByOrNull { it.day }
            Column {
                if (sample == null) NameAndValue(metric.title, "—")
                else {
                    NameAndValue(metric.title, metric.display(sample.value))
                    val date =
                        sample.day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
                    Hint(date + " · " + sample.source + if (sample == live) "" else " · Saved")
                }
                if (live == null && connection.available) Hint(current.missing(metric))
            }
        }
    }
}
