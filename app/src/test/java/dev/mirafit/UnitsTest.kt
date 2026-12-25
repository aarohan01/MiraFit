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
        fun open() = forms.sheet ?: forms.first
        fun ServingForm.type(vararg values: String) = values.forEachIndexed { i, v -> fields[i] = v }
        assertEquals(UnitAmount("g", 100.0), UnitAmount(open().unit, open().amount))
        forms.first.type("60", "10", "4", "1")
        assertNull(forms.sheet)
        forms.add()
        // It can join the list once its calories are there.
        assertFalse(forms.ready)
        assertEquals("1 cup", open().label)
        assertFalse("g" in forms.free(open()) || "oz" in forms.free(open()))
        assertTrue("ml" in forms.free(open()))
        // One that was only just started leaves nothing behind. What was typed waits for the next time.
        forms.close()
        assertFalse(forms.unfinished)
        assertEquals(listOf("g"), forms.all.map { it.unit })
        forms.add()
        open().type("150")
        forms.close()
        assertTrue(forms.unfinished)
        assertEquals(1, forms.all.size)
        forms.add()
        assertEquals("150", open().fields[0])
        assertTrue(forms.ready)
        forms.keep()
        assertNull(forms.sheet)
        assertFalse("ml" in forms.free(forms.first))
        assertFalse(forms.unfinished)
        // A change counts once it is kept.
        forms.change(forms.all[1])
        open().type("160")
        forms.close()
        assertEquals("150", forms.all[1].fields[0])
        assertFalse(forms.unfinished)
        forms.change(forms.all[1])
        open().type("160")
        assertTrue(forms.ready)
        forms.keep()
        assertEquals("160", forms.all[1].fields[0])
        assertEquals(2, forms.all.size)
        forms.add()
        assertEquals("1 unit", open().label)
        open().type("30")
        forms.keep()
        forms.add()
        assertEquals("your own unit", open().label)
        open().name = "slice"
        assertEquals("1 slice", open().label)
        open().type("20")
        assertTrue(forms.ready)
        // A typed name of a unit on the wheel is that unit, and it is there already.
        open().name = "Cup"
        assertEquals("cup", open().unit)
        assertTrue(forms.taken)
        assertFalse(forms.ready)
        open().name = "slice"
        forms.keep()
        // The first amount stays. Any other can go and come back to its place.
        val cup = forms.all[1]
        forms.remove(forms.first)
        assertEquals(4, forms.all.size)
        forms.remove(cup)
        assertEquals(listOf("g", "unit", "slice"), forms.all.map { it.unit })
        forms.putBack(cup, 1)
        assertEquals(listOf("g", "cup", "unit", "slice"), forms.all.map { it.unit })
        forms.putBack(cup, 1)
        assertEquals(4, forms.all.size)
        // A label for a volume replaces the volume that was there.
        forms.scan(UnitAmount("ml", 240.0))
        assertEquals(1, forms.all.count { sameKind(it.unit, "ml") })
        assertEquals(UnitAmount("ml", 240.0), UnitAmount(forms.first.unit, forms.first.amount))
    }

    @Test
    fun anIngredientOpensForEditingExactlyAsItWasSaved() {
        val d = seed().catalogUpdate()
        for (f in d.foods.filter { !it.recipe && !it.deleted } + food + base) {
            val forms = ServingForms(f)
            val again = forms.food(f.name, f.note, f.icon).copy(key = f.key)
            assertEquals(f.name, f.n, again.n)
            for ((unit, amount) in f.units) assertEquals("${f.name} $unit", amount, again.units[unit] ?: -1.0, 1e-9 * amount)
            assertEquals(f.name, f.servings, again.servings)
        }
        // New calories for 100 g count for the weights only. A cup keeps its own.
        val forms = ServingForms(food)
        forms.first.fields[0] = "80"
        val changed = forms.food("Yogurt", "Label", null)
        assertEquals(80.0, Portion(changed.key, 100.0, "g").of(changed).kcal, 1e-9)
        assertEquals(150.0, Portion(changed.key, 1.0, "cup").of(changed).kcal, 1e-9)
    }
}
