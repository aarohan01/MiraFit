package dev.mirafit

import android.app.Activity
import android.content.Context
import android.graphics.drawable.ColorDrawable
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.*
import androidx.core.view.WindowCompat
import kotlin.math.sqrt

// Sleep has the same color in every theme, one shade for each side.
private val sleepOnLight = Color(0xFF7D5260)
private val sleepOnDark = Color(0xFFEFB8C8)

/** What is still empty of any bar, in the app and on widgets. Nothing else uses this place of Material's colors. */
internal val ColorScheme.track: Color get() = surfaceDim

/** The line of a goal or a plan. It stands apart from the goal colors and from the color of the theme. */
internal val ColorScheme.goalLine: Color get() = surfaceBright

/** The bars and lines of sleep. */
internal val ColorScheme.sleep: Color get() = tertiary

/** How much two colors differ in brightness, from 1 to 21. Lines and icons need 3 to be seen well, and text 4.5. */
internal fun contrast(a: Color, b: Color): Float {
    val (dark, bright) = listOf(a.luminance(), b.luminance()).sorted()
    return (bright + .05f) / (dark + .05f)
}

/** Three steps of the main color for the parts of one bar. The palest still stands out from a card. */
internal fun ColorScheme.threeShades(): List<Color> {
    val steps = (0..100).map { lerp(primary, surface, it / 100f) }
    val most = contrast(primary, surface)
    val least = 3.1f
    return listOf(most, sqrt(most * least), least).map { wanted -> steps.last { contrast(it, surface) >= wanted } }
}

/**
 * A theme. The colors in [hex] are those of the page, the edges of controls, the cards, filled boxes, empty bars, the
 * lines between rows, text, quiet text, text on a chosen box, the chosen box, the main color, text on it, and the line
 * of a goal. Without them the theme takes its colors from the wallpaper.
 */
data class Palette(val name: String, val light: Boolean, val hex: String? = null) {
    /** The colors in use on this phone. */
    fun colors(c: Context): ColorScheme = fixed ?: wallpaperColors(c, light)

    /** The colors in [hex], or null for a theme that takes them from the wallpaper. */
    internal val fixed: ColorScheme? by lazy {
        val p = hex?.split(" ")?.map { Color(it.toLong(16) or 0xff000000L) } ?: return@lazy null
        val base = if (light) lightColorScheme() else darkColorScheme()
        base.copy(
            background = p[0],
            onBackground = p[6],
            surface = p[2],
            onSurface = p[6],
            surfaceVariant = p[3],
            onSurfaceVariant = p[7],
            primary = p[10],
            onPrimary = p[11],
            secondary = p[8],
            onSecondary = p[11],
            primaryContainer = p[9],
            onPrimaryContainer = p[8],
            secondaryContainer = p[9],
            onSecondaryContainer = p[8],
            outline = p[1],
            surfaceDim = p[4],
            surfaceBright = p[12],
            tertiary = if (light) sleepOnLight else sleepOnDark,
            outlineVariant = p[5],
            surfaceContainer = p[2],
            surfaceContainerHigh = p[2],
            surfaceContainerHighest = p[3],
            surfaceContainerLow = p[2],
            surfaceContainerLowest = p[0],
            surfaceTint = Color.Transparent,
            inverseSurface = p[6],
            inverseOnSurface = p[0],
            inversePrimary = p[9],
            error = if (light) Color(0xFFAE2439) else Color(0xFFFF8589),
        )
    }
}

