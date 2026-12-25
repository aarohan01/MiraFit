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
    Subheading("Motion")
    Chips(Motion.entries.map { it.label }, look.value.ordinal) { look.change(Motion.entries[it]) }
    Hint(
        when (look.value) {
            Motion.SUBTLE -> "Quick, gentle movement when screens open and when you tap."
            Motion.REDUCED -> "Short fades only. Screens don’t move."
            Motion.OFF -> "No motion added by MiraFit. Android may still move its own controls."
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
