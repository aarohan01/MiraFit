package dev.mirafit

import java.io.File
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/** The Indian dishes that come with MiraFit, and how the search finds them beside the USDA foods. */
class DishesTest {
    private val read = File("src/main/assets/dishes.tsv").readLines().map(::fromDish)
    private val dishes = read.map { it.first }
    private val usda = File("src/main/assets/usda.tsv").readLines().map(::fromUSDA)
    private val before = dishWords

    @Before
    fun words() {
        dishWords = read.associate { (food, words) -> food.key to words }
    }

    @After
    fun reset() {
        dishWords = before
    }

    private fun dish(name: String) = dishes.first { it.name.substringBefore('.') == name }

    private fun find(query: String) = groupFoodSearch(emptyList(), (dishes + usda).matched(query), query)

    private fun first(query: String) = find(query).also { assertTrue(query, it.dishesFirst) }.dishes.first().name.substringBefore('.')

    @Test
    fun everyDishIsUsable() {
        assertEquals(221, dishes.size)
        assertEquals(dishes.size, dishes.distinctBy { it.key }.size)
        assertEquals(dishes.size, dishes.distinctBy { it.name }.size)
        assertTrue(dishes.none { d -> usda.any { it.key == d.key } })
        for (d in dishes) {
            assertTrue(d.name, d.dish && d.listed && d.fromCatalog && d.catalogOnly)
            assertEquals(d.name, parseTitle(d.name).stored())
            assertTrue(d.name, (d.n.fiber ?: 0.0) <= d.n.carbs + 1e-9)
            d.standard().of(d)
        }
        assertTrue(usda.none { it.dish })
    }

    @Test
    fun aDishStartsWithThePortionOfItsTable() {
        val dal = dish("Dal")
        assertEquals(Portion(dal.key, 1.0, "cup"), dal.standard())
        assertEquals(348.0, dal.standard().of(dal).kcal, 1e-6)
        val roti = dish("Roti")
        assertEquals(Portion(roti.key, 1.0, "medium roti"), roti.start())
        assertEquals(299 * .4, roti.start().of(roti).kcal, 1e-6)
        // The British table has no portions, so those are weighed.
        val methi = dish("Aloo Methi")
        assertEquals(Portion(methi.key, 100.0, "g"), methi.standard())
        assertEquals("UK CoFID 2021 · 15-628", methi.note)
    }

    @Test
    fun carbsOfTheBritishTableIncludeFiberLikeAllOthers() {
        // Listed as 4.9 g without fiber, and 7.2 g of fiber.
        val okra = dish("Bhindi Sabzi")
        assertEquals(12.1, okra.n.carbs, 1e-9)
        assertEquals(7.2, okra.n.fiber!!, 1e-9)
        // Fiber that is not listed stays unknown.
        assertNull(dish("Dal Dhokli").n.fiber)
    }

    @Test
    fun hindiNamesFindTheDish() {
        assertEquals("Dal", first("dal"))
        assertEquals("Dal", first("daal"))
        assertEquals("Roti", first("roti"))
        assertEquals("Idli", first("idli"))
        assertEquals("Palak Paneer", first("palak paneer"))
        assertTrue(first("rajma").startsWith("Kidney Bean"))
        assertTrue(first("chole").contains("Chickpea"))
        assertTrue(first("aloo gobi").contains("Cauliflower"))
        assertTrue(first("baingan").contains("Eggplant"))
        assertEquals("Khichdi", first("khichadi"))
        assertEquals("Chai", first("chai"))
        assertEquals("Kadhi", first("kadhi"))
        assertTrue(find("poha").dishes.isEmpty())
    }

    @Test
    fun aDishFoundByItsHindiNameIsNoRelatedMatch() {
        val curry = find("aloo gobi").dishes.first()
        assertFalse(SearchRow(curry).related(tokens("aloo gobi")))
        assertTrue(SearchRow(curry).related(tokens("paneer")))
    }

    @Test
    fun plainIngredientsComeBeforeTheirDishes() {
        for (query in listOf("chicken", "rice", "egg", "potato", "milk", "spinach", "butter")) assertFalse(query, find(query).dishesFirst)
        assertTrue(find("chicken").dishes.isNotEmpty())
        assertTrue(find("chicken curry").dishesFirst)
    }

    @Test
    fun aSavedDishLeavesKitchenLikeAUsdaFood() {
        val roti = dish("Roti")
        val saved = seed().catalogUpdate().saveCatalogFood(roti)
        assertFalse(saved.food(roti.key).catalogOnly)
        assertTrue(roti.key in groupFoodSearch(saved.foods, listOf(roti), "roti").saved.map { it.key })
        val gone = saved.deleteFromKitchen(roti.key)
        assertTrue(gone.food(roti.key).catalogOnly)
        assertEquals(listOf(roti.key), groupFoodSearch(gone.foods, listOf(roti), "roti").dishes.map { it.key })
    }
}
