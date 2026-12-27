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

/** TESTING ONLY: pictures of the screens that protect the diary, with made-up data. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SafetyProbe {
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

    private fun choose(a: ActivityScenario<MainActivity>, bytes: ByteArray) {
        shadowOf(c.contentResolver).registerInputStreamSupplier(uri) { ByteArrayInputStream(bytes) }
        ui.waitForIdle()
        a.onActivity { val asked = checkNotNull(shadowOf(it).nextStartedActivityForResult); shadowOf(it).receiveResult(asked.intent, Activity.RESULT_OK, Intent().setData(uri)) }
    }

    private fun tour(p: String, light: Boolean) {
        val look = c.getSharedPreferences("appearance", 0)
        look.edit().clear().apply { if (light) putInt("theme", 0).putInt("dayPalette", 6) }.commit()
        val broken = JsonParser.parseString(encode(d)).asJsonObject.apply {
            getAsJsonArray("log").get(1).asJsonObject.getAsJsonObject("n").addProperty("kcal", 321.0)
            getAsJsonArray("log").get(3).asJsonObject.addProperty("date", "2026-13-45")
        }.toString()
        keepSecondCopy(c, encode(d))
        save("{broken")
        ActivityScenario.launch(MainActivity::class.java).use {
            waitFor("entries, up to"); it.snap("$p-recovery")
            ui.onNodeWithText("Second copy", substring = true).performClick(); waitFor("Restore this diary?"); it.snap("$p-recovery-asks")
            tap("Restore diary"); waitFor("Breakfast"); ui.waitForIdle()
        }
        keepReplaced(c, encode(d.copy(goal = 1900.0)))
        save(broken)
        c.getSharedPreferences("AutoBackup", 0).edit().putString("dest", "content://com.android.externalstorage.documents/tree/primary%3AMiraFit")
            .putString("last", "$today 08:10").putString("status", "Verified").commit()
        ActivityScenario.launch(MainActivity::class.java).use {
            waitFor("Part of your diary"); it.snap("$p-repaired"); tap("OK"); waitFor("only on this phone"); it.snap("$p-diary")
            tap("Settings"); ui.reveal(ui.onNodeWithText("Backup")); it.snap("$p-settings"); tap("Backup"); it.snap("$p-backup")
            ui.reveal(ui.onNodeWithText("Export all data")); it.snap("$p-backup-end")
            tap(COPIES); waitFor("Before a repair"); ui.waitForIdle(); Thread.sleep(500); it.snap("$p-copies")
            ui.onNodeWithText("Before a repair", substring = true).performClick(); waitFor("Replace diary?"); it.snap("$p-copy-asks"); tap("Cancel")
            tap("Save a backup file"); waitFor("Same passphrase again")
            ui.onNode(hasSetTextAction() and hasText("Passphrase")).performTextInput("sample-key-1"); ui.onNode(hasSetTextAction() and hasText("Same passphrase again")).performTextInput("sample-kye-1")
            it.snap("$p-passphrase")
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            waitFor("Breakfast"); tap("Settings"); tap("Backup"); tap("Restore from a backup")
            choose(it, encryptedRecoveryCopy(encode(d).dropLast(1) + ""","mood":"good"}""", "sample-key-1"))
            waitFor("Enter the passphrase"); ui.onNode(hasSetTextAction() and hasText("Passphrase")).performTextInput("sample-key-1"); tap("Open the file")
            waitFor("newer MiraFit"); it.snap("$p-newer")
        }
    }

    @Test fun dark() = tour("safe-dark", false)
    @Test fun light() = tour("safe-light", true)
    @Test fun large() { RuntimeEnvironment.setFontScale(1.5f); try { tour("safe-large", false) } finally { RuntimeEnvironment.setFontScale(1f) } }
}
