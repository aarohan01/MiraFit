package dev.mirafit

import java.time.LocalDate
import org.junit.*
import org.junit.Assert.*

class AdditionalTest {
    val seed = seed()

    @Test
    fun labelAndUnknown() {
        val f =
            Food(
                name = "=Not a formula",
                n = Nutrition(110.0, 20.0, 4.0, 1.5),
                units = mapOf("scoop" to 1.0, "g" to 30.0),
            )
        val x = seed.copy(foods = seed.foods + f).put("2024-02-29", 2, Portion(f.key, 15.0, "g"))
        assertEquals(55.0, x.log.single().n.kcal, 1e-6)
        assertTrue(csv(x).contains("'=Not a formula"))
        assertNull(decode(encode(x)).log.single().n.fiber)
    }

    @Test
    fun modifiedSettings() {
        val x =
            seed.copy(
                goal = 2020.0,
                protein = 180.0,
                hidden = setOf(0, 2),
                categories = seed.categories + "Extra",
                favorites = setOf("gg"),
            )
        assertEquals(x, decode(encode(x)))
        assertTrue(
            runCatching { seed.copy(hidden = seed.categories.indices.toSet()).validate() }.isFailure
        )
    }

    @Test
    fun bounds() {
        val x =
            seed
                .put("2026-12-31", 2, Portion("rice", 100.0, "g"))
                .put("2027-01-01", 2, Portion("rice", 200.0, "g"))
        val a = LocalDate.parse("2026-12-31")
        val range = range(a, 2)
        assertEquals(130.0, Report(x, range.first, range.second).totals.kcal, 1e-6)
        assertEquals(390.0, Report(x, a, a.plusDays(1)).totals.kcal, 1e-6)
    }

    @Test
    fun duplicateAndCorrupt() {
        assertTrue(
            runCatching { seed.copy(foods = seed.foods + seed.foods.first()).validate() }.isFailure
        )
        assertTrue(runCatching { decode("not JSON") }.isFailure)
        assertTrue(runCatching { request("{}") }.isFailure)
        assertTrue(runCatching { restore(byteArrayOf(1, 2, 3), "0123456789", seed) }.isFailure)
    }
}
