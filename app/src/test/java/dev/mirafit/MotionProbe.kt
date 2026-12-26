package dev.mirafit

// TESTING ONLY. Films what moves, frame by frame, and draws the pictures of the animation review. Never merge.

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.io.File
import java.time.LocalDate
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private val today: LocalDate = LocalDate.now()

private object Still : MotionDurationScale {
    override val scaleFactor = 0f
}

/** Invented meals and readings. */
private fun meals(): Diary {
    var d = seed().catalogUpdate()
    for (ago in 0L until 45) {
        val day = today.minusDays(ago)
        val k = (ago % 5).toInt()
        fun add(cat: Int, food: String, amount: Double, unit: String) { d = d.put(day.toString(), cat, Portion(food, amount, unit)) }
        add(0, "cup", 1.0, "cup"); add(0, "bowl", 1.0, "serving"); add(0, "apple", 1.0, "medium apple")
        if (ago > 0) {
            add(2, "gravy", 1.0, "serving"); add(2, "rice", 150.0 + 30 * k, "g")
            add(4, "roast", 120.0 + 20 * k, "g"); add(4, "atta", 60.0, "g"); add(4, "toor", 40.0 + 5 * k, "g")
        }
    }
    val health = (0L until 100).associate { ago ->
        val w = (ago * 7 % 11).toInt()
        today.minusDays(ago).toString() to Reading(
            kg = if (ago % 3 == 0L) 78.0 + ago * .03 + w * .05 else null, steps = 5200.0 + 610 * w,
            active = 260.0 + 34 * w, burn = 2050.0 + 41 * w, source = "Health Connect", weightSource = "VeSync",
            sleepMinutes = 370.0 + 11 * w, sleepSource = "Zepp", stepsSource = "Zepp", activeSource = "Zepp", burnSource = "Zepp")
    }
    return d.copy(health = health).validate()
}

@OptIn(ExperimentalTestApi::class)
abstract class MotionBase(effect: CoroutineContext = EmptyCoroutineContext) {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>(effect)

    @After
    fun reset() {
        val c = RuntimeEnvironment.getApplication()
        draftPrefs(c).edit().clear().commit()
        runBlocking(Dispatchers.IO) { LocalDb.open(c).snapshots().clearRows() }
        c.getSharedPreferences("appearance", 0).edit().clear().commit()
    }

    fun note(line: String) {
        println("MOVES| $line")
        File("build/previews/moves.txt").apply { parentFile!!.mkdirs() }.appendText(line + "\n")
    }

    fun load(d: Diary, motion: Motion = Motion.SUBTLE) {
        waitFor("Breakfast")
        val c = ui.activity.applicationContext
        c.getSharedPreferences("appearance", 0).edit().putInt("motion", motion.ordinal).putInt("theme", 1).commit()
        runBlocking(Dispatchers.IO) { LocalDb.open(c).snapshots().save(Snapshot(json = encode(d))) }
        ui.activityRule.scenario.recreate()
        waitFor("Breakfast")
        ui.waitForIdle()
    }

