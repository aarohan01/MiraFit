package dev.mirafit

// TESTING ONLY. Saves a backup many times, to see whether the page always says how it went. Never merge.

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.semantics.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RepeatProbe(private val turn: Int) {
    companion object {
        @JvmStatic @ParameterizedRobolectricTestRunner.Parameters fun turns() = (1..80).map { arrayOf<Any>(it) }
    }

    @get:Rule val ui = createEmptyComposeRule()

    private fun waitFor(s: String, ms: Long = 5000) = ui.waitUntil(ms) { ui.onAllNodesWithText(s, substring = true).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun saves() {
        val c = RuntimeEnvironment.getApplication()
        val uri = Uri.parse("content://files/chosen")
        val file = ByteArrayOutputStream()
        shadowOf(c.contentResolver).registerOutputStream(uri, file)
        shadowOf(c.contentResolver).registerInputStreamSupplier(uri) { ByteArrayInputStream(file.toByteArray()) }
        ActivityScenario.launch(MainActivity::class.java).use { a ->
            waitFor("Breakfast", 20000)
            ui.onNodeWithText("Settings").performClick()
            ui.onNodeWithText("Backup").performScrollTo().performClick()
            ui.onNodeWithText("Save a backup file").performScrollTo().performClick()
            waitFor("Same passphrase again")
            ui.onNode(hasSetTextAction() and hasText("Passphrase")).performTextInput("sample-key-1")
            ui.onNode(hasSetTextAction() and hasText("Same passphrase again")).performTextInput("sample-key-1")
            waitFor("Both are the same")
            ui.onNodeWithText("Choose where to save").performClick()
            ui.waitForIdle()
            a.onActivity { val asked = checkNotNull(shadowOf(it).nextStartedActivityForResult); shadowOf(it).receiveResult(asked.intent, Activity.RESULT_OK, Intent().setData(uri)) }
            try { waitFor("Saved and checked") }
            catch (e: Throwable) {
                val said = ui.onAllNodes(hasText("backup", substring = true, ignoreCase = true) or hasText("Saving", substring = true)).fetchSemanticsNodes().map { n -> n.config.getOrNull(SemanticsProperties.Text) }
                println("REPEAT| turn $turn missed, file ${file.size()} bytes, last ${backupState(c).last}, page says $said")
                throw e
            }
        }
    }
}
