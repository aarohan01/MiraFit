package dev.mirafit

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.ComposeTestRule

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
