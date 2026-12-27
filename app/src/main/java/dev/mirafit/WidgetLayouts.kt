package dev.mirafit

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.Drawable
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlin.math.abs

/** The widgets, as they stand in the list of Android. */
internal enum class WidgetKind { TODAY, FOODS, ADD, MEALS, MACROS, ACTIVITY, WEEK, WEIGHT }

/** Where a tap on a widget leads. */
internal enum class Shortcut { DIARY, ADD, SEARCH, SCAN, QUICK, ACTIVITY, WEEK, WEIGHT }

internal sealed interface WidgetTap {
    /** Opens the app. Without a [meal] it takes the one of the hour. */
    data class Open(val place: Shortcut, val meal: Int? = null) : WidgetTap

    /** Logs the usual amount of a food at once. */
    data class Log(val food: String, val meal: Int) : WidgetTap

    data class Undo(val entry: String) : WidgetTap
}

/** What can be chosen for one widget. Everything else comes from the app. */
internal data class WidgetLook(
    /** The place of a theme in [palettes], or null for the theme of the app. */
    val theme: Int? = null,
    val phoneCorners: Boolean = false,
    val seeThrough: Boolean = false,
)

/** How much of the card stays when the wallpaper shows through. */
internal const val SEE_THROUGH = .66f

/** A finished widget: its picture, what can be pressed on it, and what it says for a screen reader. */
internal class WidgetPicture(val image: Bitmap, val touches: List<WidgetTouch>, val label: String, val opens: Shortcut)

/** The parts that the widgets are made of, in the look of the Diary. */
internal class WidgetLayouts(private val ink: WidgetInk, private val facts: WidgetFacts, private val photo: (Food) -> Bitmap?) {
    private val c = ink.colors
    private val quiet = c.onSurfaceVariant

    private fun px(dp: Number) = ink.px(dp.toFloat())

    private fun small(text: String, color: Color = quiet, cut: Boolean = false, align: Paint.Align = Paint.Align.LEFT) =
        Words.of(ink, text, TextSize.SMALL.value, 16f, color, ink.fonts.regular, cut = cut, align = align)

    private fun unit(text: String) = Words.of(ink, text, TextSize.NORMAL.value, 19f, quiet, ink.fonts.regular)

    private fun name(text: String, cut: Boolean = false) =
        Words.of(ink, text, TextSize.SMALL.value, 16f, c.onSurface, ink.fonts.medium, cut = cut)

    private fun number(text: String, size: Float) =
        Words.of(ink, text, size, size * 1.06f, c.onSurface, ink.fonts.bold, spacing = -size / 32)

    private fun value(text: String) = Words.of(ink, text, TextSize.TITLE.value, 25f, c.onSurface, ink.fonts.bold, spacing = -.5f)

    private fun pad(piece: Piece, side: Number, top: Number, bottom: Number = top) =
        Inset(piece, px(side), px(top), px(side), px(bottom))

    /** Two pieces at both ends of a line. */
    private fun ends(left: Piece, right: Piece) = Beside(listOf(left, right), px(8), setOf(0))

    private fun apart(vararg pieces: Piece?, most: Number = 26, least: Number = 4) =
        Below(pieces.filterNotNull(), px(least), Spread.APART, px(most))

    private fun stack(gap: Number, vararg pieces: Piece?) = Below(pieces.filterNotNull(), px(gap))

    private fun bar(amount: WidgetAmount, height: Number = 6) =
        Bar(ink, amount.share, amount.level?.let { ink.intake(it) } ?: quiet, height.toFloat())

    // Calories

    private val left = whole(abs(facts.left))
    private val word = if (facts.left <= -.5) "over" else "left"

    private fun phrase(size: Float) = Phrase(listOf(number(left, size), unit("kcal $word")), px(6))

    private fun tile(
        image: Int,
        label: String,
        tap: WidgetTap,
        primary: Boolean = false,
        width: Number = 48,
        height: Number = width,
        leastCorner: Float = 0f,
    ) =
        Press(
            Tile(
                ink,
                Glyphic(ink, image, if (primary) 24f else 22f, if (primary) c.onPrimary else c.onPrimaryContainer),
                if (primary) c.primary else c.primaryContainer,
                px(width),
                px(height),
                shape = if (primary) ink.shapes.plus else ink.shapes.control,
                leastCorner = leastCorner,
            ),
            label,
            tap,
            px(48),
        )

