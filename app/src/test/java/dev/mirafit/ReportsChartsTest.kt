package dev.mirafit

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h2400dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReportsChartsTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    private fun sample(end: LocalDate): Diary {
        var d = seed()
        val health = mutableMapOf<String, Reading>()
        for (i in 0L..40L) {
            val day = end.minusDays(i)
            val k = day.toString()
            if (i % 9L == 4L) continue
            d = d.put(k, 0, Portion("egg", 2.0 + i % 3, "egg"))
            d = d.put(k, 2, Portion("rice", 250.0 + 15 * (i % 5), "g"))
            d = d.put(k, 4, Portion("egg", 3.0, "egg"))
            if (i % 4L != 0L) d = d.copy(complete = d.complete + k)
            health[k] =
                Reading(
                    if (i % 2L == 0L) 82.0 - i * 0.03 + (i % 3) * 0.2 else null,
                    5000.0 + (i * 397) % 6000,
                    250.0 + (i * 37) % 300,
                    2050.0 + (i * 53) % 400,
                    "Manual",
                )
        }
        return d.copy(health = health).validate()
    }

    private fun snap(name: String) {
        ui.waitForIdle()
        val image =
            ui.runOnIdle {
                val view = ui.activity.window.decorView
                Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also {
                    view.draw(Canvas(it))
                }
            }
        val f = java.io.File("build/previews/$name.png")
        f.parentFile!!.mkdirs()
        f.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun weekAndMonthCharts() {
        val end = LocalDate.of(2026, 12, 20)
        val d = sample(end)
        ui.setContent {
            MiraTheme {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Reports(d, end)
                }
            }
        }
        ui.onNodeWithText("Dec 14 – 20, 2026").assertExists()
        for (title in listOf("Calories", "Protein", "Eaten vs burned", "Weight", "Steps", "By meal"))
            assertTrue(title, ui.onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty())
        ui.onNodeWithContentDescription("Daily calories for Dec 14 – 20, 2026").assertExists()
        ui.onNodeWithText("This week").assertExists()
        snap("reports-week")
        ui.onNodeWithText("Month").performClick()
        ui.onNodeWithText("December 2026").assertExists()
        ui.onNodeWithText("Show all", substring = true).assertExists()
        snap("reports-month")
        ui.onNodeWithText("Custom").performClick()
        ui.onNodeWithText("From Nov 21, 2026").assertExists()
        ui.onNodeWithText("To Dec 20, 2026").assertExists()
        snap("reports-custom")
    }

    @Test
    fun labelsAndHelpers() {
        val a = LocalDate.of(2026, 12, 14)
        assertEquals("Dec 14 – 20, 2026", rangeLabel(a, a.plusDays(6)))
        assertEquals("Dec 28, 2026 – Jan 3, 2027", rangeLabel(a.plusDays(14), a.plusDays(20)))
        assertEquals("Mon, Dec 14, 2026", rangeLabel(a, a))
        assertEquals("December 2026", rangeLabel(a.withDayOfMonth(1), a.withDayOfMonth(31), 2))
        assertEquals("Nov 30 – Dec 6, 2026", rangeLabel(a.minusDays(14), a.minusDays(8)))
        val points = (0L until 120L).map { ChartPoint(a.plusDays(it), if (it % 2L == 0L) 10.0 else null) }
        val weeks = points.weekly()
        assertEquals(18, weeks.size)
        assertEquals(10.0, weeks.first().value!!, 0.0)
        assertEquals(7, points.take(7).weekly().size)
        val readings = mapOf(a to 80.0, a.plusDays(2) to 82.0)
        assertEquals(81.0, trailingAverage(readings, a.plusDays(3))!!, 1e-9)
        assertNull(trailingAverage(readings, a.plusDays(20)))
    }
}