/** The colors that Android makes from the wallpaper, in the places where MiraFit's own themes have theirs. */
private fun wallpaperColors(c: Context, light: Boolean): ColorScheme {
    val d = if (light) dynamicLightColorScheme(c) else dynamicDarkColorScheme(c)
    val card = if (light) d.surfaceContainerLowest else d.surfaceContainer
    val box = d.surfaceContainerHighest
    val page = if (light) d.surfaceContainerHigh else d.surfaceContainerLowest
    return d.copy(
        background = page,
        surface = card,
        surfaceVariant = box,
        secondary = d.primary,
        onSecondary = d.onPrimary,
        secondaryContainer = d.primaryContainer,
        onSecondaryContainer = d.onPrimaryContainer,
        surfaceDim = if (light) d.surfaceDim else d.outlineVariant,
        surfaceBright = d.tertiary,
        tertiary = if (light) sleepOnLight else sleepOnDark,
        outlineVariant = if (light) d.surfaceContainerHighest else d.outlineVariant,
        surfaceContainer = card,
        surfaceContainerHigh = card,
        surfaceContainerHighest = box,
        surfaceContainerLow = card,
        surfaceContainerLowest = page,
        surfaceTint = Color.Transparent,
        error = if (light) Color(0xFFAE2439) else Color(0xFFFF8589),
    )
}

/** Every theme. The app and the widgets save the place of a theme in this list, so a new one goes to its end. */
val palettes =
    listOf(
        Palette("Charcoal", false,
            "101214 6c7277 202427 2d3236 3f454a 363a3e f3f5f5 aeb5bd 55e3a5 15412e 55e3a5 0b2119 6fb4ff"),
        Palette("OLED Black", false,
            "000000 67686a 171718 272728 3b3b3d 303032 ebebef b0b1ba bfed77 2c3c0f bfed77 122000 6fb4ff"),
        Palette("Midnight", false,
            "091324 5c7496 14253d 1f334f 2f4666 273b58 f0f5fd b1c3de 82c5ff 12466c 82c5ff 061b34 ff9fd6"),
        Palette("Amethyst", false,
            "171122 796d93 29213a 372e4a 4a4061 403653 f7f2fd cabddd d5adff 50326c d5adff 28103c 6fb4ff"),
        Palette("Forest", false,
            "081a15 567c6f 102c23 1b3a30 2c4e42 244239 eef9f4 accfc1 69ebcb 174d40 69ebcb 062b23 6fb4ff"),
        Palette("Ember", false,
            "201410 8a6e64 34231c 443028 594239 4d3830 fdf4ee ddc1b2 f1cd6a 4f4119 f1cd6a 2b1d02 6fb4ff"),
        Palette("Daylight", true,
            "e3eaec 778689 fbfeff d8e0e3 d2dde0 dbe3e6 172322 4b595c 026343 b9e5cf 06734f ffffff 1b5fc1"),
        Palette("Sky", true,
            "dceafb 6f85a1 fdfdfe cfe0f5 c7ddf9 d3e3f8 142b47 3f556c 0351aa c3dbfe 1a60bb ffffff b0208f"),
        Palette("Lavender", true,
            "ece5fb 887e9e fdfdfe e3daf4 e1d6f9 e6ddf7 2b1f40 5a4c6b 6432a7 ddd2f9 7242b7 ffffff 1b5fc1"),
        Palette("Mint", true,
            "d8eee4 648b7c fcfefd cbe4d9 c1e3d5 cee7dc 12372e 395a4f 04655a b2e6db 007568 ffffff 1b5fc1"),
        Palette("Peach", true,
            "f9e5d6 9a7e65 fffdfb f1dac8 f4d6bd f4deca 402719 6a4c3d 60311e f6cdbe 6f3e2b ffffff 1b5fc1"),
        Palette("Rose", true,
            "f9e3ea 9f7985 fefdfd f2d7e0 f6d2de f5dbe3 401426 6b4254 8d0464 f5cbe1 9e1f73 ffffff 1b5fc1"),
        Palette("Graphite", false,
            "161616 757575 272727 353535 474747 3d3d3d f2f2f2 bdbdbd f2f2f2 4d4d4d f2f2f2 161616 6fb4ff"),
        Palette("Berry", false,
            "1d0f17 896a78 331f28 432c36 583e4a 4b343f fdf1f6 dcbccb f59dd4 622d4f f59dd4 3a0a28 6fb4ff"),
        Palette("Paper", true,
            "eaeaea 848484 ffffff e0e0e0 dcdcdc e3e3e3 0c0c0c 3a3a3a 0b0b0b d1d1d1 161616 ffffff 1b5fc1"),
        Palette("Olive", true,
            "eaeada 858564 fdfefb e0e0cd ddddc3 e3e3d0 262a14 50543c 4b520a d7deb5 59601d ffffff 1b5fc1"),
        Palette("Wallpaper dark", false),
        Palette("Wallpaper light", true),
    )