    private fun plus() = tile(R.drawable.ic_plus, "Add food", WidgetTap.Open(Shortcut.ADD), primary = true)

    /** "5,240 / 8,000", or with a [unit] behind it. The goal is lighter, as on Activity in the Diary. */
    private fun reached(amount: WidgetAmount, unit: String = "", value: Words = name(amount.reached.first)): Piece {
        val goal = amount.reached.second ?: return value
        return Phrase(listOf(value, small("/ $goal$unit")), px(4))
    }

    private fun titled(title: Piece, note: String?) = if (note == null) title else ends(title, small(note))

    /** An amount below its name and its bar. */
    private fun column(amount: WidgetAmount, note: String? = null) =
        stack(5, titled(name(amount.name), note), if (amount.goal == null) null else bar(amount), reached(amount))

    private fun columns(amounts: List<WidgetAmount>, gap: Number) = Beside(amounts.map { column(it) }, px(gap))

    /** An amount on one line with its name, and its bar below. */
    private fun line(amount: WidgetAmount, note: String? = null, title: String = amount.name, unit: String = "", height: Number = 6) =
        stack(
            6,
            ends(if (note == null) name(title) else Phrase(listOf(name(title), small(note)), px(8)), reached(amount, unit)),
            if (amount.goal == null) null else bar(amount, height),
        )

    private fun total(size: Float) = stack(0, number(left, size), unit("kcal $word"))

    private fun today(): List<Piece> {
        val macros = facts.macros
        val kcal = facts.calories
        val note = facts.note?.let { small(it) }
        val under = stack(5, bar(kcal, 9), reached(kcal, " kcal eaten"))
        val eaten = line(kcal, title = "Eaten", height = 9)
        // Without a watch they would only take the space.
        val activity = listOf(facts.steps, facts.sleep).filter { it.value != null }
        // A goal that follows the burn already says from when the readings are.
        fun time(amount: WidgetAmount) = facts.readAt.takeIf { amount === facts.steps && facts.goals.ledger == null }
        fun below(pieces: () -> List<Piece>) = if (activity.isEmpty()) emptyArray() else (listOf(Line(ink)) + pieces()).toTypedArray()
        return listOf(
            // High enough for a line for each goal.
            pad(
                apart(
                    ends(phrase(44f), plus()),
                    stack(6, line(kcal, title = "Eaten", unit = " kcal", height = 9), note),
                    *macros.map { line(it) }.toTypedArray(),
                    *below { activity.map { line(it, time(it)) } },
                    most = 40,
                    least = 10,
                ),
                16, 14,
            ),
            pad(
                apart(
                    ends(phrase(44f), plus()),
                    stack(5, under, note),
                    columns(macros, 12),
                    *below { listOf(Beside(activity.map { column(it, time(it)) }, px(18))) },
                ),
                16, 14,
            ),
            pad(apart(ends(phrase(40f), plus()), under, columns(macros, 12)), 16, 14),
            // Narrower, or with larger text: the goals two by two, or only the first two.
            pad(apart(ends(phrase(40f), plus()), under, columns(macros.take(2), 18), columns(macros.drop(2), 18)), 16, 14),
            pad(apart(ends(phrase(40f), plus()), under, columns(macros.take(2), 18)), 16, 14),
            *(3 downTo 2).map { count ->
                pad(
                    Beside(
                        listOf(
                            Wide(stack(6, stack(0, number(left, 32f), small("kcal $word")), bar(kcal)), px(92)),
                            columns(macros.take(count), 12),
                            plus(),
                        ),
                        px(12),
                        setOf(1),
                    ),
                    12, 8,
                )
            }.toTypedArray(),
            pad(
                Beside(
                    listOf(stack(0, number(left, 32f), small("kcal $word")), stack(5, bar(kcal, 9), reached(kcal)), plus()),
                    px(16),
                    setOf(1),
                ),
                12, 8,
            ),
            // Taller than wide.
            pad(apart(total(44f), eaten, *macros.map { line(it) }.toTypedArray()), 16, 14),
            pad(apart(total(44f), eaten, line(macros.first())), 16, 14),
            pad(apart(total(44f), eaten), 16, 14),
            pad(apart(Phrase(listOf(number(left, 32f), small("kcal $word")), px(6)), bar(kcal, 8), reached(kcal), most = 14), 12, 8, 10),
            pad(apart(Phrase(listOf(number(left, 32f), small("kcal $word")), px(6)), bar(kcal, 8), most = 12), 12, 8),
            pad(Below(listOf(number(left, 26f), small(word), bar(kcal)), px(3), Spread.BOTTOM), 10, 10),
        )
    }

