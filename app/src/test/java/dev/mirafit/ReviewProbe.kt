package dev.mirafit

// TESTING ONLY. Screens and behavior checks of the changed app. Never merge.

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.semantics.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import java.io.File
import java.time.LocalDate
import java.time.ZonedDateTime
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowToast

private val today: LocalDate = LocalDate.now()

private val started = System.currentTimeMillis()

private fun trace(line: String) = println("AT " + (System.currentTimeMillis() - started) / 1000 + "s " + line)

private fun note(line: String) {
    println("PROBE| $line")
    File("build/previews/probe.txt").apply { parentFile!!.mkdirs() }.appendText(line + "\n")
}

/** Six weeks of plausible meals and a hundred days of readings. All invented. */
internal fun sample(days: Int = 45, meals: Boolean = true): Diary {
    var d = seed().catalogUpdate()
    if (meals) for (ago in 0L until days) {
        val day = today.minusDays(ago)
        val k = (ago % 5).toInt()
        fun add(cat: Int, food: String, amount: Double, unit: String) { d = d.put(day.toString(), cat, Portion(food, amount, unit)) }
        add(0, "cup", 1.0, "cup"); add(0, "bowl", 1.0, "serving")
        if (ago > 0) {
            add(2, "gravy", 1.0, "serving"); add(2, "rice", 150.0 + 30 * k, "g"); add(3, "apple", 1.0, "medium apple")
            add(4, "roast", 120.0 + 20 * k, "g"); add(4, "atta", 60.0, "g"); add(4, "toor", 40.0 + 5 * k, "g")
            if (k == 2) add(5, "nut", 15.0, "g")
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

abstract class ReviewBase {
    init {
        // A screen that never settles fails after 15 seconds, not 60. Espresso is not on the compile path.
        Class.forName("androidx.test.espresso.IdlingPolicies")
            .getMethod("setMasterPolicyTimeout", Long::class.javaPrimitiveType, java.util.concurrent.TimeUnit::class.java)
            .invoke(null, 15L, java.util.concurrent.TimeUnit.SECONDS)
    }

    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @After
    fun reset() {
        val c = RuntimeEnvironment.getApplication()
        draftPrefs(c).edit().clear().commit()
        kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) { LocalDb.open(c).snapshots().clearRows() }
        c.getSharedPreferences("appearance", 0).edit().clear().commit()
    }

    fun load(d: Diary, theme: Int? = null) {
        waitFor("Breakfast")
        val c = ui.activity.applicationContext
        if (theme != null) c.getSharedPreferences("appearance", 0).edit()
            .putInt("theme", if (palettes[theme].light) 0 else 1)
            .putInt(if (palettes[theme].light) "dayPalette" else "nightPalette", theme).commit()
        kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) { LocalDb.open(c).snapshots().save(Snapshot(json = encode(d))) }
        ui.activityRule.scenario.recreate()
        waitFor("Breakfast")
        ui.waitForIdle()
    }

    fun shown(s: String, part: Boolean = false) = ui.onAllNodesWithText(s, substring = part).fetchSemanticsNodes().isNotEmpty()
    fun waitFor(s: String, part: Boolean = false) = ui.waitUntil(20000) { shown(s, part) }
    fun tap(s: String) { trace("tap $s"); ui.onAllNodesWithText(s).onFirst().let { runCatching { ui.reveal(it) }; it.performClick() }; ui.waitForIdle() }
    fun icon(s: String) { trace("icon $s"); ui.onAllNodesWithContentDescription(s).onFirst().let { runCatching { ui.reveal(it) }; it.performClick() }; ui.waitForIdle() }
    fun closeSheet() { ui.onNodeWithContentDescription("Close sheet").performSemanticsAction(SemanticsActions.OnClick); ui.waitForIdle() }
    fun tab(s: String) { ui.onNode(hasText(s) and hasClickAction() and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).performClick(); ui.waitForIdle() }
    fun back() { ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }; ui.waitForIdle() }

    /** Draws every window, so dialogs and sheets show too. */
    @Suppress("UNCHECKED_CAST")
    fun snap(name: String) {
        trace("snap $name")
        ui.waitForIdle()
        runCatching { edges(name) }
        runCatching { lines(name) }
        val image = ui.runOnIdle {
            val type = Class.forName("android.view.WindowManagerGlobal")
            val global = type.getMethod("getInstance").invoke(null)
            val views = type.getDeclaredField("mViews").apply { isAccessible = true }.get(global) as List<android.view.View>
            val v = ui.activity.window.decorView
            android.graphics.Bitmap.createBitmap(v.width, v.height, android.graphics.Bitmap.Config.ARGB_8888).also { bitmap ->
                val canvas = android.graphics.Canvas(bitmap)
                v.draw(canvas)
                views.filter { it !== v && it.isShown && it.width > 0 }.forEach { w ->
                    canvas.drawColor(0x66000000)
                    canvas.save()
                    canvas.translate((v.width - w.width) / 2f, (v.height - w.height) / 2f)
                    w.draw(canvas)
                    canvas.restore()
                }
            }
        }
        File("build/previews/$name.png").apply { parentFile!!.mkdirs() }.outputStream().use { image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** How many lines every text takes, its size, and whether something of it is cut. */
    private fun lines(screen: String) {
        val view = ui.onAllNodes(isRoot()).onFirst().fetchSemanticsNode().size
        ui.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true).fetchSemanticsNodes().forEach { n ->
            val got = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            n.config[SemanticsActions.GetTextLayoutResult].action?.invoke(got)
            val l = got.firstOrNull() ?: return@forEach
            val cut = l.didOverflowWidth || (0 until l.lineCount).any { l.isLineEllipsized(it) }
            note("LINES|$screen|${l.layoutInput.text.text.replace("\n", " ").take(60)}|${l.lineCount}|${l.layoutInput.style.fontSize.value}|${if (cut) "CUT" else ""}")
        }
        note("HEIGHT|$screen|" + ui.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)).fetchSemanticsNodes().joinToString { it.config[SemanticsProperties.VerticalScrollAxisRange].maxValue().toInt().toString() })
    }

    /** Where words start on the left and end at the right, in dp, with one example each. */
    private fun edges(screen: String) {
        val density = ui.density.density
        val width = ui.onAllNodes(isRoot()).onFirst().fetchSemanticsNode().size.width / density
        val texts = ui.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true).fetchSemanticsNodes()
            .map { it.config[SemanticsProperties.Text].joinToString { t -> t.text }.take(18) to it.boundsInRoot }.filter { it.second.width > 0 }
        fun list(at: (androidx.compose.ui.geometry.Rect) -> Float) = texts.groupBy { Math.round(at(it.second) / density) }.toSortedMap()
            .entries.filter { it.key in 0..70 }.joinToString(" | ") { (x, t) -> "$x x${t.size} ${t.first().first}" }
        note("EDGES $screen LEFT ${list { it.left }}")
        note("EDGES $screen RIGHT ${list { width * density - it.right }}")
    }

    fun step(name: String, body: () -> Unit) = runCatching(body).onFailure { runCatching { snap("failed-$name") }; note("STEP FAILED $name: ${it.message?.take(300)}") }

    /** Tap targets smaller than Android's 48 dp minimum. */
    fun targets(screen: String) {
        val density = ui.density.density
        val small = ui.onAllNodes(hasClickAction()).fetchSemanticsNodes().mapNotNull { n ->
            val w = n.touchBoundsInRoot.width / density
            val h = n.touchBoundsInRoot.height / density
            val name = (n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() +
                n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }).joinToString("/").take(40)
            if (w < 43.5 || h < 43.5) "$name ${w.toInt()}x${h.toInt()}" else null
        }
        note("TARGETS $screen: " + small.distinct().take(14).joinToString("; ").ifEmpty { "all fine" })
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReviewProbe : ReviewBase() {
    private fun first(m: SemanticsMatcher) = ui.onAllNodes(m).onFirst()

    private fun press(s: String) { trace("press $s"); first(hasText(s) and hasClickAction()).performClick(); ui.waitForIdle() }

    private fun tour(prefix: String, theme: Int? = null) {
        val d = sample().quick(today, 3, "Biscuit", 60.0, null)
            .put(today.plusDays(2).toString(), 2, Portion("rice", 200.0, "g")).put(today.plusDays(9).toString(), 4, Portion("gravy", 1.0, "serving"))
        load(d, theme)
        step("diary") {
            snap("$prefix-01-diary"); targets("Diary")
            icon("Actions for Protein oats"); tap("Move to"); snap("$prefix-02-move")
            ui.onNodeWithTag("entry destination").performTouchInput { swipeDown(top, bottom, 200) }; ui.waitForIdle()
        }
        step("entry") {
            ui.reveal(first(hasText("Protein oats"))).performClick(); snap("$prefix-03-entry"); targets("Entry")
            first(hasAnyAncestor(hasTestTag("Amount wheel")) and isSelected() and hasClickAction()).performClick(); snap("$prefix-04-entry-typing")
            press("Done"); back()
        }
        step("swipe") {
            ui.reveal(first(hasText("Protein oats"))).performTouchInput {
                down(androidx.compose.ui.geometry.Offset(260.dp.toPx(), centerY)); repeat(12) { moveBy(androidx.compose.ui.geometry.Offset(-18.dp.toPx(), 0f)) }
                advanceEventTime(200); moveBy(androidx.compose.ui.geometry.Offset(-1f, 0f)) }
            snap("$prefix-05-swipe")
            first(hasText("Protein oats")).performTouchInput { up() }; waitFor("Food deleted"); snap("$prefix-06-deleted")
        }
        step("later") { tab("Diary"); tab("Diary"); tap("Show"); snap("$prefix-07-later"); targets("Later"); back() }
        step("kitchen") {
            tab("Kitchen"); snap("$prefix-08-kitchen"); targets("Kitchen")
            icon("Actions for Tikka • example"); press("Delete"); snap("$prefix-09-delete-asks"); press("Delete"); waitFor("Recipe deleted")
            tap("Foods"); icon("Actions for Whole Wheat Atta."); press("Delete"); press("Delete"); waitFor("Ingredient deleted")
            icon("Trash"); snap("$prefix-10-trash"); targets("Trash")
            icon("Delete Protein oats for good"); snap("$prefix-11-for-good"); press("Cancel")
            ui.onAllNodesWithText("Restore").onLast().performScrollTo().performClick(); waitFor("Back in Kitchen"); snap("$prefix-12-restored"); back()
        }
        step("recipe") { tap("Recipes"); tap("Chicken gravy • example"); snap("$prefix-13-recipe"); back() }
        step("food") {
            tap("Foods"); tap("Whole Wheat Atta."); snap("$prefix-14-food"); targets("Food")
            back()
        }
        step("add") {
            tab("Diary"); icon("Add to Breakfast"); icon("Add Protein oats"); ui.onNodeWithTag("Selected nutrition").performScrollTo(); snap("$prefix-23-add"); icon("Close"); press("Discard")
        }
        step("nutrition") {
            tab("Reports"); tap("Nutrition"); tap("Week"); snap("$prefix-24-report")
            ui.reveal(ui.onNode(hasText("Fat") and hasClickAction() and !hasAnyAncestor(hasTestTag("Sources")))).performClick(); snap("$prefix-25-fat")
            fun top(tag: String) { ui.onAllNodes(hasScrollAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)).onFirst()
                .performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, ui.onNodeWithTag(tag).fetchSemanticsNode().positionInRoot.y - 190 * ui.density.density) }; ui.waitForIdle() }
            top("Daily average"); snap("$prefix-26-average"); targets("Average")
            top("Sources"); press("Foods"); top("Sources"); ui.onNode(hasText("Protein") and hasAnyAncestor(hasTestTag("Sources")) and hasClickAction()).performClick()
            ui.onAllNodes(hasClickAction() and hasAnyAncestor(hasTestTag("Sources")) and hasText("%", substring = true)).onFirst().performClick(); snap("$prefix-27-foods"); targets("Foods")
            top("Days"); snap("$prefix-28-days"); ui.reveal(ui.onNode(hasText(today.minusDays(1).named(today)) and hasClickAction())).performClick(); top("Days"); snap("$prefix-29-day"); targets("Days")
            tap("Day"); snap("$prefix-30-one-day"); tap("Year"); top("Days"); snap("$prefix-31-year")
            ui.onNodeWithContentDescription("Earlier").performClick(); snap("$prefix-32-empty")
        }
    }

    /** The page of an ingredient, from empty to saved, and the same one later. */
    private fun units(prefix: String, theme: Int? = null) {
        fun field(s: String) = ui.onNode(hasSetTextAction() and hasText(s)).performScrollTo()
        fun line(s: String) { ui.onAllNodes(hasText(s) and hasClickAction()).onFirst().performScrollTo().performClick(); ui.waitForIdle() }
        fun save(s: String = "Save") { ui.onNodeWithText(s).performClick(); ui.waitForIdle() }
        step("unit-new") {
            // An apple has sizes with names, which all follow its weight.
            val apple = Food("sizes", "Apple.", Nutrition(52.0, .3, 13.8, .2, 2.4), mapOf("g" to 100.0, "medium apple" to 100 / 182.0, "large apple" to 100 / 223.0), note = "Package label").withPortions()
            load(sample(2).let { it.copy(foods = it.foods + apple).validate() }, theme); tab("Kitchen"); icon("Add to Kitchen"); tap("New ingredient"); snap("$prefix-unit-01-new"); targets("New ingredient")
            field("Ingredient name").performTextInput("Greek yogurt"); save("Save ingredient"); snap("$prefix-unit-01b-no-unit")
            line("Weight"); snap("$prefix-unit-01c-weight"); targets("Weight"); field("Calories (kcal)").performTextInput("60"); save(); snap("$prefix-unit-02-missing")
            for ((k, v) in listOf("Protein (g)" to "10", "Carbs (g)" to "4", "Fat (g)" to "0.4")) field(k).performTextInput(v)
            save(); snap("$prefix-unit-03-saved"); targets("Units")
        }
        step("unit-cup") {
            line("Volume"); snap("$prefix-unit-04-cup"); field("Calories (kcal)").performTextInput("150"); snap("$prefix-unit-05-cup-typed")
            line("1 cup"); snap("$prefix-unit-06-amount"); targets("Amount"); line("1 cup"); line("Count"); snap("$prefix-unit-07-waiting")
            line("1 cup"); save(); line("Your own"); field("Name of your unit, e.g. slice").performTextInput("tub"); snap("$prefix-unit-08-own")
            field("Calories (kcal)").performTextInput("90"); save(); snap("$prefix-unit-09-three")
            line("1 cup"); snap("$prefix-unit-10-change"); tap("Remove"); snap("$prefix-unit-11-removed"); tap("Undo")
            tap("Add brand, details or a photo"); field("Brand (optional)").performTextInput("Acme"); snap("$prefix-unit-12-more")
            save("Save ingredient"); waitFor("Ingredient saved"); tap("Greek Yogurt. Acme."); snap("$prefix-unit-13-food"); line("1 cup"); snap("$prefix-unit-14-food-cup")
            tap("Edit"); snap("$prefix-unit-15-edit"); back(); back()
        }
        step("unit-apple") {
            ui.onNode(hasSetTextAction() and hasText("Search your kitchen")).performTextInput("apple"); waitFor("Apple."); tap("Apple.")
            snap("$prefix-unit-16-apple"); tap("Edit"); snap("$prefix-unit-17-apple-edit"); line("1 large apple"); snap("$prefix-unit-18-apple-size"); back(); back(); icon("Clear search")
        }
        step("unit-scan") {
            icon("Add to Kitchen"); tap("Scan package"); tap("Scan label"); snap("$prefix-unit-19-scan"); tap("Paste label text")
            field("Nutrition facts text").performTextInput("Nutrition Facts\nCalories 80\nTotal Fat 1g\nTotal Carbohydrate 7g\nProtein 11g"); tap("Fill fields"); snap("$prefix-unit-20-read"); back(); if (shown("Discard")) tap("Discard")
            icon("Add to Kitchen"); tap("New ingredient"); line("Volume"); field("Calories (kcal)").performTextInput("150"); snap("$prefix-unit-21-volume-first")
        }
    }

    @Test fun unitsDark() = units("dark")
    @Test fun unitsLight() = units("light", 6)

    @Test
    fun unitsLarge() {
        waitFor("Breakfast")
        RuntimeEnvironment.setFontScale(1.5f)
        units("large")
        RuntimeEnvironment.setFontScale(1f)
    }

    @Test fun unitsRound() { chooseCorners(RuntimeEnvironment.getApplication(), Corners(12, 12)); units("round", 1); chooseCorners(RuntimeEnvironment.getApplication(), Corners()) }
    @Test fun unitsSharp() { chooseCorners(RuntimeEnvironment.getApplication(), Corners(1, 1)); units("sharp"); chooseCorners(RuntimeEnvironment.getApplication(), Corners()) }

    @Test fun dark() = tour("dark")
    @Test fun light() = tour("light", 6)

    private fun settings(prefix: String) {
        val c = RuntimeEnvironment.getApplication()
        shadowOf(c.packageManager).installPackage(
            android.content.pm.PackageInfo().apply { packageName = STANDARD_APP; versionName = "0.6.16" })
        step("home") { tab("Settings"); snap("$prefix-settings"); targets("Settings")
            ui.reveal(ui.onNodeWithText("Version")); snap("$prefix-settings-end") }
        for (page in listOf("Goals", "Meals", "Health Connect", "Appearance", "Diary and Reports", "Backup", "Mira requests", "Version"))
            step(page) {
                val name = prefix + "-" + page.lowercase().replace(' ', '-')
                tap(page); snap(name); targets(page)
                val last = mapOf("Goals" to "Goal met", "Health Connect" to "Load readings from a file", "Backup" to "Export all data",
                    "Diary and Reports" to "Calendar")[page]
                if (last != null) { ui.reveal(ui.onNodeWithText(last)); snap("$name-end") }
                when (page) {
                    "Meals" -> { ui.onNode(hasSetTextAction() and hasText("Meal 2")).performClick(); snap("$name-typing") }
                    "Appearance" -> { tap("Follow phone"); snap("$name-follow"); tap(if (prefix == "light") "Light" else "Dark") }
                    "Backup" -> { tap("Save a backup file"); snap("$name-passphrase"); closeSheet() }
                    "Mira requests" -> { tap("Paste a request"); snap("$name-paste") }
                }
                back()
            }
    }

    /** Six weeks into losing weight, with goals for steps and sleep. */
    private fun losing(days: Int = 45): Diary {
        val start = today.minusDays(38)
        return sample(days).withDirection(start, 79.6, Direction.LOSE).withDeficit(start, 79.6, 550.0).withTarget(start, 79.6, 74.0)
            .withPlan(start) { copy(steps = 8000.0, sleep = 420.0) }
    }

    private fun goals(prefix: String) {
        fun end() { ui.onAllNodes(hasScrollAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)).onFirst()
            .performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 9000f) }; ui.waitForIdle() }
        step("goals-diary") {
            snap("$prefix-moving-diary"); icon("How the daily goal adds up"); snap("$prefix-moving-sum"); targets("Sum"); icon(today.minusDays(1).toString()); snap("$prefix-moving-yesterday"); icon(today.toString())
            ui.reveal(ui.onNodeWithText("Activity")); snap("$prefix-moving-activity")
        }
        step("goals-page") {
            tab("Settings"); snap("$prefix-moving-settings"); tap("Goals"); snap("$prefix-moving-goals"); targets("Goals moving")
            end(); snap("$prefix-moving-goals-end")
        }
        step("goals-plan") {
            ui.reveal(ui.onNodeWithTag("Plan")).performClick(); snap("$prefix-moving-plan"); targets("Plan")
            runCatching { tap(LocalDate.parse(losing().weightGoal!!.until).shown()); snap("$prefix-moving-plan-date"); tap("Cancel") }
        }
        step("goals-progress") {
            back(); back(); tab("Reports"); tap("Month"); snap("$prefix-moving-health"); ui.reveal(ui.onNodeWithText("Show weigh-ins")); snap("$prefix-moving-weight"); tap("Goals"); snap("$prefix-moving-progress"); targets("Health"); end(); snap("$prefix-moving-progress-end")
            icon(today.minusDays(1).format(java.time.format.DateTimeFormatter.ofPattern("MMMM d")) + ", goal met"); end(); snap("$prefix-moving-progress-day")
            tap("Not all food logged? Leave this day out"); end(); snap("$prefix-moving-progress-out")
            ui.onAllNodes(hasText("Steps") and hasClickAction()).onLast().performClick(); end(); snap("$prefix-moving-progress-steps")
        }
        step("goals-reports") {
            tap("Nutrition"); tap("Week"); snap("$prefix-moving-week"); tap("Month"); snap("$prefix-moving-report")
            tap("3 mo"); snap("$prefix-moving-quarter"); tap("Year"); snap("$prefix-moving-year"); tap("Month")
            tap("Health"); snap("$prefix-moving-trends")
        }
    }

    /** Most days a little below the goal, weekends mostly above it, and a weight that follows. */
    private fun steady(): Diary {
        val d = losing(95)
        val health = d.health.mapValues { (day, r) ->
            val ago = java.time.temporal.ChronoUnit.DAYS.between(LocalDate.parse(day), today)
            if (r.kg == null) r else r.copy(kg = 77.0 + ago * .068 + (ago * 7 % 5 - 2) * .08)
        }
        val totals = d.log.groupBy { it.date }.mapValues { (_, e) -> e.sumOf { it.n.kcal } }
        return d.copy(health = health, log = d.log.map { e ->
            val day = LocalDate.parse(e.date)
            if (day == today) return@map e
            val w = (day.toEpochDay() % 5).toInt()
            val over = day.dayOfWeek.value == 6 || day.dayOfWeek.value == 7 && w < 3 || day.toEpochDay() % 11 == 4L
            val f = (health.getValue(e.date).burn!! - 550 + if (over) 90 + 60 * w else -30 - 25 * w) / totals.getValue(e.date)
            val portion = e.portion.copy(amount = Math.round(e.portion.amount * f * 100) / 100.0)
            e.copy(portion = portion, n = portion.of(d.food(portion.food)))
        })
    }

    private fun reports(prefix: String) {
        fun scroll(by: Float) { ui.onAllNodes(hasScrollAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)).onFirst()
            .performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, by) }; ui.waitForIdle() }
        step("days-met") {
            tab("Reports"); tap("Month"); snap("$prefix-moving-tab-health"); scroll(9000f); snap("$prefix-moving-tab-health-end"); scroll(-9000f)
            tap("Nutrition"); snap("$prefix-moving-tab-nutrition"); tap("Goals"); snap("$prefix-moving-days-top"); scroll(9000f); snap("$prefix-moving-days"); targets("Days met")
            ui.onAllNodes(hasContentDescription(today.minusDays(6).format(java.time.format.DateTimeFormatter.ofPattern("MMMM d")), substring = true)).onFirst().performClick()
            scroll(9000f); snap("$prefix-moving-days-one")
            ui.onAllNodes(hasText("Steps") and hasClickAction()).onLast().performClick(); scroll(9000f); snap("$prefix-moving-days-steps")
        }
    }

    @Test fun reportsDark() { load(steady()); reports("dark") }
    @Test fun reportsLight() { load(steady(), 6); reports("light") }

    @Test
    fun reportsLarge() {
        waitFor("Breakfast")
        RuntimeEnvironment.setFontScale(1.5f)
        load(steady()); reports("large")
        RuntimeEnvironment.setFontScale(1f)
    }

    /** A day without food, with goals for steps and sleep. */
    private fun fasting(prefix: String, theme: Int? = null) {
        val d = losing().withPlan(today.minusDays(30)) { copy(steps = 10000.0, sleep = 450.0) }.let { it.copy(log = it.log.filter { e -> e.date != today.toString() }) }
        fun lower(name: String) { ui.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange) and hasAnyDescendant(hasTestTag("Diary day navigation")))
            .performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 9000f) }; ui.waitForIdle(); snap("$prefix-fast-$name") }
        step("fast") {
            load(d, theme); snap("$prefix-fast-1-top"); tap("Breakfast"); lower("2-meal"); targets("Meals")
            tap("Record fast"); waitFor("Fasted today"); lower("3-fasted")
        }
        step("fast-row") {
            load(d.copy(diaryHealthLayout = DiaryHealthLayout.COMPACT.name), theme); snap("$prefix-fast-4-row")
        }
    }

    @Test fun fastingDark() = fasting("dark")
    @Test fun fastingLight() = fasting("light", 6)

    @Test
    fun fastingLarge() {
        waitFor("Breakfast")
        RuntimeEnvironment.setFontScale(1.5f)
        fasting("large")
        RuntimeEnvironment.setFontScale(1f)
    }

    @Test fun goalsDark() { load(losing()); goals("dark") }
    @Test fun goalsLight() { load(losing(), 6); goals("light") }

    @Test
    fun goalsLarge() {
        waitFor("Breakfast")
        RuntimeEnvironment.setFontScale(1.5f)
        load(losing()); goals("large")
        RuntimeEnvironment.setFontScale(1f)
    }

    @Test fun settingsDark() { load(sample()); settings("dark") }
    @Test fun settingsLight() { load(sample(), 6); settings("light") }

    @Test
    fun largeText() {
        waitFor("Breakfast")
        RuntimeEnvironment.setFontScale(1.5f)
        tour("large")
        RuntimeEnvironment.setFontScale(1f)
    }

    @Test
    fun settingsLarge() {
        waitFor("Breakfast")
        RuntimeEnvironment.setFontScale(1.5f)
        load(sample()); settings("large")
        RuntimeEnvironment.setFontScale(1f)
    }

    /** The way to the target: behind it, on it, and with a plan that was changed on the way. */
    private fun way(prefix: String, theme: Int? = null) {
        waitFor("Breakfast")
        val base = steady()
        fun weighed(d: Diary, first: Double, a: Double) = d.copy(health = d.health.mapValues { (day, r) ->
            val ago = java.time.temporal.ChronoUnit.DAYS.between(LocalDate.parse(day), today)
            if (ago % 2 == 1L && ago % 7 != 3L) r.copy(kg = null) else r.copy(kg = Math.round((first + ago * a + (ago * 7 % 5 - 2) * .11) * 100) / 100.0, weightSource = "VeSync")
        })
        fun top(d: Diary, name: String) { tab("Diary"); load(d, theme); tab("Reports"); tap("Month"); tap("Goals"); snap("$prefix-moving-way-$name") }
        val behind = weighed(base, 77.9, .045)
        step("way-behind") {
            top(behind, "behind"); targets("Way")
            ui.onNodeWithContentDescription("Weight progress graph", substring = true).performTouchInput { click(androidx.compose.ui.geometry.Offset(width * .8f, centerY)) }
            ui.waitForIdle(); snap("$prefix-moving-way-later")
        }
        step("way-ahead") { top(weighed(base, 76.2, .09), "ahead") }
        step("way-changed") {
            top(behind.withDeficit(today.minusDays(12), 78.2, 550.0).withTarget(today.minusDays(12), 78.2, 74.0).withUntil(today.minusDays(12), 78.2, today.plusDays(56)), "changed")
        }
        // Without the question about the watch, the plan is looked at.
        val answered = behind.copy(weightAnswer = today.toString())
        step("way-ask") {
            tab("Diary"); load(answered, theme); waitFor("behind your plan", true); snap("$prefix-moving-way-diary")
            tap("Look"); snap("$prefix-moving-way-ask")
            top(weighed(base, 76.0, .1).copy(weightAnswer = today.toString()), "ask-ahead")
            top(weighed(base, 78.8, .02).copy(weightAnswer = today.toString()), "ask-hard")
        }
        step("way-self") {
            tab("Diary"); load(answered.copy(planSelf = true), theme); waitFor("Your deficit is now", true); snap("$prefix-moving-way-self-diary")
            tap("Look"); snap("$prefix-moving-way-self")
            tab("Settings"); tap("Goals"); ui.reveal(ui.onNodeWithTag("Plan")).performClick(); ui.waitForIdle()
            ui.reveal(ui.onNodeWithText("Adjust by itself")); ui.waitForIdle(); snap("$prefix-moving-way-setting"); targets("Setting")
        }
    }

    /** The calorie goal: fixed, by weight for the first time, by weight, and the page behind it. */
    private fun choice(prefix: String, theme: Int? = null) {
        fun goals(d: Diary) { waitFor("Breakfast"); load(d, theme); tab("Settings"); tap("Goals") }
        step("choice-first") {
            goals(sample()); snap("$prefix-choice-fixed"); targets("Choice")
            tap("By weight"); snap("$prefix-choice-first"); back(); tab("Diary")
        }
        step("choice-weight") {
            goals(steady()); snap("$prefix-choice-weight"); ui.reveal(ui.onNodeWithTag("Plan")).performClick(); ui.waitForIdle()
            snap("$prefix-choice-page"); ui.reveal(ui.onNodeWithText("Adjust by itself")); snap("$prefix-choice-page-end"); back()
            tap("Fixed"); snap("$prefix-choice-back"); back(); snap("$prefix-choice-settings"); tab("Reports"); tap("Goals"); snap("$prefix-choice-reports")
        }
    }

    @Test fun choiceDark() = choice("dark")
    @Test fun choiceLight() = choice("light", 6)

    @Test
    fun choiceLarge() {
        waitFor("Breakfast")
        RuntimeEnvironment.setFontScale(1.5f)
        choice("large")
        RuntimeEnvironment.setFontScale(1f)
    }

    @Test fun wayDark() = way("dark")
    @Test fun wayLight() = way("light", 6)

    @Test
    fun wayLarge() {
        waitFor("Breakfast")
        RuntimeEnvironment.setFontScale(1.5f)
        way("large")
        RuntimeEnvironment.setFontScale(1f)
    }
}
