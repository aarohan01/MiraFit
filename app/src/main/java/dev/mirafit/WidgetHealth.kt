package dev.mirafit

import android.content.Context
import android.content.pm.PackageManager
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Lets the widgets read Health Connect while the app is closed. Android asks for it apart from the readings. */
internal const val BACKGROUND_PERMISSION = "android.permission.health.READ_HEALTH_DATA_IN_BACKGROUND"

internal fun healthBackgroundAvailable(c: Context): Boolean =
    healthAccess(c).available && runCatching { c.packageManager.getPermissionInfo(BACKGROUND_PERMISSION, 0) }.isSuccess

internal fun hasHealthBackgroundAccess(c: Context): Boolean =
    c.checkSelfPermission(BACKGROUND_PERMISSION) == PackageManager.PERMISSION_GRANTED

/**
 * The readings of today, kept for the widgets. [HealthPages] saves only finished days, because the app reads today again
 * every time it opens. A widget has to do with the last ones when Android closed the app in the meantime.
 */
internal class ReadingsOfToday(private val file: File) {
    constructor(c: Context) : this(File(c.noBackupFilesDir, "widget-readings.txt"))

    /** Fills [known] up with what is kept here, and keeps the result. */
    fun complete(known: HealthTimeline, today: LocalDate): HealthTimeline {
        val month = YearMonth.from(today)
        val kept =
            (if (file.isFile) decodeHealthMonths(file.readText()) else emptyMap())
                .filter { (key, _) -> key.month == month && known.access.canRead(key.metric) }
                .mapValues { (_, month) -> month.copy(samples = month.samples.filter { it.day == today }) }
                .filterValues { it.samples.isNotEmpty() }
        fun HealthTimeline.ofToday(metric: HealthMetric) = samples[metric].orEmpty().filter { it.day == today }
        val missing = kept.filterKeys { known.ofToday(it.metric).isEmpty() }
        val next =
            if (missing.isEmpty()) known
            else
                known.copy(
                    samples = known.samples + missing.map { (key, month) -> key.metric to known.samples[key.metric].orEmpty() + month.samples },
                    // The months come back with the time they were saved at, and without today.
                    checkedAt = missing.values.maxOf { it.readAt },
                )
        val now = HealthMetric.entries.mapNotNull { metric ->
            next.ofToday(metric).ifEmpty { null }?.let { HealthMonthKey(metric, month) to HealthMonth(it, next.checkedAt ?: LocalDateTime.now()) }
        }.toMap()
        if (now.isNotEmpty() && now != kept)
            runCatching {
                val fresh = File(file.path + ".new")
                fresh.writeText(encodeHealthMonths(now, today.plusDays(1)))
                fresh.takePlaceOf(file)
            }
        return next
    }

    fun forget() {
        file.delete()
    }
}

/** The days and the metrics that the widgets in [kinds] need. */
private class WidgetNeeds(d: Diary, kinds: Set<WidgetKind>, today: LocalDate) {
    // Seven days with a goal, and before each of them the days that say what is usual.
    val start: LocalDate = today.minusDays(USUAL_DAYS + 6)
    val days = (if (d.goalMoves) burnMetrics else emptySet()) + HealthMetric.STEPS + HealthMetric.SLEEP
    val weightStart: LocalDate = today.minusDays(WIDGET_WEIGHT_DAYS)
    val weight = if (WidgetKind.WEIGHT in kinds) setOf(HealthMetric.WEIGHT) else emptySet()
}

/**
 * Reads what the widgets in [kinds] show from Health Connect, which Android allows only while the app is open or with
 * [BACKGROUND_PERMISSION].
 */
internal suspend fun readForWidgets(c: Context, d: Diary, kinds: Set<WidgetKind>, today: LocalDate = LocalDate.now()) {
    val needs = WidgetNeeds(d, kinds, today)
    withContext(Dispatchers.Main.immediate) {
        val pages = HealthPages.of(c)
        pages.use(d.sources)
        pages.load(needs.start, today, needs.days)
        if (needs.weight.isNotEmpty()) pages.load(needs.weightStart, today, needs.weight)
    }
}

/** The readings that the widgets in [kinds] show, as far as they are known. */
internal suspend fun widgetReadings(
    c: Context,
    d: Diary,
    kinds: Set<WidgetKind>,
    today: LocalDate = LocalDate.now(),
): HealthTimeline {
    val needs = WidgetNeeds(d, kinds, today)
    val readings =
        withContext(Dispatchers.Main.immediate) {
            val pages = HealthPages.of(c)
            pages.use(d.sources)
            // Without a metric this only opens what was saved.
            pages.load(needs.start, today, emptySet())
            val recent = pages.readings(needs.start, today, needs.days)
            if (needs.weight.isEmpty()) recent
            else recent.copy(samples = recent.samples + pages.readings(needs.weightStart, today, needs.weight).samples)
        }
    return withContext(Dispatchers.IO) { ReadingsOfToday(c).complete(readings, today) }
}
