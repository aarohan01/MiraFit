package dev.mirafit

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

// Everything that moves takes one of these times, in milliseconds.

/** What answers a finger: a press, a mark that follows it, and a short fade. */
internal const val QUICK = 100

/** What opens, closes, or comes into view. */
internal const val NORMAL = 200

/** What travels far: a day, a period, or the bar of a goal. */
internal const val SLIDE = 300

enum class Motion(val label: String, val enterMillis: Int) {
    SUBTLE("Subtle", NORMAL),
    REDUCED("Reduced", QUICK),
    OFF("Off", 0),
}

/** The [value] chosen in Settings. While the phone removes all animations, [still] is true and nothing moves at all. */
data class MotionLook(val value: Motion, val still: Boolean = false, val change: (Motion) -> Unit) {
    val now: Motion
        get() = if (still) Motion.OFF else value
}

val LocalMotion = compositionLocalOf { MotionLook(Motion.SUBTLE) {} }

/** Whether things move from one place to another now. Reduced only fades them, and Off does neither. */
@Composable internal fun moves(): Boolean = LocalMotion.current.now == Motion.SUBTLE

/** Whether Android's setting "Remove animations" is on. */
@Composable
internal fun phoneStandsStill(): Boolean {
    val scope = rememberCoroutineScope()
    return scope.coroutineContext[MotionDurationScale]?.scaleFactor == 0f
}

@Composable
fun MotionSettings() {
    val look = LocalMotion.current
    Subheading("Motion")
    Chips(Motion.entries.map { it.label }, look.value.ordinal) { look.change(Motion.entries[it]) }
    Hint(
        if (look.still) "Your phone removes all animations, so nothing moves here either."
        else
            when (look.value) {
                Motion.SUBTLE -> "Quick, gentle movement when screens open and when you tap."
                Motion.REDUCED -> "Short fades only. Screens don’t move."
                Motion.OFF -> "No motion added by MiraFit. Android may still move its own controls."
            }
    )
}

/** Where a page comes from: [x] and [y] in dp from its place, and how much of it can be seen at the start. */
internal enum class From(val x: Float, val y: Float, val alpha: Float) {
    /** Another tab, or another list on the same page. */
    BELOW(0f, 8f, .91f),

    /** A page that was opened from this one. */
    DEEPER(44f, 0f, .4f),

    /** The page that the way back leads to. */
    BACK(-44f, 0f, .4f),

    /** A page that covers the whole screen. */
    WHOLE(0f, 60f, .4f),

    /** What was below such a page. */
    UNDER(0f, -24f, .4f),
}

// Only animate the entering content. Do not leave an old interactive screen composed
// (would duplicate callbacks, focus, launchers and accessibility nodes). Only a swipe
// back shows two pages, and BackSwipes keeps the one behind out of reach.
@Composable
internal fun Modifier.enterMotion(destination: Any, from: From? = From.BELOW): Modifier {
    val motion = LocalMotion.current.now
    // A page that showed through behind another one is in its place already.
    val behind = LocalBehind.current
    val way = remember(destination) { from.takeIf { !behind } }
    if (motion == Motion.OFF || way == null) return this
    val phase = remember(destination, motion) { Animatable(0f) }
    LaunchedEffect(phase) {
        phase.animateTo(1f, tween(motion.enterMillis, easing = LinearOutSlowInEasing))
    }
    return graphicsLayer {
        alpha = way.alpha + (1f - way.alpha) * phase.value
        if (motion == Motion.SUBTLE) {
            translationX = way.x.dp.toPx() * (1f - phase.value)
            translationY = way.y.dp.toPx() * (1f - phase.value)
        }
    }
}

/** The way to [page], which lies [depth] pages deep, from the one before it. The [first] page has its own. */
@Composable
internal fun rememberWay(page: Any?, depth: Int, first: From?): From? {
    val before = remember { arrayOfNulls<Pair<Any?, Int>>(1) }
    val last = before[0]
    SideEffect { before[0] = page to depth }
    return when {
        last == null -> first
        depth < last.second -> From.BACK
        depth > last.second || page != last.first -> From.DEEPER
        else -> From.BELOW
    }
}

/**
 * Unfolds the [body] below what opened it, and folds it away again. It is there at once on a page that starts with it
 * open, unless it was not [opened] yet. The space above the body belongs into it, so that nothing jumps.
 */
@Composable
internal fun Fold(
    open: Boolean,
    modifier: Modifier = Modifier,
    opened: Boolean = open,
    body: @Composable ColumnScope.() -> Unit,
) {
    val motion = LocalMotion.current.now
    if (motion == Motion.OFF) {
        if (open) Column(modifier.fillMaxWidth(), content = body)
        return
    }
    val shown = remember { MutableTransitionState(opened) }
    shown.targetState = open
    val slides = motion == Motion.SUBTLE
    AnimatedVisibility(
        shown,
        modifier.fillMaxWidth(),
        enter =
            if (slides) expandVertically(tween(NORMAL), Alignment.Top) + fadeIn(tween(NORMAL))
            else fadeIn(tween(QUICK)),
        exit =
            if (slides) shrinkVertically(tween(NORMAL), Alignment.Top) + fadeOut(tween(NORMAL))
            else ExitTransition.None,
    ) {
        Column(Modifier.fillMaxWidth(), content = body)
    }
}

