package dev.mirafit

import android.os.SystemClock
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/**
 * Everything that can be felt, with one meaning each. Plain taps, such as on a tab, a button, or an arrow, stay silent.
 * The phone decides how a [constant] of Android feels, and whether touches vibrate at all.
 */
internal enum class Feel(val constant: Int) {
    /** One step further: a day, a month, an amount, or a reading on a chart. */
    STEP(HapticFeedbackConstants.SEGMENT_TICK),

    /** A swipe brought another day or period. */
    TURN(HapticFeedbackConstants.VIRTUAL_KEY),

    /** Something was switched on, or selected. */
    ON(HapticFeedbackConstants.TOGGLE_ON),
    OFF(HapticFeedbackConstants.TOGGLE_OFF),

    /** A long press opened something. */
    HELD(HapticFeedbackConstants.LONG_PRESS),

    /** From here on, letting go does something. */
    ARMED(HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE),

    /** Letting go does nothing any more. */
    DISARMED(HapticFeedbackConstants.GESTURE_THRESHOLD_DEACTIVATE),

    /** It worked: something was saved or found. */
    DONE(HapticFeedbackConstants.CONFIRM),

    /** It didn't work. */
    FAILED(HapticFeedbackConstants.REJECT),
}

/** The shortest time between two steps, in milliseconds. Closer together they feel like one long buzz. */
private const val STEP_GAP = 80L

/** Vibrates while it is [on]. [keep] saves that choice, and [vibrate] passes a [Feel] on to the phone. */
@Stable
internal class Haptics(on: Boolean = true, private val keep: (Boolean) -> Unit = {}, private val vibrate: (Feel) -> Unit = {}) {
    var on by mutableStateOf(on)
        private set

    private var stepped = -STEP_GAP

    fun switch(on: Boolean) {
        this.on = on
        keep(on)
    }

    fun play(feel: Feel) {
        if (!on) return
        if (feel == Feel.STEP) {
            val now = SystemClock.uptimeMillis()
            if (now - stepped < STEP_GAP) return
            stepped = now
        }
        vibrate(feel)
    }
}

/** From [MiraTheme]. Without it, nothing vibrates. */
internal val LocalHaptics = staticCompositionLocalOf { Haptics() }

/** The same [change], which can be felt. It comes first, so that the switch for vibration can be felt as well. */
@Composable
internal fun felt(change: (Boolean) -> Unit): (Boolean) -> Unit {
    val haptics = LocalHaptics.current
    val sign = LocalSaveSign.current
    return { on ->
        change(on)
        sign.wasFelt()
        haptics.play(if (on) Feel.ON else Feel.OFF)
    }
}

/** A step for every item that a finger scrolls past, also while the list runs on by itself. What MiraFit scrolls is silent. */
@Composable
internal fun FeelScroll(state: LazyListState) {
    val haptics = LocalHaptics.current
    LaunchedEffect(state, haptics) {
        var byHand = false
        launch { state.interactionSource.interactions.collect { if (it is DragInteraction.Start) byHand = true } }
        var last = state.firstVisibleItemIndex
        snapshotFlow { state.firstVisibleItemIndex to state.isScrollInProgress }.collect { (first, moving) ->
            if (byHand && first != last) haptics.play(Feel.STEP)
            last = first
            if (!moving) byHand = false
        }
    }
}

/** A step whenever a calendar shows another [month]. */
@Composable
internal fun FeelMonths(month: () -> Long) {
    val haptics = LocalHaptics.current
    LaunchedEffect(haptics) { snapshotFlow(month).drop(1).collect { haptics.play(Feel.STEP) } }
}

/** The switch for all of it in MiraFit. */
@Composable
internal fun VibrationSettings() {
    val haptics = LocalHaptics.current
    ListCard {
        add {
            SwitchRow(
                "Vibration",
                "A tick when you scroll through days and amounts, and when something is saved",
                haptics.on,
                change = haptics::switch,
            )
        }
    }
    CardNote("How strong it feels is set on your phone, under touch vibration. When that is off, MiraFit is silent too.")
}
