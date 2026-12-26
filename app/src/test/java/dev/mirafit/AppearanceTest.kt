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
        settings("Mira requests")
        ui.onNodeWithText("Paste a request").performClick()
        ui.onNodeWithText("Request")
            .performScrollTo()
            .performTextInput(com.google.gson.Gson().toJson(request))
        ui.onNodeWithText("Add to my diary").performScrollTo().performClick()
        ui.waitUntil(20000) { ui.onAllNodesWithText("Undo").fetchSemanticsNodes().isNotEmpty() }
        goBack()
        ui.onNodeWithText("Diary").performClick()
        snap("diary")
        ui.onNodeWithText("Kitchen").performClick()
        snap("kitchen")
        ui.onNodeWithText("Chicken gravy • example").performScrollTo().performClick()
        ui.onNodeWithText("Tikka • example").performScrollTo().performClick()
        snap("portion")
        ui.onNodeWithContentDescription("Back").performClick()
        settings("Appearance")
        snap("themes")
        // Every theme is in sight at once, whatever is in use.
        for (side in preferences) {
            ui.onNodeWithText(side).performClick().assertIsSelected()
            for (p in palettes) ui.onNodeWithText(p.name).assertIsDisplayed()
        }
        ui.onNodeWithText("Dark").performClick()
        for (p in palettes) {
            // A theme of the other side brings that side along, and only the one in use has a check.
            ui.onNodeWithText(p.name).performClick()
            for (other in palettes) ui.onNodeWithText(other.name).assert(if (other === p) isSelected() else isNotSelected())
            ui.onNodeWithText(if (p.light) "Light" else "Dark").assertIsSelected()
            if (p.light || p.name == palettes[2].name) {
                goBack()
                ui.onNodeWithText(p.name).assertExists()
                ui.onNodeWithText("Diary").performClick()
                snap(p.name)
                settings("Appearance")
            }
        }
        val saved = ui.activity.getSharedPreferences("appearance", 0)
        Assert.assertEquals(0, saved.getInt("theme", -1))
        ui.onNodeWithText("Follow phone").performScrollTo().performClick().assertIsSelected()
        ui.onNodeWithText(palettes[lightThemes.last()].name).assertIsSelected()
        ui.onNodeWithText(palettes[darkThemes.last()].name).performScrollTo().assertIsSelected()
        // Picking one of them keeps following the phone.
        ui.onNodeWithText(palettes[3].name).performScrollTo().performClick().assertIsSelected()
        ui.onNodeWithText(palettes[8].name).performScrollTo().performClick().assertIsSelected()
        ui.onNodeWithText("Follow phone").performScrollTo().assertIsSelected()
        Assert.assertEquals(
            listOf(2, 8, 3),
            listOf("theme", "dayPalette", "nightPalette").map { saved.getInt(it, -1) },
        )
        snap("follow-phone")
        goBack()
        ui.onNodeWithText(", follows the phone", substring = true).assertExists()
        settings("Appearance")
        ui.onNodeWithText("Light").performScrollTo().performClick()
        goBack()
        ui.onNodeWithText("Diary").performClick()
        snap("light")
    }

    private fun settings(page: String) {
        ui.onNode(hasText("Settings") and hasClickAction()).performClick()
        ui.onNodeWithText(page).performScrollTo().performClick()
    }

    private fun goBack() = ui.onNodeWithContentDescription("Back").performClick()
}
