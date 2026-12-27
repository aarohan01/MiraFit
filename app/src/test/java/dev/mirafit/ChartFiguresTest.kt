package dev.mirafit

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The three numbers of Calories burned stay on one line on every day, and the graph below them stays in place. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ChartFiguresTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private val end = LocalDate.parse("2026-12-27")

    /** The newest day has no active calories, and the widest numbers have four digits. */
    private val totals = listOf(2888.0, 1931.0, 2466.0, 2050.0)
    private val actives = listOf(1088.0, 134.0, 450.0)

    private fun days(values: List<Double>) = values.mapIndexed { i, v -> ChartValue(end.minusDays(3L - i), v) }

    @Composable
    private fun Chart(line: List<Double>) =
        ReportChart(
            "Calories burned",
            end.minusDays(3),
            end,
            listOf(
                ChartTrack("Total", days(totals), Color.Blue, bars = true, average = ChartAverage(2333.0, days(line))),
                ChartTrack("Active", days(actives), Color.Red, bars = true),
            ),
            ::kcalText,
            "",
            overlayBars = true,
            switches = ChartSwitches(),
        )

    /** Shows the chart in a card of [width] dp. */
    private fun show(width: Int, scale: Float, moving: Boolean) {
        val line = if (moving) listOf(2251.0, 2255.0, 2688.0, 2111.0) else emptyList()
        ui.activity.runOnUiThread {
            ui.activity.setContent {
                key(width, scale, moving) {
                    MiraTheme {
                        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
                            // The outer box fills the screen, so the inner one can be narrower.
                            Box { Box(Modifier.width(width.dp)) { Chart(line) } }
                        }
                    }
                }
            }
        }
        ui.waitForIdle()
    }

    private fun top(node: SemanticsNodeInteraction) = node.fetchSemanticsNode().boundsInRoot.top

    /** Some widths leave no room for the unit, so only the number counts. */
    private fun number(text: String) =
        ui.onNode(hasText(text) or hasText("$text kcal"))

    @Test
    fun threeNumbersShareOneLineOnEveryDay() {
        val phones = listOf(379 to 1.06f, 352 to 1f, 328 to 1f, 328 to 1.3f, 379 to 1.3f)
        for (moving in listOf(true, false)) for ((width, scale) in phones) {
            show(width, scale, moving)
            val places = mutableSetOf<Float>()
            for (i in totals.indices.reversed()) {
                val average = if (moving) listOf("2,251", "2,255", "2,688", "2,111")[i] else "2,333"
                val active = actives.getOrNull(i)?.let { whole(it) } ?: "—"
                val tops = listOf(whole(totals[i]), active, average).map { top(number(it)) }
                assertEquals("$width dp, text $scale, day $i", 1, tops.toSet().size)
                places += tops.first()
                places += -top(ui.onNode(hasContentDescription("Calories burned graph", substring = true)))
                if (i > 0) ui.onNodeWithContentDescription("Previous reading").performClick()
                ui.waitForIdle()
            }
            assertEquals("Nothing moves at $width dp, text $scale", 2, places.size)
        }
    }
}
