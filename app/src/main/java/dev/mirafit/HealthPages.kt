package dev.mirafit

import android.content.Context
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal data class HealthMonthKey(val metric: HealthMetric, val month: YearMonth)

/** One metric for one month. [visit] is the app visit that read it, or -1 for a copy saved earlier. */
internal data class HealthMonth(
    val samples: List<HealthSample>,
    val readAt: LocalDateTime,
    val visit: Int = -1,
    val failed: Boolean = false,
    /** Whether Android allowed older dates at the time. */
    val history: Boolean = false,
)

/** Months between two dates, newest first, because recent readings matter most. */
internal fun healthMonths(start: LocalDate, end: LocalDate): List<YearMonth> =
    generateSequence(YearMonth.from(end)) { it.minusMonths(1) }
        .takeWhile { it >= YearMonth.from(start) }
        .toList()

/** What can come from an order of apps in the Diary and Reports. */
internal val orderedMetrics = setOf(HealthMetric.STEPS, HealthMetric.SLEEP, HealthMetric.WEIGHT)

private val LONG_AGO: LocalDateTime = LocalDateTime.of(2000, 1, 1, 0, 0)

private const val SAVED_HEADER = "mirafit-health-1"

internal fun encodeHealthMonths(months: Map<HealthMonthKey, HealthMonth>, today: LocalDate): String =
    buildString {
        appendLine(SAVED_HEADER)
        for ((key, month) in months) {
            if (month.failed) continue
            appendLine("M\t${key.metric.name}\t${key.month}\t${month.readAt}\t${month.history}")
            // Today is still changing, so it is always read again.
            month.samples.filter { it.day < today }.forEach {
                appendLine("S\t${it.day}\t${it.value}\t${it.source.replace(Regex("\\s+"), " ")}")
            }
        }
    }

internal fun decodeHealthMonths(text: String): Map<HealthMonthKey, HealthMonth> = runCatching {
    val lines = text.lineSequence().filter { it.isNotEmpty() }.iterator()
    require(lines.hasNext() && lines.next() == SAVED_HEADER)
    val months = linkedMapOf<HealthMonthKey, HealthMonth>()
    var key: HealthMonthKey? = null
    var samples = mutableListOf<HealthSample>()
    for (line in lines) {
        val parts = line.split('\t')
        if (parts[0] == "M") {
            samples = mutableListOf()
            key = HealthMonthKey(HealthMetric.valueOf(parts[1]), YearMonth.parse(parts[2]))
            months[key] = HealthMonth(samples, LocalDateTime.parse(parts[3]), history = parts[4].toBoolean())
        } else {
            checkNotNull(key)
            samples += HealthSample(parts[2].toDouble(), LocalDate.parse(parts[1]), SourceNames.inText(parts[3]))
        }
    }
    months
}.getOrDefault(emptyMap())

/**
 * Health Connect readings by month, shared by the screens that show them. Each metric appears as
 * soon as it is read. Finished days stay in a private file outside backups, so long periods open
 * at once and are checked again in the background.
 */
