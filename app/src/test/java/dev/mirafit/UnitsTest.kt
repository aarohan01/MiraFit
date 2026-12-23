package dev.mirafit

import org.junit.*
import org.junit.Assert.*

/** Weight, volume, a count, and one's own units: each kind has its own nutrition, and the rest is worked out. */
class UnitsTest {
    private val base =
        Food("x", "Yogurt", Nutrition(60.0, 10.0, 4.0, 1.0, 0.5), mapOf("g" to 100.0), note = "Label").withPortions()
    private val cup = Serving("cup", 1.0, Nutrition(150.0, 24.0, 10.0, 2.0, 1.0))
    private val food = base.withServing(cup)

    private fun kcal(f: Food, amount: Double, unit: String) = Portion(f.key, amount, unit).of(f).kcal

    @Test
    fun aWeightBringsTheOtherWeightsAndACupTheOtherVolumes() {
        assertEquals(listOf("g", "oz"), base.unitChoices())
        assertEquals(60 * 28.35 / 100, kcal(base, 1.0, "oz"), 1e-9)
        assertTrue(runCatching { kcal(base, 1.0, "cup") }.isFailure)
        assertEquals(setOf("g", "oz", "cup", "ml", "fl oz", "tsp", "tbsp"), food.unitChoices().toSet())
        // The typed values, not the ones for 100 g.
        assertEquals(cup.n, Portion("x", 1.0, "cup").of(food))
        assertEquals(24.0 / 240, Portion("x", 1.0, "ml").of(food).protein, 1e-9)
        assertEquals(150.0 / 16, kcal(food, 1.0, "tbsp"), 1e-9)
        assertEquals(33.0, kcal(food, 0.22, "cup"), 1e-9)
        for (unit in listOf("g", "oz")) assertEquals(kcal(base, 7.0, unit), kcal(food, 7.0, unit), 0.0)
        assertEquals(base.n, food.n)
    }

    @Test
    fun aCountAndAnOwnUnitAreAddedTheSameWay() {
        val more =
            food.withServing(Serving("unit", 2.0, Nutrition(90.0))).withServing(Serving("scoop", 1.0, Nutrition(30.0)))
        assertEquals(45.0, kcal(more, 1.0, "unit"), 1e-9)
        assertEquals(15.0, kcal(more, 0.5, "scoop"), 1e-9)
        assertEquals(
            listOf(UnitAmount("g", 100.0), UnitAmount("cup", 1.0), UnitAmount("unit", 2.0), UnitAmount("scoop", 1.0)),
            more.unitGroups(),
        )
        assertEquals(listOf(more.n) + more.servings!!.map { it.n }, more.servingList().map { it.n })
        // A unit, or one that is worked out from another, can't be there twice.
        for (unit in listOf("oz", "tbsp", "unit", "scoop"))
            assertTrue(unit, runCatching { more.withServing(Serving(unit, 1.0, Nutrition(5.0))) }.isFailure)
        assertTrue(runCatching { food.copy(servings = listOf(cup, cup)).check() }.isFailure)
        assertTrue(runCatching { base.copy(servings = listOf(cup)).check() }.isFailure)
    }

    @Test
    fun caloriesTellWhatACupWeighs() {
        assertEquals(250.0, Portion("x", 1.0, "cup").gramsOf(food)!!, 1e-9)
        val d = seed().let { it.copy(foods = it.foods + food) }
        assertEquals(125.0, d.estimatedWeight(listOf(Portion("x", 0.5, "cup")))!!, 1e-9)
        // Without calories on either side, 1 mL counts as 1 g.
        val water = Food("w", "Water", Nutrition(), mapOf("g" to 100.0)).withPortions()
        val glass = water.withServing(Serving("cup", 1.0, Nutrition()))
        assertEquals(240.0, Portion("w", 1.0, "cup").gramsOf(glass)!!, 1e-9)
    }

