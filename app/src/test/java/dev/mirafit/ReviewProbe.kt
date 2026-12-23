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
private fun sample(days: Int = 45, meals: Boolean = true): Diary {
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
    private fun screens(prefix: String) {
        step("diary") { snap("$prefix-diary"); targets("Diary") }
        step("add") { icon("Add to Lunch"); snap("$prefix-add-food"); targets("Add food")
            tap("Quick add"); snap("$prefix-quick-add"); icon("Close") }
        step("entry") { icon("Actions for Usual coffee • estimate"); snap("$prefix-entry-menu"); tap("Edit"); snap("$prefix-edit-entry"); icon("Back") }
        step("move") { icon("Actions for Usual coffee • estimate"); tap("Move to"); snap("$prefix-move"); closeSheet() }
        step("kitchen") { tab("Kitchen"); snap("$prefix-kitchen-recipes"); targets("Kitchen recipes")
            tap("Foods"); snap("$prefix-kitchen-foods"); targets("Kitchen foods") }
        step("food page") { tap("Whole Wheat Atta."); snap("$prefix-food-page"); tap("Log portion"); snap("$prefix-log-from-kitchen"); back(); back() }
        step("plus") { tab("Kitchen"); icon("Add to Kitchen"); snap("$prefix-kitchen-plus"); tap("New ingredient"); snap("$prefix-new-ingredient"); back() }
        step("recipe") { tab("Kitchen"); tap("Recipes"); tap("Chicken gravy • example"); snap("$prefix-recipe-page"); tap("Edit"); snap("$prefix-recipe-builder"); targets("Recipe builder"); back(); back() }
        step("reports") { tab("Reports"); snap("$prefix-reports"); targets("Reports"); tap("Week"); snap("$prefix-reports-week"); tap("Nutrition"); snap("$prefix-nutrition-week") }
        step("settings") { tab("Settings"); snap("$prefix-settings"); targets("Settings") }
        step("health") { tab("Diary"); icon("Open Health"); snap("$prefix-health"); targets("Health"); back() }
    }

    @Test fun dark() { load(sample()); screens("dark") }
    @Test fun light() { load(sample(), 6); screens("light") }

    @Test
    fun largeText() {
        waitFor("Breakfast")
        RuntimeEnvironment.setFontScale(1.5f)
        load(sample())
        note("fontScale " + ui.activity.resources.configuration.fontScale)
        screens("large")
        RuntimeEnvironment.setFontScale(1f)
    }

    private fun quick() = sample().let { d ->
        val named = d.health.mapValues { it.value.copy(stepsSource = "com.android.healthconnect.phone.jd5bdd37e1a8d3667a05d0abebfc4a89e") }
        d.copy(health = named).quick(today, 3, "Tea biscuit", 60.0, null).quick(today.minusDays(2), 3, "Tea biscuit", 60.0, null)
            .withIcon("gravy", photo()).withIcon("bowl", "soup")
    }

    /** A drawn bowl of food in place of a real photo. */
    private fun photo(): String {
        val image = android.graphics.Bitmap.createBitmap(900, 700, android.graphics.Bitmap.Config.ARGB_8888)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        android.graphics.Canvas(image).apply {
            drawColor(0xFFD9C7A8.toInt())
            for ((r, color) in listOf(300f to 0xFFF4F1EA, 250f to 0xFFB6531C, 90f to 0xFF6E8F3A)) drawCircle(450f, 350f, r, paint.apply { this.color = color.toInt() })
        }
        val c = RuntimeEnvironment.getApplication()
        val file = File(c.cacheDir, "drawn.png")
        file.outputStream().use { image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        return FoodPhotos.keep(c, Uri.fromFile(file))!!
    }

    private fun nine(prefix: String) {
        fun to(s: String) { ui.reveal(ui.onAllNodesWithText(s).onFirst()); ui.waitForIdle() }
        step("n-icon") {
            val c = ui.activity
            val image = android.graphics.Bitmap.createBitmap(216, 216, android.graphics.Bitmap.Config.ARGB_8888)
            c.getDrawable(c.applicationInfo.icon)!!.apply { setBounds(0, 0, 216, 216) }.draw(android.graphics.Canvas(image))
            File("build/previews/$prefix-n-app-icon.png").apply { parentFile!!.mkdirs() }.outputStream().use { image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
        step("n-diary") { snap("$prefix-n-diary"); to("Meals"); snap("$prefix-n-diary-meals") }
        step("n-reports") {
            tab("Reports")
            for (period in listOf("Week", "Month", "3 mo", "Year")) {
                tap(period); val p = period.replace(" ", "").lowercase()
                snap("$prefix-n-$p-1"); to("Calories burned"); snap("$prefix-n-$p-2"); to("Sleep"); snap("$prefix-n-$p-3"); to("Weight trend"); snap("$prefix-n-$p-4")
                to("Steps")
            }
            tap("Day"); snap("$prefix-n-day-1"); tap("Week"); tap("Nutrition"); snap("$prefix-n-nutrition-1"); to("Protein"); snap("$prefix-n-nutrition-2")
        }
        step("n-health") { tab("Diary"); icon("Open Health"); snap("$prefix-n-health-1")
            ui.onNodeWithText("Save readings").performScrollTo(); snap("$prefix-n-health-2"); targets("Health"); back() }
        step("n-kitchen") { tab("Kitchen"); snap("$prefix-n-kitchen"); tap("Chicken gravy • example"); snap("$prefix-n-recipe")
            tap("Log portion"); snap("$prefix-n-recipe-log"); back(); back() }
        step("n-builder") { tab("Kitchen"); icon("Actions for Chicken gravy • example"); tap("Edit"); snap("$prefix-n-builder")
            // Robolectric never settles a dialog that holds a text field, not even a plain Material one.
            tap("All nutrients"); snap("$prefix-n-builder-nutrients"); tap("Done"); icon("Back") }
        step("n-new-recipe") { icon("Add to Kitchen"); tap("New recipe"); snap("$prefix-n-new-1")
            val name = ui.onNode(hasSetTextAction() and hasText("Name")); name.performTextInput("Lemon rice"); name.performImeAction(); snap("$prefix-n-new-2")
            ui.onNode(hasSetTextAction() and hasText("Add ingredient")).performTextInput("rice"); waitFor("Your kitchen")
            ui.onAllNodesWithContentDescription("Add White Rice. • Cooked.").onFirst().performScrollTo().performClick(); snap("$prefix-n-new-3"); tap("Done"); snap("$prefix-n-new-4")
            icon("Change icon"); snap("$prefix-n-icons"); icon("Leaf"); snap("$prefix-n-new-5")
            icon("Change icon"); tap("Use the automatic icon"); tap("Save recipe"); waitFor("Recipe saved"); snap("$prefix-n-saved")
            ui.waitUntil(5000) { ui.onAllNodesWithText("Save recipe").fetchSemanticsNodes().isEmpty() } }
        step("n-units") { tab("Kitchen"); icon("Add to Kitchen"); tap("New ingredient"); snap("$prefix-n-ingredient")
            val values = listOf("Ingredient name" to "Greek yogurt", "Calories (kcal)" to "60", "Protein (g)" to "10", "Carbs (g)" to "4", "Fat (g)" to "0")
            for ((label, value) in values) ui.onNode(hasSetTextAction() and hasText(label)).performScrollTo().performTextInput(value)
            ui.reveal(ui.onNodeWithText("Add 100 g")); snap("$prefix-n-units-1"); tap("Add 100 g"); snap("$prefix-n-units-2"); tap("Add another unit"); snap("$prefix-n-units-3")
            ui.onNode(hasSetTextAction() and hasText("Calories (kcal)")).performScrollTo().performTextInput("150"); ui.reveal(ui.onNodeWithText("Add 1 cup")); snap("$prefix-n-units-4")
            tap("Add 1 cup"); snap("$prefix-n-units-5"); back(); tap("Discard") }
        step("n-kitchen-photo") { tab("Kitchen"); ui.waitUntil(5000) { true }; Thread.sleep(500); ui.waitForIdle(); snap("$prefix-n-kitchen-photo") }
    }

    private fun ten(prefix: String) {
        fun to(s: String) { ui.reveal(ui.onAllNodesWithText(s).onFirst()); ui.waitForIdle() }
        fun field(s: String) = ui.onNode(hasSetTextAction() and hasText(s))
        step("t-themes") { icon("Change theme"); snap("$prefix-t-themes"); icon("Close") }
        step("t-week") { to("Meals"); snap("$prefix-t-meals") }
        step("t-copy") { icon("Actions for Usual coffee • estimate"); tap("Copy to"); snap("$prefix-t-copy"); tap(java.time.LocalDate.now().named()); snap("$prefix-t-copy-date"); tap("Today"); closeSheet() }
        step("t-delete") { tab("Kitchen"); icon("Actions for Chicken gravy • example"); tap("Delete"); waitFor("Undo"); snap("$prefix-t-deleted"); tap("Undo"); waitFor("Chicken gravy • example"); tab("Diary") }
        step("t-selected") { icon("Add to Dinner"); ui.onAllNodes(hasContentDescription("Add ", substring = true) and hasClickAction()).onFirst().performScrollTo().performClick()
            ui.waitForIdle(); snap("$prefix-t-selected-1"); to("Selected nutrition"); snap("$prefix-t-selected-2")
            field("Search foods and recipes").performTextInput("milk"); waitFor("USDA foods"); snap("$prefix-t-search"); field("Search foods and recipes").performTextClearance()
            ui.onAllNodes(hasContentDescription("Change ", substring = true) and hasClickAction()).onFirst().performScrollTo().performClick(); ui.waitForIdle(); snap("$prefix-t-quantity")
            icon("Back to foods"); icon("Close"); tap("Discard") }
        step("t-kitchen") { tab("Kitchen"); tap("Favorites"); snap("$prefix-t-favorites"); field("Search your kitchen").performTextInput("milk"); waitFor("USDA foods"); snap("$prefix-t-kitchen-search")
            field("Search your kitchen").performTextClearance(); tap("USDA search"); snap("$prefix-t-usda"); field("Search USDA foods").performTextInput("rice"); waitFor("USDA foods"); snap("$prefix-t-usda-found") }
        step("t-ingredient") { icon("Add to Kitchen"); snap("$prefix-t-plus"); tap("New ingredient"); snap("$prefix-t-new-1"); tap("Scan nutrition label"); snap("$prefix-t-scan")
            tap("Paste label text"); snap("$prefix-t-paste"); tap("Close text entry"); to("Source"); snap("$prefix-t-new-2"); back(); if (ui.onAllNodesWithText("Discard").fetchSemanticsNodes().isNotEmpty()) tap("Discard") }
        step("t-weight") { tab("Reports"); tap("Week"); to("Log weight"); snap("$prefix-t-weight-card"); tap("Log weight"); snap("$prefix-t-log-weight"); back() }
        step("t-nutrition") { tap("Nutrition"); to("Period total"); snap("$prefix-t-nutrition-1"); to("By meal"); snap("$prefix-t-nutrition-2"); to("By day"); snap("$prefix-t-nutrition-3"); to("Foods & recipes"); snap("$prefix-t-nutrition-4") }
        step("t-dates") { icon("Custom range"); snap("$prefix-t-dates"); tap("Cancel") }
        step("t-settings") { tab("Settings"); for ((i, s) in listOf("Dark themes", "Report dates", "Daily targets", "Meal categories", "New category", "Mira requests", "Backup & recovery", "Automatic meal backups", "Move health readings").withIndex()) { to(s); snap("$prefix-t-settings-${i + 1}") } }
        step("t-draft") { tab("Kitchen"); tap("Recipes"); icon("Add to Kitchen"); tap("New recipe"); field("Name").performTextInput("Lemon rice"); ui.waitForIdle(); icon("Back"); waitFor("Not saved yet"); snap("$prefix-t-draft")
            ui.onNodeWithText("Lemon rice").performTouchInput { swipeLeft(250.dp.toPx(), 50.dp.toPx()) }; waitFor("Unsaved recipe deleted"); snap("$prefix-t-draft-gone") }
        step("t-ingredient-page") { tap("Foods"); snap("$prefix-t-foods"); tap("Whole Wheat Atta."); snap("$prefix-t-food-page")
            tap("Add another unit"); snap("$prefix-t-unit-1"); field("Calories (kcal)").performScrollTo().performTextInput("455"); ui.reveal(ui.onNodeWithText("Add 1 cup")); snap("$prefix-t-unit-2"); tap("Add 1 cup"); waitFor("Also mL, fl oz, tsp, tbsp"); to("Units"); snap("$prefix-t-unit-3"); tap("Change picture"); snap("$prefix-t-picture"); closeSheet(); back(); tap("Recipes") }
        step("t-recipe-cup") { tab("Kitchen"); icon("Add to Kitchen"); tap("New recipe"); field("Name").performTextInput("Roti"); tap("Add ingredient"); field("Add ingredient").performTextInput("atta"); waitFor("Your kitchen"); snap("$prefix-t-cup-1")
            ui.onAllNodesWithContentDescription("Change Whole Wheat Atta.").onFirst().performScrollTo().performClick(); ui.waitForIdle()
            ui.onNodeWithTag("Unit wheel").performScrollToNode(hasText("cup")); ui.onNodeWithText("cup").performClick(); ui.waitForIdle(); snap("$prefix-t-cup-2"); tap("Add ingredient"); tap("Done"); snap("$prefix-t-cup-3"); tap("Discard"); ui.onAllNodesWithText("Discard").onLast().performClick(); ui.waitForIdle() }
        step("t-taken") { tab("Settings"); field("Meal 1").performScrollTo().performTextReplacement("Lunch"); ui.waitForIdle(); snap("$prefix-t-taken"); field("Meal 1").performImeAction() }
        step("t-compact") { to("Compact row"); tap("Compact row"); tab("Diary"); snap("$prefix-t-compact") }
    }

    private fun thirteen(prefix: String) {
        fun to(s: String) { ui.reveal(ui.onAllNodesWithText(s).onFirst()); ui.waitForIdle() }
        fun field(s: String) = ui.onNode(hasSetTextAction() and hasText(s))
        fun hold(s: String, dp: Float) = ui.onAllNodesWithText(s).onFirst().performTouchInput {
            down(androidx.compose.ui.geometry.Offset(width - 4f, centerY)); repeat(10) { moveBy(androidx.compose.ui.geometry.Offset(-(dp / 10).dp.toPx(), 0f)) } }
        fun release(s: String) { ui.onAllNodesWithText(s).onFirst().performTouchInput { cancel() }; ui.waitForIdle() }
        step("v-backup") { snap("$prefix-v-diary") }
        step("v-marks") { to("Usual coffee • estimate"); snap("$prefix-v-marks")
            hold("Usual coffee • estimate", 60f); snap("$prefix-v-swipe-1"); release("Usual coffee • estimate")
            hold("Usual coffee • estimate", 110f); snap("$prefix-v-swipe-2"); release("Usual coffee • estimate") }
        step("v-add") { icon("Add to Lunch"); snap("$prefix-v-add"); tap("Recipes"); snap("$prefix-v-add-recipes"); icon("Add Chicken gravy • example"); snap("$prefix-v-added"); icon("Close"); tap("Discard") }
        step("v-replace") { tap("Usual coffee • estimate"); snap("$prefix-v-entry"); tap("Replace food"); snap("$prefix-v-replace"); back(); back() }
        step("v-health") { icon("Open Health"); snap("$prefix-v-health"); to("Save readings"); snap("$prefix-v-health-2"); back() }
        step("v-kitchen") { tab("Kitchen"); snap("$prefix-v-kitchen"); hold("Chicken gravy • example", 110f); snap("$prefix-v-kitchen-swipe"); release("Chicken gravy • example")
            tap("Foods"); snap("$prefix-v-foods"); icon("Actions for Whole Wheat Atta."); snap("$prefix-v-foods-menu"); tap("Edit"); snap("$prefix-v-edit-1"); to("Save ingredient"); snap("$prefix-v-edit-2"); back()
            tap("Whole Wheat Atta."); snap("$prefix-v-food"); tap("Log portion"); snap("$prefix-v-log"); back(); back() }
        step("v-units") { icon("Add to Kitchen"); tap("New ingredient")
            for ((label, value) in listOf("Ingredient name" to "Greek yogurt", "Calories (kcal)" to "60", "Protein (g)" to "10", "Carbs (g)" to "4", "Fat (g)" to "0"))
                field(label).performScrollTo().performTextInput(value)
            to("Save ingredient"); snap("$prefix-v-units-1"); tap("Add 100 g"); to("Save ingredient"); snap("$prefix-v-units-2"); tap("Add another unit"); snap("$prefix-v-units-3")
            field("Calories (kcal)").performScrollTo().performTextInput("150"); to("Add 1 cup"); snap("$prefix-v-units-4"); tap("Add 1 cup"); to("Save ingredient"); snap("$prefix-v-units-5"); back(); tap("Discard") }
        step("v-settings") { tab("Settings"); to("Health"); snap("$prefix-v-settings"); tab("Diary"); if (shown("Back up")) { tap("Back up"); snap("$prefix-v-settings-backup"); tab("Diary") } }
    }

    @Test fun thirteenDark() { load(quick()); thirteen("dark") }
    @Test fun thirteenLight() { load(quick(), 6); thirteen("light") }

    @Test
    fun thirteenLarge() {
        waitFor("Breakfast")
        RuntimeEnvironment.setFontScale(1.5f)
        load(quick()); thirteen("large")
        RuntimeEnvironment.setFontScale(1f)
    }

    @Test fun tenDark() { load(quick()); ten("dark") }
    @Test fun tenLight() { load(quick(), 6); ten("light") }

    @Test
    fun tenLarge() {
        waitFor("Breakfast")
        RuntimeEnvironment.setFontScale(1.5f)
        load(quick()); ten("large")
        RuntimeEnvironment.setFontScale(1f)
    }

    @Test fun nineDark() { load(quick()); nine("dark") }
    @Test fun nineLight() { load(quick(), 6); nine("light") }

    @Test
    fun nineLarge() {
        waitFor("Breakfast")
        RuntimeEnvironment.setFontScale(1.5f)
        load(quick()); nine("large")
        RuntimeEnvironment.setFontScale(1f)
    }
}
