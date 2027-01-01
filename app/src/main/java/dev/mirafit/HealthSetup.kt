package dev.mirafit

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.health.connect.HealthConnectManager
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.time.LocalDate
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

/** Everything one Connect press asks for: each metric, plus older history where Android offers it. */
internal fun healthSetupPermissions(context: Context): List<String> =
    HealthMetric.entries.map { it.permission } +
        listOfNotNull(HISTORY_PERMISSION.takeIf { healthHistoryAvailable(context) })

/** Opens the start page of Health Connect. Android's own code has this name, but the SDK leaves it out. */
internal const val HEALTH_CONNECT_HOME = "android.health.connect.action.HEALTH_HOME_SETTINGS"

/**
 * Opens the place where access to readings is changed. The page about MiraFit in Health Connect is best,
 * but newer versions of Android keep it to themselves and refuse other apps. The start page of Health
 * Connect comes next, and then Android's page about MiraFit.
 */
internal fun openHealthPermissions(context: Context): Boolean =
    listOf(
        Intent(HealthConnectManager.ACTION_MANAGE_HEALTH_PERMISSIONS)
            .putExtra(Intent.EXTRA_PACKAGE_NAME, context.packageName),
        Intent(HEALTH_CONNECT_HOME),
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
    ).any { runCatching { context.startActivity(it) }.isSuccess }

internal enum class HealthNeed(val action: String) {
    NONE("Import all data again"),
    CONNECT("Connect and import all data"),
    ACCESS("Allow all access and import"),
    IMPORT("Import all data"),
}

internal fun healthNeed(access: HealthAccess, missing: Set<String>, imported: Boolean): HealthNeed =
    when {
        !access.available -> HealthNeed.NONE
        access.granted.isEmpty() -> HealthNeed.CONNECT
        missing.isNotEmpty() -> HealthNeed.ACCESS
        !imported -> HealthNeed.IMPORT
        else -> HealthNeed.NONE
    }

/** Imports made before MiraFit recorded them can only be recognized by where a reading came from. */
internal fun hasImportedReadings(health: Map<String, Reading>): Boolean =
    health.values.any { reading ->
        reading.source.startsWith("Health Connect") ||
            listOfNotNull(
                reading.weightSource, reading.stepsSource, reading.activeSource,
                reading.burnSource, reading.sleepSource, reading.workoutSource,
            ).any { it != "Manual" }
    }

/** [before] holds what each day in [added] had earlier. Days changed since the import are left alone. */
internal data class HealthImportUndo(val before: Map<String, Reading?>, val added: Map<String, Reading>) {
    fun apply(current: Map<String, Reading>): Map<String, Reading> = buildMap {
        putAll(current)
        for ((day, reading) in added) {
            if (current[day] != reading) continue
            val earlier = before[day]
            if (earlier == null) remove(day) else put(day, earlier)
        }
    }
}

internal fun missingNames(missing: Set<String>): String =
    (HealthMetric.entries.filter { it.permission in missing }.map { it.title.lowercase() } +
        listOfNotNull("older history".takeIf { HISTORY_PERMISSION in missing })).joinToString()


internal fun healthImportSummary(
    read: HealthHistoryPreview,
    added: Map<String, Reading>,
    missing: Set<String>,
): String = listOfNotNull(
    when {
        read.samples.isEmpty() && read.unread.isEmpty() ->
            "No earlier readings were found in Health Connect. Sync your watch app and check that it can share to Health Connect."
        read.samples.isEmpty() -> null
        added.isEmpty() ->
            "Your saved readings already include everything in Health Connect up to yesterday. " +
                "Today isn’t imported, and shows by itself after a sync."
        else -> {
            val days = added.keys.map(LocalDate::parse)
            "Added new readings for ${added.size} ${if (added.size == 1) "day" else "days"}, " +
                "${days.min().shown()} to ${days.max().shown()}."
        }
    },
    if (read.unread.isEmpty()) null
    else "Some readings could not be read for " + read.unread.joinToString { it.title.lowercase() } +
        ". Import again to fill them in.",
    if (missing.isEmpty()) null
    else "Access is still off for " + missingNames(missing) + ".",
).joinToString("\n\n")

internal sealed interface HealthStep {
    data object Asking : HealthStep
    data object InSettings : HealthStep
    data class Importing(val range: Pair<LocalDate, LocalDate>? = null) : HealthStep
    data class Read(val history: HealthHistoryPreview) : HealthStep
    data object Saving : HealthStep
    data class Done(val title: String, val message: String, val undo: HealthImportUndo? = null) : HealthStep
}