    @Test
    fun whatIsLeftEmptyIsWorkedOutFromTheCalories() {
        assertNull(nutritionFrom(listOf(null, 1.0, 1.0, 1.0, null), base.n))
        assertEquals(
            Nutrition(150.0, 25.0, 9.0, 2.5, 1.25),
            nutritionFrom(listOf(150.0, null, 9.0, null, null), base.n),
        )
        // What the first amount doesn't state stays unknown.
        val partly = nutritionFrom(listOf(120.0, null, null, null, null), Nutrition(60.0, 10.0, missing = 6))!!
        assertEquals(20.0, partly.knownProtein!!, 1e-9)
        assertNull(partly.knownCarbs)
        assertNull(partly.knownFat)
        assertNull(partly.fiber)
        assertEquals(Nutrition(5.0, missing = 1), nutritionFrom(listOf(5.0, null, null, null, null), Nutrition(0.0, 2.0)))
    }

    @Test
    fun aUnitChangesNothingThatWasLoggedBeforeAndSurvivesSaving() {
        val before = seed().let { it.copy(foods = it.foods + base) }
            .put("2026-12-20", 0, Portion("x", 80.0, "g"))
        val after = before.copy(foods = before.foods.map { if (it.key == "x") food else it })
            .put("2026-12-21", 0, Portion("x", 0.22, "cup"))
        assertEquals(before.log, after.log.dropLast(1))
        val reopened = decode(encode(after)).catalogUpdate()
        assertEquals(after.food("x"), reopened.food("x"))
        assertEquals(33.0, reopened.log.last().n.kcal, 1e-9)
        assertEquals("[" + com.google.gson.Gson().toJson(cup) + "]", rows(after).getValue("Foods").first { it.first() == "x" }.last())
        // A meal needs it now. Without one it can go, and nothing else changes.
        assertTrue(after.uses("x", "cup") && after.uses("x", "tbsp"))
        assertFalse(before.uses("x", "cup"))
        assertEquals(base, food.withoutServing(cup))
        // Diaries from before this say nothing about it.
        assertFalse("servings" in encode(before))
    }

    @Test
    fun amountsStartAtAHundredOrOne() {
        val d = seed().catalogUpdate()
        assertEquals(Portion("x", 100.0, "g"), base.start())
        assertEquals(Portion("carb_choc", 100.0, "ml"), d.food("carb_choc").start())
        assertEquals(Portion("egg", 1.0, "egg"), d.food("egg").start())
        assertEquals(Portion("oil", 1.0, "tbsp"), d.food("oil").start())
        assertEquals(Portion("gravy", 100.0, "g"), d.food("gravy").start())
        val amounts = wheelAmounts("cup", 1.0).map(::wheelNumber)
        assertTrue(amounts.containsAll(listOf("¼", "⅓", "½", "⅔", "¾", "1")))
        assertTrue("0.22" in wheelAmounts("cup", 0.22).map(::wheelNumber))
    }

    @Test
    fun eachKindOfUnitIsOfferedOnce() {
        val forms = ServingForms()
        assertEquals(UnitAmount("g", 100.0), UnitAmount(forms.first.unit, forms.first.amount))
        forms.add()
        assertEquals("1 cup", forms.open.label)
        assertFalse("g" in forms.free(forms.open) || "oz" in forms.free(forms.open))
        assertTrue("ml" in forms.free(forms.open))
        assertFalse("ml" in forms.free(forms.first))
        forms.add()
        assertEquals("1 unit", forms.open.label)
        forms.add()
        assertEquals("your own unit", forms.open.label)
        forms.open.name = "slice"
        assertEquals("1 slice", forms.open.label)
        // A typed name of a unit on the wheel is that unit.
        forms.open.name = "Cup"
        assertEquals("cup", forms.open.unit)
        // Without the first amount, the next one takes its place.
        forms.remove(forms.first)
        assertEquals("cup", forms.first.unit)
        // A label for a volume replaces the volume that was there.
        forms.scan(UnitAmount("ml", 240.0))
        assertEquals(1, forms.all.count { sameKind(it.unit, "ml") })
        assertEquals(UnitAmount("ml", 240.0), UnitAmount(forms.open.unit, forms.open.amount))
    }
}
