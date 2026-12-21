package dev.mirafit

import android.content.Context
import android.content.pm.PackageManager
import android.health.connect.*
import android.health.connect.datatypes.*
import android.os.OutcomeReceiver
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import java.time.*
import kotlin.coroutines.*
import kotlinx.coroutines.*

val permissions =
    listOf("WEIGHT", "STEPS", "ACTIVE_CALORIES_BURNED", "TOTAL_CALORIES_BURNED", "SLEEP").map {
        "android.permission.health.READ_" + it
    }

suspend fun health(c: Context, date: LocalDate): Reading {
    val hc =
        c.getSystemService(HealthConnectManager::class.java) ?: error("Health Connect unavailable")
    val zone = ZoneId.systemDefault()
    val time =
        TimeInstantRangeFilter.Builder()
            .setStartTime(date.atStartOfDay(zone).toInstant())
            .setEndTime(date.plusDays(1).atStartOfDay(zone).toInstant())
            .build()
    val providers = mutableSetOf<String>()
    suspend fun <T : Any> get(i: Int, type: AggregationType<T>): T? {
        if (c.checkSelfPermission(permissions[i]) != PackageManager.PERMISSION_GRANTED) return null
        return suspendCancellableCoroutine { cont ->
            hc.aggregate(
                AggregateRecordsRequest.Builder<T>(time).addAggregationType(type).build(),
                c.mainExecutor,
                object : OutcomeReceiver<AggregateRecordsResponse<T>, HealthConnectException> {
                    override fun onResult(result: AggregateRecordsResponse<T>) {
                        providers.addAll(
                            result.getDataOrigins(type).orEmpty().map { it.packageName }
                        )
                        cont.resume(result.get(type))
                    }

                    override fun onError(error: HealthConnectException) {
                        cont.resumeWithException(error)
                    }
                },
            )
        }
    }
    suspend fun <T : Any> safe(i: Int, type: AggregationType<T>): T? =
        try {
            withTimeout(6000) { get(i, type) }
        } catch (e: TimeoutCancellationException) {
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    val kg = safe(0, WeightRecord.WEIGHT_AVG)?.inGrams?.div(1000.0)
    val steps = safe(1, StepsRecord.STEPS_COUNT_TOTAL)?.toDouble()
    val active = safe(2, ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL)?.inCalories?.div(1000.0)
    val total = safe(3, TotalCaloriesBurnedRecord.ENERGY_TOTAL)?.inCalories?.div(1000.0)
    val sleep =
        if (c.checkSelfPermission(HealthMetric.SLEEP.permission) == PackageManager.PERMISSION_GRANTED) {
            try {
                hc.sleepSamples(c, date, date).firstOrNull()
            } catch (_: TimeoutCancellationException) {
                null
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        } else null
    require(listOfNotNull(kg, steps, active, total, sleep).isNotEmpty()) {
        "No readings. Check Zepp sync and permissions."
    }
    return Reading(
        kg,
        steps,
        active,
        total,
        "Health Connect · " +
            LocalDateTime.now().withNano(0).toString().replace('T', ' ') +
            " · " +
            providers.joinToString(),
        sleepMinutes = sleep?.value,
        sleepSource = sleep?.source,
    )
}

fun Reading.fillMissing(previous: Reading?): Reading {
    if (previous == null) return this
    val mixed =
        listOf(
                kg to previous.kg,
                steps to previous.steps,
                active to previous.active,
                burn to previous.burn,
                sleepMinutes to previous.sleepMinutes,
                workoutCalories to previous.workoutCalories,
            )
            .any { it.first == null && it.second != null }
    return Reading(
        kg ?: previous.kg,
        steps ?: previous.steps,
        active ?: previous.active,
        burn ?: previous.burn,
        if (mixed) "$source · includes earlier values" else source,
        if (kg == null && previous.kg != null) previous.weightSource ?: previous.source
        else weightSource,
        sleepMinutes ?: previous.sleepMinutes,
        if (sleepMinutes == null && previous.sleepMinutes != null) previous.sleepSource ?: previous.source
        else sleepSource,
        workoutCalories ?: previous.workoutCalories,
        if (workoutCalories == null) previous.workoutSource else workoutSource,
        if (steps == null && previous.steps != null) previous.stepsSource ?: previous.source else stepsSource,
        if (active == null && previous.active != null) previous.activeSource ?: previous.source else activeSource,
        if (burn == null && previous.burn != null) previous.burnSource ?: previous.source else burnSource,
    )
}

private fun Reading.keepManualReadings(old: Reading?): Reading {
    val withWeight = if (old?.weightSource == "Manual" && old.kg != null)
        copy(kg = old.kg, weightSource = old.weightSource) else this
    return if (old?.sleepSource == "Manual" && old.sleepMinutes != null)
        withWeight.copy(sleepMinutes = old.sleepMinutes, sleepSource = old.sleepSource) else withWeight
}

fun importWeek(previous: Map<String, Reading>, readings: Map<String, Reading>) =
    readings
        .mapNotNull { (day, r) ->
            val old = previous[day]
            val manualWeightOrSleepOnly =
                old != null && (old.weightSource == "Manual" || old.sleepSource == "Manual") &&
                    (old.kg == null || old.weightSource == "Manual") &&
                    (old.sleepMinutes == null || old.sleepSource == "Manual") &&
                    listOfNotNull(old.steps, old.burn, old.active, old.workoutCalories).isEmpty()
            if (
                old != null &&
                    !manualWeightOrSleepOnly &&
                    (!old.source.startsWith("Health Connect") ||
                        old.source.endsWith("earlier values"))
            )
                null
            else {
                val merged = r.keepManualReadings(old).fillMissing(old)
                if (old?.copy(source = merged.source) == merged) null else day to merged
            }
        }
        .toMap()

private enum class HealthImport { DAY, WEEK, HISTORY }

@Composable
fun HealthPanel(d: Diary, date: LocalDate, save: (Diary) -> Unit, manualOnly: Boolean = false) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    val key = date.toString()
    val old = d.health[key]
    var info by remember { mutableStateOf("") }
    var input by remember(key, old) { mutableStateOf(old ?: Reading()) }
    var loading by remember { mutableStateOf(false) }
    var importMode by remember { mutableStateOf(HealthImport.DAY) }
    var pending by remember(d, key) { mutableStateOf<Map<String, Reading>>(emptyMap()) }
    fun load() {
        scope.launch {
            loading = true
            try {
                pending = emptyMap()
                if (importMode == HealthImport.HISTORY) {
                    val preview = readHealthHistory(c, LocalDate.now()) { start, end ->
                        info = "Reading $start – $end"
                    }
                    pending = mergeHealthHistory(d.health, preview)
                    val first = preview.samples.keys.minOrNull()
                    val last = preview.samples.keys.maxOrNull()
                    val coverage = if (first == null) "No readable history was found."
                        else "${preview.samples.size} days found · $first – $last"
                    val partial = if (preview.unread.isEmpty()) ""
                        else " Some history could not be read for " +
                            preview.unread.joinToString { it.title.lowercase() } + "."
                    val access = if (preview.fullAccess) "" else " Using the history Android currently allows."
                    info = "$coverage ${pending.size} days have new readings.$access$partial"
                } else if (importMode == HealthImport.WEEK) {
                    val readings = mutableMapOf<String, Reading>()
                    for (i in 0L..6L) {
                        val day = date.minusDays(i)
                        try {
                            readings[day.toString()] = health(c, day)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {}
                    }
                    pending = importWeek(d.health, readings)
                    info =
                        "Read ${readings.size} of 7 days · ${pending.size} new or changed. Manual and mixed days are protected."
                } else {
                    val fresh = health(c, date)
                    input = fresh.keepManualReadings(old).fillMissing(old)
                    val missing =
                        listOf(
                                "weight" to fresh.kg,
                                "steps" to fresh.steps,
                                "active" to fresh.active,
                                "total" to fresh.burn,
                                "sleep" to fresh.sleepMinutes,
                            )
                            .filter { it.second == null }
                            .joinToString { it.first }
                    info =
                        if (missing.isEmpty()) "Preview only · review before saving"
                        else "No new data for $missing. Prior values kept if available."
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                info = "Could not read data. Check access and Zepp sync. " + (e.message ?: "")
            } finally {
                loading = false
            }
        }
    }
    val ask =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            load()
        }
    if (!manualOnly) {
        val available = c.getSystemService(HealthConnectManager::class.java) != null
        Panel {
            Heading("Import readings")
            Hint(
                "Read daily averages for weight and totals for steps and energy. Saved readings stay on this device. Sync your watch in Zepp first and allow sharing to Health Connect if available. Missing values keep earlier readings."
            )
            Action(if (loading) "Reading…" else "Read Health Connect", available && !loading) {
                importMode = HealthImport.DAY
                ask.launch(permissions.toTypedArray())
            }
            OutlinedButton(
                {
                    importMode = HealthImport.WEEK
                    ask.launch(permissions.toTypedArray())
                },
                enabled = available && !loading,
                shape = ControlShape,
            ) {
                Text("Preview 7 days through $date")
            }
            OutlinedButton(
                {
                    importMode = HealthImport.HISTORY
                    val requested = HealthMetric.entries.map { it.permission }.toMutableList()
                    if (healthHistoryAvailable(c)) requested += HISTORY_PERMISSION
                    ask.launch(requested.toTypedArray())
                },
                enabled = available && !loading,
                shape = ControlShape,
            ) { Text("Import all history") }
            if (info.isNotBlank()) Text(info)
            if (pending.isNotEmpty()) {
                pending.entries.toList().takeLast(7).reversed().forEach { (day, r) ->
                    Text(
                        "$day · ${r.kg?.f()?:"—"} kg · ${r.steps?.f()?:"—"} steps · ${r.active?.f()?:"—"} active · ${r.burn?.f()?:"—"} total kcal" +
                            (r.sleepMinutes?.let { " · ${HealthMetric.SLEEP.display(it)} sleep" } ?: "")
                    )
                    Hint(r.source)
                }
                if (pending.size > 7) Hint("Showing the seven most recent changes. Saving includes all ${pending.size} days.")
                Action("Save ${pending.size} days", !loading) {
                    save(d.copy(health = d.health + pending))
                    pending = emptyMap()
                    info = ""
                }
                TextButton({
                    pending = emptyMap()
                    info = ""
                }) {
                    Text("Discard preview")
                }
            }
        }
    }
    key(key, input, old) {
        val values = remember {
            mutableStateListOf(
                *listOf(input.kg, input.steps, input.active, input.burn)
                    .map { it?.f() ?: "" }
                    .toTypedArray()
            )
        }
        Panel {
            Heading("Review or enter manually")
            Hint(input.source)
            input.sleepMinutes?.let { Hint("Sleep · " + HealthMetric.SLEEP.display(it)) }
            listOf("Weight (kg)", "Steps", "Active kcal", "Total kcal including active")
                .forEachIndexed { i, label -> Input(label, values[i], true) { values[i] = it } }
            val parsed = values.map { it.toDoubleOrNull() }
            val ok =
                values.indices.all { i ->
                    values[i].isBlank() ||
                        parsed[i]?.let {
                            it.isFinite() &&
                                it >= 0 &&
                                it <= 1e7 &&
                                (i != 0 || it > 0) &&
                                (i != 1 || it % 1.0 == 0.0)
                        } == true
                }
            Action("Save readings", ok && parsed.any { it != null }) {
                val r = Reading(
                    parsed[0], parsed[1], parsed[2], parsed[3],
                    sleepMinutes = input.sleepMinutes,
                    sleepSource = input.sleepSource,
                    workoutCalories = input.workoutCalories,
                    workoutSource = input.workoutSource,
                    stepsSource = if (parsed[1] == input.steps) input.stepsSource else "Manual",
                    activeSource = if (parsed[2] == input.active) input.activeSource else "Manual",
                    burnSource = if (parsed[3] == input.burn) input.burnSource else "Manual",
                )
                save(
                    d.copy(
                        health =
                            d.health +
                                (key to
                                    if (input.copy(source = "Manual", weightSource = null) == r)
                                        input
                                    else r)
                    )
                )
                info = ""
            }
            if (old != null) Hint("Saved · " + old.source)
        }
    }
}
