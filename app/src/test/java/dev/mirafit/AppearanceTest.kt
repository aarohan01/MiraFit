package dev.mirafit

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppearanceTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @After
    fun clearSimulatedDiary() {
        val c = ui.activity.applicationContext
        kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
            LocalDb.open(c).snapshots().clearRows()
        }
    }

    private fun snap(name: String) {
        ui.waitForIdle()
        val b =
            ui.runOnIdle {
                val view = ui.activity.window.decorView
                val image =
                    android.graphics.Bitmap.createBitmap(
                        view.width,
                        view.height,
                        android.graphics.Bitmap.Config.ARGB_8888,
                    )
                view.draw(android.graphics.Canvas(image))
                image
            }
        val f = java.io.File("build/previews/$name.png")
        f.parentFile!!.mkdirs()
        f.outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        Assert.assertTrue(b.width > 0 && b.height > 0)
    }

    @Test
    fun review() {
        ui.waitUntil(20000) {
            ui.onAllNodesWithText("Breakfast").fetchSemanticsNodes().isNotEmpty()
        }
        val date = java.time.LocalDate.now().toString()
        val request =
            Request(
                "screen-sample",
                "log",
                date,
                "Lunch",
                parts =
                    listOf(
                        Portion("rice", 385.0, "g"),
                        Portion("gravy", 2.0, "serving"),
                        Portion("egg", 2.0, "egg"),
                    ),
            )
        ui.onNodeWithText("Settings").performClick()
        ui.onNodeWithText("Request JSON")
            .performScrollTo()
            .performTextInput(com.google.gson.Gson().toJson(request))
        ui.onNodeWithText("Apply request").performScrollTo().performClick()
        ui.waitUntil(20000) { ui.onAllNodesWithText("Undo").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("Diary").performClick()
        snap("diary")
        ui.onNodeWithText("Kitchen").performClick()
        snap("kitchen")
        ui.onNodeWithText("Chicken gravy • example").performScrollTo().performClick()
        ui.onNodeWithText("Tikka • example").performScrollTo().performClick()
        snap("portion")
        ui.onNodeWithContentDescription("Back").performClick()
        ui.onNodeWithText("Settings").performClick()
        snap("themes")
        for ((j, p) in palettes.withIndex()) {
            ui.onNodeWithText(p.name).performScrollTo().performClick()
            ui.onNodeWithText(p.name).assertIsSelected()
            if (j == 2 || j >= 6) {
                ui.onNodeWithText("Diary").performClick()
                snap(p.name)
                ui.onNodeWithText("Settings").performClick()
            }
        }
        for ((i, n) in preferences.withIndex()) {
            ui.onNodeWithText(n).performScrollTo().performClick()
            ui.onNodeWithText(n).assertIsSelected()
            if (i == 0) {
                ui.onNodeWithText("Diary").performClick()
                snap("light")
                ui.onNodeWithText("Settings").performClick()
            }
            Assert.assertEquals(
                i,
                ui.activity.getSharedPreferences("appearance", 0).getInt("theme", -1),
            )
        }
    }
}
