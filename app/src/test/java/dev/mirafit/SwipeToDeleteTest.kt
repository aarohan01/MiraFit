package dev.mirafit

import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.time.LocalDate
import kotlin.math.abs
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SwipeToDeleteTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private val today = LocalDate.now()

    @Before
    fun seedDays() {
        waitFor("Breakfast")
        val diary = (0L..3L).fold(seed()) { all, ago ->
            all.quick(today.minusDays(ago), 0, "Meal $ago", 600.0, 30.0)
        }
        val context = ui.activity.applicationContext
        kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
            LocalDb.open(context).snapshots().save(Snapshot(json = encode(diary)))
        }
        ui.activityRule.scenario.recreate()
        waitFor("Meal 0")
    }

    @After
    fun reset() {
        val context = ui.activity.applicationContext
        draftPrefs(context).edit().clear().commit()
        ingredientDrafts(context).edit().clear().commit()
        kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
            LocalDb.open(context).snapshots().clearRows()
        }
        context.getSharedPreferences("appearance", 0).edit().clear().commit()
    }

    private fun text(label: String) = ui.onNodeWithText(label)

    private fun waitFor(label: String) {
        ui.waitUntil(20000) { ui.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun waitGone(label: String) {
        ui.waitUntil(20000) { ui.onAllNodesWithText(label).fetchSemanticsNodes().isEmpty() }
    }

    /** Drags a row sideways by [distance], starting [from] the left edge of this node. */
    private fun SemanticsNodeInteraction.drag(distance: Dp, from: Dp = 200.dp) = performTouchInput {
        val start = Offset(from.toPx(), centerY)
        swipe(start, start + Offset(distance.toPx(), 0f), durationMillis = 300)
    }

    private fun capture(name: String) {
        val image = ui.runOnUiThread {
            val view = ui.activity.window.decorView
            android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888)
                .also { view.draw(android.graphics.Canvas(it)) }
        }
        java.io.File("build/previews/$name.png").let { file ->
            file.parentFile!!.mkdirs()
            file.outputStream().use { image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private fun insets(bars: Int, keyboard: Int = 0) {
        ui.runOnIdle {
            fun find(v: View): View? =
                if (v.javaClass.name.endsWith("AndroidComposeView")) v
                else if (v is ViewGroup) (0 until v.childCount).firstNotNullOfOrNull { find(v.getChildAt(it)) }
                else null
            val decor = ui.activity.window.decorView
            fun px(dp: Int) = (dp * decor.resources.displayMetrics.density).toInt()
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, px(bars)))
                .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, px(keyboard)))
                .setVisible(WindowInsetsCompat.Type.ime(), keyboard > 0)
                .build()
            ViewCompat.dispatchApplyWindowInsets(checkNotNull(find(decor)), insets)
        }
        ui.waitForIdle()
    }

    private fun editGravy(details: String = "example") {
        // On the Kitchen tab its name is also the page title.
        ui.onNode(hasText("Kitchen") and hasClickAction()).performClick()
        ui.onNodeWithContentDescription("Actions for Chicken gravy • $details").performScrollTo().performClick()
        text("Edit").performClick()
        waitFor("Save recipe")
    }

    private val portions = SemanticsMatcher("an ingredient's portion") { node ->
        node.config.getOrElse(SemanticsProperties.ContentDescription) { emptyList() }
            .any { it.startsWith("Change ") && it != "Change total weight" && it != "Change icon" }
    }

    private fun ingredients() = ui.onAllNodes(portions).fetchSemanticsNodes()
        .map { it.config[SemanticsProperties.ContentDescription].first() }

    @Test
    fun aDiaryFoodIsDeletedByALeftSwipeAndTheDayStays() {
        ui.onNodeWithContentDescription(today.minusDays(1).toString()).performClick()
        waitGone("Meal 0")
        ui.reveal(text("Meal 1"))

        // A drag that stays short of the middle springs back, however long the finger rests there.
        text("Meal 1").pull(140.dp, hold = 600)
        ui.waitForIdle()
        text("Meal 1").assertExists()
        // So does a flick, which is over before anyone has seen what it does.
        text("Meal 1").pull(hold = 0)
        ui.waitForIdle()
        text("Meal 1").assertExists()
        text("Yesterday").assertIsDisplayed()

        text("Meal 1").performTouchInput {
            down(Offset(250.dp.toPx(), centerY))
            repeat(12) { moveBy(Offset(-(18.dp).toPx(), 0f)) }
            advanceEventTime(200)
            moveBy(Offset(-1f, 0f))
        }
        capture("Diary-swipe-delete")
        text("Meal 1").performTouchInput { up() }
        waitGone("Meal 1")
        text("Yesterday").assertIsDisplayed()
        text("Food deleted").assertExists()
        text("Undo").performClick()
        waitFor("Meal 1")
        text("Yesterday").assertIsDisplayed()
    }

    @Test
    fun otherSwipesInTheDiaryStillChangeTheDay() {
        // Right on a food goes to the previous day.
        ui.reveal(text("Meal 0")).drag(180.dp, from = 40.dp)
        waitGone("Meal 0")
        waitFor("Meal 1")
        text("Yesterday").assertIsDisplayed()

        // Left away from the foods goes to the next day, and nothing is deleted.
        ui.reveal(text("Meals")).drag(-(180.dp))
        waitGone("Meal 1")
        waitFor("Meal 0")
        text("Today").assertIsDisplayed()
        text("Food deleted").assertDoesNotExist()

        // Turning back during a day swipe never grabs the food under the finger.
        ui.reveal(text("Meal 0")).performTouchInput {
            down(Offset(60.dp.toPx(), centerY))
            repeat(4) { moveBy(Offset(20.dp.toPx(), 0f)) }
            repeat(9) { moveBy(Offset(-(20.dp).toPx(), 0f)) }
            advanceEventTime(300)
            up()
        }
        ui.waitForIdle()
        text("Meal 0").assertExists()
        text("Food deleted").assertDoesNotExist()
    }

    @Test
    fun aRecipeIngredientIsRemovedByASwipeAndUndoPutsItBackInPlace() {
        editGravy()
        val before = ingredients()
        Assert.assertEquals(4, before.size)
        ui.onNodeWithContentDescription(before[1]).performScrollTo().pull()
        waitFor("Ingredient removed")
        Assert.assertEquals(before - before[1], ingredients())
        text("3 ingredients").assertExists()
        capture("Diary-builder-ingredient-removed")
        text("Undo").performClick()
        ui.waitUntil(20000) { ingredients().size == 4 }
        Assert.assertEquals(before, ingredients())

        // Remove ingredient on the quantity page offers the same Undo.
        ui.onNodeWithContentDescription(before[2]).performScrollTo().performClick()
        text("Remove ingredient").performScrollTo().performClick()
        waitFor("Ingredient removed")
        Assert.assertEquals(before - before[2], ingredients())

        // The saved recipe keeps the change.
        text("Save recipe").performClick()
        ui.waitUntil(20000) {
            ui.onAllNodesWithContentDescription("Actions for Chicken gravy • Example.").fetchSemanticsNodes().isNotEmpty()
        }
        editGravy("Example.")
        Assert.assertEquals(before - before[2], ingredients())
    }

    @Test
    fun aSelectedFoodIsRemovedByASwipe() {
        ui.reveal(ui.onNodeWithContentDescription("Add to Breakfast")).performClick()
        ui.onNodeWithContentDescription("Add Egg. • Boiled.").performScrollTo().performClick()
        waitFor("Selected foods")
        ui.onNodeWithContentDescription("Deselect Egg. • Boiled.").performScrollTo().pull()
        waitFor("Food removed")
        text("Selected foods").assertDoesNotExist()
        text("Undo").performClick()
        waitFor("Selected foods")
        ui.onNodeWithContentDescription("Deselect Egg. • Boiled.").assertExists()
    }

    @Test
    fun saveRecipeStaysAboveTheNavigationBar() {
        editGravy()
        for (bar in listOf(24, 48)) {
            insets(bar)
            val root = ui.onRoot().getUnclippedBoundsInRoot()
            val save = text("Save recipe").getUnclippedBoundsInRoot()
            val gap = root.bottom - bar.dp - save.bottom
            Assert.assertTrue("$bar $root $save", gap >= 7.dp && gap <= 12.dp)
            if (bar == 24) capture("Diary-builder-save-recipe")
        }
        // The keyboard already covers the bar, so the two are not added together.
        insets(48, keyboard = 300)
        val root = ui.onRoot().getUnclippedBoundsInRoot()
        val page = ui.onNodeWithTag("tracker viewport").getUnclippedBoundsInRoot()
        Assert.assertTrue("$root $page", abs((root.bottom - 300.dp - page.bottom).value) <= 1f)
    }

    @Test
    fun heartsSitBetweenTheTextAndTheMenuAndLineUp() {
        text("Kitchen").performClick()
        val menu = ui.onNodeWithContentDescription("Actions for Chicken gravy • example").performScrollTo()
        val dots = menu.getUnclippedBoundsInRoot()
        val heart = ui.onNodeWithContentDescription("Favorite Chicken gravy • example").getUnclippedBoundsInRoot()
        // The calories stand in the line below the name, as in every other list.
        val calories = ui.onAllNodesWithText(" kcal · ", substring = true, useUnmergedTree = true).onFirst().getUnclippedBoundsInRoot()
        Assert.assertTrue("$calories $heart", calories.right <= heart.left)
        Assert.assertTrue("$heart $dots", (heart.left + heart.right) / 2 < dots.left)
        capture("Diary-kitchen-recipes")

        text("Favorites").performClick()
        val hearts = SemanticsMatcher("a heart") { node ->
            node.config.getOrElse(SemanticsProperties.ContentDescription) { emptyList() }
                .any { it.startsWith("Favorite ") }
        }
        val columns = ui.onAllNodes(hearts).fetchSemanticsNodes().map { it.positionInRoot.x }
        Assert.assertTrue("$columns", columns.size >= 4 && columns.max() - columns.min() <= 1f)
        capture("Diary-kitchen-favorites")
    }
}
