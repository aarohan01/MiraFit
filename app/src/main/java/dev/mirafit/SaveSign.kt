package dev.mirafit

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

// The pages of Settings are saved without a button. A word beside the title says so after every change, and a box that was
// typed in glows too. docs/DESIGN.md says which sign belongs to which change.

/** How long a sign takes to appear, stays, and takes to go, in milliseconds. */
private const val APPEARS = 160
private const val GLOWS = 440L

/** The line that a search opened stays lit for longer, because the page still moves. */
internal const val FOUND_STAYS = 1200L
private const val GLOW_GOES = 700
private const val STAYS = 1200L
private const val REFUSAL_STAYS = 2200L
private const val WORD_GOES = 400

/** How strong the glow is at most. */
private const val GLOW = .2f

/** A field with the cursor in it. */
internal class Typing(val settle: () -> Unit) {
    var place: LayoutCoordinates? = null
}

/** What the page says about the value that was typed last. */
@Stable
internal class SaveSign {
    enum class Word(val text: String) {
        SAVED("Saved"),
        REFUSED("Not saved"),
    }

    var word by mutableStateOf<Word?>(null)
        private set

    /** Whether the word goes by itself. One about a field that is still being filled in waits for the next letter. */
    var passes by mutableStateOf(true)
        private set

    /** Tells a word from the same one before it. */
    var times by mutableIntStateOf(0)
        private set

    /** Whether a change was handed over and is not saved yet. */
    var expected by mutableStateOf(false)
        private set

    /** Whether the change could be felt already, as a switch can. */
    var felt = false
        private set

    val level = Animatable(0f)

    var typing: Typing? = null

    fun expect() {
        expected = true
        felt = false
    }

    /** The change that is on its way was felt when it was made, so its word comes without a vibration. */
    fun wasFelt() {
        if (expected) felt = true
    }

    /** Nobody is there to see the sign. */
    fun forget() {
        expected = false
    }

    /** Whether the diary was saved with it, or nothing came of it. */
    fun arrived(saved: Boolean) {
        expected = false
        if (saved) say(Word.SAVED)
    }

    /** What was typed is what the diary has already. */
    fun unchanged() {
        felt = false
        say(Word.SAVED)
    }

    fun refuse(left: Boolean) {
        felt = false
        say(Word.REFUSED, left)
    }

    /** The value that was refused is being changed. */
    fun forgetRefusal() {
        if (word == Word.REFUSED) word = null
    }

    fun gone() {
        word = null
    }

    private fun say(next: Word, passing: Boolean = true) {
        word = next
        passes = passing
        times++
    }
}

internal val LocalSaveSign = staticCompositionLocalOf { SaveSign() }

/** The same [change], and the page says once it is saved. For every page that is saved without a button. */
@Composable
internal fun saidBy(change: ((Diary) -> Diary) -> Unit): ((Diary) -> Diary) -> Unit {
    val sign = LocalSaveSign.current
    return { edit ->
        sign.expect()
        change(edit)
    }
}

/** Waits until what was changed is in the diary [d], which is [settled] when no change is on its way, and then says so. */
@Composable
internal fun ShowSaves(sign: SaveSign, d: Diary, settled: Boolean) {
    val haptics = LocalHaptics.current
    val focus = LocalFocusManager.current
    val still = LocalMotion.current.now == Motion.OFF
    val before = remember { arrayOf(d) }
    LaunchedEffect(d, settled, sign.expected) {
        if (sign.expected && settled) sign.arrived(d !== before[0])
        if (!sign.expected) before[0] = d
    }
    LaunchedEffect(sign.times, sign.word) {
        val word = sign.word ?: return@LaunchedEffect sign.level.snapTo(0f)
        if (sign.passes && !sign.felt) haptics.play(if (word == SaveSign.Word.SAVED) Feel.DONE else Feel.FAILED)
        if (still) sign.level.snapTo(1f) else sign.level.animateTo(1f, tween(APPEARS))
        if (!sign.passes) return@LaunchedEffect
        delay(if (word == SaveSign.Word.SAVED) STAYS else REFUSAL_STAYS)
        if (!still) sign.level.animateTo(0f, tween(WORD_GOES))
        sign.gone()
    }
    // Closing the keyboard ends the typing, as Enter does.
    val keyboard = keyboardShown()
    LaunchedEffect(sign) {
        snapshotFlow { keyboard.value }.drop(1).collect { open -> if (!open && sign.typing != null) focus.clearFocus() }
    }
}

/** The word at the right of the title. It takes no room, so nothing moves when it comes. */
@Composable
internal fun SavedWord(sign: SaveSign) {
    val word = sign.word ?: return
    val c = MaterialTheme.colorScheme
    Box(
        Modifier.layout { measurable, constraints ->
                val word = measurable.measure(constraints.copy(minWidth = 0, maxWidth = Constraints.Infinity))
                layout(0, word.height) { word.place(-word.width, 0) }
            }
            .graphicsLayer { alpha = sign.level.value }
            .background(c.background)
            .padding(start = 8.dp),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Text(
            word.text,
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            fontSize = TextSize.SMALL,
            lineHeight = TextSize.SMALL_LINE,
            color = if (word == SaveSign.Word.SAVED) c.onSurfaceVariant else intakeColor(Intake.APPROACHING),
            maxLines = 1,
        )
    }
}

/**
 * A tap anywhere but in the field with the cursor ends the typing there. What was typed is handed over before the tap
 * does something, so that a button or a choice comes after it.
 */
@Composable
internal fun Modifier.endsTyping(sign: SaveSign): Modifier {
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val here = remember { arrayOfNulls<LayoutCoordinates>(1) }
    return onGloballyPositioned { here[0] = it }.pointerInput(sign) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val field = sign.typing ?: return@awaitEachGesture
            val finger = here[0]?.takeIf { it.isAttached }?.localToRoot(down.position) ?: return@awaitEachGesture
            if (field.place?.takeIf { it.isAttached }?.boundsInRoot()?.contains(finger) == true) return@awaitEachGesture
            while (true) {
                val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
                // The page is being scrolled.
                if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) return@awaitEachGesture
                if (change.changedToUpIgnoreConsumed()) break
            }
            field.settle()
            scope.launch {
                // Another field may take the cursor, and then the keyboard stays.
                repeat(2) { withFrameNanos {} }
                if (sign.typing === field) focus.clearFocus()
            }
        }
    }
}

/** The light behind a field, which comes and goes with every new number of [times]. */
@Composable
internal fun rememberGlow(times: Int, stays: Long = GLOWS): () -> Float {
    val glow = remember { Animatable(0f) }
    val still = LocalMotion.current.now == Motion.OFF
    LaunchedEffect(times) {
        if (times == 0) return@LaunchedEffect
        if (still) glow.snapTo(1f) else glow.animateTo(1f, tween(APPEARS))
        delay(stays)
        if (still) {
            delay(GLOW_GOES.toLong())
            glow.snapTo(0f)
        } else glow.animateTo(0f, tween(GLOW_GOES))
    }
    return { glow.value }
}

internal fun Modifier.glowing(glow: () -> Float, color: Color): Modifier = drawBehind {
    drawGlow(glow(), color)
}

internal fun DrawScope.drawGlow(now: Float, color: Color) {
    if (now > 0f) drawOutline(ControlShape.createOutline(size, layoutDirection, this), color, alpha = GLOW * now)
}
