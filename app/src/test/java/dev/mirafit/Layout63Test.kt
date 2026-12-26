package dev.mirafit

import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Layout63Test {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @After
    fun reset() {
        val c = ui.activity.applicationContext
        kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
            LocalDb.open(c).snapshots().clearRows()
        }
        c.getSharedPreferences("appearance", 0).edit().clear().commit()
    }

    private fun waitFor(label: String) {
        ui.waitUntil(20000) { ui.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun daylight() {
        ui.onNodeWithContentDescription("Change theme").performClick()
        ui.onNodeWithText("Light").performClick()
        ui.onNodeWithText("Daylight").performScrollTo().performClick()
        ui.onNodeWithText("Done").performClick()
        waitFor("Breakfast")
    }

    private fun capture(name: String, visibleHeightDp: Int? = null) {
        val b =
            ui.runOnIdle {
                val v = ui.activity.window.decorView
                val img =
                    android.graphics.Bitmap.createBitmap(
                        v.width,
                        v.height,
                        android.graphics.Bitmap.Config.ARGB_8888,
                    )
                v.draw(android.graphics.Canvas(img))
                if (visibleHeightDp == null) img
                else
                    android.graphics.Bitmap.createBitmap(
                        img,
                        0,
                        0,
                        img.width,
                        (visibleHeightDp * v.resources.displayMetrics.density)
                            .toInt()
                            .coerceAtMost(img.height),
                    )
            }
        java.io.File("build/previews/$name.png").let {
            it.parentFile!!.mkdirs()
            it.outputStream().use { stream ->
                b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, stream)
            }
        }
    }

    private fun ime(heightDp: Int) {
        ui.runOnIdle {
            val decor = ui.activity.window.decorView
            fun find(v: View): View? =
                if (v.javaClass.name.endsWith("AndroidComposeView")) v
                else if (v is ViewGroup)
                    (0 until v.childCount).firstNotNullOfOrNull { find(v.getChildAt(it)) }
                else null
            val compose = checkNotNull(find(decor))
            val heightPx = (heightDp * decor.resources.displayMetrics.density).toInt()
            val insets =
                WindowInsetsCompat.Builder()
                    .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, heightPx))
                    .setVisible(WindowInsetsCompat.Type.ime(), heightDp > 0)
                    .build()
            ViewCompat.dispatchApplyWindowInsets(compose, insets)
        }
        ui.waitForIdle()
    }

    @Test
    fun kitchenUsesKeyboardViewportAndPinsSearch() {
        waitFor("Breakfast")
        daylight()
        ui.onNodeWithText("Kitchen").performClick()
        val field = ui.onNode(hasSetTextAction() and hasText("Search your kitchen"))
        field.performTextInput("eg")
        waitFor("USDA foods")
        val before = ui.onNodeWithTag("kitchen results").getUnclippedBoundsInRoot()
        ime(300)
        // The tabs stay where they are, below the keyboard.
        val tabs = ui.onNodeWithContentDescription("Add to Kitchen").getUnclippedBoundsInRoot()
        Assert.assertTrue("$tabs", tabs.top >= ui.onRoot().getUnclippedBoundsInRoot().bottom - 300.dp)
        ui.onNodeWithText("Favorites").assertDoesNotExist()
        val root = ui.onRoot().getUnclippedBoundsInRoot()
        val after = ui.onNodeWithTag("kitchen results").getUnclippedBoundsInRoot()
        Assert.assertTrue(
            "Results end at keyboard: $root $after",
            after.bottom >= root.bottom - 305.dp,
        )
        Assert.assertTrue(
            "No content under keyboard: $root $after",
            after.bottom <= root.bottom - 295.dp,
        )
        Assert.assertTrue("Search uses less top space", after.top < before.top)
        field.assertIsDisplayed()
        ui.onNodeWithText("USDA foods").performScrollTo().assertIsDisplayed()
        field.assertIsDisplayed()
        capture("Kitchen-search-keyboard-visible-area", 500)
        ime(0)
        ui.onNodeWithContentDescription("Add to Kitchen").assertExists()
        ui.onNodeWithText("Favorites").assertExists()
    }

    @Test
    fun quantityAndUnitScrollAndExactAmountCanStillBeTyped() {
        waitFor("Breakfast")
        daylight()
        ui.reveal(ui.onNodeWithContentDescription("Add to Breakfast")).performClick()
        ui.onNode(hasSetTextAction() and hasText("Search foods and recipes"))
            .performTextInput("brewed coffee")
        waitFor("Brewed Coffee.")
        ui.onNodeWithContentDescription("Change Brewed Coffee.").performScrollTo().performClick()
        val amount = ui.onNodeWithTag("Amount wheel")
        val unit = ui.onNodeWithTag("Unit wheel")
        Assert.assertTrue(
            amount.getUnclippedBoundsInRoot().right < unit.getUnclippedBoundsInRoot().left
        )
        val selectedAmount = hasAnyAncestor(hasTestTag("Amount wheel")) and isSelected()
        val selectedUnit = hasAnyAncestor(hasTestTag("Unit wheel")) and isSelected()
        ui.onNode(selectedAmount and hasText("100")).assertIsDisplayed()
        val unitLabel = selectedUnit or hasAnyAncestor(selectedUnit)
        ui.onNode(unitLabel and hasText("mL")).assertIsDisplayed()
        unit.performScrollToIndex(4)
        ui.onNode(unitLabel and hasText("cup")).assertIsDisplayed()
        // Another unit starts at 1, or at 100 for g and mL, instead of an odd equal amount.
        ui.onNode(selectedAmount and hasText("1")).assertIsDisplayed()
        amount.performTouchInput { swipeUp(durationMillis = 1200) }
        ui.onNode(selectedAmount and hasText("1")).assertDoesNotExist()
        ui.onNode(selectedAmount and hasClickAction()).performClick()
        ui.onNodeWithContentDescription("Amount (cup)").performTextReplacement("0.57")
        ui.onNodeWithText("Done").performClick()
        ui.onNode(selectedAmount and hasText("0.57")).assertIsDisplayed()
        capture("Quantity-wheels-Daylight")
        // Going back to a unit brings back the amount that was set in it.
        unit.performScrollToIndex(0)
        ui.onNode(selectedAmount and hasText("100")).assertIsDisplayed()
        unit.performScrollToIndex(4)
        ui.onNode(selectedAmount and hasText("0.57")).assertIsDisplayed()
        ui.onNodeWithText("Select food").assertIsDisplayed().performClick()
        ui.onNodeWithContentDescription("Deselect Brewed Coffee.").assertExists()
    }

    @Test
    fun fullPageFiltersAndQuantityNavigation() {
        waitFor("Breakfast")
        daylight()
        ui.reveal(ui.onNodeWithContentDescription("Add to Breakfast")).performClick()
        ui.onNodeWithTag("full screen page").assertIsDisplayed()
        val input = ui.onNode(hasSetTextAction() and hasText("Search foods and recipes"))
        val filters = ui.onNodeWithTag("chip group")
        Assert.assertTrue(
            "Search input should stay compact",
            input.getUnclippedBoundsInRoot().let { it.bottom - it.top } <= 66.dp,
        )
        Assert.assertTrue(
            filters.getUnclippedBoundsInRoot().top >= input.getUnclippedBoundsInRoot().bottom + 8.dp
        )
        ui.onNodeWithText("Favorites").assertIsDisplayed()
        capture("Add-food-Daylight")
        ui.onNodeWithContentDescription("Change Egg. • Boiled.").performClick()
        ui.onNodeWithText("Set quantity").assertIsDisplayed()
        val back =
            ui.onNodeWithContentDescription("Back to foods")
                .assertIsDisplayed()
                .getUnclippedBoundsInRoot()
        val title = ui.onNodeWithText("Set quantity").getUnclippedBoundsInRoot()
        Assert.assertTrue(back.right <= title.left)
        capture("Set-quantity-Daylight")
        ui.onNodeWithText("Select food").assertIsDisplayed().performClick()
        ui.onNodeWithContentDescription("Deselect Egg. • Boiled.").assertExists()
        ui.onNodeWithContentDescription("Change Egg. • Boiled.").performClick()
        ui.runOnIdle { ui.activity.onBackPressedDispatcher.onBackPressed() }
        input.assertIsDisplayed()
        ui.onNodeWithContentDescription("Deselect Egg. • Boiled.").assertExists()
        ui.onNodeWithContentDescription("Deselect Egg. • Boiled.").performClick()
        input.performTextInput("eg")
        waitFor("USDA foods")
        ime(300)
        ui.onNodeWithText("Select foods to log").assertDoesNotExist()
        val root = ui.onRoot().getUnclippedBoundsInRoot()
        val content = ui.onNodeWithTag("page content").getUnclippedBoundsInRoot()
        Assert.assertTrue(
            "Content reaches the IME: $content $root",
            content.bottom >= root.bottom - 305.dp,
        )
        Assert.assertTrue(
            "Content above IME: $content $root",
            content.bottom <= root.bottom - 295.dp,
        )
        input.assertIsDisplayed()
        capture("Add-food-keyboard-visible-area", 500)
        ime(0)
        ui.onNodeWithContentDescription("Close").performClick()
        waitFor("Breakfast")
    }
}
