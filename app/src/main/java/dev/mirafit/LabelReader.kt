package dev.mirafit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** The longest side of a picture that is read. */
private const val LONGEST = 3200

/** The height that a line of the table gets for the closer look, in pixels. */
private const val LINE = 40.0

/**
 * Reads a photo of a label on this phone. The table is often only a part of it, small or tilted. So once it is found,
 * it is cut out of the full photo, straightened, and read again.
 */
internal fun readLabel(c: Context, uri: Uri): String {
    val source = ImageDecoder.createSource(c.contentResolver, uri)
    val client = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    try {
        val photo = wholePhoto(source)
        val first = client.read(photo.bitmap)
        photo.bitmap.recycle()
        val whole = first.rows()
        val area = labelArea(first.pieces()) ?: return whole.take(MOST)
        // The first reading is there already, so a closer look that fails costs nothing.
        val close = runCatching { closeUp(source, photo, area).let { bitmap -> client.read(bitmap).rows().also { bitmap.recycle() } } }
        return betterLabel(whole, close.getOrDefault("")).take(MOST)
    } finally {
        client.close()
    }
}

private const val MOST = 6000

/** The photo as it is read first. [shrunk] is its size compared with the full one. */
internal class WholePhoto(val bitmap: Bitmap, val shrunk: Double, val fullWidth: Int, val fullHeight: Int)

internal fun wholePhoto(source: ImageDecoder.Source): WholePhoto {
    var shrunk = 1.0
    var width = 0
    var height = 0
    val bitmap =
        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            width = info.size.width
            height = info.size.height
            shrunk = minOf(1.0, LONGEST.toDouble() / maxOf(width, height))
            decoder.setTargetSize((width * shrunk).toInt().coerceAtLeast(1), (height * shrunk).toInt().coerceAtLeast(1))
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    return WholePhoto(bitmap, shrunk, width, height)
}

/** The [area] cut out of the full photo, upright, with lines that are easy to read. */
internal fun closeUp(source: ImageDecoder.Source, photo: WholePhoto, area: LabelArea, line: Double = LINE): Bitmap {
    val (c, s) = abs(cos(area.angle)) to abs(sin(area.angle))
    val full = 1 / photo.shrunk
    val halfWidth = (area.width * c + area.height * s) / 2
    val halfHeight = (area.width * s + area.height * c) / 2
    val cut =
        Rect(
            ((area.x - halfWidth) * full).toInt().coerceIn(0, photo.fullWidth - 1),
            ((area.y - halfHeight) * full).toInt().coerceIn(0, photo.fullHeight - 1),
            ((area.x + halfWidth) * full).roundToInt().coerceIn(1, photo.fullWidth),
            ((area.y + halfHeight) * full).roundToInt().coerceIn(1, photo.fullHeight),
        )
    val piece =
        ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
            decoder.crop = cut
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    // From here on, sizes are those of the full photo.
    val zoom = minOf(line / (area.line * full), LONGEST / (maxOf(area.width, area.height) * full), 2.0)
    val upright =
        Bitmap.createBitmap(
            (area.width * full * zoom).roundToInt().coerceAtLeast(32),
            (area.height * full * zoom).roundToInt().coerceAtLeast(32),
            Bitmap.Config.ARGB_8888,
        )
    val turn =
        Matrix().apply {
            postTranslate((cut.left - area.x * full).toFloat(), (cut.top - area.y * full).toFloat())
            postRotate(Math.toDegrees(-area.angle).toFloat())
            postScale(zoom.toFloat(), zoom.toFloat())
            postTranslate(upright.width / 2f, upright.height / 2f)
        }
    Canvas(upright).apply {
        drawColor(android.graphics.Color.WHITE)
        drawBitmap(piece, turn, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
    }
    piece.recycle()
    return upright
}

internal fun TextRecognizer.read(bitmap: Bitmap): Text = Tasks.await(process(InputImage.fromBitmap(bitmap, 0)))

internal fun Text.pieces(): List<LabelPiece> =
    textBlocks
        .flatMap { it.lines }
        .mapNotNull { line ->
            val corners = line.cornerPoints?.map { it.x to it.y }
            if (corners?.size == 4) labelPiece(line.text, corners) else null
        }

private fun Text.rows(): String = labelRows(pieces()).ifBlank { text }
