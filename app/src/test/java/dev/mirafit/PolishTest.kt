package dev.mirafit

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import kotlin.math.max
import kotlin.math.min
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private fun ComponentActivity.snap(name: String) {
    val view = window.decorView
    val image =
        Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also {
            view.draw(Canvas(it))
        }
    val f = java.io.File("build/previews/$name.png")
    f.parentFile!!.mkdirs()
    f.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h2400dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PolishTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val today = LocalDate.now()
    private val yesterday = today.minusDays(1)

    private fun scrolling(content: @Composable () -> Unit) =
        ui.setContent {
            MiraTheme {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    content()
                }
            }
        }

    @Test
    fun yesterdayPromptAndUnknownNutrients() {
        ui.activity.getSharedPreferences("prompts", 0).edit().clear().commit()
        var d by
            mutableStateOf(
                seed()
                    .put(yesterday.toString(), 0, Portion("egg", 2.0, "egg"))
                    .put(today.toString(), 0, Portion("egg", 2.0, "egg"))
                    .quick(today, 2, "Sandwich", 420.0, 18.0)
            )
        scrolling { Daily(d, today, { d = it }, {}, {}) { _, _ -> } }
        ui.onNodeWithText("Was yesterday complete?").assertExists()
        // Carbs, fat and fiber are unknown for the quick add only; egg values still count.
        ui.onAllNodesWithText("+ 1 unknown", substring = true).assertCountEquals(3)
        ui.onAllNodesWithText("Missing data").assertCountEquals(0)
        ui.waitForIdle()
        ui.runOnIdle { ui.activity.snap("polish-diary") }
        ui.onNodeWithText("Mark complete").performClick()
        ui.runOnIdle { assertTrue(yesterday.toString() in d.complete) }
        ui.onNodeWithText("Was yesterday complete?").assertDoesNotExist()
    }

    @Test
    fun skippedPromptStaysHidden() {
        ui.activity.getSharedPreferences("prompts", 0).edit().clear().commit()
        val d = seed().put(yesterday.toString(), 0, Portion("egg", 1.0, "egg"))
        scrolling { Daily(d, today, {}, {}, {}) { _, _ -> } }
        ui.onNodeWithText("Not now").performClick()
        ui.onNodeWithText("Was yesterday complete?").assertDoesNotExist()
        assertEquals(
            yesterday.toString(),
            ui.activity.getSharedPreferences("prompts", 0).getString("skipped", ""),
        )
    }

    @Test
    fun rowsHaveNoTrashIconButKeepARemoveAction() {
        var d by mutableStateOf(seed().put(today.toString(), 0, Portion("egg", 1.0, "egg")))
        scrolling { Daily(d, today, { d = it }, {}, {}) { _, _ -> } }
        ui.onAllNodesWithContentDescription("Remove", substring = true).assertCountEquals(0)
        val row = ui.onNode(hasClickAction() and hasText("Egg", substring = true))
        val actions = row.fetchSemanticsNode().config[SemanticsActions.CustomActions]
        ui.runOnIdle { actions.first { it.label == "Remove" }.action() }
        ui.runOnIdle { assertTrue(d.log.isEmpty()) }
    }

    private fun sample(end: LocalDate): Diary {
        var d = seed()
        val health = mutableMapOf<String, Reading>()
        for (i in 0L..40L) {
            val k = end.minusDays(i).toString()
            if (i % 9L == 4L) continue
            d = d.put(k, 0, Portion("egg", 2.0 + i % 3, "egg"))
            d = d.put(k, 2, Portion("rice", 250.0 + 15 * (i % 5), "g"))
            if (i % 4L != 0L) d = d.copy(complete = d.complete + k)
            health[k] =
                Reading(
                    null,
                    5000.0 + (i * 397) % 6000,
                    250.0 + (i * 37) % 300,
                    2050.0 + (i * 53) % 400,
                    "Manual",
                )
        }
        return d.copy(health = health).validate()
    }

    @Test
    fun reportsReadableDaysCollapsedListsAndTable() {
        val end = LocalDate.of(2026, 12, 20)
        val d = sample(end)
        scrolling { Reports(d, end, {}, {}) }
        ui.onNodeWithText("Sat, Dec 19 · complete").assertExists()
        ui.onNodeWithText("Sun, Dec 20 · partial").assertExists()
        ui.onAllNodesWithText("2026-12-19", substring = true).assertCountEquals(0)
        ui.onNodeWithText("This week").assertExists()
        ui.onNodeWithText("Last week").assertExists()
        ui.onAllNodesWithText("Lighter bars are days not marked complete.").assertCountEquals(2)
        ui.onNodeWithText("Steps 5000", substring = true).assertExists()
        ui.waitForIdle()
        ui.runOnIdle { ui.activity.snap("polish-reports-week") }
        ui.onNodeWithText("Month").performClick()
        ui.onNodeWithText("Show all", substring = true).assertExists()
        ui.onNodeWithText("This month").assertExists()
        ui.waitForIdle()
        ui.runOnIdle { ui.activity.snap("polish-reports-month") }
    }

    @Test
    fun healthIsKeptPerEntryDuringRecovery() {
        val raw =
            """{"health":{"2026-12-18":{"kg":80.0,"source":"Manual"},"not-a-date":{"kg":81.0,"source":"Manual"},"2026-12-19":{"steps":-5.0,"source":"Manual"}}}"""
        assertEquals(setOf("2026-12-18"), validLocalHealth(raw).keys)
        assertTrue(validLocalHealth("{broken").isEmpty())
    }

    @Test
    fun chartAccentIsVisibleInEveryTheme() {
        palettes.forEach { p ->
            with(p.colors) {
                listOf(surface, background).forEach { back ->
                    val a = tertiary.luminance()
                    val b = back.luminance()
                    assertTrue(p.name, (max(a, b) + .05) / (min(a, b) + .05) >= 3.0)
                }
            }
        }
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h900dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsPolishTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @After
    fun clear() {
        val c = ui.activity.applicationContext
        recoverySnapshotFile(c).delete()
        kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
            LocalDb.open(c).snapshots().clearRows()
        }
    }

    @Test
    fun targetsAndBackupsComeFirstAndRecoveryCopyCanBeDeleted() {
        ui.waitUntil(20000) {
            ui.onAllNodesWithText("Breakfast").fetchSemanticsNodes().isNotEmpty()
        }
        val c = ui.activity.applicationContext
        keepRecoverySnapshot(recoverySnapshotFile(c), encode(seed()))
        ui.onNodeWithText("Settings").performClick()
        fun top(s: String) = ui.onNodeWithText(s).fetchSemanticsNode().positionInRoot.y
        assertTrue(top("Daily targets") < top("Backup & recovery"))
        assertTrue(top("Backup & recovery") < top("Diary health summary"))
        assertTrue(top("Diary health summary") < top("Appearance"))
        ui.onNodeWithText("Delete previous copy").performScrollTo().performClick()
        ui.onNodeWithText("Delete").performClick()
        ui.waitForIdle()
        assertFalse(recoverySnapshotFile(c).baseFile.exists())
        ui.onNodeWithText("Previous recovery copy").assertDoesNotExist()
    }
}
