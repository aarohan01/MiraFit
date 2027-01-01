package dev.mirafit

import android.app.AlarmManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.os.Looper
import android.util.SizeF
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.core.graphics.drawable.toBitmap
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import java.time.LocalDate
import java.time.ZonedDateTime
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Widgets on a home screen: what they show, what their taps do, and how the app and its widgets keep up with each other. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidgetHomeTest {
    @get:Rule val ui = createEmptyComposeRule()
    private val app = RuntimeEnvironment.getApplication()
    private val manager = AppWidgetManager.getInstance(app)
    private val today = LocalDate.now()
    private val scope = CoroutineScope(Dispatchers.Default)
    private var scenario: ActivityScenario<*>? = null

    @After
    fun reset() {
        scenario?.close()
        // A drawing that is still under way needs the main thread, and the next test would wait for it forever.
        wait {
            delay(400)
            Widgets.draw(app)
        }
        scope.cancel()
        for (name in listOf("widgets", "appearance")) app.getSharedPreferences(name, 0).edit().clear().commit()
        draftPrefs(app).edit().clear().commit()
        ingredientDrafts(app).edit().clear().commit()
        ReadingsOfToday(app).forget()
        runBlocking(Dispatchers.IO) { LocalDb.open(app).snapshots().clearRows() }
    }

    /** Widgets work beside the main thread and need it now and then, so this keeps it going until they are done. */
    private fun <T> wait(task: suspend () -> T): T {
        val work = scope.async { task() }
        val end = System.currentTimeMillis() + 30_000
        while (!work.isCompleted) {
            check(System.currentTimeMillis() < end) { "Still working" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
        @OptIn(ExperimentalCoroutinesApi::class)
        return work.getCompleted()
    }

    private fun place(id: Int, widget: Class<*>, vararg sizes: SizeF = arrayOf(SizeF(360f, 184f))): Int {
        shadowOf(manager).setAllowedToBindAppWidgets(true)
        assertTrue(manager.bindAppWidgetIdIfAllowed(id, ComponentName(app, widget)))
        manager.updateAppWidgetOptions(id, Bundle().apply { putParcelableArrayList("appWidgetSizes", arrayListOf(*sizes)) })
        wait { Widgets.draw(app) }
        return id
    }

    private fun view(id: Int): View = shadowOf(manager).getViewFor(id)

    private fun presses(id: Int): List<View> =
        view(id).findViewById<ViewGroup>(R.id.widget_presses).let { all -> List(all.childCount, all::getChildAt) }

    private fun labels(id: Int) = presses(id).map { it.contentDescription.toString() }

    /** Presses a part of a widget, and hands what it sends to the app. */
    private fun press(id: Int, label: String) {
        val before = shadowOf(app).broadcastIntents.size
        presses(id).first { it.contentDescription.toString().startsWith(label) }.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val sent = shadowOf(app).broadcastIntents.drop(before).single()
        assertEquals(WidgetTaps::class.java.name, sent.component!!.className)
        val (widget, tap) = sent.logTap()!!
        assertEquals(id, widget)
        wait { Widgets.tapped(app, widget, tap) }
    }

    private fun saved(): Diary = wait { DiaryStore.read(app) }

    private fun waitFor(s: String) =
        ui.waitUntil(20000) { ui.onAllNodesWithText(s, substring = true).fetchSemanticsNodes().isNotEmpty() }

    private fun open(intent: Intent = Intent(app, MainActivity::class.java)) {
        scenario = ActivityScenario.launch<MainActivity>(intent)
    }

    @Test
    fun everyWidgetIsOfferedAndDrawn() {
        val offered = manager.getInstalledProvidersForPackage(app.packageName, null).map { it.provider.className }
        val widgets = listOf(
            TodayWidget::class, FoodsWidget::class, AddWidget::class, MealsWidget::class, MacrosWidget::class, ActivityWidget::class,
            WeekWidget::class, WeightWidget::class,
        ).map { it.java }
        if (offered.isNotEmpty()) assertEquals(widgets.map { it.name }.toSet(), offered.toSet())
        widgets.forEachIndexed { i, widget -> place(i + 1, widget, SizeF(360f, 184f), SizeF(180f, 90f)) }
        assertEquals(WidgetKind.entries.toSet(), Widgets.placed(app).values.toSet())
        for (i in 1..widgets.size) {
            assertNotNull(widgets[i - 1].name, view(i).findViewById<ImageView>(R.id.widget_picture).drawable)
            assertTrue(view(i).findViewById<View>(android.R.id.background).contentDescription.isNotBlank())
        }
        assertTrue(view(1).findViewById<View>(android.R.id.background).contentDescription.startsWith(whole(seed().goal) + " kcal left"))
    }

    @Test
    fun aTapLogsTheUsualPortionAndUndoTakesItBack() {
        val id = place(1, FoodsWidget::class.java)
        val before = labels(id)
        assertEquals(3, before.size)
        assertTrue(before.toString(), before.all { it.startsWith("Add ") })
        val food = WidgetFacts(saved(), HealthTimeline(healthAccess(app)), ZonedDateTime.now()).usual(3)[1]
        press(id, "Add " + food.food.titleLine)
        val entry = saved().log.single()
        assertEquals(today.toString(), entry.date)
        assertEquals(food.food.key, entry.portion.food)
        assertEquals(food.portion.amount, entry.portion.amount, 0.0)
        assertEquals(food.kcal, entry.n.kcal, 0.001)
        // The others stay where they were, and the second of two quick taps logs nothing.
        assertEquals(listOf(before[0], "Undo " + food.food.titleLine, before[2]), labels(id))
        wait { Widgets.tapped(app, id, WidgetTap.Log(food.food.key, entry.category)) }
        assertEquals(1, saved().log.size)
        press(id, before[0])
        assertEquals(2, saved().log.size)
        press(id, "Undo " + food.food.titleLine)
        assertEquals(before[0].contains(saved().food(saved().log.single().portion.food).titleLine), true)
        press(id, "Undo")
        assertEquals(emptyList<Entry>(), saved().log)
        assertEquals(before, labels(id))
        assertNull(Widgets.added(app, id, ZonedDateTime.now()))
    }

    @Test
    fun undoGoesAwayAfterAMinute() {
        val id = place(1, FoodsWidget::class.java)
        press(id, "Add ")
        val now = ZonedDateTime.now()
        assertNotNull(Widgets.added(app, id, now))
        assertNull(Widgets.added(app, id, now.plusMinutes(2)))
    }

    @Test
    fun anAlarmStandsInWhileThePhoneSavesBattery() {
        place(1, TodayWidget::class.java)
        val alarm = shadowOf(app.getSystemService(AlarmManager::class.java)!!).scheduledAlarms
            .single { shadowOf(it.operation).savedIntent.action == DUE }
        assertTrue(alarm.allowWhileIdle)
        assertEquals(WidgetTaps::class.java.name, shadowOf(alarm.operation).savedIntent.component!!.className)
        val next = nextChange(ZonedDateTime.now()).toInstant().toEpochMilli()
        assertTrue("${alarm.triggerAtTime - next}", alarm.triggerAtTime - next in 0..60_000L)
    }

    @Test
    fun theOpenAppTakesOverWhatAWidgetLogged() {
        val id = place(1, FoodsWidget::class.java)
        open()
        waitFor("Breakfast")
        // Something the app did itself, and could undo.
        ui.onNodeWithText("Quick add", substring = true).assertExists()
        press(id, "Add ")
        val food = saved().let { it.food(it.log.single().portion.food).name }
        waitFor(food.substringBefore(" •"))
        // What the app saves next keeps it.
        ui.onNode(hasText("Settings") and hasClickAction()).performClick()
        ui.reveal(ui.onNodeWithText("Diary and Reports")).performClick()
        ui.reveal(ui.onNodeWithText("Week strip")).performClick()
        ui.waitUntil(20000) {
            ui.waitForIdle()
            saved().hideDiaryWeek == true
        }
        assertEquals(1, saved().log.size)
    }

    @Test
    fun aChangeInTheAppReachesTheWidgets() {
        val id = place(1, TodayWidget::class.java)
        val before = view(id).contentDescription.toString()
        open()
        waitFor("Breakfast")
        ui.reveal(ui.onNodeWithText("Quick add", substring = true)).performClick()
        waitFor("Protein in grams (optional)")
        ui.onNodeWithText("Calories").performTextInput("300")
        ui.onNodeWithText("Add to diary").performClick()
        ui.waitUntil(20000) {
            ui.waitForIdle()
            view(id).contentDescription.toString() != before
        }
        assertTrue(view(id).contentDescription.toString(), view(id).contentDescription.contains(" 300 of "))
    }

    @Test
    fun theCornersOfTheAppReachTheWidgets() {
        val id = place(1, MacrosWidget::class.java, SizeF(176f, 184f))
        fun picture() = view(id).findViewById<ImageView>(R.id.widget_picture).drawable.toBitmap()
        fun waitForCorner(shown: Boolean) = ui.waitUntil(20000) {
            ui.waitForIdle()
            // A place 2 dp from both edges, which only a large corner leaves out.
            picture().let { it.getPixel(it.width * 2 / 176, it.height * 2 / 184) != 0 } == shown
        }
        waitForCorner(true)
        chooseCorners(app, Corners(buttons = 12, cards = 12))
        waitForCorner(false)
        chooseCorners(app, Corners())
        waitForCorner(true)
    }

    @Test
    fun aTapOpensThePageItIsFor() {
        open(openIntent(app, WidgetTap.Open(Shortcut.QUICK, 4)))
        waitFor("Protein in grams (optional)")
        ui.onNodeWithText("Dinner").assertExists()
        fun ask(tap: WidgetTap.Open) {
            scenario!!.onActivity { InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(it, openIntent(app, tap)) }
            ui.waitForIdle()
        }
        // What was typed is not dropped without asking.
        ui.onNodeWithText("Description").performTextInput("Pizza")
        ask(WidgetTap.Open(Shortcut.ACTIVITY))
        waitFor("Leave without saving?")
        ui.onNodeWithText("Keep editing").performClick()
        ui.onNodeWithText("Pizza").assertExists()
        ask(WidgetTap.Open(Shortcut.ACTIVITY))
        ui.onNodeWithText("Discard").performClick()
        waitFor("Week")
        ui.onNode(hasText("Reports") and hasClickAction()).assertIsSelected()
        ui.onNodeWithText("Health").assertIsSelected()
        // The calories of the last days are in Nutrition.
        ask(WidgetTap.Open(Shortcut.WEEK))
        ui.waitUntil(20000) { ui.onAllNodes(hasText("Nutrition") and isSelected()).fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("Week").assertIsSelected()

        ask(WidgetTap.Open(Shortcut.SEARCH, 2))
        waitFor("Search foods and recipes")
        ui.onNodeWithText("Lunch").assertExists()
        ui.onNode(hasSetTextAction()).assertIsFocused()
        // Each tap starts anew, also for another meal.
        ask(WidgetTap.Open(Shortcut.ADD, 0))
        waitFor("Breakfast")
        ui.onNode(hasSetTextAction()).assertIsNotFocused()
        ask(WidgetTap.Open(Shortcut.SCAN))
        waitFor("Scan package")
        ask(WidgetTap.Open(Shortcut.WEIGHT))
        waitFor("3 mo")
        ui.onNodeWithText("Health").assertIsSelected()
        ask(WidgetTap.Open(Shortcut.DIARY))
        waitFor("Breakfast")
        ui.onNodeWithText("Today").assertExists()
        // The app keeps its place when it is opened as usual.
        ui.onNode(hasText("Kitchen") and hasClickAction()).performClick()
        val usual = Intent(app, MainActivity::class.java).setAction(Intent.ACTION_MAIN)
        scenario!!.onActivity { InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(it, usual) }
        ui.waitForIdle()
        ui.onNode(hasText("Kitchen") and hasClickAction()).assertIsSelected()
    }

    @Test
    fun aWidgetHasItsOwnThemeCornersAndBackground() {
        val id = place(1, MacrosWidget::class.java, SizeF(176f, 184f))
        scenario = ActivityScenario.launch<WidgetSettings>(
            Intent(app, WidgetSettings::class.java).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        )
        waitFor("Theme of the app")
        ui.onNodeWithText("Macros").assertExists()
        ui.onNodeWithText("Dark themes").assertDoesNotExist()
        ui.onNodeWithText("See-through").performClick()
        ui.onNodeWithText("Corners of the app").performClick()
        ui.onNodeWithText("Theme of the app").performClick()
        ui.reveal(ui.onNodeWithText(palettes[8].name)).performClick()
        ui.waitForIdle()
        assertEquals(WidgetLook(8, phoneCorners = true, seeThrough = true), Widgets.look(app, id))
        ui.reveal(ui.onNodeWithText("Theme of the app")).performClick()
        ui.waitForIdle()
        assertEquals(WidgetLook(null, phoneCorners = true, seeThrough = true), Widgets.look(app, id))
        // Another widget keeps the look of the app, and this one is forgotten when it is taken away.
        assertEquals(WidgetLook(), Widgets.look(app, 2))
        Widgets.removed(app, intArrayOf(id))
        assertEquals(WidgetLook(), Widgets.look(app, id))
    }

    @Test
    fun aDiaryThatCannotBeReadSaysSo() {
        runBlocking(Dispatchers.IO) { LocalDb.open(app).snapshots().save(Snapshot(json = "{\"version\":1,\"goal\":-4}")) }
        val id = place(1, TodayWidget::class.java)
        assertEquals("Open MiraFit to see your diary", view(id).findViewById<android.widget.TextView>(R.id.widget_note).text.toString())
        // A tap can't change it either.
        wait { Widgets.tapped(app, id, WidgetTap.Undo("x")) }
        assertTrue(wait { DiaryStore.json(app) }!!.contains("-4"))
    }
}