    private fun macros(): List<Piece> {
        val all = facts.macros
        return listOf(pad(apart(*all.map { line(it) }.toTypedArray()), 16, 14), pad(apart(columns(all, 14)), 16, 10)) +
            (3 downTo 1).map { count -> pad(apart(*all.take(count).map { line(it) }.toTypedArray()), 12, 8) }
    }

    private fun activity(): List<Piece> {
        fun block(amount: WidgetAmount, image: Int, note: String? = null): Piece {
            val title = Beside(listOf(Glyphic(ink, image, 18f, quiet), small(amount.name)), px(6), setOf(1))
            val under = if (amount.value == null) small("No reading") else if (amount.goal == null) null else bar(amount)
            return stack(5, titled(title, note), reached(amount, value = value(amount.shown)), under)
        }
        val steps = block(facts.steps, R.drawable.ic_footprints, facts.readAt)
        val sleep = block(facts.sleep, R.drawable.ic_moonstar)
        val lines = listOf(line(facts.steps), line(facts.sleep))
        return listOf(
            pad(apart(steps, sleep), 16, 14),
            pad(Beside(listOf(steps, sleep), px(24)), 16, 10),
            pad(apart(*lines.toTypedArray()), 14, 10),
            pad(apart(Beside(lines, px(20))), 14, 10),
            // Larger text: the numbers below their names.
            pad(apart(column(facts.steps), column(facts.sleep)), 14, 10),
            pad(apart(lines.first()), 10, 8),
        )
    }

    private fun week(): List<Piece> {
        val bars = { height: Float -> Tall(WeekBars(ink, facts.week, height)) }
        return listOf(
            pad(stack(8, ends(name(facts.weekText), small(facts.todayShare)), bars(76f)), 16, 14, 10),
            pad(stack(8, name(facts.weekText, cut = true), bars(76f)), 16, 14, 10),
            pad(bars(50f), 14, 8, 6),
            pad(bars(40f), 8, 6, 4),
        )
    }

    private fun weight(): List<Piece> {
        val weight = facts.weight
            ?: return listOf(pad(apart(stack(3, name("Weight"), small("No weight yet"))), 14, 10), pad(small("–"), 8, 8))
        val now = weight.now.shown()
        val togo = weight.gap?.let { "$it kg to go" } ?: if (weight.reached) "goal met" else null
        val by = weight.target?.let { kgText(it) + if (weight.reached) "" else " by " + weight.until }
        val target = weight.target?.let { small(kgText(it)) }
        return listOf(
            pad(
                stack(
                    6,
                    Beside(
                        listOf(
                            Phrase(listOf(number(now, 32f), unit("kg")), px(6)),
                            stack(0, small(togo?.replaceFirstChar { it.uppercase() } ?: "", align = Paint.Align.RIGHT), small(by ?: "", align = Paint.Align.RIGHT)),
                        ),
                        px(16),
                        setOf(0),
                    ),
                    Tall(Wide(WeightLine(ink, weight, 72f, target), px(230))),
                ),
                16, 14,
            ),
            pad(
                stack(6, stack(0, number(now, 36f), unit("kg" + (weight.gap?.let { ", $it to go" } ?: togo?.let { ", $it" } ?: ""))), Tall(WeightLine(ink, weight, 40f)), by?.let { small(it) }),
                16, 14,
            ),
            pad(apart(stack(1, Phrase(listOf(number(now, 32f), unit("kg")), px(6)), (togo ?: by)?.let { small(it.replaceFirstChar { x -> x.uppercase() }) })), 12, 8),
            pad(apart(stack(1, number(now, 26f), small("kg"))), 10, 8),
        )
    }

