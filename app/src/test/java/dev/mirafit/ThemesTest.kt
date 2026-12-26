package dev.mirafit

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** What can be seen in every theme, and what a saved choice of one means. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ThemesTest {
    private val c = RuntimeEnvironment.getApplication()
    private val saved = c.getSharedPreferences("appearance", 0)

    @After
    fun reset() {
        saved.edit().clear().commit()
    }

    /** Every pair of colors has at least this contrast, in every theme. */
    private fun everywhere(what: String, least: Double, colors: ColorScheme.() -> Pair<Color, Color>) {
        for (p in palettes) {
            val (a, b) = p.colors(c).colors()
            assertTrue("${p.name}: $what is ${contrast(a, b)}", contrast(a, b) >= least)
        }
    }

    @Test
    fun textCanBeReadInEveryTheme() {
        everywhere("text on the page", 7.0) { background to onBackground }
        everywhere("text on a card", 7.0) { surface to onSurface }
        everywhere("quiet text on a card", 4.5) { surface to onSurfaceVariant }
        everywhere("quiet text on the page", 4.5) { background to onSurfaceVariant }
        everywhere("text in a filled box", 4.5) { surfaceVariant to onSurface }
        everywhere("a unit in a filled box", 4.5) { surfaceVariant to onSurfaceVariant }
        everywhere("text on a button", 4.5) { primary to onPrimary }
        everywhere("text on a chosen box", 4.5) { primaryContainer to onPrimaryContainer }
        everywhere("a text button on the page", 4.5) { background to primary }
        everywhere("a text button on a card", 4.5) { surface to primary }
        everywhere("Delete on a card", 4.5) { surface to error }
        everywhere("Delete on the page", 4.5) { background to error }
    }

    @Test
    fun whatStandsAroundTheTextCanBeSeenInEveryTheme() {
        everywhere("a card on the page", 1.15) { background to surface }
        everywhere("the empty part of a bar", 1.3) { surface to track }
        everywhere("a filled box", 1.19) { surface to surfaceVariant }
        everywhere("the edge of a control", 3.0) { surface to outline }
        everywhere("the edge of the chosen one", 3.0) { surface to primary }
        everywhere("the line of a goal", 3.0) { surface to goalLine }
        everywhere("sleep", 3.0) { surface to sleep }
        everywhere("active calories", 3.0) { surface to burnActive }
        everywhere("total calories", 3.0) { surface to burnPassive }
        for (i in 0..2) everywhere("shade $i", 3.0) { surface to threeShades()[i] }
        for (p in palettes) {
            val (first, second, third) = p.colors(c).threeShades()
            assertTrue(p.name, contrast(first, second) >= 1.3 && contrast(second, third) >= 1.3)
        }
        for (state in Intake.entries)
            for (p in palettes) {
                val bar = intakeShade(state, !p.light, bar = true)
                assertTrue("${p.name}: $state on a card", contrast(p.colors(c).surface, bar) >= 3)
                assertTrue("${p.name}: $state beside what is empty", contrast(p.colors(c).track, bar) >= 2)
            }
    }

    @Test
    fun sleepKeepsItsColorInEveryTheme() {
        for (p in palettes) assertEquals(p.name, Color(if (p.light) 0xFF7D5260 else 0xFFEFB8C8), p.colors(c).sleep)
        // The one it had while no theme said it.
        assertEquals(lightColorScheme().tertiary, palettes[6].colors(c).sleep)
        assertEquals(darkColorScheme().tertiary, palettes[0].colors(c).sleep)
    }

    @Test
    fun aSavedThemeStaysTheSame() {
        // The app and the widgets save places in this list.
        assertEquals(
            listOf(
                "Charcoal", "OLED Black", "Midnight", "Amethyst", "Forest", "Ember", "Daylight", "Sky", "Lavender", "Mint", "Peach", "Rose",
                "Graphite", "Berry", "Paper", "Olive", "Wallpaper dark", "Wallpaper light",
            ),
            palettes.map { it.name },
        )
        for ((i, p) in palettes.withIndex()) assertEquals(p.name, i in darkThemes, !p.light)
        assertEquals(9, darkThemes.size)
        assertEquals(9, lightThemes.size)

        fun chosen(mode: Int, day: Int, night: Int): ChosenTheme {
            saved.edit().putInt("theme", mode).putInt("dayPalette", day).putInt("nightPalette", night).commit()
            return chosenTheme(c)
        }
        for (mode in 0..2) for (day in lightThemes) for (night in darkThemes)
            assertEquals(ChosenTheme(mode, day, night), chosen(mode, day, night))
        // A theme of the wrong side, or one that this version doesn't have, gives way to the first of its side.
        assertEquals(ChosenTheme(1, 6, 0), chosen(1, 3, 8))
        assertEquals(ChosenTheme(1, 6, 0), chosen(1, 99, -1))
        saved.edit().clear().commit()
        assertEquals(ChosenTheme(1, 6, 0), chosenTheme(c))
    }

    @Test
    fun aFinishedDayUnderItsGoalIsNotCloseToIt() {
        assertEquals(Intake.APPROACHING, level(95.0, 100.0))
        assertEquals(Intake.OPEN, level(95.0, 100.0, finished = true))
        assertEquals(Intake.OPEN, level(100.0, 100.0, finished = true))
        assertEquals(Intake.ABOVE, level(101.0, 100.0, finished = true))
        // Protein that was missed stays missed.
        assertEquals(Intake.BUILDING, level(95.0, 100.0, minimum = true, finished = true))
        assertEquals(Intake.REACHED, level(100.0, 100.0, minimum = true, finished = true))
    }

    @Test
    fun aNumberInAFieldHasItsComma() {
        fun shown(text: String) = Thousands.filter(AnnotatedString(text)).text.text
        assertEquals(
            listOf("", "8", "800", "8,000", "12,345", "1,234,567", "1,800.5", "1.2345", "abc"),
            listOf("", "8", "800", "8000", "12345", "1234567", "1800.5", "1.2345", "abc").map(::shown),
        )
        // The cursor keeps its place between the same digits.
        for (text in listOf("8000", "12345", "1234567.25")) {
            val places = Thousands.filter(AnnotatedString(text)).offsetMapping
            for (i in 0..text.length) assertEquals(i, places.transformedToOriginal(places.originalToTransformed(i)))
            val length = shown(text).length
            assertEquals(length, places.originalToTransformed(text.length))
            val back = (0..length).map(places::transformedToOriginal)
            assertEquals(back.sorted(), back)
        }
    }
}
