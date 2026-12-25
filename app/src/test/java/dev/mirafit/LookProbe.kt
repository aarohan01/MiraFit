package dev.mirafit

// TESTING ONLY. Draws the app's own screens with other corner sizes, lines and colors, without
// changing the app. Never merge.

import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import java.io.File
import java.time.LocalDate
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LookProbe {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private val original = System.getenv("LOOK_ORIGINAL") == "1"
    private val today: LocalDate = LocalDate.now()

    /** Invented meals and readings. */
    private fun sample(): Diary {
        var d = seed().catalogUpdate()
        for (ago in 0L until 14) {
            val day = today.minusDays(ago).toString()
            val k = (ago % 5).toInt()
            fun add(cat: Int, food: String, amount: Double, unit: String) { d = d.put(day, cat, Portion(food, amount, unit)) }
            add(0, "cup", 1.0, "cup"); add(0, "bowl", 1.0, "serving"); add(2, "gravy", 1.0, "serving"); add(2, "rice", 150.0 + 30 * k, "g")
            if (ago > 0) { add(3, "apple", 1.0, "medium apple"); add(4, "roast", 120.0 + 20 * k, "g"); add(4, "toor", 40.0 + 5 * k, "g") }
        }
        val health = (0L until 60).associate { ago ->
            val w = (ago * 7 % 11).toInt()
            today.minusDays(ago).toString() to Reading(
                kg = if (ago % 3 == 0L) 78.0 + ago * .03 else null, steps = 5200.0 + 610 * w, active = 260.0 + 34 * w,
                burn = 2050.0 + 41 * w, source = "Health Connect", weightSource = "VeSync", sleepMinutes = 370.0 + 11 * w,
                sleepSource = "Zepp", stepsSource = "Zepp", activeSource = "Zepp", burnSource = "Zepp")
        }
        return d.copy(health = health).validate()
    }

    private fun shown(s: String) = ui.onAllNodesWithText(s).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(s: String) = ui.waitUntil(20000) { shown(s) }
    private fun tap(s: String) { ui.onAllNodesWithText(s).onFirst().performClick(); ui.waitForIdle() }
    private fun icon(s: String) { ui.onAllNodesWithContentDescription(s).onFirst().performClick(); ui.waitForIdle() }
    private fun tab(s: String) {
        ui.onAllNodes(hasText(s) and hasClickAction()).onLast().performClick(); ui.waitForIdle()
    }
    private fun back() { ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }; ui.waitForIdle() }
    private fun scroll(dp: Float) {
        ui.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)).onFirst()
            .performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, dp * ui.density.density) }
        ui.waitForIdle()
    }

    @Suppress("UNCHECKED_CAST")
    private fun snap(name: String) {
        ui.waitForIdle()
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
        File("build/previews/$name.png").apply { parentFile!!.mkdirs() }.outputStream()
            .use { image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun step(name: String, body: () -> Unit) = runCatching(body).onFailure {
        println("PROBE| FAILED $name: ${it.message?.take(300)}"); runCatching { snap("failed-$name") }
    }

    /** Gives a shape that the app already uses another corner size. */
    private fun corners(shape: String, dp: Int, size: CornerSize = CornerSize(dp.dp)) {
        val it = Class.forName("dev.mirafit.StyleKt").getMethod("get$shape").invoke(null)
        val names = if (shape == "BottomSheetShape") listOf("topStart", "topEnd") else listOf("topStart", "topEnd", "bottomEnd", "bottomStart")
        for (n in names) CornerBasedShape::class.java.getDeclaredField(n).apply { isAccessible = true }.set(it, size)
    }

    /** As in 0.6.12: small squares are rounder than wide buttons and fields. */
    private val first = object : CornerSize {
        override fun toPx(shapeSize: androidx.compose.ui.geometry.Size, density: androidx.compose.ui.unit.Density): Float {
            val side = shapeSize.maxDimension / density.density
            return density.density * (if (side > 64) 8 else if (side > 44) 15 else 12)
        }
    }

    private fun colors(theme: Int, lines: Boolean, gentle: Boolean) {
        val p = palettes[theme]
        var c = Palette(p.name, p.light, p.hex).colors
        if (gentle) c = if (p.light) c.copy(
            onBackground = Color(0xFF2A3634), onSurface = Color(0xFF2A3634), onSurfaceVariant = Color(0xFF5C696C),
            primary = Color(0xFF237A5D), onPrimaryContainer = Color(0xFF1C6149), onSecondaryContainer = Color(0xFF1C6149), secondary = Color(0xFF1C6149),
            primaryContainer = Color(0xFFE2F4EC), secondaryContainer = Color(0xFFE2F4EC), surface = Color(0xFFFCFDFD), surfaceContainer = Color(0xFFFCFDFD),
        ) else c.copy(
            onBackground = Color(0xFFE8E8EC), onSurface = Color(0xFFE8E8EC), onSurfaceVariant = Color(0xFFABACB4),
            primary = Color(0xFFB6DE7E), onPrimaryContainer = Color(0xFFB6DE7E), onSecondaryContainer = Color(0xFFB6DE7E), secondary = Color(0xFFB6DE7E),
            primaryContainer = Color(0xFF1E2A14), secondaryContainer = Color(0xFF1E2A14), surface = Color(0xFF151517), surfaceContainer = Color(0xFF151517),
            surfaceContainerLow = Color(0xFF151517), surfaceContainerHigh = Color(0xFF151517),
        )
        if (gentle || lines) c = c.copy(outline = if (lines) (if (p.light) Color(0xFF8E999B) else Color(0xFF5E5E64)) else p.colors0().outline)
        Palette::class.java.getDeclaredField("colors\$delegate").apply { isAccessible = true }.set(p, lazyOf(c))
    }
    private fun Palette.colors0() = Palette(name, light, hex).colors

    private fun fresh(theme: Int) {
        val c = ui.activity.applicationContext
        c.getSharedPreferences("appearance", 0).edit().putInt("theme", if (palettes[theme].light) 0 else 1)
            .putInt(if (palettes[theme].light) "dayPalette" else "nightPalette", theme).commit()
        ui.activityRule.scenario.recreate()
        ui.waitForIdle()
        runCatching { ui.waitUntil(8000) { shown("Breakfast") } }.onFailure { tab("Diary"); waitFor("Breakfast") }
    }

    private fun screens(prefix: String) {
        step("$prefix-diary") { snap("$prefix-diary") }
        step("$prefix-meals") { scroll(560f); snap("$prefix-meals"); scroll(-3000f) }
        step("$prefix-kitchen") { tab("Kitchen"); snap("$prefix-kitchen") }
        step("$prefix-log") {
            tap("Chicken gravy • example"); if (original) snap("$prefix-recipe"); tap("Log portion"); snap("$prefix-log"); back()
            if (!shown("Settings")) back()
        }
        step("$prefix-sheet") { tab("Kitchen"); icon("Add to Kitchen"); snap("$prefix-sheet") }
        step("$prefix-ingredient") { tap("New ingredient"); snap("$prefix-ingredient"); back(); if (!shown("Settings")) back() }
        step("$prefix-reports") { tab("Reports"); tap("Week"); snap("$prefix-reports") }
        step("$prefix-home") { tab("Diary"); ui.waitForIdle() }
    }

    private fun run(theme: Int, name: String) {
        waitFor("Breakfast")
        val c = ui.activity.applicationContext
        kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) { LocalDb.open(c).snapshots().save(Snapshot(json = encode(sample()))) }
        if (original) { fresh(theme); screens("$name-first"); return }
        // Every button size with every card size. "r" is 8 dp with rounder small squares, as in 0.6.12.
        for (button in listOf("3", "6", "8", "r")) for (card in listOf(6, 8, 10, 12, 14)) for (extra in listOf("", "l", "c", "lc")) {
            if (button == "r") corners("ControlShape", 8, first) else corners("ControlShape", button.toInt())
            corners("CardShape", card); corners("BottomSheetShape", card)
            corners("BarShape", if (button == "3") 2 else if (button == "r") 5 else 3)
            colors(theme, "l" in extra, "c" in extra)
            step("$name-$button-$card-$extra") { fresh(theme); screens("$name-$button-$card" + if (extra.isEmpty()) "" else "-$extra") }
        }
        corners("ControlShape", 3); corners("CardShape", 6); corners("BottomSheetShape", 6); corners("BarShape", 2)
        colors(theme, false, false)
    }

    @Test fun oled() = run(1, "oled")
    @Test fun day() = run(6, "day")

    @After
    fun reset() {
        val c = ui.activity.applicationContext
        kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) { LocalDb.open(c).snapshots().clearRows() }
        c.getSharedPreferences("appearance", 0).edit().clear().commit()
    }
}
