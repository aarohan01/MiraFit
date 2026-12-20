package dev.mirafit

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.dp

// Match the 24-unit viewports of the outlined tab icons.
@Composable
internal fun SelectedTabIcon(id: Int, ink: Color) {
    val bg = MaterialTheme.colorScheme.background
    Canvas(Modifier.size(21.dp)) {
        val unit = size.width / 24f
        withTransform({ scale(unit, unit, Offset.Zero) }) {
            when (id) {
                0 -> {
                    drawRoundRect(ink, Offset(4f, 1f), Size(17.5f, 22f), CornerRadius(3.4f))
                    for (y in listOf(6f, 12f, 18f)) {
                        drawLine(bg, Offset(4f, y), Offset(7f, y), 3.3f, StrokeCap.Round)
                        drawLine(ink, Offset(1.7f, y), Offset(6.6f, y), 1.9f, StrokeCap.Round)
                    }
                    drawLine(bg, Offset(10f, 7f), Offset(18f, 7f), 1.7f, StrokeCap.Round)
                    drawLine(bg, Offset(10f, 11f), Offset(15f, 11f), 1.7f, StrokeCap.Round)
                }
                1 -> {
                    drawRoundRect(ink, Offset(3.5f, 10f), Size(17f, 12.5f), CornerRadius(3.1f))
                    drawLine(ink, Offset(1.9f, 11.1f), Offset(22.1f, 11.1f), 2.3f, StrokeCap.Round)
                    drawLine(ink, Offset(3f, 7.8f), Offset(21f, 3.2f), 2.4f, StrokeCap.Round)
                    drawPath(
                        Path().apply {
                            moveTo(7.7f, 6.6f)
                            lineTo(7.1f, 4.1f)
                            quadraticTo(6.9f, 3f, 8.1f, 2.65f)
                            lineTo(12.6f, 1.5f)
                            quadraticTo(14f, 1.1f, 14.4f, 2.4f)
                            lineTo(15f, 5f)
                            close()
                        },
                        ink,
                    )
                }
                2 ->
                    for (j in 0..2) drawRoundRect(
                        ink,
                        Offset(2.4f + 7.4f * j, 13.5f - 5.6f * j),
                        Size(4.4f, 8.5f + 5.6f * j),
                        CornerRadius(1.4f),
                    )
                4 ->
                    for (j in 0..1) {
                        val y = 7f + 10f * j
                        drawLine(ink, Offset(2f, y), Offset(22f, y), 2.6f, StrokeCap.Round)
                        drawCircle(ink, 4f, Offset(16f - 8f * j, y))
                    }
            }
        }
    }
}
