package dev.mirafit

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NarrowLayout62Test {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @After
    fun reset() {
        val c = ui.activity.applicationContext
        kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
            LocalDb.open(c).snapshots().clearRows()
        }
        c.getSharedPreferences("appearance", 0).edit().clear().commit()
    }

    @Test
    fun favoritesFitsAndPrefixSearchWorks() {
        ui.waitUntil(20000) {
            ui.onAllNodesWithText("Breakfast").fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithContentDescription("Add to Breakfast").performScrollTo().performClick()
        val group = ui.onNodeWithTag("chip group")
        val bounds = group.getUnclippedBoundsInRoot()
        val favorites = ui.onNodeWithText("Favorites").assertIsDisplayed()
        Assert.assertTrue(favorites.getUnclippedBoundsInRoot().right <= bounds.right + 1.dp)
        favorites.performClick().assertIsSelected()
        val query = ui.onNode(hasSetTextAction() and hasText("Search foods and recipes"))
        query.performTextInput("eg")
        ui.waitUntil(20000) {
            ui.onAllNodesWithText("USDA foods").fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithContentDescription("Add Egg. • Boiled.").assertExists()
        // Prefix results may include eggplant, but the food identity/image is distinct.
        val c = ui.activity.applicationContext
        val raw =
            c.assets.open("usda.tsv").bufferedReader().useLines { lines ->
                fromUSDA(lines.first { it.startsWith("169228\t") })
            }
        Assert.assertEquals("Eggplant.", parseTitle(raw.name).first)
        Assert.assertNotEquals(R.drawable.dish_egg, foodArtwork(raw).resource)
        query.performTextReplacement("eggp")
        ui.waitUntil(20000) {
            ui.onAllNodesWithText("Eggplant.").fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithText("Favorites").assertDoesNotExist()
        query.performTextReplacement("")
        ui.onNodeWithText("Favorites").assertIsSelected()
        ui.onNodeWithContentDescription("Close").performClick()
        ui.onNodeWithText("Breakfast").assertExists()
    }
}
