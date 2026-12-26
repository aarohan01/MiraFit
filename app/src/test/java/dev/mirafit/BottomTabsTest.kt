package dev.mirafit

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h260dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BottomTabsTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val tabs = mapOf(0 to "Diary", 1 to "Kitchen", 2 to "Reports", 4 to "Settings")

    @Test
    fun selectionAndActionFollowTheCurrentTab() {
        var selected by mutableIntStateOf(0)
        val actions = mutableListOf<Int>()
        ui.setContent {
            MiraTheme { BottomTabs(selected, { selected = it }, { actions.add(selected) }) }
        }
        for ((id, label) in tabs) {
            ui.onNodeWithText(label).performClick().assertIsSelected()
            ui.onAllNodes(isSelected()).assertCountEquals(1)
            ui.onNodeWithContentDescription(if (id == 1) "Add to Kitchen" else "Add food")
                .performClick()
            ui.runOnIdle { Assert.assertEquals(id, actions.last()) }
        }
        ui.runOnIdle { selected = 3 }
        ui.onAllNodes(isSelected()).assertCountEquals(0)
        ui.onNodeWithText("Diary").performClick().assertIsSelected()
    }

    @Test
    fun onlyTheActiveTabHasAnAccentIconAndShortUnderline() {
        var palette by mutableIntStateOf(6)
        var active by mutableIntStateOf(0)
        ui.setContent {
            MaterialTheme(colorScheme = palettes[palette].colors(LocalContext.current)) {
                Box(Modifier.padding(horizontal = 14.dp)) {
                    BottomTabs(active, { active = it }, {})
                }
            }
        }
        for ((i, p) in palettes.withIndex()) {
            ui.runOnIdle { palette = i }
            val ink = p.colors(ui.activity).primary.toArgb()
            for ((id, label) in tabs) {
                ui.onNodeWithText(label).performClick().assertIsSelected()
                ui.waitForIdle()
                val image =
                    ui.runOnIdle {
                        val view = ui.activity.window.decorView
                        Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also {
                            view.draw(Canvas(it))
                        }
                    }
                for ((index, title) in tabs) {
                    val bounds = ui.onNodeWithText(title).fetchSemanticsNode().boundsInRoot
                    val cx = bounds.center.x.toInt()
                    val bottom = bounds.bottom.toInt()
                    val marker = (-30..30).count { image.getPixel(cx + it, bottom - 3) == ink }
                    val iconPixels =
                        (bounds.top.toInt() + 8 until bounds.top.toInt() + 50).sumOf { y ->
                            (-21..20).count { dx -> image.getPixel(cx + dx, y) == ink }
                        }
                    val detail =
                        p.name +
                            " / " +
                            label +
                            " / " +
                            title +
                            " marker=" +
                            marker +
                            " pixels=" +
                            iconPixels
                    if (index == id) {
                        Assert.assertTrue(detail, marker in 31..34)
                        Assert.assertTrue(detail, iconPixels > 200)
                    } else {
                        Assert.assertEquals(detail, 0, marker + iconPixels)
                    }
                }
                if (p.name == "Daylight") {
                    val out = java.io.File("build/nav-check/$label.png")
                    out.parentFile!!.mkdirs()
                    out.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
                }
                image.recycle()
            }
        }
    }
}
