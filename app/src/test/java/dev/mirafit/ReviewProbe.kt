package dev.mirafit

// TESTING ONLY. Screens and behavior checks of the changed app. Never merge.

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

    private fun changed(prefix: String) {
        step("quick") { snap("$prefix-c-diary-quick"); ui.reveal(ui.onAllNodesWithText("Meals").onFirst()); snap("$prefix-c-diary-meals") }
        step("ingredient") {
            tab("Kitchen"); icon("Add to Kitchen"); tap("New ingredient")
            ui.reveal(ui.onNodeWithText("Amount & units")); snap("$prefix-c-units-1")
            tap("Add 100 g"); snap("$prefix-c-units-2")
            ui.onNodeWithTag("Unit wheel").performScrollToNode(hasText("cup")); ui.onNodeWithText("cup").performClick(); ui.waitForIdle()
            tap("Add 1 cup"); tap("Add custom portion"); snap("$prefix-c-units-3")
            ui.onNodeWithText("Save ingredient").performScrollTo(); snap("$prefix-c-units-save")
            ui.onNodeWithText("Ingredient name").performScrollTo().performTextInput("Test"); back(); snap("$prefix-c-leave")
            tap("Discard") }
        step("draft") { tab("Kitchen"); icon("Add to Kitchen"); tap("New recipe"); ui.onNodeWithText("Name").performTextInput("Lemon rice")
            snap("$prefix-c-draft-builder"); icon("Back"); snap("$prefix-c-draft-kitchen") }
    }

    private fun later(prefix: String) {
        fun search(q: String, wait: String) { ui.onNode(hasSetTextAction()).performTextReplacement(q); waitFor(wait, true) }
        step("portion") { icon("Add to Lunch"); search("skim milk powder", "Nonfat"); snap("$prefix-d-search-milk") }
        step("portion2") { search("chicken thigh", "Chicken Thighs"); tap("Chicken Thighs."); snap("$prefix-d-portion")
            back(); back(); runCatching { tap("Discard") } }
        step("byday") { tab("Reports"); tap("Week"); tap("Nutrition"); ui.reveal(ui.onAllNodesWithText("Period total").onFirst()); snap("$prefix-d-report-total")
            ui.reveal(ui.onAllNodesWithText("By day").onFirst()); snap("$prefix-d-report-day") }
        step("trends") { tap("Trends"); ui.reveal(ui.onAllNodesWithText("Calories burned").onFirst()); snap("$prefix-d-burned") }
        step("settings") { tab("Settings"); ui.onNodeWithText("Backup & recovery").performScrollTo(); snap("$prefix-d-backup")
            ui.onNodeWithText("Open Mira inbox").performScrollTo(); snap("$prefix-d-mira") }
        step("health") { tab("Diary"); icon("Open Health"); snap("$prefix-d-health")
            ui.onNodeWithText("Review or enter manually").performScrollTo(); snap("$prefix-d-health-2") }
        step("bones") { back(); tab("Diary"); icon("Add to Lunch"); search("chicken drumstick", "Drumstick"); ui.onAllNodesWithText("Drumstick", substring = true).onFirst().performClick()
            ui.waitForIdle(); snap("$prefix-d-bones-1"); tap("Weighed with bones or peel?"); snap("$prefix-d-bones-2") }
    }

    @Test fun laterDark() { load(quick()); later("dark") }
    @Test fun laterLight() { load(quick(), 6); later("light") }

    @Test
    fun laterLarge() {
        waitFor("Breakfast")
        RuntimeEnvironment.setFontScale(1.5f)
        load(quick()); later("large")
        RuntimeEnvironment.setFontScale(1f)
    }

    private fun quick() = sample().let { d ->
        val named = d.health.mapValues { it.value.copy(stepsSource = "com.android.healthconnect.phone.jd5bdd37e1a8d3667a05d0abebfc4a89e") }
        d.copy(health = named).quick(today, 3, "Tea biscuit", 60.0, null).quick(today.minusDays(2), 3, "Tea biscuit", 60.0, null)
    }

    @Test fun changedDark() { load(quick()); changed("dark") }
    @Test fun changedLight() { load(quick(), 6); changed("light") }

    @Test
    fun changedLarge() {
        waitFor("Breakfast")
        RuntimeEnvironment.setFontScale(1.5f)
        load(quick()); changed("large")
        RuntimeEnvironment.setFontScale(1f)
    }
}