    /** A meal with its calories. A tap adds food to it. */
    private fun badge(meal: Int, kcal: Double?): Piece {
        val color = facts.d.mealColor(meal).on(c)
        val box = Tile(ink, Glyphic(ink, facts.d.mealIcon(meal).image, 21f, color), color.copy(alpha = MEAL_BOX), px(40), px(40))
        return Tall(
            Press(
                Middle(stack(6, Middle(box), small(kcal?.let { whole(it) } ?: "Add", align = Paint.Align.CENTER))),
                "Add to " + facts.d.categories[meal],
                WidgetTap.Open(Shortcut.ADD, meal),
                px(48),
            ),
        )
    }

    private fun meals(): List<Piece> {
        val all = facts.meals.map { (meal, kcal) -> badge(meal, kcal) }
        // One line when all of them fit, or else two or three.
        return (1..3).map { lines ->
            val rows = all.chunked((all.size + lines - 1) / lines).map { Tall(Beside(it, px(2))) }
            pad(Below(rows, px(2)), 6, 4)
        }.distinctBy { it.width to it.height } + listOf(pad(badge(facts.meal, facts.meals.firstOrNull { it.first == facts.meal }?.second), 6, 4))
    }

    private val scan = "Scan package"

    private fun add(): List<Piece> {
        val meal = "Add to " + facts.mealName.replaceFirstChar { it.lowercase() }
        val open = WidgetTap.Open(Shortcut.ADD, facts.meal)
        fun others(height: Number, corner: Float = 0f) = listOf(
            Triple(R.drawable.ic_scan, scan, Shortcut.SCAN),
            Triple(R.drawable.ic_zap, "Quick add", Shortcut.QUICK),
        ).map { (image, label, page) ->
            Tall(tile(image, label, WidgetTap.Open(page, facts.meal), width = 56, height = height, leastCorner = corner))
        }
        fun big(lines: List<String>, least: Float) = Tall(
            Press(
                Tile(
                    ink,
                    Below(
                        listOf(Tall(Start(Glyphic(ink, R.drawable.ic_plus, 28f, c.onPrimary)))) + lines.map {
                            Words.of(ink, it, TextSize.NORMAL.value, 19f, c.onPrimary, ink.fonts.bold, cut = true, least = least)
                        },
                        0f,
                    ),
                    c.primary, px(90), px(72), px(14),
                ),
                meal, open, px(48),
            )
        )
        fun search(words: String, corner: Float) = Tall(
            Press(
                Tile(
                    ink,
                    Tall(Beside(listOf(Glyphic(ink, R.drawable.ic_search, 20f, quiet), unit(words)), px(10), setOf(1))),
                    ink.box, px(110), px(48), px(14), leastCorner = corner,
                ),
                meal, WidgetTap.Open(Shortcut.SEARCH, facts.meal), px(48),
            )
        )
        return listOf(
            // The tiles stand on the wallpaper by themselves.
            Below(listOf(big(listOf(meal), 400f), Beside(others(60), px(4))), px(4)),
            Below(listOf(big(listOf("Add to", meal.removePrefix("Add to ")), 70f), Beside(others(60), px(4))), px(4)),
            *listOf(meal, "Add food").map { words ->
                val corner = ink.cornerInside(12f)
                pad(Beside(listOf(search(words, corner)) + others(56, corner), px(8), setOf(0)), 12, 12)
            }.toTypedArray(),
            *listOf(meal, "Add food").map { pad(search(it, ink.cornerInside(8f)), 8, 8) }.toTypedArray(),
            Tall(Press(Tile(ink, Glyphic(ink, R.drawable.ic_plus, 28f, c.onPrimary), c.primary, px(48), px(48)), meal, open, px(48))),
        )
    }

    private fun picture(food: Food): Piece =
        photo(food)?.let { Photo(ink, it, 28f) }
            ?: Glyphic(ink, foodIcons.firstOrNull { it.name == food.icon }?.image ?: foodIcon(food), 20f, c.secondary)

