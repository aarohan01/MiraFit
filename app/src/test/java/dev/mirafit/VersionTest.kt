package dev.mirafit

import android.content.pm.PackageInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

class VersionLabelTest {
    @Test
    fun aPreviewNamesItsNumberAfterTheVersion() {
        assertEquals("0.6.15 · Preview 1", versionLabel("0.6.15-preview.1"))
        assertEquals("0.6.16 · Preview 12", versionLabel("0.6.16-preview.12"))
        assertEquals("0.6.15", versionLabel("0.6.15"))
    }
}

/** The page in Settings with the versions of MiraFit and MiraFit Debug. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VersionTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun install(app: String, version: String) =
        shadowOf(RuntimeEnvironment.getApplication().packageManager).installPackage(
            PackageInfo().apply {
                packageName = app
                versionName = version
            }
        )

    private fun openVersion() {
        ui.waitUntil(20000) { ui.onAllNodesWithText("Breakfast").fetchSemanticsNodes().isNotEmpty() }
        ui.onNode(hasText("Settings") and hasClickAction()).performClick()
        ui.reveal(ui.onNodeWithText("Version")).performClick()
        ui.waitForIdle()
    }

    @Test
    fun bothAppsAreShownWithThisOneFirst() {
        install(PREVIEW_APP, "0.6.15-preview.4")
        install(STANDARD_APP, "0.6.14")
        openVersion()
        val here = ui.onNodeWithText("MiraFit Debug (this app)").assertTextContains("0.6.15 · Preview 4")
        val other = ui.onNodeWithText("MiraFit").assertTextContains("0.6.14")
        assertTrue(here.getUnclippedBoundsInRoot().bottom <= other.getUnclippedBoundsInRoot().top)
        ui.onNodeWithContentDescription("Back").performClick()
        ui.onNode(hasText("Version") and hasText("0.6.15 · Preview 4")).assertIsDisplayed()
    }

    @Test
    fun anAppThatIsNotOnThePhoneIsNamedAsSuch() {
        openVersion()
        ui.onNodeWithText("MiraFit").assertTextContains("Not installed")
    }

    /** The end of a tab, where the page without tabs in between left less to scroll. */
    @Test
    fun backReturnsToTheEndOfSettingsAndKitchen() {
        openVersion()
        ui.onNodeWithContentDescription("Back").performClick()
        ui.reveal(ui.onNodeWithText("Version"))
        val card = ui.onNodeWithText("Version").getUnclippedBoundsInRoot().top.value
        ui.onNodeWithText("Version").performClick()
        ui.onNodeWithContentDescription("Back").performClick()
        assertEquals(card, ui.onNodeWithText("Version").getUnclippedBoundsInRoot().top.value, 1f)

        ui.onNode(hasText("Kitchen") and hasClickAction()).performClick()
        ui.onNodeWithText("Foods").performClick()
        val last = ui.onAllNodes(hasContentDescription("Actions for ", substring = true)).fetchSemanticsNodes().last()
        val name = last.config[SemanticsProperties.ContentDescription].single().removePrefix("Actions for ")
        ui.reveal(ui.onNodeWithContentDescription("Actions for $name"))
        val food = hasText(name.substringBefore(" • ")) and hasClickAction()
        val row = ui.onAllNodes(food).onLast().getUnclippedBoundsInRoot().top.value
        ui.onAllNodes(food).onLast().performClick()
        ui.onNodeWithContentDescription("Back").performClick()
        assertEquals(row, ui.onAllNodes(food).onLast().getUnclippedBoundsInRoot().top.value, 1f)
    }

    @Test
    fun theBuildGivesMiraFitDebugItsVersion() {
        val c = RuntimeEnvironment.getApplication()
        assertEquals(PREVIEW_APP, c.packageName)
        assertTrue(installedVersion(c, PREVIEW_APP)!!.matches(Regex("\\d+\\.\\d+\\.\\d+( · Preview [1-9]\\d*)?")))
    }
}