/** Tells a row that joins a list in view from the rows that the list began with. */
@Composable
internal fun rememberArrivals(): () -> Boolean {
    val begun = remember { booleanArrayOf(false) }
    SideEffect { begun[0] = true }
    return remember { { begun[0] } }
}

/** Scrolls to the top, or is there at once when nothing should move. */
internal suspend fun ScrollState.toTop(moves: Boolean) {
    if (moves) animateScrollTo(0) else scrollTo(0)
}

// Visual feedback only: action callbacks still fire immediately on release, never
// after a delay. The modifier does not alter measured tap target dimensions.
@Composable
fun Modifier.pressMotion(interaction: MutableInteractionSource): Modifier {
    if (!moves()) return this
    val pressed by interaction.collectIsPressedAsState()
    val scale = animateFloatAsState(if (pressed) .965f else 1f, tween(QUICK, easing = FastOutSlowInEasing), label = "press")
    return graphicsLayer {
        scaleX = scale.value
        scaleY = scale.value
    }
}

/** How full the bars of a day were when they were last in view. After a meal was logged they grow from there. */
internal val LocalFills = staticCompositionLocalOf<MutableMap<String, Float>?> { null }

/** The part of a bar with this [name] that is filled. It grows or shrinks to [target]. */
@Composable
internal fun smoothProgress(name: String, target: Float): Float {
    val fills = LocalFills.current
    val fill = remember(fills) { Animatable(fills?.get(name) ?: target) }
    val moves = moves()
    LaunchedEffect(fill, target) {
        fills?.put(name, target)
        if (fill.value == target) return@LaunchedEffect
        if (moves) fill.animateTo(target, tween(SLIDE, easing = FastOutSlowInEasing)) else fill.snapTo(target)
    }
    return if (moves) fill.value else target
}

/** An amount on its way to [target], for [body] to write. It starts there, and counts when it changes, as fast as the bars. */
@Composable
internal fun Counting(target: Double, body: @Composable (Double) -> Unit) {
    val end = target.toFloat()
    val amount = remember { Animatable(end) }
    val moves = moves()
    LaunchedEffect(end) {
        if (amount.value == end) return@LaunchedEffect
        if (moves) amount.animateTo(end, tween(SLIDE, easing = FastOutSlowInEasing)) else amount.snapTo(end)
    }
    body(if (!moves || amount.value == end) target else amount.value.toDouble())
}

/** The color of a bar or a text that changes with an amount. It fades to [target] while the amount counts. */
@Composable
internal fun fadingColor(target: Color): Color =
    if (LocalMotion.current.now == Motion.OFF) target
    else animateColorAsState(target, tween(SLIDE), label = "amount").value

/** Lets an amount fade in once it is [known], in place of the dash before. */
@Composable
internal fun Modifier.appears(known: Boolean): Modifier {
    if (LocalMotion.current.now == Motion.OFF) return this
    val shown = animateFloatAsState(if (known) 1f else 0f, tween(SLIDE), label = "known")
    return graphicsLayer { alpha = if (known) shown.value else 1f }
}

/** The short lines under tabs. Each tab tells where its line belongs, and the line slides from one to the next. */
@Stable
internal class Underline {
    internal val spots = mutableStateMapOf<Any, Offset>()

    /** The line of the tab with this [id] is at its bottom, in the middle. */
    fun of(id: Any): Modifier = Modifier.onPlaced {
        val spot = it.positionInParent() + Offset(it.size.width / 2f, it.size.height.toFloat())
        if (spots[id] != spot) spots[id] = spot
    }
}

private class Sliding(val from: Any?, val phase: Animatable<Float, AnimationVector1D>)

/** Draws the [line] under the [chosen] tab. This belongs to the row that holds the tabs. */
@Composable
internal fun Modifier.underlined(line: Underline, chosen: Any?, width: Dp, color: Color): Modifier {
    val before = remember { arrayOfNulls<Any>(1) }
    val way = remember(chosen) { Sliding(before[0], Animatable(if (before[0] == null) 1f else 0f)) }
    SideEffect { before[0] = chosen }
    val moves = moves()
    LaunchedEffect(way) { way.phase.animateTo(1f, tween(NORMAL, easing = FastOutSlowInEasing)) }
    return drawWithContent {
        drawContent()
        val to = chosen?.let { line.spots[it] } ?: return@drawWithContent
        val from = way.from?.let { line.spots[it] } ?: to
        val spot = if (moves) lerp(from, to, way.phase.value) else to
        val size = Size(width.toPx(), 2.5.dp.toPx())
        drawRoundRect(color, Offset(spot.x - size.width / 2, spot.y - size.height), size, CornerRadius(2.dp.toPx()))
    }
}

/** Turns when something takes longer than half a second. Most changes are saved before that, and then nothing flickers. */
@Composable
internal fun Busy(busy: Boolean) {
    var long by remember { mutableStateOf(false) }
    LaunchedEffect(busy) {
        long = false
        if (busy) {
            delay(500)
            long = true
        }
    }
    if (busy && long) CircularProgressIndicator(Modifier.size(20.dp))
}
