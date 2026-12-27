package dev.mirafit

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.text.TextPaint
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density

/** The app's own font. Home screens can't load it, which is why widgets are drawn as pictures. */
internal class WidgetFonts(val regular: Typeface, val medium: Typeface, val bold: Typeface)

/** The corners of the app's own shapes, so that they stay the one place that decides them. */
internal class WidgetShapes(
    val control: CornerBasedShape,
    val card: CornerBasedShape,
    val plus: CornerBasedShape = PlusShape,
) {
    constructor(corners: Corners) : this(corners.control, corners.card)
}

/** What a widget is drawn with. All sizes that go in are in dp, or in sp for words. */
internal class WidgetInk(
    val colors: ColorScheme,
    val fonts: WidgetFonts,
    val density: Float,
    /** The text size that was chosen in Android, or less where it would not fit. */
    val textScale: Float,
    val shapes: WidgetShapes,
    /** How solid the card is. */
    val surface: Float = 1f,
    /** The corners of the phone in dp, where the widget has those and not the app's. */
    private val phoneCorner: Float = 0f,
    val picture: (Int) -> Drawable,
) {
    private val dark = colors.surface.luminance() < .5

    /** The empty part of a bar, and the box of the search. A wallpaper that shows through can have their own color. */
    val track = if (surface < 1f) colors.onSurface.copy(alpha = .16f) else colors.track
    val box = if (surface < 1f) colors.onSurface.copy(alpha = .1f) else colors.surfaceVariant

    fun px(dp: Float) = dp * density

    fun intake(level: Intake, bar: Boolean = true): Color = intakeShade(level, dark, bar)

    fun corner(shape: CornerBasedShape, w: Float, h: Float): Float = shape.topStart.toPx(Size(w, h), Density(density))

    /** The least corner of a box that stands [inset] dp from the edges, so that it doesn't reach over a round one. */
    fun cornerInside(inset: Float): Float = px((phoneCorner - inset).coerceAtLeast(0f))
}

/** Something a finger can press, with its place in pixels. */
internal data class WidgetTouch(val area: RectF, val label: String, val tap: WidgetTap)

/** The picture being drawn, and what can be pressed on it. */
internal class WidgetSheet(val canvas: Canvas) {
    val touches = mutableListOf<WidgetTouch>()
}

/** A part of a widget. It knows the least space it needs, in pixels, and draws itself into that or more. */
internal abstract class Piece(val width: Float, val height: Float) {
    /** How far the line that words stand on is below the top. */
    open val baseline: Float
        get() = height

    abstract fun draw(sheet: WidgetSheet, x: Float, y: Float, w: Float, h: Float)
}

private fun fill(color: Color) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color.toArgb() }

/** One line of words. With [cut] it can be shortened where space is missing. */
internal class Words private constructor(
    private val text: String,
    private val paint: TextPaint,
    private val lineHeight: Float,
    private val cut: Boolean,
    private val align: Paint.Align,
    least: Float,
    natural: Float,
) : Piece(if (cut) minOf(least, natural) else natural, lineHeight) {
    override val baseline: Float
        get() = paint.fontMetrics.let { (lineHeight - (it.descent - it.ascent)) / 2 - it.ascent }

    private fun shortened(space: Float): String {
        if (paint.measureText(text) <= space) return text
        val room = (space - paint.measureText("…")).coerceAtLeast(0f)
        return text.take(paint.breakText(text, true, room, null)).trimEnd() + "…"
    }

    override fun draw(sheet: WidgetSheet, x: Float, y: Float, w: Float, h: Float) {
        val line = if (cut) shortened(w) else text
        val space = w - paint.measureText(line)
        val left = when (align) {
            Paint.Align.LEFT -> x
            Paint.Align.CENTER -> x + space / 2
            Paint.Align.RIGHT -> x + space
        }
        sheet.canvas.drawText(line, left, y + baseline, paint)
    }

    companion object {
        fun of(
            ink: WidgetInk,
            text: String,
            size: Float,
            line: Float,
            color: Color,
            face: Typeface,
            spacing: Float = .2f,
            cut: Boolean = false,
            /** How much has to stay when it is cut. */
            least: Float = 44f,
            align: Paint.Align = Paint.Align.LEFT,
        ): Words {
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
                typeface = face
                textSize = ink.px(size) * ink.textScale
                letterSpacing = spacing / size
                this.color = color.toArgb()
            }
            return Words(
                text, paint, ink.px(line) * ink.textScale, cut, align, ink.px(least) * ink.textScale, paint.measureText(text),
            )
        }
    }
}