    fun shown(s: String, part: Boolean = false) = ui.onAllNodesWithText(s, substring = part).fetchSemanticsNodes().isNotEmpty()
    fun waitFor(s: String, part: Boolean = false) = ui.waitUntil(20000) { shown(s, part) }
    private fun seen(n: SemanticsNodeInteraction) = n.also { runCatching { ui.reveal(it) }; ui.waitForIdle() }
    fun word(s: String) = seen(ui.onAllNodes(hasText(s) and hasClickAction()).onFirst())
    fun sign(s: String) = seen(ui.onAllNodesWithContentDescription(s).onFirst())
    fun tap(s: String) { word(s).performClick(); ui.waitForIdle() }
    fun icon(s: String) { sign(s).performClick(); ui.waitForIdle() }
    fun tabOf(s: String) = ui.onNode(hasText(s) and hasClickAction() and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
    fun tab(s: String) { tabOf(s).performClick(); ui.waitForIdle() }
    fun back() { ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }; ui.waitForIdle() }
    fun page() = ui.onAllNodes(hasScrollAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)).onFirst()
    fun scroll(dp: Float) { page().performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, dp * ui.density.density) }; ui.waitForIdle() }

    @Suppress("UNCHECKED_CAST")
    fun picture(dim: Boolean = true): Bitmap = ui.runOnUiThread {
        val type = Class.forName("android.view.WindowManagerGlobal")
        val global = type.getMethod("getInstance").invoke(null)
        val views = type.getDeclaredField("mViews").apply { isAccessible = true }.get(global) as List<View>
        val v = ui.activity.window.decorView
        Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { bitmap ->
            val canvas = Canvas(bitmap)
            v.draw(canvas)
            views.filter { it !== v && it.isShown && it.width > 0 }.forEach { w ->
                canvas.save()
                canvas.translate((v.width - w.width) / 2f, (v.height - w.height) / 2f)
                w.draw(canvas)
                canvas.restore()
            }
        }
    }

    fun save(name: String, image: Bitmap) =
        File("build/previews/$name.png").apply { parentFile!!.mkdirs() }.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }

    fun snap(name: String) { ui.waitForIdle(); save(name, picture()) }

    fun size(tag: String) = ui.onAllNodesWithTag(tag).fetchSemanticsNodes().firstOrNull()?.let { (it.size.height / ui.density.density).toInt() }

    /** Does [start] and then looks at every frame of 16 ms. Says how much of the screen changed in each, in thousandths. */
    fun film(name: String, node: SemanticsNodeInteraction, wait: Long = 0, keep: Boolean = true) =
        film(name, wait = wait, keep = keep) { node.performClick() }

    fun film(name: String, frames: Int = 32, wait: Long = 0, keep: Boolean = true, start: () -> Unit) {
        ui.waitForIdle()
        ui.mainClock.autoAdvance = false
        try {
            var before = picture()
            val w = before.width; val h = before.height
            val a = IntArray(w * h); val b = IntArray(w * h)
            val strip = Bitmap.createBitmap(w / 4 * 8, h / 4 * 2, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(strip)
            fun put(i: Int, image: Bitmap) = canvas.drawBitmap(image, null, android.graphics.Rect(i % 8 * w / 4, i / 8 * h / 4, (i % 8 + 1) * w / 4, (i / 8 + 1) * h / 4), null)
            put(0, before)
            start()
            val changed = (1..frames).map { i ->
                if (wait > 0) Thread.sleep(wait)
                ui.mainClock.advanceTimeBy(16)
                val now = picture()
                before.getPixels(a, 0, w, 0, 0, w, h); now.getPixels(b, 0, w, 0, 0, w, h)
                var n = 0
                for (k in a.indices) if (a[k] != b[k]) n++
                if (i in 1..15) put(i, now)
                before = now
                (n * 1000L / a.size).toInt()
            }
            note("$name: last change at frame ${changed.indexOfLast { it > 0 } + 1}, biggest ${changed.max()} | ${changed.joinToString(" ")}")
            if (keep) save("film-$name", strip)
        } catch (e: Throwable) {
            note("$name FAILED ${e.message?.take(300)}")
        } finally {
            ui.mainClock.autoAdvance = true
        }
        runCatching { ui.waitForIdle() }
    }

    fun step(name: String, body: () -> Unit) = runCatching(body).onFailure { runCatching { save("failed-$name", picture()) }; note("STEP FAILED $name: ${it.message?.take(400)}") }

    fun keyboard(px: Int) {
        ui.runOnUiThread {
            fun find(v: View): View? =
                if (v.javaClass.name.endsWith("AndroidComposeView")) v
                else if (v is ViewGroup) (0 until v.childCount).firstNotNullOfOrNull { find(v.getChildAt(it)) }
                else null
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, px))
                .setVisible(WindowInsetsCompat.Type.ime(), px > 0)
                .build()
            ViewCompat.dispatchApplyWindowInsets(checkNotNull(find(ui.activity.window.decorView)), insets)
        }
        ui.waitForIdle()
    }

    fun swipeDay() = ui.onNodeWithTag("Diary day navigation").performTouchInput {
        val y = 200.dp.toPx()
        down(Offset(40.dp.toPx(), y)); repeat(10) { moveBy(Offset(18.dp.toPx(), 0f), 16) }; advanceEventTime(120); moveBy(Offset(1f, 0f)); up()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MotionProbe : MotionBase() {
    @Test
    fun pages() {
        load(meals())
        step("tabs") {
            snap("s-diary"); film("tab-kitchen", tabOf("Kitchen")); snap("s-kitchen")
            tab("Reports"); snap("s-health"); film("section-nutrition", word("Nutrition")); snap("s-nutrition"); tap("Health")
            film("period-chip", word("Week"))
            film("earlier-arrow", sign("Earlier"))
            film("dates-to-today", word(reportLabel(ReportPeriod.WEEK, pages = -1)))
            tab("Settings"); snap("s-settings"); film("page-open", word("Goals")); snap("s-goals")
            film("page-back") { ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() } }
            tab("Diary")
        }
        step("days") {
            film("strip-tap", sign(today.minusDays(1).toString())); snap("s-yesterday")
            film("strip-tap-far", sign(today.minusDays(5).toString()))
            icon(today.toString())
            icon("Select date"); ui.waitForIdle()
            val label = today.minusDays(1).format(java.time.format.DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy"))
            ui.onAllNodes(hasText(label, substring = true) or hasContentDescription(label, substring = true)).onFirst().performClick(); ui.waitForIdle()
            film("calendar-pick", word("Select"))
            icon(today.toString())
            film("day-swipe") { swipeDay() }
            icon(today.toString())
        }
        step("add") {
            film("add-open", sign("Add to Breakfast")); snap("s-add")
            film("add-scan", sign("Scan package")); snap("s-scan"); film("add-scan-back", sign("Back to foods"))
            film("add-quantity", ui.onAllNodes(hasContentDescription("Change ", substring = true)).onFirst()); film("add-quantity-back", sign("Back to foods"))
            film("add-close", sign("Close"))
        }
        step("recipe") {
            tab("Kitchen"); icon("Add to Kitchen"); snap("s-sheet"); tap("New recipe"); snap("s-recipe")
            film("recipe-scan", sign("Scan package")); film("recipe-scan-back", sign("Back"))
            film("recipe-search", word("Add ingredient")); back(); if (!shown("Settings")) back(); if (shown("Discard")) tap("Discard")
        }
    }

    @Test
    fun sheets() {
        load(meals())
        step("sheet") {
            tab("Kitchen"); film("sheet-open", sign("Add to Kitchen"))
            film("sheet-choose", word("New ingredient")); snap("s-new")
            back(); if (shown("Discard")) tap("Discard")
            icon("Add to Kitchen"); film("sheet-dismiss") { ui.onNodeWithContentDescription("Close sheet").performSemanticsAction(SemanticsActions.OnClick) }
        }
        step("move") {
            tab("Diary"); scroll(560f); icon("Actions for Protein oats"); tap("Move to")
            film("move-choose", ui.onNode(hasText("Lunch") and hasClickAction() and hasAnyAncestor(hasTestTag("entry destination"))), wait = 12)
        }
        step("theme") {
            scroll(-9000f); icon("Change theme"); snap("s-themes"); film("theme-pick", ui.onAllNodesWithText("Midnight").onFirst())
        }
    }

    @Test
    fun inPlace() {
        load(meals())
        step("meal") {
            scroll(560f); snap("s-meal-open"); film("meal-close", ui.onAllNodes(hasText("Breakfast") and hasClickAction()).onFirst()); snap("s-meal-closed")
            film("meal-open", ui.onAllNodes(hasText("Breakfast") and hasClickAction()).onFirst())
        }
        step("delete") {
            note("page height before " + size("tracker viewport"))
            film("swipe-delete", frames = 44, wait = 12) {
                word("Protein oats").performTouchInput { down(Offset(260.dp.toPx(), centerY)); repeat(12) { moveBy(Offset(-18.dp.toPx(), 0f)) }; advanceEventTime(200); moveBy(Offset(-1f, 0f)); up() }
            }
            waitFor("Food deleted"); ui.waitForIdle(); snap("s-deleted-end"); note("page height with Undo " + size("tracker viewport")); snap("s-deleted")
            film("undo", word("Undo"), wait = 12)
            waitFor("Protein oats"); ui.waitForIdle(); note("page height after " + size("tracker viewport"))
            icon("Actions for Protein oats"); film("menu-delete", word("Delete"), wait = 12); waitFor("Food deleted")
        }
        step("end") {
            ui.waitUntil(30000) { ui.mainClock.advanceTimeBy(500); !shown("Food deleted") }; scroll(-9000f); snap("s-meal-gone-top"); scroll(560f); snap("s-meal-gone")
        }
        step("charts") {
            tab("Reports"); tap("Health"); tap("Month")
            val chart = ui.onAllNodes(hasContentDescription("Steps graph", substring = true)).onFirst().also { runCatching { ui.reveal(it) }; ui.waitForIdle() }
            chart.performTouchInput { click(Offset(width * .2f, centerY)) }; ui.waitForIdle()
            film("chart-guide", keep = false) { chart.performTouchInput { click(Offset(width * .7f, centerY)) } }; tab("Diary")
        }
        step("sum") { scroll(-9000f); film("sum-open", sign("How the daily goal adds up")) }
        step("report-row") {
            tab("Reports"); tap("Nutrition"); tap("Week"); ui.reveal(ui.onNode(hasText(today.minusDays(1).named(today)) and hasClickAction()))
            film("report-row", ui.onNode(hasText(today.minusDays(1).named(today)) and hasClickAction()))
        }
    }

    @Test
    fun logging() {
        load(meals()); snap("s-log-before")
        step("log") {
            icon("Add to Lunch"); tap("Recipes"); snap("s-log-list"); icon("Add Tikka • example"); snap("s-log-ticked")
            film("log", ui.onAllNodes(hasClickAction() and hasText("Log", substring = true)).onLast(), wait = 12)
            waitFor("Breakfast"); ui.waitForIdle(); scroll(-9000f); snap("s-log-after")
        }
    }

    @Test
    fun typing() {
        load(meals())
        fun count(what: String, px: List<Int>) { Counts.hits.clear(); px.forEach(::keyboard); note("$what, ${px.size} keyboard frames: " + Counts.hits.toSortedMap()) }
        val up = (1..20).map { it * 30 }
        step("kitchen-keyboard") {
            tab("Kitchen"); keyboard(1); snap("s-kitchen-key-1"); keyboard(600); snap("s-kitchen-key-600"); keyboard(0)
            count("Kitchen", up); keyboard(0)
        }
        step("add-keyboard") {
            tab("Diary"); icon("Add to Breakfast"); snap("s-add-key-0"); keyboard(1); snap("s-add-key-1"); keyboard(600); snap("s-add-key-600"); keyboard(0)
            count("Add food", up); count("Add food again", up.reversed()); keyboard(0)
            icon("Add Protein oats")
            count("Add food with one ticked", up); keyboard(0)
        }
    }

    @Test
    fun firstPull() {
        load(meals()); Counts.hits.clear()
        step("pull") {
            ui.onNodeWithTag("Diary day navigation").performTouchInput { down(Offset(40.dp.toPx(), 200.dp.toPx())) }
            repeat(6) { i -> ui.onNodeWithTag("Diary day navigation").performTouchInput { moveBy(Offset(9.dp.toPx(), 0f)) }; ui.waitForIdle(); note("pull ${(i + 1) * 9} dp: " + Counts.hits.toSortedMap()) }
            ui.onNodeWithTag("Diary day navigation").performTouchInput { up() }
        }
    }

    @Test
    fun off() {
        load(meals(), Motion.OFF)
        step("off") {
            film("off-tab", tabOf("Kitchen"), keep = false); tab("Diary")
            scroll(700f); film("off-to-top", tabOf("Diary"), keep = false)
            film("off-strip-tap", sign(today.minusDays(1).toString()), keep = false); icon(today.toString())
            film("off-day-swipe", keep = false) { swipeDay() }; icon(today.toString())
            tap("Protein oats"); film("off-wheel", ui.onAllNodes(hasAnyAncestor(hasTestTag("Unit wheel")) and hasClickAction() and isNotSelected()).onFirst(), keep = false); back()
            tab("Kitchen"); film("off-sheet", sign("Add to Kitchen"), keep = false)
        }
    }
}

/** The same with Android's "Remove animations". */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StillProbe : MotionBase(Still) {
    @Test
    fun still() {
        load(meals())
        step("still") {
            film("still-tab", tabOf("Kitchen"), keep = false); tab("Diary")
            scroll(700f); film("still-to-top", tabOf("Diary"), keep = false)
            film("still-strip-tap", sign(today.minusDays(1).toString()), keep = false); icon(today.toString())
            film("still-day-swipe", keep = false) { swipeDay() }; icon(today.toString())
            tab("Kitchen"); film("still-sheet", sign("Add to Kitchen"), keep = false)
        }
    }
}
