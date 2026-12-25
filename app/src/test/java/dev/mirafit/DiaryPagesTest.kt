package dev.mirafit

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import java.time.LocalDate
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DiaryPagesTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private val today = LocalDate.now()
    private val strip
        get() = ui.onNodeWithTag("Diary week strip")
    private val pages
        get() = ui.onNodeWithTag("Diary day navigation")

    /** One quick entry on each of the last forty days, named after how long ago it was. */
    @Before
    fun seedDays() {
        waitFor("Breakfast")
        val diary = (0L..40L).fold(seed()) { all, ago ->
            all.quick(today.minusDays(ago), 0, "Meal $ago", 600.0 + 40 * (ago % 9), 30.0)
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
        kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
            LocalDb.open(context).snapshots().clearRows()
        }
        context.getSharedPreferences("appearance", 0).edit().clear().commit()
    }

    private fun waitFor(label: String) {
        ui.waitUntil(20000) { ui.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun day(ago: Long) = ui.onNodeWithContentDescription(today.minusDays(ago).toString())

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

    @Test
    fun thePageFollowsTheFingerWithTheNextDayBesideIt() {
        day(0).assertIsSelected()
        pages.performTouchInput {
            down(Offset(left + 40f, top + 60f))
            repeat(6) { moveBy(Offset(width * .05f, 0f)) }
        }
        // Both days are on screen while the finger is down, and a short drag springs back.
        ui.onNodeWithText("Meal 0").assertExists()
        ui.onNodeWithText("Meal 1").assertExists()
        capture("Diary-swipe-halfway")
        pages.performTouchInput {
            moveBy(Offset(-width * .2f, 0f))
            advanceEventTime(300)
            up()
        }
        ui.onNodeWithText("Meal 1").assertDoesNotExist()
        day(0).assertIsSelected()

        pages.performTouchInput { swipe(Offset(left + 24f, top + 60f), Offset(right - 24f, top + 60f)) }
        ui.onNodeWithText("Yesterday").assertIsDisplayed()
        ui.onNodeWithText("Meal 1").assertExists()
        ui.onNodeWithText("Meal 0").assertDoesNotExist()
        day(1).assertIsSelected()
    }

    @Test
    fun theCalendarRowScrollsWithoutChangingTheDay() {
        capture("Diary-calendar-row")
        day(7).assertDoesNotExist()
        strip.performTouchInput {
            swipe(Offset(left + 24f, centerY), Offset(right - 24f, centerY), durationMillis = 1200)
        }
        day(7).assertExists()
        day(0).assertDoesNotExist()
        ui.onNodeWithText("Today").assertIsDisplayed()
        ui.onNodeWithText("Meal 0").assertExists()
        capture("Diary-calendar-row-scrolled")

        // It rests on whole days.
        val row = strip.fetchSemanticsNode().boundsInRoot
        val days = ui.onAllNodes(hasAnyAncestor(hasTestTag("Diary week strip")) and hasClickAction())
            .fetchSemanticsNodes().map { it.positionInRoot.x }
        Assert.assertTrue("$row $days", days.any { kotlin.math.abs(it - row.left) <= 1f })

        // A tapped day opens, and the row keeps showing it.
        day(7).performClick()
        ui.onNodeWithText("Meal 7").assertExists()
        ui.onNodeWithText("Meal 0").assertDoesNotExist()
        day(7).assertIsSelected()

        // Swiping on from the newest day brings the row along.
        repeat(7) {
            pages.performTouchInput { swipe(Offset(right - 24f, top + 60f), Offset(left + 24f, top + 60f)) }
        }
        ui.onNodeWithText("Meal 0").assertExists()
        day(0).assertIsDisplayed().assertIsSelected()
        strip.performTouchInput { swipe(center, Offset(left + 24f, centerY)) }
        day(0).assertIsDisplayed()
        ui.onNodeWithContentDescription(today.plusDays(1).toString()).assertDoesNotExist()
    }

    private fun ticked(): Boolean {
        fun views(view: android.view.View): List<android.view.View> = listOf(view) +
            ((view as? android.view.ViewGroup)?.let { group -> (0 until group.childCount).flatMap { views(group.getChildAt(it)) } }
                ?: emptyList())
        return ui.runOnIdle {
            views(ui.activity.window.decorView).any {
                org.robolectric.Shadows.shadowOf(it).lastHapticFeedbackPerformed() ==
                    android.view.HapticFeedbackConstants.SEGMENT_TICK
            }
        }
    }

    /** The page opens a moment after the finger reaches a day, which waiting for idle does not cover. */
    private fun dragTo(ago: Int) {
        strip.performTouchInput { moveTo(dayCenter(ago)) }
        ui.mainClock.advanceTimeBy(100)
    }

    private fun TouchInjectionScope.dayCenter(ago: Int) = Offset(width * (6.5f - ago) / 7, centerY)

    @Test
    fun draggingFromTheSelectedDayOpensEachDayUnderTheFinger() {
        Assert.assertFalse(ticked())
        strip.performTouchInput { down(dayCenter(0)) }
        dragTo(1)
        ui.onNodeWithText("Meal 1").assertExists()
        Assert.assertTrue(ticked())
        // The page keeps up with the finger.
        ui.mainClock.autoAdvance = false
        strip.performTouchInput { moveTo(dayCenter(3)) }
        val opening = (1..30).map {
            ui.mainClock.advanceTimeByFrame()
            ui.waitForIdle()
            (0L..6L).filter { ago -> ui.onAllNodesWithText("Meal $ago").fetchSemanticsNodes().isNotEmpty() }
        }
        ui.mainClock.autoAdvance = true
        Assert.assertTrue("Meal 3 opens within six frames: $opening", opening.indexOf(listOf(3L)) in 0..5)
        ui.onNodeWithText("Meal 1").assertDoesNotExist()
        day(3).assertIsSelected()
        day(0).assertIsNotSelected()
        capture("Diary-calendar-drag")
        // The row itself stays where it was.
        day(6).assertExists()
        day(7).assertDoesNotExist()
        strip.performTouchInput {
            moveTo(dayCenter(2))
            up()
        }
        ui.onNodeWithText("Meal 2").assertExists()
        day(2).assertIsSelected()
    }

    @Test
    fun aShortHoldOnAnotherDayAlsoStartsTheDrag() {
        strip.performTouchInput { down(dayCenter(4)) }
        ui.onNodeWithText("Meal 0").assertExists()
        ui.mainClock.advanceTimeBy(400)
        ui.onNodeWithText("Meal 4").assertExists()
        dragTo(5)
        ui.onNodeWithText("Meal 5").assertExists()
        strip.performTouchInput { up() }
        day(5).assertIsSelected()
        ui.onNodeWithText("Meal 5").assertExists()
        // A tap still opens a day.
        day(1).performClick()
        ui.onNodeWithText("Meal 1").assertExists()
        day(1).assertIsSelected()
    }

    @Test
    fun aFingerAtTheRowsEndKeepsGoingToEarlierDays() {
        ui.mainClock.autoAdvance = false
        strip.performTouchInput {
            down(dayCenter(0))
            moveTo(dayCenter(3))
            moveTo(Offset(left + 4f, centerY))
        }
        fun open() = (0L..40L).filter { ui.onAllNodesWithText("Meal $it").fetchSemanticsNodes().isNotEmpty() }
        val seen = (1..120).flatMap {
            ui.mainClock.advanceTimeByFrame()
            ui.waitForIdle()
            open()
        }.distinct()
        Assert.assertTrue("$seen", seen.max() >= 10)
        Assert.assertEquals("Every day on the way opens: $seen", (6L..seen.max()).toList(), seen.filter { it >= 6 })
        strip.performTouchInput { up() }
        ui.mainClock.autoAdvance = true
        ui.waitForIdle()
        val ended = open().single()
        Assert.assertTrue("$ended after $seen", ended in seen.max()..seen.max() + 1)
        day(ended).assertIsDisplayed().assertIsSelected()
        val row = strip.fetchSemanticsNode().boundsInRoot
        val left = day(ended).fetchSemanticsNode().positionInRoot.x - row.left
        val width = day(ended).fetchSemanticsNode().size.width
        Assert.assertTrue("The row rests on whole days: $left of $width", left % width <= 1f || left % width >= width - 1f)
    }

    @Test
    fun aDistantDaySlidesInAsOnePageAndQuickTapsEndOnTheLastOne() {
        fun shown() = (0L..5L).filter { ui.onAllNodesWithText("Meal $it").fetchSemanticsNodes().isNotEmpty() }
        ui.mainClock.autoAdvance = false
        day(5).performClick()
        // Only the day left behind and the chosen day appear, side by side for most of the way.
        val seen = (1..40).map {
            ui.mainClock.advanceTimeByFrame()
            ui.waitForIdle()
            shown().also { if (it.size == 2 && !java.io.File("build/previews/Diary-tapped-day.png").exists()) capture("Diary-tapped-day") }
        }
        Assert.assertEquals("$seen", setOf(listOf(0L), listOf(0L, 5L), listOf(5L)), seen.toSet())
        Assert.assertTrue("$seen", seen.count { it.size == 2 } >= 10)
        day(2).performClick()
        ui.mainClock.advanceTimeBy(80)
        day(5).performClick()
        ui.mainClock.autoAdvance = true
        ui.waitForIdle()
        day(5).assertIsSelected()
        ui.onNodeWithText("Meal 5").assertExists()
        ui.onNodeWithText("Meal 2").assertDoesNotExist()
    }

    @Test
    fun theActivityHeartLinesUpWithTheTextOfTheCards() {
        val heart = ui.onNodeWithContentDescription("Open Health Connect", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val title = ui.onNodeWithText("Activity", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val edge = ui.onNodeWithText("1,800 kcal", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.right
        val screen = ui.runOnUiThread {
            val view = ui.activity.window.decorView
            android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888)
                .also { view.draw(android.graphics.Canvas(it)) }
        }
        // Compare what is drawn, because the icon has space of its own around the heart.
        val card = screen.getPixel(heart.left.toInt() - 20, heart.center.y.toInt())
        val drawn = (heart.left.toInt()..heart.right.toInt()).filter { x ->
            (heart.top.toInt()..heart.bottom.toInt()).any { y -> screen.getPixel(x, y) != card }
        }
        val rows = (heart.top.toInt()..heart.bottom.toInt()).filter { y ->
            (heart.left.toInt()..heart.right.toInt()).any { x -> screen.getPixel(x, y) != card }
        }
        val dp = ui.activity.resources.displayMetrics.density
        Assert.assertEquals("Right edge", edge, drawn.max() + 1f, 1.5f * dp)
        Assert.assertEquals("Level with the title", title.center.y, (rows.min() + rows.max()) / 2f, 2f * dp)
    }

    @Test
    fun addingFoodAfterASwipeUsesTheDayOnScreen() {
        pages.performTouchInput { swipe(Offset(left + 24f, top + 60f), Offset(right - 24f, top + 60f)) }
        ui.reveal(ui.onNodeWithText("Quick add")).performClick()
        ui.onNodeWithText("Description").performTextInput("Snack bar")
        ui.onNodeWithText("Calories").performTextInput("202")
        ui.onNodeWithText("Add to diary").performClick()
        waitFor("Meal 1")
        ui.onNodeWithText("Yesterday").assertIsDisplayed()
        ui.onNodeWithText("Snack bar").assertExists()
        // The day stays where it was scrolled to. A tap on the tab goes to its top.
        ui.onNodeWithText("Diary").performClick()
        ui.waitForIdle()
        day(0).performClick()
        ui.onNodeWithText("Meal 0").assertExists()
        ui.onNodeWithText("Snack bar").assertDoesNotExist()
    }

    @Test
    fun daysMapToPagesAndALaterDaySitsRightAfterToday() {
        val now = LocalDate.of(2026, 12, 21)
        val days = DiaryDays(now, now)
        Assert.assertEquals(days.lastPage, days.pager.currentPage)
        Assert.assertEquals(days.lastPage + 1, days.pager.pageCount)
        for (ago in listOf(0L, 1L, 21L, 400L)) Assert.assertEquals(now.minusDays(ago), days.day(days.page(now.minusDays(ago))))
        val later = DiaryDays(now.plusDays(9), now)
        Assert.assertEquals(later.lastPage + 1, later.pager.currentPage)
        Assert.assertEquals(later.lastPage + 2, later.pager.pageCount)
        Assert.assertEquals(now.plusDays(9), later.day(later.pager.currentPage))
        Assert.assertEquals(now, later.day(later.pager.currentPage - 1))
    }
}
