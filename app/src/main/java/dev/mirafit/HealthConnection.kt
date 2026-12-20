package dev.mirafit

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.health.connect.AggregateRecordsGroupedByPeriodResponse
import android.health.connect.AggregateRecordsRequest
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
    TOTAL("Total calories", " kcal", "TOTAL_CALORIES_BURNED");

    val permission = "android.permission.health.READ_" + permission

    fun value(r: Reading): Double? =
        when (this) {
            STEPS -> r.steps
            WEIGHT -> r.kg
            ACTIVE -> r.active
            TOTAL -> r.burn
        }
}

internal data class HealthSample(val value: Double, val day: LocalDate, val source: String)

internal data class HealthAccess(val available: Boolean, val granted: Set<HealthMetric>) {
    val label: String
        get() =
            when {
                !available -> "Unavailable on this device"
                granted.isEmpty() -> "Not connected"
                granted.size < HealthMetric.entries.size -> "Limited access"
                else -> "Connected"
            }
}

internal data class HealthAvailability(
    val samples: Map<HealthMetric, HealthSample>,
    val failed: Set<HealthMetric>,
    val checkedAt: LocalDateTime,
)

private fun access(context: Context) =
    HealthAccess(
        context.getSystemService(HealthConnectManager::class.java) != null,
        HealthMetric.entries.filterTo(mutableSetOf()) {
            context.checkSelfPermission(it.permission) == PackageManager.PERMISSION_GRANTED
        },
    )

private fun healthSource(context: Context, packages: Set<String>): String =
    packages
        .map { name ->
            when (name) {
                "com.huami.watch.hmwatchmanager" -> "Zepp"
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

private suspend fun HealthConnectManager.latestMetrics(
    context: Context,
    day: LocalDate,
    granted: Set<HealthMetric>,
): HealthAvailability = coroutineScope {
    val range =
        LocalTimeRangeFilter.Builder()
            .setStartTime(day.minusDays(29).atStartOfDay())
            .setEndTime(day.plusDays(1).atStartOfDay())
            .build()

    suspend fun <T : Any> latest(type: AggregationType<T>, convert: (T) -> Double): HealthSample? {
        val request = AggregateRecordsRequest.Builder<T>(range).addAggregationType(type).build()
        val result =
            withTimeout(6000) {
                suspendCancellableCoroutine<List<AggregateRecordsGroupedByPeriodResponse<T>>> {
                    continuation ->
                    aggregateGroupByPeriod(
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
        val bucket =
            result.filter { it.get(type) != null }.maxByOrNull { it.startTime } ?: return null
        return HealthSample(
            convert(bucket.get(type) ?: return null),
            bucket.startTime.toLocalDate(),
            healthSource(
                context,
                if (SdkExtensions.getExtensionVersion(Build.VERSION_CODES.UPSIDE_DOWN_CAKE) >= 10)
                    bucket.getDataOrigins(type).orEmpty().map { it.packageName }.toSet()
                else emptySet(),
            ),
        )
    }

    val checked =
        granted
            .map { metric ->
                async {
                    metric to
                        try {
                            Result.success(
                                when (metric) {
                                    HealthMetric.STEPS ->
                                        latest(StepsRecord.STEPS_COUNT_TOTAL) { it.toDouble() }
                                    HealthMetric.WEIGHT ->
                                        latest(WeightRecord.WEIGHT_AVG) { it.inGrams / 1000.0 }
                                    HealthMetric.ACTIVE ->
                                        latest(ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL) {
                                            it.inCalories / 1000.0
                                        }
                                    HealthMetric.TOTAL ->
                                        latest(TotalCaloriesBurnedRecord.ENERGY_TOTAL) {
                                            it.inCalories / 1000.0
                                        }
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
    HealthAvailability(
        checked.mapNotNull { (metric, result) -> result.getOrNull()?.let { metric to it } }.toMap(),
        checked.filter { (_, result) -> result.isFailure }.map { it.first }.toSet(),
        LocalDateTime.now(),
    )
}

internal fun lastSavedMetric(
    history: Map<String, Reading>,
    metric: HealthMetric,
    today: LocalDate,
): HealthSample? =
    history.entries
        .asSequence()
        .mapNotNull { (day, reading) ->
            val value = metric.value(reading) ?: return@mapNotNull null
            val date = LocalDate.parse(day)
            if (date.isAfter(today)) return@mapNotNull null
            val source =
                when {
                    reading.source.endsWith("earlier values") -> "MiraFit"
                    reading.source.startsWith("Health Connect") -> "Health Connect"
                    else -> reading.source
                }
            HealthSample(value, date, source)
        }
        .maxByOrNull { it.day }

@Composable
internal fun HealthConnection(history: Map<String, Reading>) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val now = LocalDate.now()
    var connection by remember { mutableStateOf(access(context)) }
    var current by remember { mutableStateOf<HealthAvailability?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var settingsError by remember { mutableStateOf(false) }
    val requestPermissions =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            refresh++
        }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refresh++
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(refresh, now) {
        connection = access(context)
        current = null
        val healthConnect = context.getSystemService(HealthConnectManager::class.java)
        current =
            healthConnect?.latestMetrics(context, now, connection.granted)
                ?: HealthAvailability(emptyMap(), emptySet(), LocalDateTime.now())
    }
    Panel {
        Heading("Health Connect")
        Text(connection.label, fontWeight = FontWeight.Bold)
        Hint(
            current
                ?.checkedAt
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
            TextButton({ refresh++ }, enabled = current != null) { Text("Refresh") }
        }
        if (settingsError) Hint("Open Health Connect in Android Settings to change access.")
        HealthMetric.entries.forEach { metric ->
            HorizontalDivider()
            val live = current?.samples?.get(metric)
            val saved = remember(history, metric, now) { lastSavedMetric(history, metric, now) }
            val sample = listOfNotNull(live, saved).maxByOrNull { it.day }
            Column {
                if (sample == null) NameAndValue(metric.title, "—")
                else {
                    NameAndValue(metric.title, sample.value.f() + metric.unit)
                    val date =
                        sample.day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
                    Hint(date + " · " + sample.source + if (sample == live) "" else " · Saved")
                }
                val status =
                    when {
                        !connection.available -> null
                        metric !in connection.granted -> "Permission needed"
                        current == null -> "Checking for readings…"
                        metric in current!!.failed -> "Couldn’t read from Health Connect"
                        live == null -> "No available Health Connect readings in the last 30 days"
                        else -> null
                    }
                if (status != null) Hint(status)
            }
        }
    }
}
