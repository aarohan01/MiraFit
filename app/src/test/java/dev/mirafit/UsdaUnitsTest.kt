package dev.mirafit

import java.io.File
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Cups, spoons, pieces, and servings that the USDA weighed, for its own foods and for those that came without them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UsdaUnitsTest {
    private val lines = File("src/main/assets/usda.tsv").readLines()
    private val usda = lines.map(::fromUSDA)
    private val context = RuntimeEnvironment.getApplication()

    private fun food(id: String) = usda.first { it.key == "fdc_$id" }

    private fun Food.grams(unit: String) = Portion(key, 1.0, unit).gramsOf(this)!!

    /** As a version before these units saved it. */
    private fun Food.weighed() = copy(units = units.filterKeys { it in listOf("g", "oz") }, catalogOnly = false)

    @Test
    fun everyUnitIsUsable() {
        assertEquals(7793, usda.size)
        for (f in usda) {
            assertEquals(f.name, Portion(f.key, 100.0, "g"), f.standard())
            for (unit in f.units.keys) {
                assertTrue(f.name + unit, unit == unit.trim() && unit.length in 1..30 && unit.none { it in "()\"" })
                assertTrue(f.name + unit, f.grams(unit) > 0 && f.grams(unit) <= 1501)
            }
            // A unit is listed once, also under the name that it is shown with.
            assertEquals(f.name, f.units.size, f.units.keys.map { displayUnit(it).lowercase() }.distinct().size)
        }
        assertTrue(usda.count { f -> f.units.keys.any { UnitKind.of(it) == UnitKind.VOLUME } } > 2500)
        assertTrue(usda.count { it.units.size > 2 } > 5500)
    }

    @Test
    fun theWeightsAreThoseOfTheTable() {
        val rice = food("168878")
        assertEquals(158.0, rice.grams("cup"), 1e-6)
        assertEquals(158.0 / 16, rice.grams("tbsp"), 1e-6)
        assertEquals(130 * 1.58, Portion(rice.key, 1.0, "cup").of(rice).kcal, 1e-6)
        val onion = food("170000")
        assertEquals(160.0, onion.grams("cup, chopped"), 1e-6)
        assertEquals(110.0, onion.grams("medium"), 1e-6)
        // It was only weighed chopped and sliced, so there is no plain cup.
        assertFalse("cup" in onion.units)
        assertEquals("1 medium (110 g)", Portion(onion.key, 1.0, "medium").shownLabel(onion))
        // Three cloves weigh 9 g, and half a cup of diced potatoes 75 g.
        assertEquals(3.0, food("169230").grams("clove"), 1e-6)
        assertEquals(150.0, food("170026").grams("cup, diced"), 1e-6)
        // The sizes of these are named as before.
        assertEquals(182.0, food("171688").grams("medium apple"), 1e-6)
        assertFalse("medium" in food("171688").units)
        // Nothing but a weight is listed for these.
        assertEquals(setOf("g", "oz"), food("170162").units.keys)
    }

    @Test
    fun savedFoodsGetTheUnitsAndLoggedMealsKeepTheirNumbers() {
        val day = LocalDate.of(2026, 12, 30)
        val rice = food("168878").weighed()
        val old = seed().catalogUpdate().let { it.copy(foods = it.foods + rice) }
            .put("$day", 0, Portion(rice.key, 150.0, "g")).put("$day", 1, Portion("rice", 80.0, "g")).put("$day", 2, Portion("apple", 1.0, "medium apple"))
        assertFalse("cup" in old.food("rice").units)
        val d = decode(encode(old)).catalogUpdate(context).validate()
        assertEquals(158.0, d.food(rice.key).grams("cup"), 1e-6)
        assertEquals(158.0, d.food("rice").grams("cup"), 1e-6)
        assertEquals(110.0, d.food("onion").grams("medium"), 1e-6)
        assertEquals(109.0, d.food("apple").grams("cup, slices"), 1e-6)
        assertEquals(old.log, d.log)
        for (f in old.foods) {
            assertEquals(f.n, d.food(f.key).n)
            assertTrue(f.name, d.food(f.key).units.entries.containsAll(f.units.entries))
            if (!f.recipe) assertEquals(f.name, old.food(f.key).standard(), d.food(f.key).standard())
        }
        // An egg is counted by itself already, and it is the large egg of the USDA.
        assertEquals(50.0, d.food("egg").grams("egg"), 1e-6)
        assertFalse("large" in d.food("egg").units)
        // What the USDA doesn't list as the same food stays as it was.
        for (key in listOf("gg", "masala", "cumin", "coriander", "matar", "whey", "milk")) assertEquals(key, old.food(key), d.food(key))
        assertEquals(d, d.catalogUpdate(context))
    }

    @Test
    fun aChangedFoodGetsThemWhileItHasTheSameName() {
        val d = seed().catalogUpdate().put("2026-12-30", 0, Portion("atta", 30.0, "g")).put("2026-12-30", 0, Portion("rice", 30.0, "g"))
        val atta = d.food("atta")
        val changed = d.editIngredient(atta, atta.copy(key = "atta2", n = atta.n * 1.1))
        val named = changed.editIngredient(changed.food("rice"), changed.food("rice").copy(key = "rice2", name = "Sona Masoori."))
        val after = named.catalogUpdate(context)
        assertEquals(120.0, after.latest("atta")!!.grams("cup"), 1e-6)
        assertFalse("cup" in after.latest("rice")!!.units)
        // A unit that was taken out later stays out.
        val without = after.copy(foods = after.foods.map { if (it.key == after.latest("atta")!!.key) it.weighed() else it })
        assertFalse("cup" in without.catalogUpdate(context).latest("atta")!!.units)
    }

    @Test
    fun ownIngredientsStayWithTheirOwnUnits() {
        val own = Food("own", "Rice.", Nutrition(130.0, 2.7, 28.0, .3), mapOf("g" to 100.0, "oz" to 100 / 28.35), note = "Label")
        val d = seed().let { it.copy(foods = it.foods + own) }.catalogUpdate(context)
        assertEquals(setOf("g", "oz"), d.food("own").units.keys)
    }

    @Test
    fun theWeightsStayWhenTheNutritionIsEdited() {
        for (id in listOf("168878", "170000", "173468", "171688", "173424")) {
            val f = food(id).copy(catalogOnly = false)
            fun same(edited: Food) {
                assertEquals(f.name, f.units.keys, edited.units.keys)
                for (unit in f.units.keys) assertEquals(f.name + " " + unit, f.grams(unit), edited.grams(unit), 1e-6 * f.grams(unit))
            }
            same(ServingForms(f).food(f.name, f.note, null))
            same(ServingForms(f).apply { first.fields[0] = "${f.n.kcal + 10}" }.food(f.name, f.note, null))
        }
    }
}
