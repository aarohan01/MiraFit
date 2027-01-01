package dev.mirafit

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * A row that a left swipe removes. The row moves over its card and uncovers a bin. Halfway the phone vibrates and
 * the bin turns red and says [label], and from then on letting go removes the row. A quick flick never gets there.
 * Then the row leaves and the rows below move up. With [asks], [remove] opens a question instead, so the row goes
 * back to its place. Only a left swipe that starts on the row is taken, so a right swipe still reaches the Diary's
 * day pages and vertical drags still scroll. [content] gets the same way to delete for its menu, and a row that
 * [arrives] in a list in view, as after Undo, unfolds there. While it is not [on], the row stays where it is.
 */
@Composable
fun SwipeRow(
    remove: () -> Unit,
    label: String = "Delete",
    asks: Boolean = false,
    modifier: Modifier = Modifier,
    arrives: Boolean = false,
    on: Boolean = true,
    content: @Composable (delete: () -> Unit) -> Unit,
) {
    val moves = moves()
    var x by remember { mutableFloatStateOf(0f) }
    var height by remember { mutableFloatStateOf(if (arrives && moves) 0f else 1f) }
    var width by remember { mutableIntStateOf(0) }
    var ready by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val animated by rememberUpdatedState(moves)
    val action by rememberUpdatedState(remove)
    val haptics = LocalHaptics.current
    val question by rememberUpdatedState(asks)
    val swipes by rememberUpdatedState(on)
    val returning = remember { arrayOfNulls<Job>(1) }
    val room = LocalRowRoom.current.calculateEndPadding(LocalLayoutDirection.current)
    val turning = remember { arrayOfNulls<Job>(1) }
    suspend fun slide(to: Float, time: Int) {
        if (animated) animate(x, to, animationSpec = tween(time, easing = FastOutSlowInEasing)) { value, _ -> x = value }
        else x = to
    }
    LaunchedEffect(Unit) {
        if (height == 0f) animate(0f, 1f, animationSpec = tween(NORMAL)) { value, _ -> height = value }
    }
    suspend fun leave() {
        try {
            slide(-width.toFloat(), NORMAL)
            if (animated) animate(1f, 0f, animationSpec = tween(QUICK)) { value, _ -> height = value }
        } finally {
            // Leaving the page in the middle of it still removes the row.
            action()
        }
        // A row that is still here was refused, so it comes back.
        delay(1500)
        height = 1f
        ready = false
        leaving = false
        slide(0f, NORMAL)
    }
    fun delete() {
        if (leaving) return
        if (question) return action()
        leaving = true
        returning[0]?.cancel()
        scope.launch { leave() }
    }
    Box(
        modifier.fillMaxWidth()
            .onSizeChanged { width = it.width }
            .then(
                if (height == 1f) Modifier
                else Modifier.clipToBounds().layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints)
                    layout(placeable.width, (placeable.height * height).roundToInt()) { placeable.place(0, 0) }
                }
            )
    ) {
        if (x < 0)
            RemovalHint(
                label,
                ready,
                Modifier.matchParentSize().padding(end = room).graphicsLayer { alpha = height * (-x / HINT_DISTANCE.toPx()).coerceAtMost(1f) },
            )
        Box(
            Modifier.fillMaxWidth()
                .offset { IntOffset(x.roundToInt(), 0) }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (!swipes) return@awaitEachGesture
                        var moved = Offset.Zero
                        while (moved.x > -viewConfiguration.touchSlop) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                            if (change == null || !change.pressed || change.isConsumed || leaving)
                                return@awaitEachGesture
                            moved += change.positionChange()
                            val slop = viewConfiguration.touchSlop
                            if (moved.x >= slop || abs(moved.y) >= slop) return@awaitEachGesture
                            if (moved.x <= -slop) change.consume()
                        }
                        returning[0]?.cancel()
                        var removes = false
                        try {
                            val released = horizontalDrag(down.id) { change ->
                                x = (x + change.positionChange().x).coerceIn(-size.width.toFloat(), 0f)
                                change.consume()
                                if (x > -size.width / 2f) {
                                    turning[0]?.cancel()
                                    turning[0] = null
                                    if (ready) haptics.play(Feel.DISARMED)
                                    ready = false
                                } else if (turning[0] == null)
                                    turning[0] = scope.launch {
                                        delay(FLICK_TIME)
                                        ready = true
                                        haptics.play(Feel.ARMED)
                                    }
                            }
                            removes = released && ready
                        } finally {
                            turning[0]?.cancel()
                            turning[0] = null
                            if (removes && !question) {
                                delete()
                            } else {
                                ready = false
                                returning[0] = scope.launch { slide(0f, NORMAL) }
                                if (removes) action()
                            }
                        }
                    }
                }
                .background(MaterialTheme.colorScheme.surface, CardShape)
        ) {
            content(::delete)
        }
    }
}

/** How far a row moves until the bin behind it is fully in sight. */
private val HINT_DISTANCE = 80.dp

/** How long a finger has to stay beyond the middle of the row, in milliseconds. A flick is over before that. */
private const val FLICK_TIME = 100L

/** The bin that a moving row uncovers, on the card itself. Its [label] joins it once there is room for both. */
@Composable
private fun RemovalHint(label: String, ready: Boolean, modifier: Modifier) {
    val c = MaterialTheme.colorScheme
    val animated = moves()
    val turned by animateFloatAsState(if (ready) 1f else 0f, if (animated) tween(QUICK) else snap(), label = "swipe bin")
    Row(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.End),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // A large word would still be half covered by the row.
        if (LocalDensity.current.fontScale <= 1.2f)
            Text(
                label,
                Modifier.graphicsLayer { alpha = turned },
                color = c.error,
                fontSize = TextSize.SMALL,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        Glyph(R.drawable.ic_trash, size = 18, tint = lerp(c.onSurfaceVariant, c.error, turned))
    }
}

/** A brief Undo for a list that is still being edited, where nothing has been saved yet. */
@Stable
internal class RemovalNotice {
    private class Removed(val message: String, val restore: () -> Unit)

    private val host = SnackbarHostState()
    private var removed by mutableStateOf<Removed?>(null)

    val showing
        get() = removed != null

    fun show(message: String, restore: () -> Unit) {
        removed = Removed(message, restore)
    }

    /** Keeps the notice alive while a page inside the editor covers it. */
    @Composable
    fun Watch() {
        LaunchedEffect(removed) {
            val notice = removed ?: return@LaunchedEffect
            val result =
                host.showSnackbar(notice.message, "Undo", withDismissAction = true, duration = SnackbarDuration.Long)
            if (removed === notice) {
                removed = null
                if (result == SnackbarResult.ActionPerformed) notice.restore()
            }
        }
    }

    /** The notice lies over what is above it, so that the page keeps its size. */
    @Composable
    fun Host() {
        if (LocalBehind.current) return
        SnackbarHost(
            host,
            Modifier.layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                layout(placeable.width, 0) { placeable.place(0, -placeable.height) }
            },
        )
    }
}
