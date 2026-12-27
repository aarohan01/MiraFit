package dev.mirafit

import android.net.Uri
import android.app.Activity
import android.content.Intent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import com.google.gson.JsonParser
import java.io.ByteArrayInputStream
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** TESTING ONLY: pictures of the Privacy page and the lines that changed, with made-up data. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PrivacyProbe {
    @get:Rule val ui = createEmptyComposeRule()
    private val c get() = RuntimeEnvironment.getApplication()
    private val today = LocalDate.now()
    private val uri = Uri.parse("content://files/chosen")
    private val d = listOf("egg", "rice", "gravy", "thigh", "apple").foldIndexed(seed()) { i, d, f -> d.put(today.minusDays(i / 2L).toString(), i, d.food(f).standard(), "e$i") }

    private fun save(json: String) = runBlocking(Dispatchers.IO) { LocalDb.open(c).snapshots().save(Snapshot(json = json)) }
    private fun shown(s: String) = ui.onAllNodesWithText(s, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(s: String) = ui.waitUntil(20000) { shown(s) }
    private fun tap(s: String) { ui.onAllNodesWithText(s).onFirst().let { runCatching { ui.reveal(it) }; it.performClick() }; ui.waitForIdle() }

    @Suppress("UNCHECKED_CAST")
    private fun ActivityScenario<MainActivity>.snap(name: String) {
        ui.waitForIdle()
        onActivity { a ->
            val type = Class.forName("android.view.WindowManagerGlobal")
            val views = type.getDeclaredField("mViews").apply { isAccessible = true }.get(type.getMethod("getInstance").invoke(null)) as List<android.view.View>
            val v = a.window.decorView
            val image = android.graphics.Bitmap.createBitmap(v.width, v.height, android.graphics.Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(image)
            v.draw(canvas)
            views.filter { it !== v && it.isShown && it.width > 0 }.forEach { w ->
                canvas.drawColor(0x66000000); canvas.save()
                canvas.translate((v.width - w.width) / 2f, (v.height - w.height) / 2f); w.draw(canvas); canvas.restore()
            }
            File("build/previews/$name.png").apply { parentFile!!.mkdirs() }.outputStream().use { image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private fun tour(p: String, light: Boolean) {
        val look = c.getSharedPreferences("appearance", 0)
        look.edit().clear().apply { if (light) putInt("theme", 0).putInt("dayPalette", 6) }.commit()
        save(encode(d))
        ActivityScenario.launch(MainActivity::class.java).use {
            waitFor("Breakfast"); tap("Settings"); ui.reveal(ui.onNodeWithText("Version")); it.snap("$p-settings")
            tap("Privacy"); waitFor("Taking it back"); it.snap("$p-privacy-1")
            ui.reveal(ui.onNodeWithText("Files that anyone can read")); it.snap("$p-privacy-2")
            ui.onNodeWithText(privacy.last().second).performScrollTo(); it.snap("$p-privacy-3")
            ui.onNodeWithContentDescription("Back").performClick(); tap("Backup")
            ui.onNodeWithText("The two exports", substring = true).performScrollTo(); it.snap("$p-backup-end")
        }
        ActivityScenario.launch(Privacy::class.java).use {
            ui.waitForIdle()
            it.onActivity { a ->
                val v = a.window.decorView
                val image = android.graphics.Bitmap.createBitmap(v.width, v.height, android.graphics.Bitmap.Config.ARGB_8888)
                v.draw(android.graphics.Canvas(image))
                File("build/previews/$p-from-android.png").outputStream().use { o -> image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, o) }
            }
        }
    }

    @Test fun export() {
        val old = decode(javaClass.getResourceAsStream("/diary0617.json")!!.bufferedReader().readText())
        println("EXPORT " + java.util.Base64.getEncoder().encodeToString(encode(old.forExport(LocalDate.of(2026, 12, 25))).toByteArray()))
    }

    @Test fun dark() = tour("dark", false)
    @Test fun light() = tour("light", true)
    @Test fun large() { RuntimeEnvironment.setFontScale(1.5f); try { tour("large", false) } finally { RuntimeEnvironment.setFontScale(1f) } }
}