/** One press asks for all access and then imports, whichever screen it starts from. */
@Stable
internal class HealthSetup(
    private val context: Context,
    private val scope: CoroutineScope,
    private val readAccess: (Context) -> HealthAccess = ::healthAccess,
    private val readHistory: suspend (progress: (LocalDate, LocalDate) -> Unit) -> HealthHistoryPreview,
) {
    private val prefs = context.getSharedPreferences("health-setup", Context.MODE_PRIVATE)
    private var askedAt = 0L
    private var refusals = 0
    private var leftForSettings = false
    var askForAccess: (Array<String>) -> Unit = {}

    var access by mutableStateOf(readAccess(context))
        private set
    var missing by mutableStateOf(findMissing())
        private set
    var answered by mutableStateOf(prefs.getBoolean("answered", false))
        private set
    var step by mutableStateOf<HealthStep?>(null)
        private set
    var hidden by mutableStateOf(false)

    /** Whether the question about height, birth date, and sex was answered. It comes only once. */
    var detailsAsked by mutableStateOf(prefs.getBoolean("details", false))
        private set
    private var imported by mutableStateOf(
        if (prefs.contains("imported")) prefs.getBoolean("imported", false) else null
    )

    init {
        refresh()
    }

    fun need(health: Map<String, Reading>): HealthNeed =
        healthNeed(access, missing, imported ?: hasImportedReadings(health))

    /** The Diary mentions only access that its own readings need. */
    fun diaryAction(health: Map<String, Reading>): String? {
        val need = need(health)
        val relevant = need != HealthNeed.ACCESS || diaryHealthMetrics.any { it.permission in missing }
        return need.action.takeIf { step == null && need != HealthNeed.NONE && relevant }
    }

    private fun findMissing(): Set<String> =
        healthSetupPermissions(context).filterTo(mutableSetOf()) {
            context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED
        }

    private fun refresh() {
        access = readAccess(context)
        missing = findMissing()
        if (!access.available) return
        if (access.granted.isNotEmpty()) prefs.edit().putBoolean("connected", true).apply()
        else if (prefs.getBoolean("connected", false)) {
            // All access was removed since the last visit, so offer to connect once more.
            prefs.edit().putBoolean("connected", false).apply()
            answer(false)
        }
    }

    private fun answer(value: Boolean) {
        answered = value
        prefs.edit().putBoolean("answered", value).apply()
    }

    private fun markImported(value: Boolean) {
        imported = value
        prefs.edit().putBoolean("imported", value).apply()
    }

    fun notNow() = answer(true)

    /** Whether it is time to ask for what the own count still needs. The question about Health Connect goes first. */
    fun asksForDetails(d: Diary, today: LocalDate): Boolean =
        !detailsAsked && step == null && access.canRead(HealthMetric.ACTIVE) &&
            (answered || need(d.health) == HealthNeed.NONE) && d.missingDetails(today).isNotEmpty()

    fun detailsAnswered() {
        detailsAsked = true
        prefs.edit().putBoolean("details", true).apply()
    }

    fun connect() {
        if (!access.available || (step != null && step !is HealthStep.Done)) return
        answer(true)
        refresh()
        if (missing.isEmpty()) startImport()
        else {
            step = HealthStep.Asking
            askedAt = SystemClock.elapsedRealtime()
            // Nothing is missing without height and body fat, so they are only asked for along with the rest.
            askForAccess((missing + bodyPermissions.filterNot { canRead(context, it) }).toTypedArray())
        }
    }

    fun accessAnswered() {
        val before = missing
        val quick = step == HealthStep.Asking && SystemClock.elapsedRealtime() - askedAt < 1000
        refresh()
        val refused = missing.isNotEmpty() && missing == before
        refusals = if (refused) refusals + 1 else 0
        // After two refusals Android answers for the user without showing its screen again.
        if (refused && (quick || refusals > 2)) {
            leftForSettings = false
            step = HealthStep.InSettings
            if (!openHealthPermissions(context))
                step = HealthStep.Done(
                    "Access is off",
                    "Open Health Connect in Android Settings and allow access for MiraFit. Then import again.",
                )
        } else continueWithAccess()
    }

    private fun continueWithAccess() {
        if (access.granted.isEmpty())
            step = HealthStep.Done("Not connected", "Health Connect access is off, so nothing was imported. You can connect any time from the Diary or in Settings, Health Connect.")
        else startImport()
    }

    fun paused() {
        if (step == HealthStep.InSettings) leftForSettings = true
    }

    fun resumed() {
        refresh()
        if (step == HealthStep.InSettings && leftForSettings) continueWithAccess()
    }

    private fun startImport() {
        markImported(false)
        hidden = false
        step = HealthStep.Importing()
        scope.launch {
            step = try {
                HealthStep.Read(readHistory { start, end -> step = HealthStep.Importing(start to end) })
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                HealthStep.Done("Import stopped", "Health Connect could not be read. Nothing was changed.")
            }
        }
    }

    fun saving() {
        step = HealthStep.Saving
    }

    fun saveFailed() {
        step = HealthStep.Done("Import stopped", "The readings could not be saved. Nothing was changed.")
    }

    fun saved(read: HealthHistoryPreview, before: Map<String, Reading>, added: Map<String, Reading>) {
        val complete = read.samples.isNotEmpty() && read.unread.isEmpty()
        markImported(complete)
        step = HealthStep.Done(
            if (complete) "Health data imported" else "Import finished",
            healthImportSummary(read, added, missing),
            if (added.isEmpty()) null else HealthImportUndo(added.keys.associateWith { before[it] }, added),
        )
    }

    fun undone() {
        markImported(false)
        step = null
    }

    fun close() {
        step = null
    }
}

