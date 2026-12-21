package dev.mirafit

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class RecipeRemovalTest {
    private val d = seed()

    @Test
    fun progressBoundaries() {
        // Green up to the target, orange up to 10% over, red beyond.
        assertEquals(Intake.OPEN, level(84.9, 100.0))
        assertEquals(Intake.OPEN, level(100.0, 100.0))
        assertEquals(Intake.APPROACHING, level(101.0, 100.0))
        assertEquals(Intake.APPROACHING, level(110.0, 100.0))
        assertEquals(Intake.ABOVE, level(111.0, 100.0))
        assertEquals(Intake.BUILDING, level(100.0, 140.0, true))
        assertEquals(Intake.REACHED, level(140.0, 140.0, true))
        assertEquals(Intake.REACHED, level(175.0, 140.0, true))
    }

    @Test
    fun settingsPreserved() {
        val x = d.copy(carbohydrateGoal = 200.0, fatGoal = 75.0, fiberGoal = 35.0)
        assertEquals(x, decode(encode(x)))
        assertTrue(runCatching { d.copy(fatGoal = 0.0).validate() }.isFailure)
        assertEquals(175.0, decode(encode(d)).carbTarget, 0.0)
    }

    @Test
    fun deleteUnusedAndFavorite() {
        val next = d.deleteRecipe("bowl")
        assertFalse(next.foods.any { it.key == "bowl" })
        assertFalse("bowl" in next.favorites)
        assertTrue(d.food("bowl").recipe)
        assertTrue(runCatching { d.deleteRecipe("rice") }.isFailure)
    }

    @Test
    fun preserveNestedAmountsAndDiary() {
        val whenLogged = "2026-12-18"
        val x =
            d.put(whenLogged, 2, Portion("tikka", 0.5, "pack"))
                .put(whenLogged, 4, Portion("plate", 1.0, "plate"))
        val y = x.deleteRecipe("tikka").deleteRecipe("gravy")
        assertEquals(x.log, y.log)
        assertTrue(y.food("tikka").deleted)
        assertTrue(y.food("gravy").deleted)
        assertEquals(x.calc(Portion("plate", 1.0, "plate")), y.calc(Portion("plate", 1.0, "plate")))
        assertEquals(csv(x), csv(y))
        assertEquals(y, decode(encode(y)))
        val pass = "verify-version-control"
        assertEquals(y, restore(backup(y, pass), pass, d))
        val day = LocalDate.parse(whenLogged)
        assertEquals(Report(x, day, day).totals, Report(y, day, day).totals)
        assertTrue(rows(y).getValue("Foods").none { it.first() == "tikka" })
        val r =
            Request(
                "sample123",
                "log",
                whenLogged,
                "Lunch",
                parts = listOf(Portion("tikka", 1.0, "pack")),
            )
        assertTrue(runCatching { y.applyRequest(r) }.isFailure)
    }

    @Test
    fun nestedCleanup() {
        val x = d.deleteRecipe("tikka").deleteRecipe("gravy").deleteRecipe("plate")
        assertFalse(x.foods.any { it.key in setOf("tikka", "gravy", "plate") })
        assertEquals(d.food("thigh"), x.food("thigh"))
    }

    @Test
    fun earlierVersion() {
        val line =
            encode(d.put("2026-12-18", 0, Portion("bowl", 1.0, "serving")))
                .replace(",\"deleted\":false", "")
        assertFalse(line.contains("deleted"))
        val decoded = decode(line)
        assertTrue(decoded.foods.none { it.deleted })
        assertEquals(d.foods, decoded.foods)
        assertEquals(d.food("bowl").n, decoded.log.single().n)
    }
}