internal val darkThemes = palettes.indices.filter { !palettes[it].light }
internal val lightThemes = palettes.indices.filter { palettes[it].light }

/** The place of "Follow phone" in [preferences]. */
internal const val FOLLOW_PHONE = 2

/** The choices of Appearance as they are saved, for the screen and for the widgets, which are drawn without one. */
internal data class ChosenTheme(val mode: Int, val light: Int, val dark: Int) {
    fun palette(night: Boolean): Int = if (mode == 0 || mode == FOLLOW_PHONE && !night) light else dark
}

internal fun chosenTheme(c: Context): ChosenTheme {
    val prefs = c.getSharedPreferences("appearance", 0)
    return ChosenTheme(
        prefs.getInt("theme", 1).coerceIn(0, 2),
        prefs.getInt("dayPalette", 6).takeIf { it in lightThemes } ?: 6,
        prefs.getInt("nightPalette", 0).takeIf { it in darkThemes } ?: 0,
    )
}

/** [light] and [dark] are the themes picked for each side, and [selected] is the one in use now. */
data class Look(
    val mode: Int,
    val selected: Int,
    val light: Int,
    val dark: Int,
    val change: (Int) -> Unit,
    val pick: (Int) -> Unit,
)

val LocalLook = staticCompositionLocalOf { Look(1, 0, 6, 0, {}, {}) }
val dm = FontFamily(Font(R.font.dm_regular), Font(R.font.dm_bold, FontWeight.Bold))

/** One step heavier than body text, for a few words that should stand out a little. */
val dmMedium = FontFamily(Font(R.font.dm_medium))
private val type =
    Typography().let { t ->
        t.copy(
            displayLarge = t.displayLarge.copy(fontFamily = dm),
            displayMedium = t.displayMedium.copy(fontFamily = dm),
            displaySmall = t.displaySmall.copy(fontFamily = dm),
            headlineLarge = t.headlineLarge.copy(fontFamily = dm),
            headlineMedium = t.headlineMedium.copy(fontFamily = dm),
            // The titles of dialogs look like the titles of cards and sheets.
            headlineSmall =
                t.headlineSmall.copy(
                    fontFamily = dm,
                    fontSize = 22.sp,
                    lineHeight = 27.sp,
                    letterSpacing = (-0.6).sp,
                    fontWeight = FontWeight.Bold,
                ),
            bodyLarge = t.bodyLarge.copy(fontFamily = dm),
            bodyMedium = t.bodyMedium.copy(fontFamily = dm),
            bodySmall = t.bodySmall.copy(fontFamily = dm),
            titleMedium = t.titleMedium.copy(fontFamily = dm),
            titleSmall = t.titleSmall.copy(fontFamily = dm),
            titleLarge = t.titleLarge.copy(fontFamily = dm),
            labelLarge = t.labelLarge.copy(fontFamily = dm),
            labelMedium = t.labelMedium.copy(fontFamily = dm),
            labelSmall = t.labelSmall.copy(fontFamily = dm),
        )
    }

