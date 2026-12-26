package dev.mirafit

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Bundle
import android.util.SizeF
import android.util.TypedValue
import android.widget.RemoteViews
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.unit.Density
import java.io.ByteArrayOutputStream

private const val OPEN = "dev.mirafit.widget.OPEN"
internal const val LOG = "dev.mirafit.widget.LOG"
internal const val UNDO = "dev.mirafit.widget.UNDO"

/** The address of a tap. Android tells two taps apart by it, not by what else an intent carries. */
private fun address(vararg parts: Any?): Uri =
    Uri.Builder().scheme("mirafit-widget").apply { parts.forEach { appendPath(it?.toString() ?: "-") } }.build()

/** The page that a tap on a widget opened the app for. Other apps can send this too, so nothing in it is taken for granted. */
internal fun Intent.widgetTap(): WidgetTap.Open? {
    // Opened again from the list of recent apps, long after the tap.
    if (action != OPEN || flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return null
    val (place, meal) = data?.pathSegments?.takeIf { it.size == 2 } ?: return null
    return Shortcut.entries.firstOrNull { it.name == place }?.let { WidgetTap.Open(it, meal.toIntOrNull()) }
}

/** How Add food opens for a tap, or null when the tap leads elsewhere. */
internal val Shortcut.start: AddStart?
    get() =
        when (this) {
            Shortcut.ADD -> AddStart.FOODS
            Shortcut.SEARCH -> AddStart.SEARCH
            Shortcut.SCAN -> AddStart.SCAN
            Shortcut.QUICK -> AddStart.QUICK
            Shortcut.DIARY, Shortcut.ACTIVITY, Shortcut.WEEK, Shortcut.WEIGHT -> null
        }

internal fun openIntent(c: Context, tap: WidgetTap.Open): Intent =
    Intent(c, MainActivity::class.java)
        .setAction(OPEN)
        .setData(address(tap.place.name, tap.meal))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

/** What a tap on the widget with this [id] sends to [WidgetTaps], which only this app can reach. */
internal fun tapIntent(c: Context, id: Int, tap: WidgetTap): Intent {
    val intent = Intent(c, WidgetTaps::class.java).addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
    return when (tap) {
        is WidgetTap.Log -> intent.setAction(LOG).setData(address(id, tap.food, tap.meal))
        is WidgetTap.Undo -> intent.setAction(UNDO).setData(address(id, tap.entry))
        is WidgetTap.Open -> error("Opens the app")
    }
}

/** The widget that was tapped, and the tap, as [tapIntent] wrote them. */
internal fun Intent.logTap(): Pair<Int, WidgetTap>? {
    val parts = data?.pathSegments.orEmpty()
    val id = parts.firstOrNull()?.toIntOrNull() ?: return null
    return when {
        action == LOG && parts.size == 3 -> parts[2].toIntOrNull()?.let { id to WidgetTap.Log(parts[1], it) }
        action == UNDO && parts.size == 2 -> id to WidgetTap.Undo(parts[1])
        else -> null
    }
}

private fun WidgetTap.pending(c: Context, id: Int): PendingIntent {
    val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    return if (this is WidgetTap.Open) PendingIntent.getActivity(c, 0, openIntent(c, this), flags)
    else PendingIntent.getBroadcast(c, 0, tapIntent(c, id, this), flags)
}

/** Draws widgets with the font, the corners, the photos, and the text size of this app and this phone. */
internal class WidgetPainter(private val c: Context) {
    private val fonts = widgetFonts(c)
    private val corners = WidgetShapes(savedCorners(c))
    private val metrics = c.resources.displayMetrics
    private val phoneCorner = c.resources.getDimension(android.R.dimen.system_app_widget_background_radius)
    private val app = chosenTheme(c)

    fun paint(kind: WidgetKind, facts: WidgetFacts, look: WidgetLook, size: SizeF, night: Boolean): WidgetPicture =
        drawWidget(
            kind, facts, look, palettes[look.theme ?: app.palette(night)].colors(c), fonts, corners, size.width, size.height,
            metrics.density, c.resources.configuration.fontScale, phoneCorner / metrics.density,
            { checkNotNull(c.getDrawable(it)).mutate() },
            { food -> photoId(food.icon)?.let { FoodPhotos.open(c, it) }?.asAndroidBitmap() },
        )

    /** How round the widget is, in pixels. */
    fun corner(look: WidgetLook): Float =
        if (look.phoneCorners) phoneCorner
        else corners.card.topStart.toPx(Size.Unspecified, Density(metrics.density))

    /** The widget with this [id], once for each of the [sizes] it has while the phone is turned or unfolded. */
    fun views(id: Int, kind: WidgetKind, facts: WidgetFacts, look: WidgetLook, sizes: List<SizeF>): RemoteViews {
        val bySize = sizes.associateWith { views(id, kind, facts, look, it) }
        return bySize.values.singleOrNull() ?: RemoteViews(bySize)
    }

    private fun views(id: Int, kind: WidgetKind, facts: WidgetFacts, look: WidgetLook, size: SizeF): RemoteViews {
        val day = paint(kind, facts, look, size, night = false)
        val views = RemoteViews(c.packageName, R.layout.widget)
        // The home screen changes between day and night by itself.
        if (look.theme == null && app.mode == FOLLOW_PHONE)
            views.setIcon(
                R.id.widget_picture, "setImageIcon", day.image.icon(), paint(kind, facts, look, size, night = true).image.icon(),
            )
        else views.setImageViewIcon(R.id.widget_picture, day.image.icon())
        views.setContentDescription(android.R.id.background, day.label)
        views.setViewOutlinePreferredRadius(android.R.id.background, corner(look), TypedValue.COMPLEX_UNIT_PX)
        views.setOnClickPendingIntent(android.R.id.background, WidgetTap.Open(day.opens).pending(c, id))
        views.removeAllViews(R.id.widget_presses)
        day.touches.forEach { touch ->
            val press = RemoteViews(c.packageName, R.layout.widget_press)
            val px = TypedValue.COMPLEX_UNIT_PX
            press.setViewLayoutWidth(R.id.widget_press, touch.area.width(), px)
            press.setViewLayoutHeight(R.id.widget_press, touch.area.height(), px)
            press.setViewLayoutMargin(R.id.widget_press, RemoteViews.MARGIN_LEFT, touch.area.left, px)
            press.setViewLayoutMargin(R.id.widget_press, RemoteViews.MARGIN_TOP, touch.area.top, px)
            press.setContentDescription(R.id.widget_press, touch.label)
            press.setOnClickPendingIntent(R.id.widget_press, touch.tap.pending(c, id))
            views.addView(R.id.widget_presses, press)
        }
        return views
    }

    /** As a PNG, because Android limits how large the plain pictures of one widget can be together. */
    private fun Bitmap.icon(): Icon {
        val bytes = ByteArrayOutputStream()
        check(compress(Bitmap.CompressFormat.PNG, 100, bytes))
        return Icon.createWithData(bytes.toByteArray(), 0, bytes.size())
    }
}

/** Stands in for a widget while the diary can't be read. The app says what is wrong. */
internal fun widgetProblem(c: Context, id: Int): RemoteViews =
    RemoteViews(c.packageName, R.layout.widget_start).apply {
        setTextViewText(R.id.widget_note, c.getString(R.string.widget_problem))
        setOnClickPendingIntent(android.R.id.background, WidgetTap.Open(Shortcut.DIARY).pending(c, id))
    }

/** The sizes in dp that the home screen gives a widget, in portrait and landscape. [usual] stands in when it says none. */
internal fun widgetSizes(options: Bundle, usual: SizeF): List<SizeF> {
    fun dp(name: String) = options.getInt(name).toFloat()
    val named = options.getParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java).orEmpty()
    val edges = listOf(
        SizeF(dp(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH), dp(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)),
        SizeF(dp(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH), dp(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)),
    )
    return listOf(named, edges).map { sizes -> sizes.filter { it.width >= 1 && it.height >= 1 }.distinct() }
        .firstOrNull { it.isNotEmpty() }?.take(MOST_SIZES) ?: listOf(usual)
}

/** A phone has two, and one that folds has four. */
private const val MOST_SIZES = 6
