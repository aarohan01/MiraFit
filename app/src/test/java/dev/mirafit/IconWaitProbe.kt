package dev.mirafit

import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class IconWaitProbe {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val app = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val folder
        get() = File(app.filesDir, "food-photos")

    @After
    fun reset() {
        draftPrefs(app).edit().clear().commit()
        folder.deleteRecursively()
        runBlocking(Dispatchers.IO) { LocalDb.open(app).snapshots().clearRows() }
    }

    private fun shown(s: String) = ui.onAllNodesWithText(s, substring = true).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(s: String) = ui.waitUntil(20000) { shown(s) }

    private fun tap(s: String) = ui.reveal(ui.onNodeWithText(s)).performClick()

    /** What is stored now. A new diary is stored with its first change. */
    private fun saved(): Diary =
        runBlocking(Dispatchers.IO) { LocalDb.open(app).snapshots().get() }?.let { decode(it.json) } ?: seed()

    private fun newRecipe() {
        ui.onNode(hasText("Kitchen") and hasClickAction()).performClick()
        ui.onNodeWithContentDescription("Add to Kitchen").performClick()
        ui.onNodeWithText("New recipe").performClick()
    }

    /** A wide picture, red on the left and right and green in the middle. */
    private fun picture(): Uri {
        val image = Bitmap.createBitmap(1200, 600, Bitmap.Config.ARGB_8888)
        android.graphics.Canvas(image).apply {
            drawColor(Color.RED)
            drawRect(300f, 0f, 900f, 600f, android.graphics.Paint().apply { color = Color.GREEN })
        }
        val file = File(app.cacheDir, "sample.png")
        file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return Uri.fromFile(file)
    }


    private fun flow(idle: Boolean) {
        waitFor("Breakfast")
        ui.onNode(hasText("Kitchen") and hasClickAction()).performClick()
        ui.onNodeWithText("Foods").performClick()
        tap("Whole Wheat Atta.")
        ui.onNodeWithContentDescription("Change icon").performClick()
        waitFor("Choose an icon")
        ui.onNodeWithContentDescription("Leaf").performClick()
        val from = System.currentTimeMillis()
        val done = runCatching {
            ui.waitUntil(6000) { if (idle) ui.waitForIdle(); saved().food("atta").icon == "leaf" }
        }.isSuccess
        val took = System.currentTimeMillis() - from
        val later = if (done) "" else {
            val again = System.currentTimeMillis()
            val ok = runCatching { ui.waitUntil(6000) { ui.waitForIdle(); saved().food("atta").icon == "leaf" } }.isSuccess
            " then with the main loop running: $ok after ${System.currentTimeMillis() - again} ms"
        }
        println("PROBE idle=$idle saved=$done after $took ms$later")
    }

    @Test fun plain0() = flow(false)
    @Test fun idle0() = flow(true)
    @Test fun plain1() = flow(false)
    @Test fun idle1() = flow(true)
    @Test fun plain2() = flow(false)
    @Test fun idle2() = flow(true)
    @Test fun plain3() = flow(false)
    @Test fun idle3() = flow(true)
    @Test fun plain4() = flow(false)
    @Test fun idle4() = flow(true)
    @Test fun plain5() = flow(false)
    @Test fun idle5() = flow(true)
    @Test fun plain6() = flow(false)
    @Test fun idle6() = flow(true)
    @Test fun plain7() = flow(false)
    @Test fun idle7() = flow(true)
    @Test fun plain8() = flow(false)
    @Test fun idle8() = flow(true)
    @Test fun plain9() = flow(false)
    @Test fun idle9() = flow(true)
    @Test fun plain10() = flow(false)
    @Test fun idle10() = flow(true)
    @Test fun plain11() = flow(false)
    @Test fun idle11() = flow(true)
    @Test fun plain12() = flow(false)
    @Test fun idle12() = flow(true)
    @Test fun plain13() = flow(false)
    @Test fun idle13() = flow(true)
    @Test fun plain14() = flow(false)
    @Test fun idle14() = flow(true)
    @Test fun plain15() = flow(false)
    @Test fun idle15() = flow(true)
    @Test fun plain16() = flow(false)
    @Test fun idle16() = flow(true)
    @Test fun plain17() = flow(false)
    @Test fun idle17() = flow(true)
    @Test fun plain18() = flow(false)
    @Test fun idle18() = flow(true)
    @Test fun plain19() = flow(false)
    @Test fun idle19() = flow(true)
}
