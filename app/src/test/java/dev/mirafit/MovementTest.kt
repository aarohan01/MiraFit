package dev.mirafit

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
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

/** How the pages of MiraFit move, frame by frame. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MovementTest {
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
        kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) { LocalDb.open(context).snapshots().clearRows() }
        context.getSharedPreferences("appearance", 0).edit().clear().commit()
    }

    private fun shown(label: String) = ui.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(label: String) = ui.waitUntil(20000) { shown(label) }

    /** Goes on by [count] frames, and measures [what] in each. */
    private fun <T> frames(count: Int, what: () -> T): List<T> = (1..count).map {
        ui.mainClock.advanceTimeByFrame()
        ui.waitForIdle()
        what()
    }

    private fun left(label: String) = ui.onAllNodesWithText(label).fetchSemanticsNodes().firstOrNull()?.positionInRoot?.x

    private fun top(label: String) = ui.onNodeWithText(label).fetchSemanticsNode().positionInRoot.y

    @Test
    fun deleteFromTheMenuSlidesLikeTheSwipeAndUndoUnfolds() {
        val view = ui.onNodeWithTag("tracker viewport").getUnclippedBoundsInRoot()
        ui.reveal(ui.onNodeWithText("Meal 0"))
        val start = left("Meal 0")!!
        val lunch = top("Lunch")
        ui.onNodeWithContentDescription("Actions for Meal 0").performClick()
        ui.waitForIdle()
        ui.mainClock.autoAdvance = false
        ui.onNodeWithText("Delete").performClick()
        val way = frames(9) { left("Meal 0") ?: Float.NEGATIVE_INFINITY }
        assertTrue("It leaves to the left: $way", way.last() < start - 50 && way.zipWithNext().all { (a, b) -> b <= a })
        ui.mainClock.autoAdvance = true
        waitFor("Food deleted")
        assertFalse(shown("Meal 0"))
        val closed = top("Lunch")
        assertTrue("$closed $lunch", closed < lunch)
        assertEquals("The bar with Undo lies over the page", view, ui.onNodeWithTag("tracker viewport").getUnclippedBoundsInRoot())

        ui.mainClock.autoAdvance = false
        ui.onNodeWithText("Undo").performClick()
        val back = mutableListOf<Float>()
        ui.waitUntil(20000) {
            ui.mainClock.advanceTimeByFrame()
            back += top("Lunch")
            back.last() >= lunch
        }
        assertTrue("The row unfolds: $back", back.count { it > closed + 1 && it < lunch - 1 } >= 5)
        ui.mainClock.autoAdvance = true
        waitFor("Meal 0")
    }

    @Test
    fun goingInComesFromTheRightAndGoingBackFromTheLeft() {
        ui.onNodeWithText("Settings").performClick()
        val home = left("Appearance")!!
        ui.mainClock.autoAdvance = false
        ui.onNodeWithText("Appearance").performClick()
        val going = frames(20) { left("Motion") }.filterNotNull()
        assertTrue("$going", going.first() > going.last() + 20 && going.zipWithNext().all { (a, b) -> b <= a })
        ui.onNodeWithContentDescription("Back").performClick()
        val back = frames(20) { left("Appearance").takeIf { shown("Settings") && !shown("Motion") } }.filterNotNull()
        assertTrue("$back", back.first() < home - 20 && back.zipWithNext().all { (a, b) -> b >= a })
        assertEquals(home, back.last(), 1f)
        ui.mainClock.autoAdvance = true
    }

    @Test
    fun addFoodRisesAsOnePage() {
        ui.mainClock.autoAdvance = false
        ui.onNodeWithContentDescription("Add food").performClick()
        fun y(node: SemanticsNodeInteraction) = runCatching { node.fetchSemanticsNode().positionInRoot.y }.getOrNull()
        val title = ui.onNodeWithContentDescription("Close")
        val list = ui.onNodeWithText("Frequent")
        val seen = frames(20) { y(title) to y(list) }.mapNotNull { (a, b) -> if (a == null || b == null) null else a to b }
        assertTrue("$seen", seen.first().first > seen.last().first + 40)
        assertEquals("Title and list keep together: $seen", 1, seen.map { (a, b) -> (b - a).toInt() / 2 }.distinct().size)
        ui.mainClock.autoAdvance = true
    }

    @Test
    fun aDayFromTheCalendarAndThePeriodOfReportsSlide() {
        ui.onNodeWithText("Reports").performClick()
        ui.waitForIdle()
        val now = reportLabel(ReportPeriod.entries.first { reportLabelShown(it) })
        ui.onNodeWithTag("Report dates bar").performTouchInput { swipe(centerRight * .3f + centerLeft * .7f, centerRight * .95f) }
        ui.waitForIdle()
        assertFalse("A swipe on the dates goes to the period before", shown(now))
        ui.mainClock.autoAdvance = false
        ui.onNode(hasAnyAncestor(hasTestTag("Report dates bar")) and hasText("–", substring = true)).performClick()
        val pages = frames(30) {
            ui.onAllNodes(hasAnyAncestor(hasTestTag("Report pages")) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Text))
                .fetchSemanticsNodes().map { it.positionInRoot.x.toInt() }.toSet()
        }
        ui.mainClock.autoAdvance = true
        ui.waitForIdle()
        assertTrue("A tap on the dates slides back to today: $pages", pages.distinct().size > 5)
        assertTrue(shown(now))
    }

    private fun reportLabelShown(period: ReportPeriod) =
        period != ReportPeriod.CUSTOM && shown(reportLabel(period))

    @Test
    @Config(qualifiers = "w412dp-h2200dp-xhdpi")
    fun theSpaceBelowAShortDayTurnsTheDayToo() {
        val view = ui.onNodeWithTag("tracker viewport")
        val end = ui.onNodeWithTag("Diary day navigation").getUnclippedBoundsInRoot().bottom
        assertTrue("There is space below the day", end < view.getUnclippedBoundsInRoot().bottom)
        view.performTouchInput { swipe(Offset(width * .1f, bottom - 80.dp.toPx()), Offset(width * .9f, bottom - 80.dp.toPx())) }
        waitFor("Yesterday")
        waitFor("Meal 1")
        assertFalse(shown("Meal 0"))
    }

    @Test
    fun theStartPictureHasTheColorOfTheTheme() {
        val c = ui.activity
        fun color(style: Int): Int {
            val values = c.obtainStyledAttributes(style, intArrayOf(android.R.attr.windowSplashScreenBackground))
            return values.getColor(0, 0).also { values.recycle() }
        }
        assertEquals(palettes[0].colors(c).background.value, androidx.compose.ui.graphics.Color(color(R.style.Start)).value)
        assertEquals(palettes[6].colors(c).background.value, androidx.compose.ui.graphics.Color(color(R.style.StartLight)).value)
        assertEquals(color(R.style.Start), color(R.style.StartDark))
    }
}
