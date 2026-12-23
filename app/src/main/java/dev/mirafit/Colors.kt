package dev.mirafit

import android.app.Activity
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.core.view.WindowCompat

data class Palette(val name: String, val light: Boolean, val hex: String) {
    val colors by lazy {
        val p = hex.split(" ").map { Color(it.toLong(16) or 0xff000000L) }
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
            outline = p[7],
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

val palettes =
    listOf(
        Palette(
            "Charcoal",
            false,
            "101214 090a0c 1b1e21 23272b 33373c 2b2f33 f6f8f8 aeb5bd 55e3a5 122d25 55e3a5 0b2119",
        ),
        Palette(
            "OLED Black",
            false,
            "000000 070707 101011 1c1c1e 303034 26262a ffffff bbbcc4 c3ff6c 1a2c0d c3ff6c 122000",
        ),
        Palette(
            "Midnight",
            false,
            "091324 050b16 112139 182d49 2c4262 243653 f4f8ff b1c3de 82c5ff 153455 82c5ff 061b34",
        ),
        Palette(
            "Amethyst",
            false,
            "171122 0e0a16 261e36 322744 49395c 3c304d faf6ff cabddd d5adff 392452 d5adff 28103c",
        ),
        Palette(
            "Forest",
            false,
            "081a15 03100b 122b23 1b382e 2e5044 244036 f1fff9 accfc1 69ebcb 143e36 69ebcb 062b23",
        ),
        Palette(
            "Ember",
            false,
            "201410 130b08 32211c 402d25 5b4034 493127 fff8f2 ddc1b2 ffb080 502b16 ffb080 301305",
        ),
        Palette(
            "Daylight",
            true,
            "f4f6f7 e1e7e9 ffffff e8eeef dde5e6 e4e9eb 172322 515f62 056746 d9f6e9 06734f ffffff",
        ),
        Palette(
            "Sky",
            true,
            "edf5ff d2e5fc ffffff e1edfe d2e0f1 dce6f4 142b47 445a75 134fa3 d5e7ff 1a60bb ffffff",
        ),
        Palette(
            "Lavender",
            true,
            "f4f0ff e5dcf9 fffeff ede6fa ded6ee e6dff2 2b1f40 605271 6634a3 e8dcff 7242b7 ffffff",
        ),
        Palette(
            "Mint",
            true,
            "e9f7f0 d0e8dd fbfffd dcefe7 d0e4dc dcebe3 12372e 405f55 005f53 c7eddf 007568 ffffff",
        ),
        Palette(
            "Peach",
            true,
            "fff2e8 f9deca fffdf9 fce6d5 f0d9c7 f3e1d3 402719 725444 933b08 ffdfc7 aa480e ffffff",
        ),
        Palette(
            "Rose",
            true,
            "fff0f4 f8dce4 ffffff fce5ec efd5de f3dfe6 401426 74495c 9b1b54 ffdae9 ae245f ffffff",
        ),
    )

data class Look(
    val mode: Int,
    val selected: Int,
    val change: (Int) -> Unit,
    val pick: (Int) -> Unit,
)

val LocalLook = staticCompositionLocalOf { Look(1, 0, {}, {}) }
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

@Composable
fun MiraTheme(content: @Composable () -> Unit) {
    val c = LocalContext.current
    val prefs = remember(c) { c.getSharedPreferences("appearance", 0) }
    var mode by remember { mutableIntStateOf(prefs.getInt("theme", 1).coerceIn(0, 2)) }
    var motion by remember {
        mutableStateOf(
            Motion.entries[prefs.getInt("motion", 0).coerceIn(0, Motion.entries.lastIndex)]
        )
    }
    var light by remember { mutableIntStateOf(prefs.getInt("dayPalette", 6).coerceIn(6, 11)) }
    var dark by remember { mutableIntStateOf(prefs.getInt("nightPalette", 0).coerceIn(0, 5)) }
    val day = mode == 0 || (mode == 2 && !isSystemInDarkTheme())
    val selected = if (day) light else dark
    val colors = palettes[selected].colors
    val view = LocalView.current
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
    }
    val look =
        Look(mode, selected, ::change) { i ->
            val isLight = palettes[i].light
            if (isLight) light = i else dark = i
            prefs.edit().putInt(if (isLight) "dayPalette" else "nightPalette", i).apply()
            change(if (isLight) 0 else 1)
        }
    CompositionLocalProvider(
        LocalLook provides look,
        LocalMotion provides
            MotionLook(motion) {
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
            Surface(Modifier.fillMaxSize(), color = colors.background) { content() }
        }
    }
}

@Composable
fun ThemeGrid() {
    val look = LocalLook.current
    Chips(preferences, look.mode, action = look.change)
    for (start in listOf(0, 6)) {
        Subheading(if (start == 0) "Dark themes" else "Light themes")
        (start..start + 5).chunked(3).forEach { row ->
            // Previews stay in line when a long name takes two lines.
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { i ->
                    val p = palettes[i]
                    val cs = p.colors
                    val on = i == look.selected
                    val outline = if (on) cs.primary else Color.Gray.copy(alpha = .45f)
                    Column(
                        Modifier.weight(1f).selectable(on) { look.pick(i) }.padding(bottom = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            Modifier.fillMaxWidth()
                                .height(54.dp)
                                .background(cs.background, CardShape)
                                .border(if (on) 2.dp else 1.dp, outline, CardShape)
                                .padding(8.dp)
                        ) {
                            Column(
                                verticalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                Box(
                                    Modifier.fillMaxWidth(.4f)
                                        .height(4.dp)
                                        .background(cs.onSurface, BarShape)
                                )
                                Column(
                                    Modifier.fillMaxWidth()
                                        .background(cs.surface, ControlShape)
                                        .padding(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Box(
                                        Modifier.fillMaxWidth(.45f)
                                            .height(3.dp)
                                            .background(cs.onSurfaceVariant, BarShape)
                                    )
                                    Box(
                                        Modifier.fillMaxWidth()
                                            .height(4.dp)
                                            .background(cs.outlineVariant, BarShape)
                                    ) {
                                        Box(
                                            Modifier.fillMaxWidth(.65f)
                                                .fillMaxHeight()
                                                .background(cs.primary, BarShape)
                                        )
                                    }
                                }
                            }
                            Box(
                                Modifier.align(Alignment.TopEnd)
                                    .size(if (on) 17.dp else 9.dp)
                                    .background(cs.primary, CircleShape)
                            ) {
                                if (on) Icon(Icons.Default.Check, null, tint = cs.onPrimary)
                            }
                        }
                        Text(
                            p.name,
                            Modifier.padding(top = 4.dp),
                            textAlign = TextAlign.Center,
                            fontSize = 13.sp,
                            lineHeight = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color =
                                if (on) MaterialTheme.colorScheme.primary
                                else LocalContentColor.current,
                        )
                    }
                }
            }
        }
    }
}