/** The look of the app for a page. The [background] is that of the theme when it is null. */
@Composable
fun MiraTheme(background: Color? = null, content: @Composable () -> Unit) {
    val c = LocalContext.current
    val prefs = remember(c) { c.getSharedPreferences("appearance", 0) }
    val saved = remember(c) { chosenTheme(c) }
    var mode by remember { mutableIntStateOf(saved.mode) }
    var motion by remember {
        mutableStateOf(
            Motion.entries[prefs.getInt("motion", 0).coerceIn(0, Motion.entries.lastIndex)]
        )
    }
    var light by remember { mutableIntStateOf(saved.light) }
    var dark by remember { mutableIntStateOf(saved.dark) }
    val selected = ChosenTheme(mode, light, dark).palette(isSystemInDarkTheme())
    val day = palettes[selected].light
    // With a new wallpaper, Android starts the page again and the colors are read anew.
    val configuration = LocalConfiguration.current
    val chosen = remember(c, configuration, selected) { palettes[selected].colors(c) }
    val still = phoneStandsStill()
    val colors = fading(chosen, !still && motion != Motion.OFF)
    LaunchedEffect(c, mode, chosen) {
        (c as? MainActivity)?.let {
            it.startsIn(mode)
            it.window.setBackgroundDrawable(ColorDrawable(chosen.background.toArgb()))
        }
    }
    val view = LocalView.current
    val haptics = remember(prefs, view) {
        Haptics(prefs.getBoolean("vibration", true), { prefs.edit().putBoolean("vibration", it).apply() }) {
            view.performHapticFeedback(it.constant)
        }
    }
    SideEffect {
        (c as? Activity)?.let {
            val controls = WindowCompat.getInsetsController(it.window, view)
            controls.isAppearanceLightStatusBars = day
            controls.isAppearanceLightNavigationBars = day
        }
    }
    fun change(i: Int) {
        mode = i
        prefs.edit().putInt("theme", i).apply()
        Widgets.changed(c)
    }
    val look =
        Look(mode, selected, light, dark, ::change) { i ->
            val isLight = palettes[i].light
            if (isLight) light = i else dark = i
            prefs.edit().putInt(if (isLight) "dayPalette" else "nightPalette", i).apply()
            // While MiraFit follows the phone, each side keeps a theme of its own.
            if (mode != FOLLOW_PHONE) change(if (isLight) 0 else 1)
            Widgets.changed(c)
        }
    CompositionLocalProvider(
        LocalLook provides look,
        LocalHaptics provides haptics,
        LocalMotion provides
            MotionLook(motion, still) {
                motion = it
                prefs.edit().putInt("motion", it.ordinal).apply()
            },
    ) {
        MaterialTheme(
            colorScheme = colors,
            typography = type,
            shapes =
                Shapes(
                    extraSmall = ControlShape,
                    small = ControlShape,
                    medium = CardShape,
                    large = CardShape,
                    extraLarge = CardShape,
                ),
        ) {
            Surface(Modifier.fillMaxSize(), color = background ?: colors.background, contentColor = colors.onBackground) {
                content()
            }
        }
    }
}

/** Tells Android the color that it shows while MiraFit starts, before any of the app runs. It keeps that for the next time. */
private fun Activity.startsIn(mode: Int) {
    val theme = if (mode == FOLLOW_PHONE) R.style.StartAsPhone else if (mode == 0) R.style.StartLight else R.style.StartDark
    // The app works the same without it.
    runCatching { splashScreen.setSplashScreenTheme(theme) }
}

/** The colors [to] which the screen changes, by way of those that it had before. The first ones are there at once. */
@Composable
private fun fading(to: ColorScheme, fades: Boolean): ColorScheme {
    val before = remember { arrayOf(to) }
    val way = remember(to) { Pair(before[0], Animatable(if (before[0] === to) 1f else 0f)) }
    LaunchedEffect(way) { way.second.animateTo(1f, tween(NORMAL)) }
    val part = way.second.value
    val shown = if (!fades || part >= 1f) to else remember(way, part) { mixed(way.first, to, part) }
    SideEffect { before[0] = shown }
    return shown
}