/** [save] keeps the readings and then runs its second argument. */
@Composable
internal fun rememberHealthSetup(
    diary: Diary,
    busy: Boolean,
    save: (Diary, () -> Unit) -> Unit,
): HealthSetup {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val setup = remember(context, owner) {
        HealthSetup(context, scope) { progress ->
            readHealthHistory(
                context,
                LocalDate.now(),
                // Android refuses Health Connect reads while MiraFit is in the background.
                ready = { owner.lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.RESUMED) } },
                sources = HealthPages.of(context).sources,
                progress = progress,
            )
        }
    }
    val ask = rememberLauncherForActivityResult(RequestMultiplePermissions()) { setup.accessAnswered() }
    SideEffect { setup.askForAccess = { ask.launch(it) } }
    DisposableEffect(owner, setup) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) setup.paused()
            if (event == Lifecycle.Event.ON_RESUME) setup.resumed()
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    SaveHealthImport(setup, diary, busy, save)
    return setup
}

/** Saves a finished read as soon as the diary is free, so the import never needs a second press. */
@Composable
internal fun SaveHealthImport(
    setup: HealthSetup,
    diary: Diary,
    busy: Boolean,
    save: (Diary, () -> Unit) -> Unit,
) {
    val step = setup.step
    LaunchedEffect(step, busy) {
        if (busy) return@LaunchedEffect
        if (step == HealthStep.Saving) setup.saveFailed()
        if (step is HealthStep.Read) {
            val before = diary.health
            val added = mergeHealthHistory(before, step.history)
            if (added.isEmpty()) setup.saved(step.history, before, added)
            else {
                setup.saving()
                save(diary.copy(health = before + added)) { setup.saved(step.history, before, added) }
            }
        }
    }
}

@Composable
internal fun HealthSetupDialogs(
    setup: HealthSetup,
    health: Map<String, Reading>,
    offer: Boolean,
    undo: (HealthImportUndo) -> Unit,
) {
    when (val step = setup.step) {
        null -> {
            val need = setup.need(health)
            if (offer && !setup.answered && need != HealthNeed.NONE)
                HealthOffer(need, setup.missing, setup::connect, setup::notNow)
        }
        is HealthStep.Importing, is HealthStep.Read, HealthStep.Saving ->
            if (!setup.hidden) HealthProgress((step as? HealthStep.Importing)?.range) { setup.hidden = true }
        is HealthStep.Done -> HealthResult(step, undo, setup::close)
        HealthStep.Asking, HealthStep.InSettings -> {}
    }
}

@Composable
internal fun HealthOffer(need: HealthNeed, missing: Set<String>, connect: () -> Unit, notNow: () -> Unit) {
    AlertDialog(
        onDismissRequest = notNow,
        properties = DialogProperties(dismissOnClickOutside = false),
        title = {
            Text(
                when (need) {
                    HealthNeed.ACCESS -> "Finish connecting Health Connect?"
                    HealthNeed.IMPORT -> "Import all your health data?"
                    else -> "Connect Health Connect?"
                }
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (need == HealthNeed.ACCESS) "MiraFit can’t read these yet: " + missingNames(missing) + "."
                    else "Bring in all your steps, weight, calories, sleep, and workouts."
                )
                if (need != HealthNeed.IMPORT)
                    Hint("On Android’s next screen, choose Allow all. The import then starts by itself.")
                Hint("Readings you already saved or entered stay as they are.")
            }
        },
        confirmButton = {
            DialogAction(connect) { Text(if (need == HealthNeed.IMPORT) "Import" else "Connect and import") }
        },
        dismissButton = { DialogAction(notNow) { Text("Not now") } },
    )
}

@Composable
internal fun HealthProgress(range: Pair<LocalDate, LocalDate>?, hide: () -> Unit) {
    AlertDialog(
        onDismissRequest = hide,
        properties = DialogProperties(dismissOnClickOutside = false),
        title = { Text("Importing health data") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(range?.let { (start, end) -> start.shown() + " to " + end.shown() } ?: "Checking your readings…")
                Hint("Keep MiraFit open. If you switch apps, the import continues when you return.")
            }
        },
        confirmButton = { DialogAction(hide) { Text("Hide") } },
    )
}

@Composable
internal fun HealthResult(done: HealthStep.Done, undo: (HealthImportUndo) -> Unit, close: () -> Unit) {
    val undoButton: (@Composable () -> Unit)? =
        if (done.undo == null) null else ({ DialogAction({ undo(done.undo) }) { Text("Undo") } })
    AlertDialog(
        onDismissRequest = close,
        properties = DialogProperties(dismissOnClickOutside = false),
        title = { Text(done.title) },
        text = { Text(done.message) },
        confirmButton = { DialogAction(close) { Text("Done") } },
        dismissButton = undoButton,
    )
}
