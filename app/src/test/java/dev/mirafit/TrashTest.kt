package dev.mirafit

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class TrashTest {
    private val today = LocalDate.of(2026, 12, 25)
    private val d = seed().catalogUpdate()
    private val own =
        Food("own", "Atta", Nutrition(360.0, 12.0, 72.0, 2.0, 10.0), mapOf("g" to 100.0), note = "Label", icon = "wheat")
            .withPortions()

    private fun Diary.item() = trash!!.single()

    @Test
    fun aDeletedEntryGoesBackToItsOwnDayAndMeal() {
        val logged = d.put("2026-12-20", 2, Portion("rice", 200.0, "g")).put("2026-12-20", 2, Portion("egg", 1.0, "egg"))
        val entry = logged.log.first()
        val next = logged.trashEntry(entry, today).validate()
        assertEquals(listOf("egg"), next.log.map { it.portion.food })
        assertEquals(entry, next.item().entry)
        assertEquals(1, next.trashCount)
        assertEquals(30, next.item().daysLeft(today))
        val back = next.restore(next.item()).validate()
        assertEquals(logged.log.toSet(), back.log.toSet())
        assertEquals(0, back.trashCount)
        assertNull(back.trash)
    }

    @Test
    fun aDeletedFoodComesBackWithItsHeartPictureAndUnits() {
        val cup = own.withServing(Serving("cup", 1.0, Nutrition(455.0, 15.0, 90.0, 2.0)))
        val kept = d.copy(foods = d.foods + cup, favorites = d.favorites + "own")
        val next = kept.trashFood("own", today).validate()
        assertTrue(next.food("own").deleted)
        assertFalse("own" in next.favorites)
        assertEquals(kept.foods, next.restore(next.item()).foods)
        assertEquals(kept.favorites, next.restore(next.item()).favorites)
        assertFalse("rice" in d.trashFood("rice", today).let { it.restore(it.item()) }.favorites - d.favorites)
    }

    @Test
    fun aRecipeThatNothingUsesStaysUntilItIsGoneForGood() {
        val next = d.trashFood("bowl", today)
        assertTrue(next.food("bowl").deleted)
        // Deleting another one doesn't clear it away.
        val both = next.trashFood("plate", today)
        assertEquals(setOf("bowl", "plate"), both.trashed(today).mapNotNull { it.food }.toSet())
        assertEquals("plate", both.trashed(today).first().food)
        val one = both.deleteForGood(setOf(both.trashed(today).first().key))
        assertTrue(one.foods.none { it.key == "plate" })
        assertEquals(d.food("bowl"), one.restore(one.item()).food("bowl"))
        assertEquals(d.favorites, one.restore(one.item()).favorites)
        val none = one.deleteForGood(setOf(one.item().key))
        assertNull(none.trash)
        assertTrue(none.foods.none { it.key == "bowl" })
        // What a meal or a recipe still uses stays, and only leaves Kitchen.
        val used = d.put("2026-12-20", 0, Portion("bowl", 1.0, "serving")).trashFood("bowl", today)
        assertEquals(used.log, used.deleteForGood(setOf(used.item().key)).validate().log)
    }

    @Test
    fun nothingStaysLongerThanThirtyDays() {
        val quick = d.quick(today, 0, "Biscuit", 60.0, null)
        val next = quick.trashEntry(quick.log.single(), today).trashFood("bowl", today.plusDays(3))
        assertEquals(1, next.trash!!.first().daysLeft(today.plusDays(29)))
        assertSame(next, next.tidyTrash(today.plusDays(29)))
        assertEquals(1, next.trashed(today.plusDays(30)).size)
        val later = next.tidyTrash(today.plusDays(30))
        assertEquals("bowl", later.item().food)
        assertTrue(later.foods.none { it.name == "Biscuit" })
        val last = later.tidyTrash(today.plusDays(33))
        assertNull(last.trash)
        assertTrue(last.foods.none { it.key == "bowl" })
        // An unsaved recipe may still use it.
        assertTrue(later.tidyTrash(today.plusDays(33), setOf("bowl")).food("bowl").deleted)
        // A phone with a wrong date doesn't keep things for longer.
        assertEquals(30, next.trash!!.first().daysLeft(today.minusDays(9)))
    }

    @Test
    fun aRecipeComesBackWithItsIngredientsAsTheyAreNow() {
        val withOwn = d.copy(foods = d.foods + own)
        val roti = withOwn.recipe("Roti", listOf(Portion("own", 200.0, "g")), 1.0, "serving", 260.0, key = "roti")
        val saved = withOwn.copy(foods = withOwn.foods + roti, favorites = withOwn.favorites + "roti")
            .put("2026-12-20", 0, Portion("roti", 1.0, "serving"))
        val gone = saved.trashFood("roti", today)
        val edited = gone.editIngredient(own, ServingForms(own).apply { first.fields[0] = "400" }.food("Atta", "Label", "wheat"))
        val back = edited.restore(edited.item()).validate()
        val now = back.foods.single { it.name == "Roti" && !it.deleted }
        assertEquals(800.0, now.n.kcal, 1e-9)
        assertTrue(now.key in back.favorites)
        assertEquals(saved.log, back.log)
        assertNull(back.trash)
    }

    @Test
    fun anIngredientDeletedWithItsRecipeCanComeBackInAnyOrder() {
        val withOwn = d.copy(foods = d.foods + own)
        val roti = withOwn.recipe("Roti", listOf(Portion("own", 200.0, "g")), 1.0, "serving", 260.0, key = "roti")
        val saved = withOwn.copy(foods = withOwn.foods + roti)
        val gone = saved.trashFood("own", today).trashFood("roti", today)
        val recipe = gone.trashed(today).first()
        val ingredient = gone.trashed(today).last()
        assertEquals(saved.foods, gone.restore(recipe).restore(ingredient).validate().foods)
        assertEquals(saved.foods, gone.restore(ingredient).restore(recipe).validate().foods)
        // Without the ingredient the recipe still counts with it.
        val without = gone.deleteForGood(setOf(ingredient.key))
        assertEquals(roti, without.restore(without.item()).validate().food("roti"))
    }

    @Test
    fun aUsdaFoodThatWasSavedAgainIsNoLongerInTheTrash() {
        val usda = fromUSDA("173627\tChicken thigh, raw\t121\t19.66\t0\t4.12\t0\t")
        val kept = d.saveCatalogFood(usda)
        val next = kept.trashFood(usda.key, today)
        assertTrue(next.food(usda.key).catalogOnly)
        assertEquals(kept.foods, next.restore(next.item()).foods)
        val again = next.saveCatalogFood(usda)
        assertTrue(again.trashed(today).isEmpty())
        assertNull(again.tidyTrash(today).trash)
        assertEquals(1, again.trashFood(usda.key, today.plusDays(1)).trashCount)
    }

    @Test
    fun olderDiariesOpenAndBackupsCarryTheTrash() {
        assertFalse("trash" in encode(d))
        assertEquals(0, decode(encode(d)).trashCount)
        val logged = d.put("2026-12-20", 0, Portion("egg", 1.0, "egg"))
        val next = logged.trashEntry(logged.log.single(), today).trashFood("bowl", today)
        assertEquals(next, decode(encode(next)))
        val pass = "verify-version-control"
        assertEquals(next, restore(backup(next, pass), pass, d))
        // Something in it that can't be read is left out and doesn't lock the diary.
        val strange = next.copy(
            trash = listOf(
                Trashed(day = "soon", food = "bowl"),
                Trashed(day = today.toString()),
                Trashed(day = today.toString(), food = "nowhere"),
                Trashed(day = today.toString(), entry = Entry("x", "2026-12-20", 90, Portion("egg", 1.0, "egg"), Nutrition())),
            )
        )
        assertTrue(decode(encode(strange)).trashed(today).isEmpty())
        assertNull(strange.tidyTrash(today).trash)
    }

    @Test
    fun aRemovalByMiraGoesToTheTrashToo() {
        val logged = d.put("2026-12-20", 0, Portion("egg", 1.0, "egg"), "entry-1")
        val next = logged.applyRequest(Request("remove-entry", "remove", target = "entry-1", expected = logged.log.single()))
        assertTrue(next.log.isEmpty())
        assertEquals("entry-1", next.item().entry?.key)
        assertEquals(30, next.item().daysLeft(LocalDate.now()))
    }

    @Test
    fun whatIsInTheTrashStillNeedsItsUnits() {
        val cup = own.withServing(Serving("cup", 1.0, Nutrition(455.0, 15.0, 90.0, 2.0)))
        val logged = d.copy(foods = d.foods + cup).put("2026-12-20", 0, Portion("own", 1.0, "cup"))
        val gone = logged.trashEntry(logged.log.single(), today)
        // The cup is taken away meanwhile. The meal still comes back with it.
        val forms = ServingForms(cup).apply { change(kept[1]) }
        forms.remove()
        val next = gone.editIngredient(cup, forms.food(cup.name, cup.note, cup.icon))
        assertEquals(logged.log, next.restore(next.item()).validate().log)
    }

    @Test
    fun theFoodSaysWhichRecipesUseIt() {
        assertEquals(listOf("Chicken gravy • example"), d.recipesWith("tikka").map { it.name })
        assertTrue(d.trashFood("gravy", today).recipesWith("tikka").isEmpty())
        assertTrue(d.recipesWith("bowl").isEmpty())
    }
}
