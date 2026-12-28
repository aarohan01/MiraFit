package dev.mirafit

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.util.SizeF
import android.widget.Toast
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.google.gson.Gson
import java.time.Duration
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** What was logged from one widget a moment ago, and can be undone there until [until]. */
internal data class WidgetAdded(
    val until: Long,
    val meal: Int,
    /** The key of the entry for each food. */
    val entries: Map<String, String>,
    /** The foods as they stood before, so none of them moves away under the finger. */
    val shown: List<String>,
) {
    /** The entry that was logged for a [food], unless it was deleted in the app since. */
    fun entryOf(food: String, d: Diary): String? = entries[food]?.takeIf { key -> d.log.any { it.key == key } }
}

/** How long a widget offers Undo. */
private const val UNDO_TIME = 60_000L

/** How long the alarm leaves the planned work to be done. */
private const val ALARM_LATER = 30_000L

/** Sent by the alarm when the widgets are due to be drawn again. */
internal const val DUE = "dev.mirafit.widget.DUE"

/** How long Health Connect may take for the readings on widgets. What it sent by then is shown. */
private const val READ_TIME = 60_000L

/** The widgets on the home screen: what each of them keeps, and when they are drawn again. */
internal object Widgets {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val drawing = Mutex()
    private val tapping = Mutex()
    private var soon: Job? = null

    private fun prefs(c: Context) = c.getSharedPreferences("widgets", Context.MODE_PRIVATE)

    fun look(c: Context, id: Int): WidgetLook =
        prefs(c).getString("look-$id", null)
            ?.let { runCatching { Gson().fromJson(it, WidgetLook::class.java) }.getOrNull() }
            ?.takeIf { it.theme == null || it.theme in palettes.indices } ?: WidgetLook()

    fun saveLook(c: Context, id: Int, look: WidgetLook) {
        prefs(c).edit().putString("look-$id", Gson().toJson(look)).apply()
        changed(c)
    }

    fun added(c: Context, id: Int, now: ZonedDateTime): WidgetAdded? =
        prefs(c).getString("added-$id", null)
            ?.let { runCatching { Gson().fromJson(it, WidgetAdded::class.java) }.getOrNull() }
            ?.takeIf { it.until > now.toInstant().toEpochMilli() }

    private fun saveAdded(c: Context, id: Int, added: WidgetAdded?) =
        prefs(c).edit().apply {
            if (added == null || added.entries.isEmpty()) remove("added-$id") else putString("added-$id", Gson().toJson(added))
        }.apply()

    /** Takes back every offer of Undo. */
    fun forgetAdded(c: Context) =
        prefs(c).run { edit().apply { all.keys.filter { it.startsWith("added-") }.forEach(::remove) }.apply() }

    /** Every widget of this app that is on a home screen now. */
    fun placed(c: Context): Map<Int, WidgetKind> {
        val manager = AppWidgetManager.getInstance(c) ?: return emptyMap()
        return WidgetKind.entries.flatMap { kind ->
            manager.getAppWidgetIds(ComponentName(c, kind.provider)).map { it to kind }
        }.toMap()
    }

    /** Something that the widgets show has changed, in the diary or in the look of the app. They follow in a moment. */
    @Synchronized
    fun changed(c: Context) {
        val app = c.applicationContext
        soon?.cancel()
        soon = scope.launch {
            // A slider changes many times in a second.
            delay(300)
            draw(app)
        }
    }

    /** Reads Health Connect where Android allows it, which is always the case while the app is [open], and draws all widgets. */
    suspend fun refresh(c: Context, open: Boolean = false) =
        withContext(Dispatchers.Default) {
            val app = c.applicationContext
            if (open || hasHealthBackgroundAccess(app)) readFirst(app)
            draw(app)
        }

