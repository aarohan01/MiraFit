package dev.mirafit

import android.content.Intent
import android.provider.DocumentsContract
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Where Choose photo leads, and how the form of an ingredient offers the scan. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhotoPlacesTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private val c = RuntimeEnvironment.getApplication()

    @After
    fun reset() {
        c.getSharedPreferences("appearance", 0).edit().clear().commit()
        runBlocking(Dispatchers.IO) { LocalDb.open(c).snapshots().clearRows() }
    }

    private fun shown(s: String) = ui.onAllNodesWithText(s, substring = true).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(s: String) = ui.waitUntil(20000) { shown(s) }

    private fun tap(s: String) = ui.reveal(ui.onNodeWithText(s)).performClick()

    private fun newIngredient() {
        waitFor("Breakfast")
        tap("Kitchen")
        ui.onNodeWithContentDescription("Add to Kitchen").performClick()
        tap("New ingredient")
        waitFor("Ingredient name")
    }

    /** What MiraFit opened, past anything that came before it. */
    private fun opened(): Intent {
        val activity = shadowOf(ui.activity)
        var found: Intent? = null
        ui.waitUntil(20000) {
            found = activity.nextStartedActivity ?: found
            found != null
        }
        return found!!
    }

    @Test
    fun aLabelPhotoComesFromThePlaceThatIsChosen() {
        newIngredient()
        tap("Scan label")
        tap("Choose photo")
        waitFor("Choose photo from")
        assertEquals(PhotosFrom.ASK, photosFrom(c))
        tap("Gallery")
        assertEquals("android.provider.action.PICK_IMAGES", opened().action)
        // Without the switch, it asks again.
        assertEquals(PhotosFrom.ASK, photosFrom(c))
        ui.waitUntil(20000) { !shown("Choose photo from") }
        tap("Choose photo")
        waitFor("Choose photo from")
        tap("Always use this")
        tap("Files")
        val files = opened()
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, files.action)
        assertArrayEquals(arrayOf("image/*"), files.getStringArrayExtra(Intent.EXTRA_MIME_TYPES))
        // It starts at the images and not in the folder of the backups.
        @Suppress("DEPRECATION")
        assertEquals("images_root", DocumentsContract.getRootId(files.getParcelableExtra(DocumentsContract.EXTRA_INITIAL_URI)!!))
        assertEquals(PhotosFrom.FILES, photosFrom(c))
        ui.waitUntil(20000) { !shown("Choose photo from") }
        // From now on it opens at once.
        tap("Choose photo")
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, opened().action)
        assertFalse(shown("Choose photo from"))
    }

    @Test
    fun theChoiceCanBeChangedInSettings() {
        choosePhotosFrom(c, PhotosFrom.FILES)
        waitFor("Breakfast")
        tap("Settings")
        tap("Appearance")
        waitFor("Choose photo from")
        ui.reveal(ui.onNode(hasText("Files") and isSelectable())).assertIsSelected()
        ui.reveal(ui.onNode(hasText("Gallery") and hasText("Your photos and albums") and isSelectable())).performClick()
        assertEquals(PhotosFrom.GALLERY, photosFrom(c))
        // The picture of a food follows the same choice.
        ui.onNodeWithContentDescription("Back").performClick()
        newIngredientFromSettings()
        tap("Add brand, other names or a picture")
        tap("Add picture")
        waitFor("Icon or photo")
        tap("Choose photo")
        assertEquals("android.provider.action.PICK_IMAGES", opened().action)
    }

    private fun newIngredientFromSettings() {
        tap("Kitchen")
        ui.onNodeWithContentDescription("Add to Kitchen").performClick()
        tap("New ingredient")
        waitFor("Ingredient name")
    }

    @Test
    fun theScanMovesDownOnceSomethingIsTyped() {
        newIngredient()
        ui.onNodeWithText("Scan label").assertExists()
        ui.onNodeWithText("Scan nutrition label").assertDoesNotExist()
        ui.onNodeWithText("Discard").assertDoesNotExist()
        ui.onNode(hasSetTextAction() and hasText("Ingredient name")).performTextInput("Milk powder")
        waitFor("Scan nutrition label")
        ui.onNodeWithText("Scan label").assertDoesNotExist()
        // The bar opens the scan, and the cross closes it.
        tap("Scan nutrition label")
        waitFor("Paste label text")
        ui.onNodeWithText("Scan nutrition label").assertDoesNotExist()
        ui.onNodeWithContentDescription("Close scan").performClick()
        waitFor("Scan nutrition label")
        // Discard asks first.
        ui.onNodeWithText("Discard").performClick()
        waitFor("Leave without saving?")
        ui.onNodeWithText("Keep editing").performClick()
        ui.onNode(hasSetTextAction() and hasText("Milk powder")).assertExists()
        ui.onNodeWithText("Discard").performClick()
        waitFor("Leave without saving?")
        ui.onAllNodesWithText("Discard").onLast().performClick()
        waitFor("Search your kitchen")
    }
}
