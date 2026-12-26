package dev.mirafit

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.time.LocalDate

/** Waits for something in the database. That can't tell the screen to go on, so this lets the screen finish first. */
internal fun ComposeTestRule.waitForSave(saved: () -> Boolean) = waitUntil(20000) {
    waitForIdle()
    saved()
}

/**
 * Scrolls the screen to [node]. performScrollTo only moves the nearest scroller, which inside a
 * report or a Diary day is the sideways page swipe.
 */
internal fun ComposeTestRule.reveal(node: SemanticsNodeInteraction): SemanticsNodeInteraction {
    // The bars above a page are always in view.
    if (!hasAnyAncestor(hasScrollAction()).matches(node.fetchSemanticsNode())) return node
    val pages = hasTestTag("Report pages") or hasTestTag("Diary day navigation")
    if (!hasAnyAncestor(pages).matches(node.fetchSemanticsNode())) return node.performScrollTo()
    val screen = onNode(
        SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange) and hasAnyDescendant(pages)
    )
    val view = screen.fetchSemanticsNode()
    val target = node.fetchSemanticsNode()
    val middle = target.positionInRoot.y + target.size.height / 2f
    screen.performSemanticsAction(SemanticsActions.ScrollBy) {
        it(0f, middle - view.positionInRoot.y - view.size.height / 2f)
    }
    waitForIdle()
    return node
}

/**
 * Pulls this row to the left by [distance] and lets go after [hold] milliseconds. Beyond the middle of the row that
 * deletes it, but not when the finger leaves at once.
 */
internal fun SemanticsNodeInteraction.pull(distance: Dp = 240.dp, hold: Long = 200) = performTouchInput {
    down(center)
    repeat(12) { moveBy(Offset(-distance.toPx() / 12, 0f)) }
    if (hold > 0) advanceEventTime(hold)
    up()
}

/** Answers the question that comes before a food leaves Kitchen. */
internal fun ComposeTestRule.confirmDelete(name: String) {
    waitUntil(20000) { onAllNodesWithText("Delete $name?").fetchSemanticsNodes().isNotEmpty() }
    waitForIdle()
    onNode(hasText("Delete") and hasClickAction()).performClick()
}

/** The dates that Reports shows for a period that ends today, or [pages] later. */
internal fun reportLabel(
    period: ReportPeriod,
    style: ReportDates = ReportDates.ROLLING,
    pages: Long = 0,
): String {
    val today = LocalDate.now()
    val (start, end) = period.dates(period.advance(today, pages, style), today, style)
    return reportDateLabel(period, style, start, end)
}
