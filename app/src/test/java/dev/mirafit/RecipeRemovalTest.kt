package dev.mirafit

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class RecipeRemovalTest {
    private val d = seed()

    @Test
    fun progressBoundaries() {
        assertEquals(Intake.OPEN, level(84.9, 100.0))
        assertEquals(Intake.APPROACHING, level(85.0, 100.0))
        assertEquals(Intake.APPROACHING, level(100.0, 100.0))
        assertEquals(Intake.ABOVE, level(101.0, 100.0))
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
    fun ingredientsLeaveKitchenButNotTheMealsAndRecipesThatUseThem() {
        val logged = d.put("2026-12-18", 0, Portion("rice", 200.0, "g")).copy(favorites = setOf("rice"))
        val next = logged.deleteFromKitchen("rice")
        assertTrue(next.food("rice").deleted)
        assertTrue(next.favorites.isEmpty())
        assertEquals(logged.log, next.log)
        assertEquals(logged.food("plate").n, next.food("plate").n)
        assertEquals("Ingredient deleted", kitchenMessage(logged, next))
        assertTrue(next.suggestions(0, "rice", 0).none { it.key == "rice" })
        assertTrue(runCatching { next.deleteFromKitchen("rice") }.isFailure)
        // The same call takes a recipe out.
        assertEquals(d.deleteRecipe("bowl"), d.deleteFromKitchen("bowl"))
    }

    @Test
    fun aDeletedUsdaFoodCanBeSavedAgain() {
        val usda = fromUSDA("172195\tMilk, dry, nonfat, regular, with added vitamin A and vitamin D\t362\t36.16\t51.98\t0.77\t0\t")
        val kept = d.saveCatalogFood(usda)
        val next = kept.deleteFromKitchen(usda.key)
        val found = groupFoodSearch(next.foods, listOf(usda), "milk dry")
        assertTrue(found.saved.none { it.key == usda.key })
        assertTrue(found.usda.any { it.key == usda.key })
        assertEquals(kept, next.saveCatalogFood(found.usda.first { it.key == usda.key }))
    }

    @Test
    fun aDeletedStarterStaysDeleted() {
        val all = d.catalogUpdate()
        val milk = namedMilk.first().key
        val next = all.deleteFromKitchen(milk).deleteRecipe("bowl").catalogUpdate()
        assertTrue(next.food(milk).deleted)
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
