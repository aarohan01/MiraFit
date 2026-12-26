package dev.mirafit

import androidx.compose.ui.graphics.luminance
import java.time.LocalDate
import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class UpgradeTest {
    @Test
    fun brightOrangeBarsOnly() {
        val vivid = androidx.compose.ui.graphics.Color(0xFFEB6000)
        for (palette in palettes) {
            for (state in Intake.entries) {
                val label = intakeShade(state, !palette.light, false)
                val bar = intakeShade(state, !palette.light, true)
                if (state in listOf(Intake.APPROACHING, Intake.BUILDING) && palette.light) {
                    assertEquals(vivid, bar)
                    assertEquals(androidx.compose.ui.graphics.Color(0xFF943D02), label)
                    assertTrue(
                        (palette.colors.surface.luminance() + .05f) / (bar.luminance() + .05f) >= 3
                    )
                    assertTrue(
                        (palette.colors.surface.luminance() + .05f) / (label.luminance() + .05f) >=
                            4.5
                    )
                } else assertEquals(label, bar)
            }
        }
    }

    val day = LocalDate.parse("2026-12-01")
    val d = seed()
    val parts =
        listOf(Portion("cup", 2.0, "cup"), Portion("egg", 1.0, "egg"), Portion("apple", 100.0, "g"))

    @Test
    fun oldDiaryAndBackup() {
        // Synthetic fixtures produced by the unmodified 0.2.0 model and backup code.
        val old = decode(javaClass.getResourceAsStream("/old02.json")!!.bufferedReader().readText())
        val bytes = javaClass.getResourceAsStream("/old02.mfit")!!.readBytes()
        assertEquals(old, restore(bytes, "fixture-only", old))
        assertEquals(2040.0, old.goal, 0.0)
        assertEquals(4120.0, old.health[day.toString()]!!.steps!!, 0.0)
        assertTrue(old.food("tikka").deleted)
        assertEquals(439, old.log.single().n.kcal.roundToInt())
        assertEquals(old, decode(encode(old)))
    }

    @Test
    fun manyAtOnceAndRepeat() {
        val next = d.addMeal(day, 0, parts).put(day.toString(), 4, d.food("gravy").standard())
        assertEquals(324, Report(next, day, day).entries.filter { it.category == 0 }.map { it.n }.total().kcal.roundToInt())
        val tomorrow = day.plusDays(1)
        val repeated = next.repeat(tomorrow, 0).validate()
        assertEquals(7, repeated.log.size)
        assertEquals(8, next.repeat(tomorrow).validate().log.size)
        assertEquals(0, d.log.size)
        assertTrue(runCatching { d.addMeal(day, 0, parts + Portion("egg", 0.0, "egg")) }.isFailure)
        assertTrue(runCatching { d.repeat(day) }.isFailure)
    }

    @Test
    fun quickUnknown() {
        val q = d.quick(day, 0, "", 190.0, null).validate()
        val n = q.log.single().n
        assertNull(n.knownProtein)
        assertNull(n.knownFat)
        assertNull(n.knownCarbs)
        assertNull(n.fiber)
        assertTrue(q.food(q.log.single().portion.food).deleted)
        val next = q.addMeal(day, 1, parts)
        val r = Report(next, day, day)
        assertEquals(514, r.totals.kcal.roundToInt())
        assertNull(r.totals.knownProtein)
        assertTrue(csv(q).contains("190.0,,,,"))
        assertEquals(q, decode(encode(q)))
        assertEquals(26.0, d.quick(day, 2, "Snack", 149.0, 26.0).log.single().n.knownProtein!!, 0.0)
    }

    @Test
    fun portionsAndNesting() {
        val g = d.food("gravy")
        val one = d.breakdown(g, .5)
        assertEquals(g.n.kcal / 2, one.sumOf { it.kcal }, 1e-8)
        assertEquals(1.0, one.sumOf { it.share }, 1e-8)
        val t = one.first()
        assertEquals(.5, t.portion.amount, 1e-8)
        val ingredients = d.breakdown(t.food, t.scale)
        assertEquals(200.0, ingredients.first().portion.amount, 1e-8)
        assertEquals(t.kcal, ingredients.sumOf { it.kcal }, 1e-8)
    }

    @Test
    fun versionHistory() {
        val x =
            d.copy(favorites = setOf("gravy")).addMeal(day, 2, listOf(d.food("gravy").standard()))
        val g = x.food("gravy")
        val updated = x.recipe("Larger batch", g.parts, 3.0, "serving", 650.0)
        val next = x.revise(g, updated)
        assertEquals(x.log, next.log)
        assertEquals(x.food("plate").n, next.food("plate").n)
        assertTrue(next.food("gravy").deleted)
        assertTrue(updated.key in next.favorites)
        assertFalse(x.revise(null, updated).food("gravy").deleted)
    }

    @Test
    fun suggestions() {
        val next = d.addMeal(day, 0, parts + parts.last())
        assertEquals("apple", next.suggestions(0, "", 0).first().key)
        assertEquals(3, next.suggestions(0, "", 1).size)
        assertTrue(next.suggestions(0, "", 2).all { it.recipe })
        assertTrue(next.suggestions(0, "", 3).all { it.key in d.favorites })
        assertEquals("thigh", d.suggestions(0, "skinless raw", 0).single().key)
    }

    @Test
    fun contrast() {
        assertEquals(12, palettes.distinctBy { it.name }.size)
        palettes.forEach { p ->
            with(p.colors) {
                listOf(
                        background to onBackground,
                        surface to onSurface,
                        surface to onSurfaceVariant,
                        primary to onPrimary,
                        primaryContainer to onPrimaryContainer,
                        background to primary,
                        surface to primary,
                    )
                    .forEach { pair ->
                        val a = pair.first.luminance()
                        val b = pair.second.luminance()
                        assertTrue(p.name, (max(a, b) + .05) / (min(a, b) + .05) >= 4.5)
                    }
            }
        }
    }
}