@Stable
internal class HealthPages(
    private val file: File,
    private val scope: CoroutineScope,
    private val currentAccess: () -> HealthAccess,
    private val hasHistory: () -> Boolean,
    private val read: suspend (HealthMetric, LocalDate, LocalDate) -> HealthTimeline,
) {
    private val saved = mutableStateMapOf<HealthMonthKey, HealthMonth>()
    private val locks = HealthMetric.entries.associateWith { Mutex() }
    private val fileLock = Mutex()
    private var restored = false
    private var changed = false
    private var access by mutableStateOf(currentAccess())
    var visit by mutableIntStateOf(0)
        private set

    /** The single records behind MiraFit's own count of the activity. */
    val moves = MoveDays { _, _ -> MoveRecords() }

    var sharing: suspend (Context, HealthMetric, LocalDate) -> Map<String, java.time.Instant> = ::sharingApps

    /** From which apps the readings come. */
    var sources: List<SourcePlan>? = null
        private set
    private var sourcesKnown = false

    fun resume() {
        access = currentAccess()
        forgetUnreadable()
        moves.resume()
        if (!access.canRead(HealthMetric.ACTIVE) && !access.canRead(HealthMetric.TOTAL)) moves.forget()
        visit++
    }

    /** Takes over the [sources] of the diary, and reads the days again that they change. */
    fun use(next: List<SourcePlan>?) {
        val old = sources
        if (sourcesKnown && next == old) return
        sources = next
        // What was saved earlier was read with the sources of that time.
        if (!sourcesKnown) {
            sourcesKnown = true
            return
        }
        fun other(key: HealthMonthKey) =
            (1..key.month.lengthOfMonth()).any { key.month.atDay(it).let { day -> old.order(day, key.metric) != next.order(day, key.metric) } }
        val stale = saved.keys.filter { it.metric in orderedMetrics && other(it) }
        for (key in stale) saved[key] = saved.getValue(key).copy(readAt = LONG_AGO, visit = -1)
        if (stale.isNotEmpty()) visit++
    }

    // A reading must not outlive its permission.
    private fun forgetUnreadable() {
        val lost = saved.keys.filterNot { access.canRead(it.metric) }
        if (lost.isEmpty()) return
        lost.forEach(saved::remove)
        changed = true
        if (restored) scope.launch { store() }
    }

    private suspend fun restore() = fileLock.withLock {
        if (restored) return@withLock
        val months = withContext(Dispatchers.IO) {
            if (file.exists()) decodeHealthMonths(file.readText()) else emptyMap()
        }
        months.forEach { (key, month) -> if (key !in saved) saved[key] = month }
        restored = true
        forgetUnreadable()
    }

    private suspend fun store() = fileLock.withLock {
        if (!changed) return@withLock
        changed = false
        val months = saved.toMap()
        withContext(Dispatchers.IO) {
            runCatching {
                val next = File(file.path + ".new")
                next.writeText(encodeHealthMonths(months, LocalDate.now()))
                next.takePlaceOf(file)
            }
        }
        Unit
    }

    private fun isFresh(key: HealthMonthKey, reading: Int): Boolean {
        val known = saved[key] ?: return false
        val now = LocalDateTime.now()
        if (known.visit == reading && known.readAt > now.minusMinutes(1)) return true
        // Late watch syncs change recent days. Older months are checked once a day.
        return !known.failed && known.history == hasHistory() && known.readAt > now.minusDays(1) &&
            key.month.atEndOfMonth() < now.toLocalDate().minusDays(30)
    }

    /** Reads what is missing or out of date. [force] reads again even right after another read. */
    suspend fun load(start: LocalDate, end: LocalDate, metrics: Set<HealthMetric>, force: Boolean = false) {
        restore()
        val reading = visit
        val today = LocalDate.now()
        val months = healthMonths(start, minOf(end, today))
        try {
            coroutineScope {
                metrics.filter(access::canRead).forEach { metric ->
                    launch {
                        for ((index, month) in months.withIndex()) {
                            val key = HealthMonthKey(metric, month)
                            val worked = locks.getValue(metric).withLock {
                                if (!force && isFresh(key, reading)) saved[key]?.failed != true
                                else readMonth(key, reading, today)
                            }
                            if (!worked && !hasHistory()) {
                                // Android limits older dates without the history permission.
                                months.drop(index + 1).forEach { fail(HealthMonthKey(metric, it), reading) }
                                break
                            }
                        }
                    }
                }
            }
        } finally {
            scope.launch { store() }
        }
    }

    private fun fail(key: HealthMonthKey, reading: Int) {
        val known = saved[key]
        // Readings from before the history permission was withdrawn are dropped with it.
        val kept = known?.samples?.takeIf { !known.history || hasHistory() }.orEmpty()
        saved[key] = HealthMonth(kept, LocalDateTime.now(), reading, failed = true, history = hasHistory())
        if (known != null && kept.isEmpty()) changed = true
    }

    private suspend fun readMonth(key: HealthMonthKey, reading: Int, today: LocalDate): Boolean {
        val first = key.month.atDay(1)
        val last = minOf(key.month.atEndOfMonth(), today)
        var result = read(key.metric, first, last)
        val recent = today.minusDays(29)
        if (key.metric in result.failed && first < recent && last >= recent && !hasHistory())
            result = read(key.metric, recent, last)
        val samples = result.samples[key.metric]
        if (samples == null) {
            fail(key, reading)
            return false
        }
        saved[key] = HealthMonth(samples, LocalDateTime.now(), reading, history = hasHistory())
        changed = true
        return true
    }

    fun readings(start: LocalDate, end: LocalDate, metrics: Set<HealthMetric>): HealthTimeline {
        val readable = metrics.filter(access::canRead)
        if (readable.isEmpty()) return HealthTimeline(access, checkedAt = LocalDateTime.MIN)
        val keys = healthMonths(start, maxOf(start, minOf(end, LocalDate.now())))
        val found = readable.associateWith { metric -> keys.map { saved[HealthMonthKey(metric, it)] } }
        return HealthTimeline(
            access,
            samples = found.mapValues { (_, months) ->
                months.filterNotNull().flatMap { it.samples }.filter { it.day in start..end }.sortedBy { it.day }
            },
            failed = found.filterValues { months -> months.any { it?.failed == true } }.keys,
            checkedAt = found.values.flatten().filterNotNull().maxOfOrNull { it.readAt },
            pending = found.filterValues { months -> months.any { it == null } }.keys,
        )
    }

    /** Shows what is known now. Call [load] to read it. */
    @Composable
    fun timeline(start: LocalDate, end: LocalDate, metrics: Set<HealthMetric>): HealthTimeline =
        remember(this, start, end, metrics) { derivedStateOf { readings(start, end, metrics) } }.value

    companion object {
        private var shared: Pair<Context, HealthPages>? = null

        fun of(context: Context): HealthPages {
            val app = context.applicationContext
            SourceNames.connect(app)
            shared?.let { (owner, pages) -> if (owner === app) return pages }
            lateinit var pages: HealthPages
            pages = HealthPages(
                File(app.noBackupFilesDir, "health-readings.txt"),
                CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
                { healthAccess(app) },
                { hasHealthHistoryAccess(app) },
            ) { metric, start, end -> loadHealthTimeline(app, start, end, setOf(metric), burnSoFar = true, sources = pages.sources) }
            pages.moves.read = { start, end -> readMoves(app, start, end) }
            shared = app to pages
            return pages
        }
    }
}

@Composable
internal fun rememberHealthPages(): HealthPages {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val pages = remember(context) { HealthPages.of(context) }
    DisposableEffect(owner, pages) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) pages.resume()
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    return pages
}