    /** A food with a button that logs it, or takes that back. */
    private fun food(item: WidgetFood, narrow: Boolean): Piece {
        val f = item.food
        val button =
            if (item.entry == null)
                Press(
                    Tile(ink, Glyphic(ink, R.drawable.ic_plus, 20f, c.onPrimaryContainer), c.primaryContainer, px(48), px(40)),
                    "Add " + f.titleLine + ", " + item.detail,
                    WidgetTap.Log(f.key, facts.meal),
                    px(48),
                )
            else
                Press(
                    Tile(ink, Words.of(ink, "Undo", TextSize.SMALL.value, 18f, c.primary, ink.fonts.medium), Color.Transparent, px(48), px(40)),
                    "Undo " + f.titleLine,
                    WidgetTap.Undo(item.entry),
                    px(48),
                )
        val detail = if (item.entry != null) "Added" else if (narrow) kcalText(item.kcal) else item.detail
        val words = stack(
            0,
            Words.of(ink, f.titleLine, TextSize.NORMAL.value, 18f, c.onSurface, ink.fonts.medium, cut = true, least = if (narrow) 44f else 100f),
            small(detail, cut = true),
        )
        // Where it is narrow, the name needs the space of the picture.
        return if (narrow) Beside(listOf(words, button), px(8), setOf(0))
        else Beside(listOf(Wide(picture(f), px(28)), words, button), px(10), setOf(1))
    }

    private fun foods(): List<Piece> {
        val usual = facts.usual(MOST_FOODS)
        if (usual.isEmpty()) return listOf(pad(small("No foods yet"), 16, 14))
        val title = "Usual at " + facts.mealName.replaceFirstChar { it.lowercase() }
        fun list(count: Int, narrow: Boolean) =
            Below(usual.take(count).map { food(it, narrow) }, px(7), Spread.APART, px(16))
        return (usual.size downTo 1).flatMap { count ->
            listOf(
                pad(Below(listOf(ends(name(title), small("$left kcal $word")), Tall(list(count, false))), px(6)), 14, 10),
                pad(Below(listOf(name(title, cut = true), Tall(list(count, true))), px(6)), 14, 10),
            )
        } + pad(list(1, true), 8, 6)
    }

    fun of(kind: WidgetKind): List<Piece> =
        when (kind) {
            WidgetKind.TODAY -> today()
            WidgetKind.FOODS -> foods()
            WidgetKind.ADD -> add()
            WidgetKind.MEALS -> meals()
            WidgetKind.MACROS -> macros()
            WidgetKind.ACTIVITY -> activity()
            WidgetKind.WEEK -> week()
            WidgetKind.WEIGHT -> weight()
        }

    /** What the widget says as a whole. */
    fun label(kind: WidgetKind): String {
        return when (kind) {
            WidgetKind.TODAY -> "$left kcal $word. " + facts.calories.said + ". " + facts.macros.joinToString(". ") { it.said }
            WidgetKind.FOODS -> "Usual foods at " + facts.mealName
            WidgetKind.ADD -> "Add food"
            WidgetKind.MEALS -> "Meals"
            WidgetKind.MACROS -> facts.macros.joinToString(". ") { it.said }
            WidgetKind.ACTIVITY -> facts.steps.said + ". " + facts.sleep.said
            WidgetKind.WEEK -> facts.weekText + " in a week. " + facts.todayShare
            WidgetKind.WEIGHT -> facts.weight?.let { w ->
                "Weight " + kgText(w.now) + (w.target?.let { ", goal " + kgText(it) } ?: "")
            } ?: "No weight yet"
        }
    }
}

internal const val MOST_FOODS = 8

/** Holds a piece at the start of the space it gets, at the size it has. */
private class Start(private val piece: Piece) : Piece(piece.width, piece.height) {
    override fun draw(sheet: WidgetSheet, x: Float, y: Float, w: Float, h: Float) = piece.draw(sheet, x, y, width, height)
}

/** Holds a piece in the middle of the space it gets. */
private class Middle(private val piece: Piece) : Piece(piece.width, piece.height) {
    override fun draw(sheet: WidgetSheet, x: Float, y: Float, w: Float, h: Float) =
        piece.draw(sheet, x + (w - width) / 2, y + (h - height) / 2, width, height)
}