/** Words of different sizes that stand on one line. */
internal class Phrase(private val words: List<Words>, private val gap: Float) :
    Piece(
        words.sumOf { it.width.toDouble() }.toFloat() + gap * (words.size - 1),
        words.maxOf { it.baseline } + words.maxOf { it.height - it.baseline },
    ) {
    override val baseline = words.maxOf { it.baseline }

    override fun draw(sheet: WidgetSheet, x: Float, y: Float, w: Float, h: Float) {
        var left = x
        words.forEach {
            it.draw(sheet, left, y + baseline - it.baseline, it.width, it.height)
            left += it.width + gap
        }
    }
}

/** A progress line like the ones in the app. */
internal class Bar(
    private val ink: WidgetInk,
    private val share: Float,
    private val color: Color,
    height: Float,
) : Piece(ink.px(24f), ink.px(height)) {
    override fun draw(sheet: WidgetSheet, x: Float, y: Float, w: Float, h: Float) {
        val round = ink.corner(BarShape, w, height)
        val canvas = sheet.canvas
        canvas.drawRoundRect(x, y, x + w, y + height, round, round, fill(ink.track))
        if (share <= 0) return
        canvas.save()
        canvas.clipPath(Path().apply { addRoundRect(RectF(x, y, x + w, y + height), round, round, Path.Direction.CW) })
        // The end is round too, as long as there is room for it.
        val end = x + (w * share).coerceAtLeast(round)
        canvas.drawRoundRect(x, y, end, y + height, round, round, fill(color))
        canvas.restore()
    }
}

internal class Line(ink: WidgetInk) : Piece(0f, ink.px(1f)) {
    private val paint = fill(ink.colors.outlineVariant)

    override fun draw(sheet: WidgetSheet, x: Float, y: Float, w: Float, h: Float) =
        sheet.canvas.drawRect(x, y, x + w, y + height, paint)
}

internal class Glyphic(ink: WidgetInk, private val image: Int, size: Float, private val color: Color) :
    Piece(ink.px(size), ink.px(size)) {
    private val picture = ink.picture

    override fun draw(sheet: WidgetSheet, x: Float, y: Float, w: Float, h: Float) {
        val left = x + (w - width) / 2
        val top = y + (h - height) / 2
        picture(image).run {
            setTint(color.toArgb())
            isFilterBitmap = true
            setBounds(left.toInt(), top.toInt(), (left + width).toInt(), (top + height).toInt())
            draw(sheet.canvas)
        }
    }
}

