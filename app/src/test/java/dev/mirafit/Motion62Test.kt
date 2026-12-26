package dev.mirafit

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w320dp-h760dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Motion62Test {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    @After
    fun reset() {
        ui.activity.getSharedPreferences("appearance", 0).edit().clear().commit()
    }

    @Test
    fun chipsFitAndRemainSelectableWithLargerText() {
        var choice by mutableIntStateOf(0)
        var scale by mutableFloatStateOf(1f)
        var flat by mutableStateOf(false)
        ui.setContent {
            MiraTheme {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, scale)) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                        Chips(
                            listOf("Frequent", "Recent", "Recipes", "Favorites"),
                            choice,
                            flat = flat,
                        ) {
                            choice = it
                        }
                    }
                }
            }
        }
        fun verify() {
            val container = ui.onNodeWithTag("chip group").getUnclippedBoundsInRoot()
            for (label in listOf("Frequent", "Recent", "Recipes", "Favorites")) {
                val node = ui.onNodeWithText(label).assertIsDisplayed()
                val bounds = node.getUnclippedBoundsInRoot()
                Assert.assertTrue(
                    "$label is clipped: $bounds within $container",
                    bounds.left >= container.left - 1.dp &&
                        bounds.right <= container.right + 1.dp &&
                        bounds.top >= container.top - 1.dp &&
                        bounds.bottom <= container.bottom + 1.dp,
                )
            }
            ui.onNodeWithText("Favorites").performClick().assertIsSelected()
            ui.onNodeWithText("Recent").performClick().assertIsSelected()
        }
        verify()
        capture("320dp-chips")
        ui.runOnIdle { scale = 1.4f }
        verify()
        capture("320dp-large-text-chips")
        ui.runOnIdle { flat = true }
        verify()
        capture("320dp-large-text-browse-tabs")
        ui.runOnIdle { scale = 1f }
        verify()
        capture("320dp-browse-tabs")
        Assert.assertEquals(1, choice)
    }

    private fun capture(name: String) {
        val image =
            ui.runOnIdle {
                val v = ui.activity.window.decorView
                android.graphics.Bitmap.createBitmap(
                        v.width,
                        v.height,
                        android.graphics.Bitmap.Config.ARGB_8888,
                    )
                    .also { v.draw(android.graphics.Canvas(it)) }
            }
        java.io.File("build/previews/$name.png").let {
            it.parentFile!!.mkdirs()
            it.outputStream().use { stream ->
                image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, stream)
            }
        }
    }

    @Test
    fun motionPreferencePersistsAndActionsRemainImmediate() {
        var screen by mutableIntStateOf(0)
        var taps by mutableIntStateOf(0)
        ui.setContent {
            MiraTheme {
                Column(Modifier.enterMotion(screen)) {
                    MotionSettings()
                    Text("Screen " + screen)
                    Action("Open next") {
                        taps += 1
                        screen += 1
                    }
                }
            }
        }
        for ((index, label) in listOf("Subtle", "Reduced", "Off").withIndex()) {
            ui.onNodeWithText(label).performClick().assertIsSelected()
            Assert.assertEquals(
                index,
                ui.activity.getSharedPreferences("appearance", 0).getInt("motion", -1),
            )
            ui.onNodeWithText("Open next").performClick()
            ui.onNodeWithText("Screen " + (index + 1)).assertExists()
            ui.onNodeWithText("Screen " + index).assertDoesNotExist()
        }
        Assert.assertEquals(3, taps)
        Assert.assertEquals(NORMAL, Motion.SUBTLE.enterMillis)
        Assert.assertEquals(QUICK, Motion.REDUCED.enterMillis)
        Assert.assertEquals(0, Motion.OFF.enterMillis)
        ui.activity.getSharedPreferences("appearance", 0).edit().putInt("motion", 2).commit()
        // Preference was exercised through actual UI and verified on disk for relaunch.
    }

    @Test
    fun longPortionKeepsNameAndActionsInsideCard() {
        val food = seed().catalogUpdate().foods.first { it.key == "apple" }
        ui.setContent {
            MiraTheme {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    Panel { FoodSearchRow(food, Portion(food.key, 2.0, "large apple"), {}, {}) }
                }
            }
        }
        ui.onNodeWithText("Apple.").assertIsDisplayed()
        val amount = ui.onNodeWithContentDescription("Change " + food.name).assertIsDisplayed()
        val add = ui.onNodeWithContentDescription("Add " + food.name).assertIsDisplayed()
        Assert.assertTrue(amount.getUnclippedBoundsInRoot().right <= 320.dp)
        Assert.assertTrue(add.getUnclippedBoundsInRoot().right <= 320.dp)
    }
}