/** The colors between [a] and [b]. */
private fun mixed(a: ColorScheme, b: ColorScheme, part: Float): ColorScheme {
    fun of(color: (ColorScheme) -> Color) = lerp(color(a), color(b), part)
    return b.copy(
        primary = of { it.primary },
        onPrimary = of { it.onPrimary },
        primaryContainer = of { it.primaryContainer },
        onPrimaryContainer = of { it.onPrimaryContainer },
        inversePrimary = of { it.inversePrimary },
        secondary = of { it.secondary },
        onSecondary = of { it.onSecondary },
        secondaryContainer = of { it.secondaryContainer },
        onSecondaryContainer = of { it.onSecondaryContainer },
        tertiary = of { it.tertiary },
        background = of { it.background },
        onBackground = of { it.onBackground },
        surface = of { it.surface },
        onSurface = of { it.onSurface },
        surfaceVariant = of { it.surfaceVariant },
        onSurfaceVariant = of { it.onSurfaceVariant },
        inverseSurface = of { it.inverseSurface },
        inverseOnSurface = of { it.inverseOnSurface },
        error = of { it.error },
        outline = of { it.outline },
        outlineVariant = of { it.outlineVariant },
        surfaceBright = of { it.surfaceBright },
        surfaceDim = of { it.surfaceDim },
        surfaceContainer = of { it.surfaceContainer },
        surfaceContainerHigh = of { it.surfaceContainerHigh },
        surfaceContainerHighest = of { it.surfaceContainerHighest },
        surfaceContainerLow = of { it.surfaceContainerLow },
        surfaceContainerLowest = of { it.surfaceContainerLowest },
    )
}

/** Light, dark, or as the phone is, with every theme below. The theme of each side that is in use has a check. */
@Composable
fun ThemeGrid() {
    val look = LocalLook.current
    Chips(preferences, look.mode, action = look.change)
    Subheading("Dark themes")
    Themes(darkThemes, look.dark.takeIf { look.mode != 0 }, look.pick)
    Subheading("Light themes")
    Themes(lightThemes, look.light.takeIf { look.mode != 1 }, look.pick)
}

@Composable
internal fun Themes(choices: List<Int>, selected: Int?, pick: (Int) -> Unit) {
    val c = LocalContext.current
    choices.chunked(3).forEach { row ->
        // Previews stay in line when a long name takes two lines.
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            row.forEach { i ->
                val p = palettes[i]
                val cs = remember(c, p) { p.colors(c) }
                val on = i == selected
                PictureChoice(
                    p.name, on, Modifier.weight(1f), cs.background, cs.primary, cs.onPrimary,
                    choose = { pick(i) },
                ) {
                    ThemePicture(cs)
                    if (!on)
                        Box(Modifier.align(Alignment.TopEnd).size(9.dp).background(cs.primary, CircleShape))
                }
            }
        }
    }
}

/** A title and a card with a bar, in the colors of a theme. */
@Composable
private fun ThemePicture(cs: ColorScheme) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
        Box(Modifier.fillMaxWidth(.4f).height(4.dp).background(cs.onSurface, BarShape))
        Column(
            Modifier.fillMaxWidth().background(cs.surface, corners.miniature).padding(6.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(Modifier.fillMaxWidth(.45f).height(3.dp).background(cs.onSurfaceVariant, BarShape))
            Box(Modifier.fillMaxWidth().height(4.dp).background(cs.track, BarShape)) {
                Box(Modifier.fillMaxWidth(.65f).fillMaxHeight().background(cs.primary, BarShape))
            }
        }
    }
}

/** The theme in use, small enough for a line in Settings. */
@Composable
internal fun ThemeThumbnail(p: Palette) {
    val c = LocalContext.current
    val cs = remember(c, p) { p.colors(c) }
    Column(
        Modifier.size(46.dp, 32.dp)
            .background(cs.background, corners.miniature)
            .border(1.dp, MaterialTheme.colorScheme.outline, corners.miniature)
            .padding(5.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Box(Modifier.size(14.dp, 3.dp).background(cs.onSurface, BarShape))
        Box(Modifier.fillMaxWidth().background(cs.surface, corners.miniature).padding(horizontal = 4.dp, vertical = 5.dp)) {
            Box(Modifier.fillMaxWidth().height(3.dp).background(cs.track, BarShape)) {
                Box(Modifier.fillMaxWidth(.65f).fillMaxHeight().background(cs.primary, BarShape))
            }
        }
    }
}
