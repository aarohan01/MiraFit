package dev.mirafit

// TESTING ONLY. Pictures of the app with other corners. Never merge.

import androidx.compose.ui.semantics.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import java.io.File
import java.time.LocalDate
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CornersProbe {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val app = RuntimeEnvironment.getApplication()
    private val today: LocalDate = LocalDate.now()

    private fun sample(): Diary {
        var d = seed().catalogUpdate()
        for (ago in 0L until 8) {
            val day = today.minusDays(ago).toString()
            fun add(cat: Int, food: String, amount: Double, unit: String) { d = d.put(day, cat, Portion(food, amount, unit)) }
            add(0, "cup", 1.0, "cup"); add(0, "bowl", 1.0, "serving"); add(2, "gravy", 1.0, "serving"); add(2, "rice", 150.0 + 9 * ago, "g")
        }
        val health = (0L until 30).associate { ago ->
            today.minusDays(ago).toString() to Reading(kg = 78.0 + ago * .03, steps = 5200.0 + 610 * (ago * 7 % 11), active = 260.0 + 34 * (ago * 7 % 11),
                burn = 2050.0 + 41 * (ago * 7 % 11), source = "Health Connect", weightSource = "VeSync", sleepMinutes = 370.0, sleepSource = "Zepp",
                stepsSource = "Zepp", activeSource = "Zepp", burnSource = "Zepp")
        }
        return d.copy(health = health).validate()
    }

    private fun shown(s: String) = ui.onAllNodesWithText(s).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(s: String) = ui.waitUntil(20000) { shown(s) }
    private fun tap(s: String) { ui.onAllNodesWithText(s).onFirst().let { runCatching { ui.reveal(it) }; it.performClick() }; ui.waitForIdle() }
    private fun icon(s: String) { ui.onAllNodesWithContentDescription(s).onFirst().performClick(); ui.waitForIdle() }
    private fun tab(s: String) { ui.onNode(hasText(s) and hasClickAction() and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).performClick(); ui.waitForIdle() }
    private fun back() { ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }; ui.waitForIdle() }
    private fun slide(name: String, to: Int) { ui.reveal(ui.onNodeWithContentDescription("Corners of $name")).performSemanticsAction(SemanticsActions.SetProgress) { it(to.toFloat()) }; ui.waitForIdle() }

    @Suppress("UNCHECKED_CAST")
    private fun snap(name: String) {
        ui.waitForIdle()
        val image = ui.runOnIdle {
            val type = Class.forName("android.view.WindowManagerGlobal")
            val views = type.getDeclaredField("mViews").apply { isAccessible = true }.get(type.getMethod("getInstance").invoke(null)) as List<android.view.View>
            val v = ui.activity.window.decorView
            android.graphics.Bitmap.createBitmap(v.width, v.height, android.graphics.Bitmap.Config.ARGB_8888).also { bitmap ->
                val canvas = android.graphics.Canvas(bitmap)
                v.draw(canvas)
                views.filter { it !== v && it.isShown && it.width > 0 }.forEach { w ->
                    canvas.drawColor(0x66000000); canvas.save()
                    canvas.translate((v.width - w.width) / 2f, (v.height - w.height) / 2f); w.draw(canvas); canvas.restore()
                }
            }
        }
        File("build/previews/corners-$name.png").apply { parentFile!!.mkdirs() }.outputStream().use { image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun step(name: String, body: () -> Unit) = runCatching(body).onFailure { println("PROBE| FAILED $name: ${it.message?.take(300)}"); runCatching { snap("failed-$name") } }

    private fun tour(theme: Int, name: String) {
        waitFor("Breakfast")
        app.getSharedPreferences("appearance", 0).edit().putInt("theme", if (palettes[theme].light) 0 else 1)
            .putInt(if (palettes[theme].light) "dayPalette" else "nightPalette", theme).commit()
        kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) { LocalDb.open(app).snapshots().save(Snapshot(json = encode(sample()))) }
        ui.activityRule.scenario.recreate(); waitFor("Breakfast")
        for ((b, k) in listOf(3 to 6, 8 to 10, 12 to 12, 1 to 1)) {
            val p = "$name-$b-$k"
            step("$p-appearance") { tab("Settings"); tap("Appearance"); slide("buttons", b); slide("cards", k); snap("$p-appearance"); back() }
            step("$p-diary") { tab("Diary"); snap("$p-diary"); ui.reveal(ui.onNodeWithText("Lunch")); snap("$p-meals") }
            if (b == 12 || b == 1) {
                step("$p-sheet") { tab("Kitchen"); icon("Add to Kitchen"); snap("$p-sheet"); tap("New ingredient"); snap("$p-ingredient"); back() }
                step("$p-reports") { if (!shown("Settings")) back(); tab("Reports"); tap("Week"); snap("$p-reports") }
                step("$p-goals") { tab("Settings"); snap("$p-settings"); tap("Goals"); snap("$p-goals"); back() }
            }
        }
    }

    @Test fun oled() = tour(1, "oled")
    @Test fun day() = tour(6, "day")

    @After fun reset() {
        chooseCorners(app, Corners())
        app.getSharedPreferences("appearance", 0).edit().clear().commit()
        kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) { LocalDb.open(app).snapshots().clearRows() }
    }
}
