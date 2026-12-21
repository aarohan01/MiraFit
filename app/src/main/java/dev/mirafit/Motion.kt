package dev.mirafit

import androidx.compose.animation.core.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import java.time.LocalDate

enum class Motion(val label: String, val enterMillis: Int, val distanceDp: Float) {
    SUBTLE("Subtle", 145, 8f),
    REDUCED("Reduced", 90, 0f),
    OFF("Off", 0, 0f),
}

data class MotionLook(val value: Motion, val change: (Motion) -> Unit)

val LocalMotion = compositionLocalOf { MotionLook(Motion.SUBTLE) {} }

@Composable
fun MotionSettings() {
    val look = LocalMotion.current
    Text("App motion", style = MaterialTheme.typography.titleMedium)
    Chips(Motion.entries.map { it.label }, look.value.ordinal) { look.change(Motion.entries[it]) }
    Hint(
        when (look.value) {
            Motion.SUBTLE -> "Quick, gentle screen and tap effects."
            Motion.REDUCED -> "Short fades only, with no screen movement."
            Motion.OFF -> "No additional app motion. Android may still animate system controls."
        }
    )
}

// Only animate the entering content. Do not leave an old interactive screen composed
// (would duplicate callbacks, focus, launchers and accessibility nodes).
@Composable
fun Modifier.enterMotion(destination: Any): Modifier {
    val motion = LocalMotion.current.value
    if (motion == Motion.OFF) return this
    val distance = with(LocalDensity.current) { motion.distanceDp.dp.toPx() }
    val phase = remember(destination, motion) { Animatable(0f) }
    LaunchedEffect(phase) {
        phase.animateTo(1f, tween(motion.enterMillis, easing = LinearOutSlowInEasing))
    }
    return graphicsLayer {
        alpha = .91f + .09f * phase.value
        translationY = distance * (1f - phase.value)
    }
}

@Composable
internal fun Modifier.diaryDayMotion(date: LocalDate, direction: Int): Modifier {
    val motion = LocalMotion.current.value
    if (motion == Motion.OFF) return this
    val distance = with(LocalDensity.current) {
        if (motion == Motion.SUBTLE) 28.dp.toPx() * direction else 0f
    }
    val phase = remember { Animatable(1f) }
    var lastDate by remember { mutableStateOf(date) }
    LaunchedEffect(date, direction, motion) {
        val swiped = lastDate != date && direction != 0
        lastDate = date
        if (swiped) {
            phase.snapTo(0f)
            phase.animateTo(
                1f,
                tween(if (motion == Motion.SUBTLE) 200 else motion.enterMillis, easing = FastOutSlowInEasing),
            )
        } else {
            phase.snapTo(1f)
        }
    }
    return graphicsLayer {
        alpha = 0.88f + 0.12f * phase.value
        translationX = distance * (1f - phase.value)
    }
}

// Visual feedback only: action callbacks still fire immediately on release, never
// after a delay. The modifier does not alter measured tap target dimensions.
@Composable
fun Modifier.pressMotion(interaction: MutableInteractionSource): Modifier {
    if (LocalMotion.current.value != Motion.SUBTLE) return this
    val pressed by interaction.collectIsPressedAsState()
    val scale =
        animateFloatAsState(
            if (pressed) .965f else 1f,
            tween(if (pressed) 70 else 110, easing = FastOutSlowInEasing),
            label = "press",
        )
    return graphicsLayer {
        scaleX = scale.value
        scaleY = scale.value
    }
}

@Composable
fun smoothProgress(target: Float): Float {
    if (LocalMotion.current.value != Motion.SUBTLE) return target
    return animateFloatAsState(target, tween(160, easing = FastOutSlowInEasing), label = "intake")
        .value
}
