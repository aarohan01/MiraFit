package dev.mirafit

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h1400dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DiaryUpdatesTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val today = LocalDate.now()
    private val yesterday = today.minusDays(1)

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
    fun yesterdayPromptActivityAndUnknownNutrients() {
        ui.activity.getSharedPreferences("prompts", 0).edit().clear().commit()
        var d by
            mutableStateOf(
                seed()
                    .put(yesterday.toString(), 0, Portion("egg", 2.0, "egg"))
                    .put(today.toString(), 0, Portion("egg", 2.0, "egg"))
                    .quick(today, 2, "Sandwich", 420.0, 18.0)
                    .copy(
                        health =
                            mapOf(
                                today.toString() to
                                    Reading(null, 6400.0, 310.0, 1650.0, "Health Connect · 2026-12-20 14:32:05 · com.huami.watch.hmwatchmanager"),
                                today.minusDays(3).toString() to Reading(kg = 81.4),
                            )
                    )
            )
        ui.setContent {
            MiraTheme {
                Column(
                    Modifier.fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Daily(d, today, { d = it }, {}) { _, _ -> }
                }
            }
        }
        ui.onNodeWithText("Was yesterday complete?").assertExists()
        // Carbs, fat and fiber are unknown for the quick add only; egg values still count.
        ui.onAllNodesWithText("+ 1 unknown", substring = true).assertCountEquals(3)
        ui.onNodeWithText("Activity").assertExists()
        ui.onNodeWithText("6,400").assertExists()
        ui.onNodeWithText("1,650 kcal").assertExists()
        ui.onNodeWithText("81.4 kg").assertExists()
        ui.onNodeWithText("Health Connect · updated 14:32").assertExists()
        snap("diary-updates")
        ui.onNodeWithText("Mark complete").performClick()
        ui.runOnIdle { assertTrue(yesterday.toString() in d.complete) }
        ui.onNodeWithText("Was yesterday complete?").assertDoesNotExist()
    }

    @Test
    fun skippedPromptStaysHidden() {
        ui.activity.getSharedPreferences("prompts", 0).edit().clear().commit()
        val d = seed().put(yesterday.toString(), 0, Portion("egg", 1.0, "egg"))
        ui.setContent { MaterialTheme { Column { Daily(d, today, {}, {}) { _, _ -> } } } }
        ui.onNodeWithText("Not now").performClick()
        ui.onNodeWithText("Was yesterday complete?").assertDoesNotExist()
        Assert.assertEquals(
            yesterday.toString(),
            ui.activity.getSharedPreferences("prompts", 0).getString("skipped", ""),
        )
    }

    @Test
    fun rowsHaveNoTrashIconButKeepARemoveAction() {
        var d by mutableStateOf(seed().put(today.toString(), 0, Portion("egg", 1.0, "egg")))
        ui.setContent { MaterialTheme { Column { Daily(d, today, { d = it }, {}) { _, _ -> } } } }
        ui.onAllNodesWithContentDescription("Remove", substring = true).assertCountEquals(0)
        val row = ui.onNode(hasClickAction() and hasText("Egg", substring = true))
        val actions =
            row.fetchSemanticsNode()
                .config[androidx.compose.ui.semantics.SemanticsActions.CustomActions]
        ui.runOnIdle { actions.first { it.label == "Remove" }.action() }
        ui.runOnIdle { assertTrue(d.log.isEmpty()) }
    }

    @Test
    fun partialSums() {
        val a = Nutrition(100.0, 10.0, 5.0, 2.0, 1.0)
        val quick = Nutrition(200.0, 0.0, missing = 6)
        assertEquals(Partial(10.0, 0), listOf(a, quick).partial { it.knownProtein })
        assertEquals(Partial(5.0, 1), listOf(a, quick).partial { it.knownCarbs })
        assertEquals(Partial(null, 1), listOf(quick).partial { it.knownCarbs })
        assertEquals(Partial(0.0, 0), emptyList<Nutrition>().partial { it.fiber })
    }

    @Test
    fun readingsLabelsAndWeight() {
        assertEquals("Entered manually", Reading(steps = 1.0).sourceLabel())
        assertEquals(
            "Health Connect · updated 09:05 · includes earlier values",
            Reading(source = "Health Connect · 2026-12-20 09:05:44 · Zepp · includes earlier values")
                .sourceLabel(),
        )
        val d = seed().copy(health = mapOf("2026-12-10" to Reading(kg = 80.0)))
        assertEquals(LocalDate.parse("2026-12-10") to 80.0, d.latestWeight(LocalDate.parse("2026-12-20")))
        assertNull(d.latestWeight(LocalDate.parse("2026-12-30")))
        val c = ui.activity.applicationContext
        assertTrue(runBlocking { healthUpdates(c, emptyMap(), today) }.isEmpty())
    }
}