/** Whether the tiles of a widget stand on the wallpaper, without a card behind them. */
private fun bare(kind: WidgetKind, layout: Int) = kind == WidgetKind.ADD && layout !in 2..5

/** What a tap beside the buttons opens. */
internal val WidgetKind.opens: Shortcut
    get() =
        when (this) {
            WidgetKind.ACTIVITY -> Shortcut.ACTIVITY
            WidgetKind.WEEK -> Shortcut.WEEK
            WidgetKind.WEIGHT -> Shortcut.WEIGHT
            else -> Shortcut.DIARY
        }

/** Divides the space that two places to press have in common, beside each other or one below the other. */
private fun RectF.shareWith(other: RectF) {
    if (!RectF.intersects(this, other)) return
    val across = minOf(right, other.right) - maxOf(left, other.left)
    val down = minOf(bottom, other.bottom) - maxOf(top, other.top)
    if (across <= down) {
        val (first, second) = if (centerX() <= other.centerX()) this to other else other to this
        val middle = (first.right + second.left) / 2
        first.right = middle
        second.left = middle
    } else {
        val (first, second) = if (centerY() <= other.centerY()) this to other else other to this
        val middle = (first.bottom + second.top) / 2
        first.bottom = middle
        second.top = middle
    }
}

/**
 * Draws a widget of [width] by [height] dp. It takes the first of its layouts that fits, from the one that shows the
 * most to the smallest. Larger text can step down a little to keep a layout, and further only in the smallest one.
 */
internal fun drawWidget(
    kind: WidgetKind,
    facts: WidgetFacts,
    look: WidgetLook,
    colors: ColorScheme,
    fonts: WidgetFonts,
    shapes: WidgetShapes,
    width: Float,
    height: Float,
    density: Float,
    fontScale: Float,
    /** The corners of a widget on this phone, in dp. */
    phoneCorner: Float,
    picture: (Int) -> Drawable,
    photo: (Food) -> Bitmap? = { null },
): WidgetPicture {
    val w = width * density
    val h = height * density
    fun layouts(scale: Float): Pair<WidgetInk, WidgetLayouts> {
        val ink = WidgetInk(
            colors, fonts, density, scale, shapes, if (look.seeThrough) SEE_THROUGH else 1f, if (look.phoneCorners) phoneCorner else 0f, picture,
        )
        return ink to WidgetLayouts(ink, facts, photo)
    }
    val steps = listOf(1f, .93f, .86f).map { layouts(fontScale * it) }
    val options = steps.map { it.second.of(kind) }
    fun Piece.fits() = this.width <= w + 1 && this.height <= h + 1
    // Different text sizes never change how many layouts there are, as they all show the same facts.
    val layout = options[0].indices.firstOrNull { i -> options.any { it[i].fits() } }
    val (ink, piece) =
        if (layout != null) options.indexOfFirst { it[layout].fits() }.let { steps[it].first to options[it][layout] }
        else generateSequence(fontScale * .8f) { it * .9f }.map { scale ->
            layouts(scale).let { (ink, all) -> ink to all.of(kind).last() }
        }.first { (ink, piece) -> piece.fits() || ink.textScale < .3f }
    val index = layout ?: options[0].lastIndex

    val image = Bitmap.createBitmap(w.toInt().coerceAtLeast(1), h.toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    val canvas = Canvas(image)
    val corner = if (look.phoneCorners) ink.px(phoneCorner) else ink.corner(shapes.card, w, h)
    val card = RectF(0f, 0f, image.width.toFloat(), image.height.toFloat())
    canvas.clipPath(Path().apply { addRoundRect(card, corner, corner, Path.Direction.CW) })
    if (!bare(kind, index)) canvas.drawColor(ink.colors.surface.copy(alpha = ink.surface).toArgb())
    val sheet = WidgetSheet(canvas)
    piece.draw(sheet, 0f, 0f, w, h)
    // Nothing to press reaches over the edge.
    val touches = sheet.touches.map { it.copy(area = RectF(it.area).apply { intersect(card) }) }
    touches.forEachIndexed { i, touch -> touches.take(i).forEach { it.area.shareWith(touch.area) } }
    return WidgetPicture(image, touches, steps[0].second.label(kind), kind.opens)
}
