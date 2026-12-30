package dev.mirafit

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h800dp")
class AgentPreviewPageTest {
    @get:Rule val ui = createComposeRule()

    private fun start(scale: Float) {
        ui.setContent {
            val place = remember { AppPlace(LocalDate.now()).apply { open("Connected agents") } }
            MiraTheme {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
                    WithAgentPreview {
                        key(place.page) {
                            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
                                AgentPreviewPage(place, place.page)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun tap(label: String) {
        ui.onNodeWithText(label).performScrollTo().performClick()
        ui.waitForIdle()
    }

    @Test fun reviewAndUndoAtLargeText() {
        start(1.4f)
        tap("Review")
        tap("Add to sample diary")
        tap("Review change")
        tap("Undo change")
        ui.onNodeWithText("Change undone").assertExists()
        tap("Redo change")
        ui.onNodeWithText("Change applied").assertExists()
    }

    @Test fun newerEditCannotBeUndone() {
        start(1f)
        tap("Agent activity")
        tap("Changed coffee portion")
        ui.onNodeWithText("You edited this entry later").assertExists()
        ui.onNodeWithText("Undo change").assertDoesNotExist()
    }
}
