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
    private fun version(prefix: String) {
        val c = RuntimeEnvironment.getApplication()
        shadowOf(c.packageManager).installPackage(
            android.content.pm.PackageInfo().apply { packageName = STANDARD_APP; versionName = "0.6.15" })
        note("OWN VERSION " + c.packageManager.getPackageInfo(c.packageName, 0).versionName)
        step("version") { tab("Settings"); ui.reveal(ui.onNodeWithText("Version")); snap("$prefix-settings-end")
            tap("Version"); snap("$prefix-version"); targets("Version"); back(); snap("$prefix-settings-back") }
    }

    /** Where Settings stands, to find out why Back sometimes shows it a little higher. */
    private fun place(name: String): Map<String, Float> {
        ui.waitForIdle()
        val scroll = ui.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)).onFirst()
            .fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
        note("PLACE $name at ${scroll.value()} of ${scroll.maxValue()}")
        return ui.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true).fetchSemanticsNodes()
            .associate { n -> n.config[SemanticsProperties.Text].joinToString { it.text }.take(24) to n.positionInRoot.y + scroll.value() }
    }

    private fun places(theme: Int?) {
        load(sample(), theme)
        repeat(4) { i ->
            tab("Settings"); ui.reveal(ui.onNodeWithText("Version"))
            val before = place("theme $theme round $i before")
            tap("Version"); back()
            val after = place("theme $theme round $i after")
            note("MOVED " + before.filter { (k, y) -> after[k] != y }.map { (k, y) -> "$k ${y.toInt()}>${after[k]?.toInt()}" }.take(6))
            Thread.sleep(1500); place("theme $theme round $i later")
            tab("Diary")
        }
    }

    @Test fun placesDark() = places(null)
    @Test fun placesLight() = places(6)

    @Test fun dark() { load(sample()); version("dark") }
    @Test fun light() { load(sample(), 6); version("light") }

    @Test
    fun largeText() {
        waitFor("Breakfast")
        RuntimeEnvironment.setFontScale(1.5f)
        load(sample()); version("large")
        RuntimeEnvironment.setFontScale(1f)
    }
}
