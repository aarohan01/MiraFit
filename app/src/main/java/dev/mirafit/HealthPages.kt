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
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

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

/** New readings wait this long for each other at most, in milliseconds. */
internal const val TOGETHER = 1000L

internal fun encodeHealthMonths(months: Map<HealthMonthKey, HealthMonth>, own: LastOwn? = null): String =
    buildString {
        appendLine(SAVED_HEADER)
        own?.let { appendLine("O\t${it.day}\t${it.count.active}\t${it.count.rest}") }
        for ((key, month) in months) {
            if (month.failed) continue
            appendLine("M\t${key.metric.name}\t${key.month}\t${month.readAt}\t${month.history}")
            month.samples.forEach {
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
        if (parts[0] == "O") continue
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

/** MiraFit's own count of a [day], as it was last seen. */
internal data class LastOwn(val day: LocalDate, val count: OwnDay)

internal fun decodeLastOwn(text: String): LastOwn? = runCatching {
    val (_, day, active, rest) = text.lineSequence().first { it.startsWith("O\t") }.split('\t')
    LastOwn(LocalDate.parse(day), OwnDay(rest.toDouble(), active.toDouble(), day).also { it.check() })
}.getOrNull()

/** Without the days that were still going on when they were read, except [today] itself. */
internal fun HealthMonth.still(today: LocalDate): HealthMonth {
    val read = readAt.toLocalDate()
    return if (read == today) this else copy(samples = samples.filter { it.day < read })
}

/**
 * Health Connect readings by month, shared by the screens that show them. They stay in a private file
 * outside backups, so the app opens with the last ones, and long periods open at once. All are checked
 * again in the background. What changed since the last visit appears in one go, and after that each
 * metric as soon as it is read.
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

    // What was read since the app came into view, until all of it can be shown.
    private val arrived = linkedMapOf<HealthMonthKey, HealthMonth>()
    private val waiting = mutableListOf<() -> Unit>()
    private var gathers = false
    private var running = 0
    private var limit: Job? = null

    // The own count of today when it was last seen, until it can be worked out again.
    private var lastOwn by mutableStateOf<LastOwn?>(null)

    /** The part of the diary that the own count is made of, and the day it is for. */
    private var counted by mutableStateOf<Pair<Diary, LocalDate>?>(null)
    private val live: Map<LocalDate, OwnDay> by derivedStateOf {
        val (d, today) = counted ?: return@derivedStateOf emptyMap()
        if (!countsMoves()) return@derivedStateOf emptyMap()
        val days = (d.daysToCount(today, hasHistory()) + today + again).distinct()
        val weights = timelineOf(days.min().minusDays(60), today, setOf(HealthMetric.WEIGHT))
        days.mapNotNull { day -> ownOn(d, day, today, weights)?.let { day to it } }.toMap()
    }
    private var again by mutableStateOf(emptySet<LocalDate>())
    private var access by mutableStateOf(currentAccess())
    var visit by mutableIntStateOf(0)
        private set

    /** The single records behind MiraFit's own count of the activity. */
    val moves = MoveDays(arrive = ::arrive) { _, _ -> MoveRecords() }

    var sharing: suspend (Context, HealthMetric, LocalDate) -> Map<String, java.time.Instant> = ::sharingApps

    /** From which apps the readings come. */
    var sources: List<SourcePlan>? = null
        private set
    private var sourcesKnown = false

    fun resume() {
        show()
        gathers = true
        access = currentAccess()
        forgetUnreadable()
        moves.resume()
        if (!readsMoves()) moves.forget()
        visit++
    }

    private fun readsMoves() = access.canRead(HealthMetric.ACTIVE) || access.canRead(HealthMetric.TOTAL)

    private fun known(key: HealthMonthKey) = arrived[key] ?: saved[key]

    private fun keep(key: HealthMonthKey, month: HealthMonth) {
        if (!gathers) {
            saved[key] = month
            return
        }
        arrived[key] = month
        limitWait()
    }

    /** Runs [change] together with the other readings that come in now. */
    private fun arrive(change: () -> Unit) {
        if (!gathers) return change()
        waiting += change
        limitWait()
    }

    private fun limitWait() {
        if (limit == null) limit = scope.launch {
            delay(TOGETHER)
            limit = null
            show()
        }
    }

    /** Shows all that came in so far. What comes later appears by itself. */
    private fun show() {
        if (arrived.isEmpty() && waiting.isEmpty()) return
        gathers = false
        limit?.cancel()
        limit = null
        saved.putAll(arrived)
        arrived.clear()
        waiting.forEach { it() }
        waiting.clear()
    }

    /** What [reads] bring is shown once all that run now are through. */
    suspend fun together(reads: suspend () -> Unit) {
        running++
        try {
            reads()
        } finally {
            if (--running == 0) show()
        }
    }

    /** Movement is only counted with the permission for active calories. Without it, it would seem that there was none. */
    private fun countsMoves() = access.canRead(HealthMetric.ACTIVE)

    /** The own count of a [day], or null while something for it is missing or not read yet. */
    private fun ownOn(d: Diary, day: LocalDate, today: LocalDate, weights: HealthTimeline): OwnDay? {
        val kg = d.weightNow(day, weights)?.kg
        // A day that was counted before keeps its rest, whatever the weight and the details are now.
        val before = d.ownDays?.get(day.toString())
        val rest = before?.rest ?: d.restOn(day, kg) ?: return null
        val found = activity(d, day, kg) ?: return null
        // A phone that is new has no records of older days. What was counted by another rule is better than nothing.
        val active = before?.active?.takeIf { before.rule != COUNT_RULE && found.parts.isEmpty() } ?: found.kcal
        return OwnDay(rest, active, today.toString(), COUNT_RULE)
    }

    /**
     * Reads what the own count of today and of the days that are still open needs, and those in [late] once more. Returns
     * the days that were read now and can be saved, with today, or null when today's couldn't be worked out.
     */
    suspend fun count(d: Diary, today: LocalDate, late: Set<LocalDate> = emptySet(), force: Boolean = false): Map<LocalDate, OwnDay>? {
        restore()
        counted = d to today
        again = late
        if (!countsMoves() || d.restOn(today, 70.0) == null) return null
        val open = (d.daysToCount(today, hasHistory()) + late + today).filter { it <= today }
        // Without the permission for older readings, nothing before the last weeks can be read.
        val first = (open.min().minusDays(TELLING_DAYS - 1)).let { if (hasHistory()) it else maxOf(it, today.minusDays(RECENT_DAYS)) }
        together {
            load(open.min().minusDays(60), today, setOf(HealthMetric.WEIGHT))
            moves.load(first, today, today, force, open)
        }
        // What was read appears together with the other readings, a moment later.
        withTimeoutOrNull(2 * TOGETHER) { while (!moves.fresh(today) && !moves.failed) delay(40) }
        val known = live
        known[today]?.let { keepLast(LastOwn(today, it)) } ?: return null
        return known.filterKeys(moves::fresh)
    }

    private fun keepLast(next: LastOwn) {
        if (lastOwn == next) return
        lastOwn = next
        changed = true
        scope.launch { store() }
    }

    /** The days of the own count that are not saved in the diary yet. */
    private fun ownDays(): Map<LocalDate, OwnDay> {
        val last = lastOwn?.takeIf { countsMoves() } ?: return live
        return if (last.day in live) live else live + (last.day to last.count)
    }

    /** The newest height and body fat. Another way to read them is for the tests. */
    var body: suspend (Context) -> BodyRead = ::readBody

    /** Takes over the [sources] of the diary, and reads the days again that they change. */
    fun use(next: List<SourcePlan>?) {
        val old = sources
        if (sourcesKnown && next == old) return
        show()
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
        val ownLost = lastOwn != null && !countsMoves()
        if (lost.isEmpty() && !ownLost) return
        lost.forEach(saved::remove)
        if (ownLost) lastOwn = null
        changed = true
        if (restored) scope.launch { store() }
    }

    /** Opens what was saved. Read before the Diary opens, it stands there at once. */
    suspend fun restore() = fileLock.withLock {
        if (restored) return@withLock
        val (months, last) = withContext(Dispatchers.IO) {
            val text = if (file.exists()) runCatching { file.readText() }.getOrDefault("") else ""
            decodeHealthMonths(text) to decodeLastOwn(text)
        }
        val today = LocalDate.now()
        months.forEach { (key, month) -> if (key !in saved) saved[key] = month.still(today) }
        // A new day begins with the rest of the one before, and without its movement.
        if (lastOwn == null)
            lastOwn = last?.takeIf { it.day <= today }
                ?.let { if (it.day == today) it else LastOwn(today, OwnDay(it.count.rest, NOT_READ, today.toString())) }
        restored = true
        forgetUnreadable()
    }

    private suspend fun store() = fileLock.withLock {
        if (!changed) return@withLock
        changed = false
        val months = saved + arrived
        val last = lastOwn?.takeIf { it.count.active.isFinite() }
        withContext(Dispatchers.IO) {
            runCatching {
                val next = File(file.path + ".new")
                next.writeText(encodeHealthMonths(months, last))
                next.takePlaceOf(file)
            }
        }
        Unit
    }

    private fun isFresh(key: HealthMonthKey, reading: Int): Boolean {
        val known = known(key) ?: return false
        val now = LocalDateTime.now()
        if (known.visit == reading && known.readAt > now.minusMinutes(1)) return true
        // Late watch syncs change recent days. Older months are checked once a day.
        return !known.failed && known.history == hasHistory() && known.readAt > now.minusDays(1) &&
            key.month.atEndOfMonth() < now.toLocalDate().minusDays(30)
    }

    /** Reads what is missing or out of date. [force] reads again even right after another read. */
    suspend fun load(start: LocalDate, end: LocalDate, metrics: Set<HealthMetric>, force: Boolean = false) = together {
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
                                if (!force && isFresh(key, reading)) known(key)?.failed != true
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
        val known = known(key)
        // Readings from before the history permission was withdrawn are dropped with it.
        val kept = known?.samples?.takeIf { !known.history || hasHistory() }.orEmpty()
        keep(key, HealthMonth(kept, LocalDateTime.now(), reading, failed = true, history = hasHistory()))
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
        keep(key, HealthMonth(samples, LocalDateTime.now(), reading, history = hasHistory()))
        changed = true
        return true
    }

    fun readings(start: LocalDate, end: LocalDate, metrics: Set<HealthMetric>): HealthTimeline =
        timelineOf(start, end, metrics).copy(own = ownDays())

    private fun timelineOf(start: LocalDate, end: LocalDate, metrics: Set<HealthMetric>): HealthTimeline {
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