/** A square photo with the corners of the app's pictures. */
internal class Photo(private val ink: WidgetInk, private val image: android.graphics.Bitmap, size: Float) :
    Piece(ink.px(size), ink.px(size)) {
    override fun draw(sheet: WidgetSheet, x: Float, y: Float, w: Float, h: Float) {
        val left = x + (w - width) / 2
        val top = y + (h - height) / 2
        val round = ink.corner(ink.shapes.control, width, height)
        val box = RectF(left, top, left + width, top + height)
        sheet.canvas.save()
        sheet.canvas.clipPath(Path().apply { addRoundRect(box, round, round, Path.Direction.CW) })
        sheet.canvas.drawBitmap(image, null, box, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        sheet.canvas.restore()
    }
}

/** Empty space around a piece. */
internal class Inset(
    private val piece: Piece,
    private val left: Float,
    private val top: Float,
    private val right: Float,
    private val bottom: Float,
) : Piece(piece.width + left + right, piece.height + top + bottom) {
    override val baseline: Float
        get() = top + piece.baseline

    override fun draw(sheet: WidgetSheet, x: Float, y: Float, w: Float, h: Float) =
        piece.draw(sheet, x + left, y + top, w - left - right, h - top - bottom)
}

/** Keeps a piece at one [size] sideways. */
internal class Wide(private val piece: Piece, size: Float) : Piece(maxOf(size, piece.width), piece.height) {
    override fun draw(sheet: WidgetSheet, x: Float, y: Float, w: Float, h: Float) = piece.draw(sheet, x, y, w, h)
}

/** A colored box with the corners of a button, and a piece in its middle, or at the bottom left. */
internal class Tile(
    private val ink: WidgetInk,
    private val piece: Piece,
    private val color: Color,
    width: Float,
    height: Float,
    private val inset: Float? = null,
    private val shape: CornerBasedShape = ink.shapes.control,
    private val leastCorner: Float = 0f,
) : Piece(maxOf(width, piece.width + 2 * (inset ?: 0f)), maxOf(height, piece.height + 2 * (inset ?: 0f))) {
    override fun draw(sheet: WidgetSheet, x: Float, y: Float, w: Float, h: Float) {
        val round = ink.corner(shape, w, h).coerceIn(minOf(leastCorner, w / 2, h / 2), minOf(w, h) / 2)
        sheet.canvas.drawRoundRect(x, y, x + w, y + h, round, round, fill(color))
        if (inset == null) piece.draw(sheet, x + (w - piece.width) / 2, y + (h - piece.height) / 2, piece.width, piece.height)
        else piece.draw(sheet, x + inset, y + inset, w - 2 * inset, h - 2 * inset)
    }
}

/** Makes a piece something to press. The area grows to [least] where the piece is smaller. */
internal class Press(
    private val piece: Piece,
    private val label: String,
    private val tap: WidgetTap,
    private val least: Float,
) : Piece(piece.width, piece.height) {
    override fun draw(sheet: WidgetSheet, x: Float, y: Float, w: Float, h: Float) {
        piece.draw(sheet, x, y, w, h)
        val wider = ((least - w) / 2).coerceAtLeast(0f)
        val taller = ((least - h) / 2).coerceAtLeast(0f)
        sheet.touches += WidgetTouch(RectF(x - wider, y - taller, x + w + wider, y + h + taller), label, tap)
    }
}

/** Pieces beside each other. Those in [shared] divide what the others leave, in equal parts. */
internal class Beside(
    private val pieces: List<Piece>,
    private val gap: Float,
    private val shared: Set<Int> = pieces.indices.toSet(),
) : Piece(
    pieces.filterIndexed { i, _ -> i !in shared }.sumOf { it.width.toDouble() }.toFloat() +
        (shared.maxOfOrNull { pieces[it].width } ?: 0f) * shared.size + gap * (pieces.size - 1),
    pieces.maxOf { it.height },
) {
    override fun draw(sheet: WidgetSheet, x: Float, y: Float, w: Float, h: Float) {
        val fixed = pieces.filterIndexed { i, _ -> i !in shared }.sumOf { it.width.toDouble() }.toFloat()
        val part = (w - fixed - gap * (pieces.size - 1)) / shared.size.coerceAtLeast(1)
        var left = x
        pieces.forEachIndexed { i, piece ->
            val own = if (i in shared) part else piece.width
            // Tiles and charts fill the height. Everything else stands in the middle of it.
            if (piece is Tall) piece.draw(sheet, left, y, own, h)
            else piece.draw(sheet, left, y + (h - piece.height) / 2, own, piece.height)
            left += own + gap
        }
    }
}

/** Lets a piece use all the height there is. */
internal class Tall(private val piece: Piece) : Piece(piece.width, piece.height) {
    override fun draw(sheet: WidgetSheet, x: Float, y: Float, w: Float, h: Float) = piece.draw(sheet, x, y, w, h)
}

/** Where pieces below each other go when there is more height than they need. */
internal enum class Spread {
    TOP,
    BOTTOM,
    /** The space between them grows, up to a point. After that they stand in the middle. */
    APART,
}

/** Pieces below each other. The ones that are [Tall] get the height that is left over. */
internal class Below(
    private val pieces: List<Piece>,
    private val gap: Float,
    private val spread: Spread = Spread.TOP,
    private val most: Float = Float.MAX_VALUE,
) : Piece(
    pieces.maxOf { it.width },
    pieces.sumOf { it.height.toDouble() }.toFloat() + gap * (pieces.size - 1),
) {
    override fun draw(sheet: WidgetSheet, x: Float, y: Float, w: Float, h: Float) {
        val tall = pieces.count { it is Tall }
        val left = (h - height).coerceAtLeast(0f)
        val more = if (tall > 0) left / tall else 0f
        val gaps = (pieces.size - 1).coerceAtLeast(1)
        val wider = if (tall == 0 && spread == Spread.APART) minOf(left / gaps, (most - gap).coerceAtLeast(0f)) else 0f
        var top = y + when {
            tall > 0 || spread == Spread.TOP -> 0f
            spread == Spread.BOTTOM -> left
            else -> (left - wider * (pieces.size - 1)) / 2
        }
        pieces.forEach {
            val own = it.height + if (it is Tall) more else 0f
            it.draw(sheet, x, top, w, own)
            top += own + gap + wider
        }
    }
}

/** The last seven days as bars, with a dashed line where the goal is. */
internal class WeekBars(private val ink: WidgetInk, private val days: List<WidgetDay>, height: Float) :
    Piece(ink.px(7 * 17f), ink.px(height)) {
    private val letters = days.map {
        Words.of(
            ink, it.letter, TextSize.SMALL.value, 16f, ink.colors.onSurfaceVariant, ink.fonts.regular, align = Paint.Align.CENTER,
        )
    }

    override fun draw(sheet: WidgetSheet, x: Float, y: Float, w: Float, h: Float) {
        val part = w / days.size
        val bottom = y + h - letters.first().height - ink.px(4f)
        // A fifth above the goal still fits. More than that is cut off at the top.
        val goal = y + (bottom - y) / 6
        val thick = minOf(ink.px(18f), part * .6f)
        val round = ink.corner(BarShape, thick, thick)
        days.forEachIndexed { i, day ->
            val middle = x + part * (i + .5f)
            letters[i].draw(sheet, x + part * i, bottom + ink.px(4f), part, letters[i].height)
            val share = day.share ?: return@forEachIndexed
            val color = when (day.state) {
                WidgetDay.State.FINE -> ink.intake(Intake.OPEN)
                WidgetDay.State.SHORT -> ink.intake(Intake.BUILDING)
                WidgetDay.State.OVER -> ink.intake(Intake.ABOVE)
                WidgetDay.State.APART -> ink.colors.outline
            }
            val top = (bottom - (bottom - goal) * share).coerceIn(y, bottom - 2 * round)
            sheet.canvas.drawRoundRect(middle - thick / 2, top, middle + thick / 2, bottom, round, round, fill(color))
            // Like the goal line in Reports: blue, with a thin edge in the color of the card where it crosses a bar.
            val edge = ink.px(1.75f)
            if (top < goal + edge)
                sheet.canvas.drawRect(middle - thick / 2, goal - edge, middle + thick / 2, goal + edge, fill(ink.colors.surface))
        }
        val dashes = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = ink.px(1.5f)
            color = ink.colors.goalLine.toArgb()
            pathEffect = DashPathEffect(floatArrayOf(ink.px(5f), ink.px(4f)), 0f)
        }
        sheet.canvas.drawPath(Path().apply { moveTo(x, goal); lineTo(x + w, goal) }, dashes)
    }
}

