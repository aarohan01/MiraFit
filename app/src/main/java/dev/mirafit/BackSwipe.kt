package dev.mirafit

import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedCallback
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** True on a page that only shows through behind the one in view. It can't be used before it is in front. */
internal val LocalBehind = compositionLocalOf { false }

// How far the page in view gives way while the finger is still down: to the side and smaller, as parts of the screen.
private const val ASIDE = .12f
private const val SMALLER = .08f

/** How dark the page behind is while it only shows through. */
private const val SHADE = .4f

/**
 * Shows the page in view, and behind it the one [below] while a finger swipes back from the edge of the screen. Once
 * the finger lets go, [back] leads there. Where [below] is null, or nothing should move, only [back] happens.
 *
 * The page behind is only there during the swipe. It can't be touched or read aloud, and it doesn't take the way back
 * for itself. After the swipe the same page is in front, so that nothing is built twice.
 *
 * [page] and [below] are asked at the moment of the swipe, so they have to read the state itself.
 */
@Composable
internal fun <T : Any> BackSwipes(
    page: () -> T,
    below: () -> T?,
    on: Boolean,
    back: () -> Unit,
    content: @Composable (T) -> Unit,
) {
    val scope = rememberCoroutineScope()
    // Kept, because what is typed on a page is kept under the number of its place.
    val front = rememberSaveable { mutableIntStateOf(0) }
    val swipe = remember { BackSwipe<T>(scope, front) }
    val moves = moves()
    SideEffect {
        swipe.page = page
        swipe.below = { if (moves) below() else null }
        swipe.back = back
        swipe.isEnabled = on
    }
    val owner = LocalLifecycleOwner.current
    val dispatcher = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
    DisposableEffect(swipe, owner, dispatcher) {
        dispatcher.addCallback(owner, swipe)
        onDispose { swipe.remove() }
    }
    val nowhere = remember(owner) { Nowhere(owner) }
    val behind = swipe.behind
    val round = corners.cards * 2
    Box(
        Modifier.fillMaxSize()
            .onPlaced { swipe.placed = it }
            .then(if (behind == null) Modifier else Modifier.pointerInput(Unit) { untouched() })
    ) {
        val pages = listOfNotNull(behind?.let { front.intValue + 1 to it }, front.intValue to page())
        for ((place, shown) in pages) key(place) {
            val under = place != front.intValue
            val look =
                if (under) Modifier.shaded(swipe).clearAndSetSemantics {}
                else if (behind != null) Modifier.givingWay(swipe, round, MaterialTheme.colorScheme.background)
                else Modifier
            Box(look.fillMaxSize()) {
                CompositionLocalProvider(
                    LocalBehind provides under,
                    LocalOnBackPressedDispatcherOwner provides
                        if (under) nowhere else checkNotNull(LocalOnBackPressedDispatcherOwner.current),
                ) {
                    content(shown)
                }
            }
        }
    }
}

/** Where a page behind another one asks for the way back. It never gets it. */
private class Nowhere(owner: LifecycleOwner) : OnBackPressedDispatcherOwner, LifecycleOwner by owner {
    override val onBackPressedDispatcher = OnBackPressedDispatcher()
}

/** One swipe back after the other. */
@Stable
private class BackSwipe<T : Any>(private val scope: CoroutineScope, private val front: MutableIntState) :
    OnBackPressedCallback(false) {
    lateinit var page: () -> T
    lateinit var below: () -> T?
    lateinit var back: () -> Unit
    var placed: LayoutCoordinates? = null

    /** The page that shows through. */
    var behind by mutableStateOf<T?>(null)
        private set

    /** How far the finger pulled the page in view, from 0 to 1. */
    var pulled by mutableFloatStateOf(0f)
        private set

    /** How far that page is out of the way after the finger let go, from 0 to 1. */
    var gone by mutableFloatStateOf(0f)
        private set

    /** The side that the page moves to: 1 to the right, -1 to the left. */
    var way by mutableFloatStateOf(1f)
        private set

    /** The whole screen, measured from the corner of the pages. They can lie inside its margins. */
    var screen by mutableStateOf(Rect.Zero)
        private set

    private var settling: Job? = null

    /** The page that the finger let go of, while it moves out of the way. */
    private var leaving: T? = null

    override fun handleOnBackStarted(backEvent: BackEventCompat) {
        finish()
        val at = placed?.takeIf { it.isAttached } ?: return
        screen = Rect(-at.positionInRoot(), at.findRootCoordinates().size.toSize())
        way = if (backEvent.swipeEdge == BackEventCompat.EDGE_RIGHT) -1f else 1f
        behind = below()
    }

    override fun handleOnBackProgressed(backEvent: BackEventCompat) {
        if (leaving == null) pulled = 1 - (1 - backEvent.progress) * (1 - backEvent.progress)
    }

    override fun handleOnBackCancelled() {
        if (behind == null || leaving != null) return
        settling = scope.launch {
            animate(pulled, 0f, animationSpec = tween(NORMAL, easing = LinearOutSlowInEasing)) { value, _ -> pulled = value }
            rest()
        }
    }

    override fun handleOnBackPressed() {
        finish()
        if (behind == null) return back()
        leaving = page()
        settling = scope.launch {
            animate(0f, 1f, animationSpec = tween(NORMAL, easing = FastOutLinearInEasing)) { value, _ -> gone = value }
            finish()
        }
    }

    /** Is there at once, wherever the last swipe has got to. */
    private fun finish() {
        settling?.cancel()
        val left = leaving
        val next = behind
        if (left != null) {
            leaving = null
            // Something else, such as a tap on a widget, can have changed the page in the meantime.
            if (page() == left) back()
            if (page() == next) front.intValue++
        }
        if (settling != null) rest()
    }

    private fun rest() {
        settling = null
        behind = null
        pulled = 0f
        gone = 0f
    }
}

/** The page behind gets brighter as the one in front leaves. */
private fun Modifier.shaded(swipe: BackSwipe<*>) = drawWithContent {
    drawContent()
    drawRect(Color.Black, swipe.screen.topLeft, swipe.screen.size, alpha = SHADE * (1 - swipe.gone))
}

/** The page in front follows the finger as a card, and then leaves the screen on that side. */
private fun Modifier.givingWay(swipe: BackSwipe<*>, round: Int, color: Color) = graphicsLayer {
        val screen = swipe.screen
        val small = 1 - SMALLER * swipe.pulled
        scaleX = small
        scaleY = small
        if (size.width > 0 && size.height > 0)
            transformOrigin = TransformOrigin(screen.center.x / size.width, screen.center.y / size.height)
        val aside = ASIDE * swipe.pulled
        translationX = swipe.way * screen.width * (aside + (1 - aside) * swipe.gone)
        shape = ScreenCard(screen, round * swipe.pulled)
        clip = true
    }
    .drawBehind { drawRect(color, swipe.screen.topLeft, swipe.screen.size) }

/** A card as large as the whole screen, also around a page inside its margins. */
private class ScreenCard(private val screen: Rect, private val round: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) =
        Outline.Rounded(RoundRect(screen, CornerRadius(with(density) { round.dp.toPx() })))
}

/** Nothing on the pages can be tapped while they move. */
private suspend fun PointerInputScope.untouched() = awaitPointerEventScope {
    while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
}
