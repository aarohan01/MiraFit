package dev.mirafit

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlin.math.roundToInt

/**
 * How round the app is, in dp. [buttons] also stands for fields, chips, and pictures, and [cards] for
 * dialogs and sheets. The main plus button has [PlusShape] instead.
 */
data class Corners(val buttons: Int = 3, val cards: Int = 6) {
    val control = RoundedCornerShape(buttons.dp)
    val card = RoundedCornerShape(cards.dp)

    /** A card that rises from the bottom of the screen. */
    val sheet = RoundedCornerShape(topStart = cards.dp, topEnd = cards.dp)

    /** A card in the small drawings of the themes, which are about half as large. */
    val miniature = RoundedCornerShape((cards / 2f).dp)

    companion object {
        val sizes = 1..12
    }
}

/** The corners in use now. Everything drawn with ControlShape or CardShape follows them at once. */
var corners by mutableStateOf(Corners())
    private set

/** The corners chosen in Settings, also for what is drawn without a screen, such as a widget. */
fun savedCorners(context: Context): Corners {
    val prefs = context.getSharedPreferences("appearance", 0)
    val usual = Corners()
    return Corners(
        prefs.getInt("buttonCorners", usual.buttons).coerceIn(Corners.sizes),
        prefs.getInt("cardCorners", usual.cards).coerceIn(Corners.sizes),
    )
}

fun loadCorners(context: Context) {
    corners = savedCorners(context)
}

/** The only place that changes the corners. The widgets change with the app. */
fun chooseCorners(context: Context, chosen: Corners) {
    corners = chosen
    context.getSharedPreferences("appearance", 0)
        .edit()
        .putInt("buttonCorners", chosen.buttons)
        .putInt("cardCorners", chosen.cards)
        .apply()
    Widgets.changed(context)
}

@Composable
fun CornerSettings() {
    val context = LocalContext.current
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Subheading("Corners")
        // Nothing moves when Reset appears.
        if (corners != Corners())
            Box(Modifier.overhang(Edge.END, 0.dp, 14.dp)) {
                TextAction({ chooseCorners(context, Corners()) }, edge = Edge.END) { Text("Reset") }
            }
    }
    CornerSlider("Buttons", corners.buttons) { chooseCorners(context, corners.copy(buttons = it)) }
    CornerSlider("Cards", corners.cards) { chooseCorners(context, corners.copy(cards = it)) }
    Hint("This page changes while you slide.")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CornerSlider(name: String, chosen: Int, change: (Int) -> Unit) {
    val c = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    Column {
        // The slider below says the same to a screen reader.
        Row(
            Modifier.fillMaxWidth().clearAndSetSemantics {},
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(name, fontSize = 16.sp, lineHeight = 21.sp)
            Text(chosen.toString(), fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold)
        }
        Slider(
            value = chosen.toFloat(),
            onValueChange = {
                val next = it.roundToInt()
                if (next != chosen) {
                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    change(next)
                }
            },
            modifier =
                Modifier.semantics {
                    contentDescription = "Corners of " + name.lowercase()
                    stateDescription = chosen.toString()
                },
            valueRange = Corners.sizes.first.toFloat()..Corners.sizes.last.toFloat(),
            steps = Corners.sizes.count() - 2,
            // As high as a finger needs. The dot itself is smaller.
            thumb = {
                Box(Modifier.size(20.dp, 48.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(20.dp).background(c.primary, CircleShape))
                }
            },
            track = {
                Canvas(Modifier.fillMaxWidth().height(4.dp)) {
                    val step = size.width / (Corners.sizes.count() - 1)
                    fun stop(i: Int) = Offset((i - Corners.sizes.first) * step, center.y)
                    val first = stop(Corners.sizes.first)
                    drawLine(c.outlineVariant, first, stop(Corners.sizes.last), size.height, StrokeCap.Round)
                    drawLine(c.primary, first, stop(chosen), size.height, StrokeCap.Round)
                    for (i in Corners.sizes.first + 1 until Corners.sizes.last)
                        drawCircle(if (i <= chosen) c.onPrimary else c.onSurfaceVariant, 1.dp.toPx(), stop(i))
                }
            },
        )
    }
}