/** The weight beside its plan. Dots are single days, the line is the average of a week. */
internal class WeightLine(
    private val ink: WidgetInk,
    private val weight: WidgetWeight,
    height: Float,
    /** Written at the line of the target. */
    private val label: Words? = null,
) : Piece(ink.px(96f), ink.px(height)) {
    override fun draw(sheet: WidgetSheet, x: Float, y: Float, w: Float, h: Float) {
        val canvas = sheet.canvas
        val edge = ink.px(5f)
        val right = x + w - (label?.let { it.width + ink.px(6f) } ?: 0f)
        val all = weight.points.map { it.second } + weight.plan.flatten().map { it.second } + weight.now + listOfNotNull(weight.target)
        val low = all.min()
        val high = maxOf(all.max(), low + .5)
        val span = (weight.end.toEpochDay() - weight.start.toEpochDay()).coerceAtLeast(1)
        fun across(day: java.time.LocalDate) =
            x + edge + (right - x - 2 * edge) * (day.toEpochDay() - weight.start.toEpochDay()) / span
        fun down(kg: Double) = y + edge + (h - 2 * edge) * ((high - kg) / (high - low)).toFloat()
        fun path(line: List<Pair<java.time.LocalDate, Double>>) = Path().apply {
            line.forEachIndexed { i, (day, kg) -> if (i == 0) moveTo(across(day), down(kg)) else lineTo(across(day), down(kg)) }
        }
        fun stroke(color: Color, width: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = ink.px(width)
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            this.color = color.toArgb()
        }
        val color = ink.colors.primary
        weight.target?.let {
            canvas.drawLine(x, down(it), right, down(it), stroke(ink.colors.outlineVariant, 1f))
            label?.draw(sheet, right + ink.px(6f), down(it) - label.height / 2, label.width, label.height)
        }
        for (part in weight.plan)
            canvas.drawPath(
                path(part),
                stroke(ink.colors.goalLine, 1.5f).apply { pathEffect = DashPathEffect(floatArrayOf(ink.px(4f), ink.px(5f)), 0f) },
            )
        val dot = fill(color.copy(alpha = .6f))
        weight.points.forEach { (day, kg) -> canvas.drawCircle(across(day), down(kg), ink.px(2f), dot) }
        val line = weight.average
        if (line.size > 1) canvas.drawPath(path(line), stroke(color, 2.5f))
        val (day, kg) = line.lastOrNull() ?: weight.points.lastOrNull() ?: return
        canvas.drawCircle(across(day), down(kg), ink.px(4.5f), fill(color))
    }
}

/** The font and the pictures of the app, for a widget. */
internal fun widgetFonts(c: Context): WidgetFonts =
    WidgetFonts(c.resources.getFont(R.font.dm_regular), c.resources.getFont(R.font.dm_medium), c.resources.getFont(R.font.dm_bold))
