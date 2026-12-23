package dev.mirafit

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * A row that a left swipe removes. Only a left swipe that starts on the row is taken, so a right
 * swipe still reaches the Diary's day pages and vertical drags still scroll.
 */
@Composable
fun SwipeRow(enabled: Boolean = true, remove: () -> Unit, content: @Composable () -> Unit) {
    var drag by remember { mutableFloatStateOf(0f) }
    var held by remember { mutableStateOf(false) }
    val animated = LocalMotion.current.value == Motion.SUBTLE
    val x by animateFloatAsState(drag, if (held || !animated) snap() else tween(160), label = "swipe row")
    val action by rememberUpdatedState(remove)
    val haptics by rememberUpdatedState(LocalHapticFeedback.current)
    // Only a row on the move is cut off, so a button at its edge keeps its whole touch area.
    Box(Modifier.fillMaxWidth().then(if (x < 0) Modifier.clip(CardShape) else Modifier)) {
        if (x < 0)
            Box(
                Modifier.matchParentSize()
                    .background(MaterialTheme.colorScheme.errorContainer)
                    .padding(end = 12.dp),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Icon(Icons.Default.Delete, null, tint = MaterialTheme.colorScheme.onErrorContainer)
            }
        Box(
            Modifier.fillMaxWidth()
                .offset { IntOffset(x.roundToInt(), 0) }
                .then(
                    if (enabled)
                        Modifier.pointerInput(Unit) {
                            val threshold = 80.dp.toPx()
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                var moved = Offset.Zero
                                while (moved.x > -viewConfiguration.touchSlop) {
                                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                                    if (change == null || !change.pressed || change.isConsumed)
                                        return@awaitEachGesture
                                    moved += change.positionChange()
                                    val slop = viewConfiguration.touchSlop
                                    if (moved.x >= slop || abs(moved.y) >= slop) return@awaitEachGesture
                                    if (moved.x <= -slop) change.consume()
                                }
                                held = true
                                try {
                                    val released = horizontalDrag(down.id) { change ->
                                        val before = drag
                                        drag = (drag + change.positionChange().x).coerceIn(-threshold * 1.5f, 0f)
                                        change.consume()
                                        // Letting go now deletes.
                                        if (before > -threshold && drag <= -threshold)
                                            haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                                    }
                                    if (released && drag <= -threshold) action()
                                } finally {
                                    held = false
                                    drag = 0f
                                }
                            }
                        }
                    else Modifier
                )
                .background(MaterialTheme.colorScheme.surface, CardShape)
        ) {
            content()
        }
    }
}

/** A brief Undo for a list that is still being edited, where nothing has been saved yet. */
@Stable
internal class RemovalNotice {
    private class Removed(val message: String, val restore: () -> Unit)

    private val host = SnackbarHostState()
    private var removed by mutableStateOf<Removed?>(null)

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

    @Composable fun Host() = SnackbarHost(host)
}
