package dev.mirafit

// TESTING ONLY.

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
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
class SliderProbe {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private fun say(s: String) = println("SLIDER| $s")

    private fun tries(name: String, node: () -> SemanticsNodeInteraction, value: () -> Any) {
        val b = node().fetchSemanticsNode().boundsInRoot
        say("$name bounds $b start ${value()}")
        fun after(what: String) { ui.waitForIdle(); say("$name $what -> ${value()}") }
        node().performTouchInput { click(Offset(1f, centerY)) }; after("click 1px")
        node().performTouchInput { click(Offset(40f, centerY)) }; after("click 40px")
        node().performTouchInput { click(center) }; after("click center")
        node().performTouchInput { click(Offset(right - 30f, centerY)) }; after("click right-30")
        node().performTouchInput { down(Offset(width * .25f, centerY)) }; after("down quarter")
        node().performTouchInput { up() }; after("up quarter")
        node().performTouchInput { swipe(Offset(right - 20f, centerY), Offset(20f, centerY)) }; after("swipe to left")
        node().performTouchInput { swipe(Offset(20f, centerY), Offset(right - 20f, centerY)) }; after("swipe to right")
        node().performSemanticsAction(SemanticsActions.SetProgress) { it(8f) }; after("set 8")
        node().performTouchInput { click(Offset(1f, centerY)) }; after("click 1px again")
        node().performTouchInput { click(center) }; after("click center again")
    }

    @Test
    fun ours() {
        ui.setContent { MiraTheme { Column(Modifier.padding(30.dp())) { CornerSettings() } } }
        tries("ours", { ui.onNodeWithContentDescription("Corners of buttons") }) { corners }
    }

    @Test
    fun plain() {
        var x by mutableFloatStateOf(3f)
        ui.setContent { Column(Modifier.padding(30.dp())) { Slider(x, { x = it }, Modifier.testTag("s"), valueRange = 1f..12f, steps = 10) } }
        tries("plain", { ui.onNodeWithTag("s") }) { x }
    }

    private fun Int.dp() = androidx.compose.ui.unit.Dp(toFloat())
}