    /**
     * Health Connect can take long, or not answer at all. So this stands apart from the drawing, and a tap on a widget
     * doesn't wait for it.
     */
    private suspend fun readFirst(c: Context) {
        try {
            val kinds = placed(c).values.toSet()
            if (kinds.isNotEmpty()) withTimeoutOrNull(READ_TIME) { readForWidgets(c, DiaryStore.read(c), kinds) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("MiraFit", "The readings for the widgets are missing", e)
        }
    }

    /** Draws the widgets, or [only] some of them, from the diary as it is saved now. */
    suspend fun draw(c: Context, only: Set<Int>? = null) {
        drawing.withLock {
            val placed = runCatching { placed(c) }.getOrDefault(emptyMap())
            val due = placed.filterKeys { only == null || it in only }
            if (due.isEmpty()) return
            val manager = AppWidgetManager.getInstance(c)
            val now = ZonedDateTime.now()
            var next = nextChange(now)
            try {
                val d = DiaryStore.read(c)
                val health = widgetReadings(c, d, placed.values.toSet())
                val facts = WidgetFacts(d, health, now)
                next = listOfNotNull(next, facts.stale).min()
                val painter = WidgetPainter(c)
                due.forEach { (id, kind) ->
                    val shown = added(c, id, now)?.let { WidgetFacts(d, health, now, it) } ?: facts
                    val sizes = widgetSizes(manager.getAppWidgetOptions(id), usualSize(c, manager, id))
                    manager.updateAppWidget(id, painter.views(id, kind, shown, look(c, id), sizes))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("MiraFit", "Widgets could not be drawn", e)
                due.keys.forEach { runCatching { manager.updateAppWidget(it, widgetProblem(c, it)) } }
            }
            plan(c, placed.keys, now, next)
        }
    }

    fun usualSize(c: Context, manager: AppWidgetManager, id: Int): SizeF {
        val info = manager.getAppWidgetInfo(id) ?: return SizeF(180f, 110f)
        val density = c.resources.displayMetrics.density
        return SizeF((info.minWidth / density).coerceAtLeast(40f), (info.minHeight / density).coerceAtLeast(40f))
    }

    /** Has the widgets drawn again at [change], or when an Undo is over. */
    private fun plan(c: Context, ids: Set<Int>, now: ZonedDateTime, change: ZonedDateTime) {
        val undo = ids.mapNotNull { added(c, it, now)?.until }.minOrNull()
        val wait = minOf(
            Duration.between(now, change).toMillis(),
            undo?.let { it - now.toInstant().toEpochMilli() } ?: Long.MAX_VALUE,
        )
        c.getSystemService(AlarmManager::class.java)?.setAndAllowWhileIdle(
            AlarmManager.RTC, now.toInstant().toEpochMilli() + wait + ALARM_LATER, alarm(c),
        )
        val work = runCatching { WorkManager.getInstance(c) }.getOrNull() ?: return
        if (hasHealthBackgroundAccess(c))
            work.enqueueUniquePeriodicWork(
                READINGS, ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<WidgetWorker>(30, TimeUnit.MINUTES).build(),
            )
        else work.cancelUniqueWork(READINGS)
        work.enqueueUniqueWork(
            NEXT, ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<WidgetWorker>().setInitialDelay(wait + 500, TimeUnit.MILLISECONDS).build(),
        )
    }

    /**
     * Stands in for the work of [plan], which Android puts off for as long as the phone saves battery. Every drawing
     * moves it on, so it only comes when that work didn't.
     */
    private fun alarm(c: Context): PendingIntent =
        PendingIntent.getBroadcast(
            c, 0, Intent(c, WidgetTaps::class.java).setAction(DUE), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    /** Logs the usual amount of a food today, and offers Undo in its place. */
    private suspend fun log(c: Context, id: Int, tap: WidgetTap.Log) {
        val now = ZonedDateTime.now()
        val before = added(c, id, now)?.takeIf { it.meal == tap.meal }
        var shown = before?.shown.orEmpty()
        var entry: String? = null
        DiaryStore.change(c) { d ->
            // The second of two quick taps. Undo is about to appear here.
            if (before?.entryOf(tap.food, d) != null) return@change d
            val food = d.latest(tap.food) ?: return@change d
            if (shown.isEmpty()) shown = d.suggestions(tap.meal, "", 0).take(MOST_FOODS).map { it.key }
            d.addMeal(now.toLocalDate(), tap.meal, listOf(d.suggestedPortion(food, tap.meal))).also { entry = it.log.last().key }
        }
        val key = entry ?: return
        val until = now.toInstant().toEpochMilli() + UNDO_TIME
        saveAdded(c, id, WidgetAdded(until, tap.meal, before?.entries.orEmpty() + (tap.food to key), shown))
    }

    private suspend fun undo(c: Context, id: Int, tap: WidgetTap.Undo) {
        DiaryStore.change(c) { d -> d.copy(log = d.log.filterNot { it.key == tap.entry }) }
        val before = added(c, id, ZonedDateTime.now()) ?: return
        saveAdded(c, id, before.copy(entries = before.entries.filterValues { it != tap.entry }))
    }

    /** Does what a tap on the widget with this [id] asks for. */
    suspend fun tapped(c: Context, id: Int, tap: WidgetTap) {
        try {
            tapping.withLock {
                when (tap) {
                    is WidgetTap.Log -> log(c, id, tap)
                    is WidgetTap.Undo -> undo(c, id, tap)
                    is WidgetTap.Open -> {}
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("MiraFit", "A tap on a widget could not be saved", e)
            withContext(Dispatchers.Main) { Toast.makeText(c, R.string.widget_not_saved, Toast.LENGTH_LONG).show() }
        }
        draw(c)
    }

    fun removed(c: Context, ids: IntArray) {
        prefs(c).edit().apply { ids.forEach { remove("look-$it").remove("added-$it") } }.apply()
        if (placed(c).isNotEmpty()) return
        ReadingsOfToday(c).forget()
        c.getSystemService(AlarmManager::class.java)?.cancel(alarm(c))
        runCatching { WorkManager.getInstance(c) }.getOrNull()?.run {
            cancelUniqueWork(NEXT)
            cancelUniqueWork(READINGS)
        }
    }

    /** Lets a receiver finish its [task] after it has returned, which Android allows for a few seconds. */
    fun work(receiver: BroadcastReceiver, task: suspend () -> Unit) {
        // Null when it was not called by a broadcast.
        val result: BroadcastReceiver.PendingResult? = receiver.goAsync()
        scope.launch {
            try {
                withTimeoutOrNull(9000) { task() }
            } finally {
                result?.finish()
            }
        }
    }

    private const val NEXT = "widget-next"
    private const val READINGS = "widget-readings"
}

/** The next moment that changes what the widgets show without anyone doing anything. */
internal fun nextChange(now: ZonedDateTime): ZonedDateTime {
    val midnight = now.toLocalDate().atStartOfDay(now.zone)
    return mealHours.map { midnight.withHour(it) }.firstOrNull { it > now } ?: midnight.plusDays(1)
}

/** Keeps the widgets up to date while the app is closed. */
class WidgetWorker(private val c: Context, params: WorkerParameters) : CoroutineWorker(c, params) {
    override suspend fun doWork(): Result {
        Widgets.refresh(c)
        return Result.success()
    }
}

/** Receives the taps that change the diary, and hears when the clock was set or something is due. */
class WidgetTaps : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent) {
        val app = c.applicationContext
        when (intent.action) {
            LOG, UNDO -> {
                val (id, tap) = intent.logTap() ?: return
                Widgets.work(this) { Widgets.tapped(app, id, tap) }
            }
            DUE, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> Widgets.work(this) { Widgets.draw(app) }
        }
    }
}

/** What Android asks of every widget. */
abstract class MiraWidget : AppWidgetProvider() {
    override fun onUpdate(c: Context, manager: AppWidgetManager, ids: IntArray) =
        Widgets.work(this) { Widgets.draw(c.applicationContext, ids.toSet()) }

    override fun onAppWidgetOptionsChanged(c: Context, manager: AppWidgetManager, id: Int, options: Bundle) =
        Widgets.work(this) { Widgets.draw(c.applicationContext, setOf(id)) }

    override fun onDeleted(c: Context, ids: IntArray) = Widgets.removed(c.applicationContext, ids)
}

class TodayWidget : MiraWidget()

class FoodsWidget : MiraWidget()

class AddWidget : MiraWidget()

class MealsWidget : MiraWidget()

class MacrosWidget : MiraWidget()

class ActivityWidget : MiraWidget()

class WeekWidget : MiraWidget()

class WeightWidget : MiraWidget()

private val WidgetKind.provider: Class<out MiraWidget>
    get() =
        when (this) {
            WidgetKind.TODAY -> TodayWidget::class.java
            WidgetKind.FOODS -> FoodsWidget::class.java
            WidgetKind.ADD -> AddWidget::class.java
            WidgetKind.MEALS -> MealsWidget::class.java
            WidgetKind.MACROS -> MacrosWidget::class.java
            WidgetKind.ACTIVITY -> ActivityWidget::class.java
            WidgetKind.WEEK -> WeekWidget::class.java
            WidgetKind.WEIGHT -> WeightWidget::class.java
        }
