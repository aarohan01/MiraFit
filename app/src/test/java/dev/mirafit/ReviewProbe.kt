package dev.mirafit

// TESTING ONLY. Screens and behavior checks for the 0.6.13 review. Never merge.

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.semantics.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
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
    fun tap(s: String) { ui.onAllNodesWithText(s).onFirst().let { runCatching { ui.reveal(it) }; it.performClick() }; ui.waitForIdle() }
    fun icon(s: String) { ui.onAllNodesWithContentDescription(s).onFirst().let { runCatching { ui.reveal(it) }; it.performClick() }; ui.waitForIdle() }
    fun tab(s: String) { ui.onNode(hasText(s) and hasClickAction() and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).performClick(); ui.waitForIdle() }
    fun back() { ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }; ui.waitForIdle() }

    fun snap(name: String) {
        ui.waitForIdle()
        val image = ui.runOnIdle {
            val v = ui.activity.window.decorView
            android.graphics.Bitmap.createBitmap(v.width, v.height, android.graphics.Bitmap.Config.ARGB_8888).also { v.draw(android.graphics.Canvas(it)) }
        }
        File("build/previews/$name.png").apply { parentFile!!.mkdirs() }.outputStream().use { image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    fun step(name: String, body: () -> Unit) = runCatching(body).onFailure { note("STEP FAILED $name: ${it.message?.take(300)}") }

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
        step("move") { icon("Actions for Usual coffee • estimate"); tap("Move to"); snap("$prefix-move"); icon("Close") }
        step("kitchen") { tab("Kitchen"); snap("$prefix-kitchen-recipes"); targets("Kitchen recipes")
            tap("Foods"); snap("$prefix-kitchen-foods"); targets("Kitchen foods") }
        step("food page") { tap("Whole Wheat Atta."); snap("$prefix-food-page"); tap("Log portion"); snap("$prefix-log-from-kitchen"); back() }
        step("plus") { tab("Kitchen"); icon("Add to Kitchen"); snap("$prefix-kitchen-plus"); tap("New ingredient"); snap("$prefix-new-ingredient"); back() }
        step("recipe") { tab("Kitchen"); tap("Chicken gravy • example"); snap("$prefix-recipe-page"); tap("Edit"); snap("$prefix-recipe-builder"); targets("Recipe builder"); back() }
        step("reports") { tab("Reports"); snap("$prefix-reports"); targets("Reports"); tap("Week"); snap("$prefix-reports-week"); tap("Nutrition"); snap("$prefix-nutrition-week") }
        step("settings") { tab("Settings"); snap("$prefix-settings"); targets("Settings") }
        step("health") { tab("Diary"); icon("Open Health"); snap("$prefix-health"); targets("Health") }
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

    @Test
    fun kitchenForgets() {
        load(sample())
        tab("Kitchen"); tap("Foods")
        ui.onNodeWithText("Search your kitchen").performTextInput("rice"); ui.waitForIdle()
        note("KITCHEN before: search kept=" + shown("rice"))
        ui.onAllNodesWithText("White Rice.").onFirst().performClick(); ui.waitForIdle()
        icon("Back")
        val sel = ui.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true)).fetchSemanticsNodes()
            .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { t -> t.text } }
        note("KITCHEN after opening a food and Back: selected=$sel search kept=" + ui.onAllNodes(hasSetTextAction() and hasText("rice")).fetchSemanticsNodes().isNotEmpty())
        snap("probe-kitchen-after-back")
    }

    @Test
    fun reportsForget() {
        load(sample())
        tab("Reports"); tap("Week"); tap("Nutrition"); tab("Diary"); tab("Reports")
        val sel = ui.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true)).fetchSemanticsNodes()
            .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { t -> t.text } }
        note("REPORTS after leaving Week+Nutrition and returning: selected=$sel")
    }

    @Test
    fun selectionLost() {
        load(sample())
        icon("Add to Lunch"); icon("Add Protein oats"); icon("Add Usual coffee • estimate")
        note("ADD FOOD two picked: " + shown("2 food(s)", true))
        snap("probe-two-picked")
        back()
        note("ADD FOOD after one Back: question shown=" + (shown("Discard") || shown("Discard?", true)) + " on diary=" + shown("Today"))
        icon("Add to Lunch")
        note("ADD FOOD reopened: picks kept=" + shown("food(s)", true))
        icon("Add Protein oats")
        ui.activityRule.scenario.recreate(); waitFor("Breakfast")
        note("ADD FOOD after Android rebuilds the screen (as with a dark mode change): still on Add food=" + shown("Add food") + " picks=" + shown("food(s)", true))
        icon("Add to Kitchen".takeIf { false } ?: "Add food"); icon("Close")
        tab("Kitchen"); icon("Add to Kitchen"); tap("New ingredient")
        ui.onNodeWithText("Ingredient name").performTextInput("Test bar"); ui.onNodeWithText("Calories (kcal)").performScrollTo().performTextInput("210")
        snap("probe-ingredient-half")
        note("INGREDIENT save enabled with missing fields=" + runCatching { ui.onNodeWithText("Save ingredient").performScrollTo().assertIsEnabled() }.isSuccess + " reason shown=" + shown("required", true))
        snap("probe-ingredient-disabled")
        back(); icon("Add to Kitchen"); tap("New ingredient")
        note("INGREDIENT after Back and reopening: name kept=" + shown("Test bar"))
    }

    @Test
    fun quickAddHidesNutrients() {
        val d = sample().quick(today.toString().let(LocalDate::parse), 3, "Tea biscuit", 60.0, null)
        load(d)
        note("QUICK ADD count of 'Missing data' on the Diary=" + ui.onAllNodesWithText("Missing data").fetchSemanticsNodes().size)
        snap("probe-quick-add-missing")
        val week = d.quick(today.minusDays(2), 3, "Tea biscuit", 60.0, null)
        fun avg(x: Diary) = Report(x, today.minusDays(29), today).average!!
        note("QUICK ADD 30-day average before: protein=${avg(d).knownProtein} carbs=${avg(d).knownCarbs}; after one quick add two days ago: protein=${avg(week).knownProtein} carbs=${avg(week).knownCarbs} fat=${avg(week).knownFat}")
        load(week); tab("Reports"); tap("Nutrition"); tap("Month"); snap("probe-quick-add-report")
    }

    @Test
    fun recipeEditForgetsUse() {
        val d = sample()
        fun rank(x: Diary, name: String) = x.suggestions(0, "", 0).indexOfFirst { it.name == name } + 1
        fun recent(x: Diary, name: String) = x.suggestions(0, "", 1).indexOfFirst { it.name == name } + 1
        val old = d.food("cup")
        val logged = d.put(today.toString(), 0, Portion("cup", 2.0, "cup"))
        val next = logged.reviseForFuture(old, logged.recipe(old.name, old.parts, 1.0, "serving", null))
        val f = next.foods.last { it.name == old.name && !it.deleted }
        note("RECIPE EDIT Frequent place before=${rank(logged, old.name)} after=${rank(next, old.name)}; Recent before=${recent(logged, old.name)} after=${recent(next, old.name)} (0 = gone); suggested before=${logged.suggestedPortion(old, 0).label()} after=${next.suggestedPortion(f, 0).label()}; kept versions=${next.foods.count { it.name == old.name }}")
    }

    @Test
    fun manualReadingIgnored() {
        val key = today.minusDays(1)
        val d = seed().copy(health = mapOf(key.toString() to Reading(steps = 12000.0, burn = 2600.0, stepsSource = "Manual", burnSource = "Manual")))
        val live = HealthTimeline(HealthAccess(true, HealthMetric.entries.toSet()), mapOf(
            HealthMetric.STEPS to listOf(HealthSample(4000.0, key, "Zepp")), HealthMetric.TOTAL to listOf(HealthSample(2000.0, key, "Zepp"))))
        note("MANUAL steps 12000 with a synced 4000: Diary shows ${live.forDay(d, key, HealthMetric.STEPS)}; chart shows ${reportHealthSeries(d, live, HealthMetric.STEPS, key, key)}")
    }

    @Test
    fun healthNavigation() {
        load(sample())
        tab("Settings"); ui.onNodeWithText("Health Connect").performScrollTo().performClick(); waitFor("Readings")
        note("HEALTH back arrow=" + ui.onAllNodesWithContentDescription("Back").fetchSemanticsNodes().isNotEmpty() +
            " plus is named=" + ui.onAllNodesWithContentDescription("Add food").fetchSemanticsNodes().isNotEmpty() +
            " selected tabs=" + ui.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true)).fetchSemanticsNodes().size)
        icon("Next day"); icon("Next day")
        snap("probe-health-future")
        back()
        note("HEALTH opened from Settings, moved two days ahead, then Back: on Settings=" + shown("Appearance") + " on Diary=" + shown("Diary day", true).or(shown("Meals")))
        snap("probe-diary-future")
    }

    @Test
    fun recipeSavedTwice() {
        load(sample())
        tab("Kitchen"); icon("Actions for Chicken gravy • example"); tap("Edit"); waitFor("Save recipe"); tap("Save recipe"); waitFor("Undo")
        note("RECIPE SAVE toast='" + ShadowToast.getTextOfLatestToast() + "' and bar 'Kitchen updated'=" + shown("Kitchen updated"))
        snap("probe-recipe-saved")
        icon("Actions for Protein oats"); tap("Edit"); ui.onNodeWithText("Name").performTextReplacement("Oats changed"); ui.waitForIdle(); icon("Back")
        note("RECIPE left with Back, unsaved: any sign in Kitchen=" + shown("draft", true) + "; list shows old name=" + shown("Protein oats"))
        icon("Actions for Protein oats"); tap("Edit")
        note("RECIPE edited again: shows unsaved name=" + shown("Oats changed") + " says it is a draft=" + shown("draft", true))
        snap("probe-draft-returns")
    }

    @Test
    fun restoreMessage() {
        val c = RuntimeEnvironment.getApplication()
        val old = sample(20)
        val file = File(c.cacheDir, "old.mfit").apply { writeBytes(backup(old, "sample-key-1234")) }
        load(sample(45))
        tab("Settings")
        ui.onNodeWithText("Passphrase · 10+ characters").performScrollTo().performTextInput("sample-key-1234")
        ui.onNodeWithText("Check & restore backup").performScrollTo().performClick(); ui.waitForIdle()
        val asked = shadowOf(ui.activity).nextStartedActivityForResult
        ui.runOnUiThread { shadowOf(ui.activity).receiveResult(asked.intent, android.app.Activity.RESULT_OK, Intent().setData(Uri.fromFile(file))) }
        waitFor("Replace diary?"); snap("probe-restore-question"); tap("Replace diary"); waitFor("Undo")
        note("RESTORE message: food deleted=" + shown("Food deleted") + "; safety copy of the replaced diary kept=" + recoverySnapshotFile(c).baseFile.exists())
        snap("probe-restore-message")
    }

    @Test
    fun growth() {
        for (years in listOf(1, 3, 5)) {
            val d = sample(365 * years)
            repeat(3) { encode(d.validate()) }
            val a = System.nanoTime(); val json = encode(d.validate()); val b = System.nanoTime(); decode(json); val e = System.nanoTime()
            note("GROWTH $years y: entries=${d.log.size} file=${json.length / 1000} kB save prep=${(b - a) / 1_000_000} ms open=${(e - b) / 1_000_000} ms (server)")
        }
    }
}

/** Whole pages in one picture, to see their length and order. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h5200dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReviewTall : ReviewBase() {
    @Test
    fun pages() {
        load(sample())
        step("diary") { snap("tall-diary") }
        step("settings") { tab("Settings"); snap("tall-settings") }
        step("reports") { tab("Reports"); snap("tall-trends"); tap("Nutrition"); snap("tall-nutrition") }
        step("health") { tab("Diary"); icon("Open Health"); snap("tall-health") }
        step("ingredient") { tab("Kitchen"); icon("Add to Kitchen"); tap("New ingredient"); snap("tall-ingredient") }
    }
}
