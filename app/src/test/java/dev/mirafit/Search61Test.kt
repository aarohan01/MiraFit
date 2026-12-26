package dev.mirafit

import org.junit.Assert.*
import org.junit.Test

class Search61Test {
    private val local = seed().catalogUpdate().foods

    private fun item(key: String, title: String, kcal: Double = 143.0) =
        Food(key, title, Nutrition(kcal, 12.0, 1.0, 10.0, 0.0), mapOf("g" to 100.0))

    private val raw = item("fdc_1", "Egg. • Whole, Raw, Fresh.")
    private val fried = item("fdc_2", "Egg. • Whole, Cooked, Fried.", 196.0)
    private val roll = item("fdc_3", "Egg rolls. • Fried.")
    private val plant = item("fdc_4", "Eggplant. • Raw.")
    private val nog = item("fdc_5", "Eggnog.")
    private val duck = item("fdc_6", "Egg. • Duck, Whole, Fresh, Raw.")
    private val catalog = listOf(duck, roll, plant, nog, fried, raw)

    @Test
    fun wholeWordsAndPrefixes() {
        val matches = catalog.matched("egg")
        assertFalse(plant in matches)
        assertFalse(nog in matches)
        assertTrue(roll in matches)
        assertEquals(raw, matches.first())
        assertEquals(listOf(plant), catalog.matched("eggplant"))
        assertEquals(listOf(plant), catalog.matched("eggp"))
        assertEquals(listOf(nog), catalog.matched("eggn"))
        assertTrue(catalog.matched("e").contains(raw))
        assertTrue(catalog.matched("eg").contains(plant))
        assertEquals(listOf(fried), catalog.matched("egg fried").filter { it == fried })
    }

    @Test
    fun pluralNamesRemainSearchable() {
        for ((one, many) in
            listOf(
                "oat" to "Oats",
                "pea" to "Peas",
                "nut" to "Nuts",
                "egg" to "Eggs",
                "banana" to "Bananas",
                "oil" to "Oils",
                "eggplant" to "Eggplants",
            )) {
            val f = item("plural", many + ".")
            assertEquals(one, listOf(f).matched(one).single().let { tokens(it.name).first() })
            assertEquals(f, listOf(f).matched(many).single())
        }
        val oats = item("oats", "Oats.")
        assertEquals(R.drawable.ic_soup, foodIcon(oats))
        assertTrue(listOf(item("peanut", "Peanut.")).matched("pea").isEmpty())
    }

    @Test
    fun oneAndManyAreTheSameWord() {
        for ((one, many) in
            listOf(
                "strawberry" to "Strawberries", "cherry" to "Cherries", "blueberry" to "Blueberries", "peach" to "Peaches",
                "mango" to "Mangos", "radish" to "Radishes", "curry" to "Curries",
            )) {
            val f = item("many", "$many. • Raw.", 32.0)
            val syrup = item("syrup", "Syrup. • $many.", 300.0)
            for (typed in listOf(one, many.lowercase(), one.dropLast(1)))
                assertEquals(typed, f, listOf(syrup, f).matched(typed).first())
        }
        val mango = item("mango", "Mangos.")
        assertEquals(mango, listOf(mango).matched("mangoes").single())
        val f = item("berry", "Strawberries.")
        for (typed in listOf("strawberri", "strawberrie")) assertEquals(f, listOf(f).matched(typed).single())
        // Some words with the same ending are no such pair.
        assertEquals(listOf("cookies", "brownies", "pies", "species"), tokens("Cookies, brownies, pies, species"))
        val cookies = item("cookies", "Cookies.")
        assertEquals(cookies, listOf(cookies).matched("cookie").single())
    }

    @Test
    fun accentsAndOtherScriptsCount() {
        val pepper = item("hot", "Peppers. • Jalapeno, Raw.")
        val own = item("own", "Crème fraîche.")
        assertEquals(pepper, listOf(pepper, own).matched("jalapeño").single())
        assertEquals(own, listOf(pepper, own).matched("creme fraiche").single())
        assertEquals(own, listOf(pepper, own).matched("crème").single())
        val dal = item("dal", "दाल.")
        val rice = item("rice2", "चावल.")
        assertEquals(dal, listOf(rice, dal).matched("दाल").single())
        assertFalse(sameName(dal.name, rice.name))
        assertTrue(sameName("दाल", dal.name))
        assertFalse(sameName("🍎", "🍌"))
        assertTrue(sameName("Strawberry", "strawberries"))
    }

    @Test
    fun groupedResultsAndExclusions() {
        val groups = groupFoodSearch(local, catalog.matched("egg"), "egg")
        assertEquals("egg", groups.saved.first().key)
        assertEquals(listOf(raw, fried), groups.usda)
        assertTrue(roll in groups.other)
        assertTrue(duck in groups.other)
        assertFalse(plant in groups.other)
        assertTrue(groupFoodSearch(local, null, "egg").loading)
        val newLocal = local + raw
        val next = groupFoodSearch(newLocal, catalog.matched("egg"), "egg", setOf("egg", fried.key))
        assertTrue(raw in next.saved)
        assertFalse(raw in next.usda)
        assertFalse(next.saved.any { it.key == "egg" })
        assertFalse(fried in next.usda)
        assertTrue(groupFoodSearch(local, emptyList(), "").empty)
    }

    @Test
    fun catalogUsageAndExplicitSaveAreIndependent() {
        val cached = raw.copy(catalogOnly = true)
        val portion = Portion(cached.key, 125.0, "g")
        val day = java.time.LocalDate.of(2026, 12, 20)
        val diary = seed().include(listOf(cached), listOf(portion)).addMeal(day, 0, listOf(portion))
        val parent = diary.recipe("USDA breakfast", listOf(portion), 1.0, "serving", null)
        val reopened = decode(encode(diary.copy(foods = diary.foods + parent)))
        assertTrue(reopened.food(cached.key).catalogOnly)
        assertEquals(portion.of(cached), reopened.log.single().n)
        assertEquals(portion.of(cached), reopened.food(parent.key).n)
        // Relabeling or updating the bundled catalog keeps the existing snapshot.
        val revisedReference = raw.copy(n = raw.n.copy(kcal = 155.0), catalogOnly = true)
        val groups = groupFoodSearch(reopened.foods, listOf(revisedReference), "egg")
        assertTrue(cached in groups.usda)
        assertFalse(cached in groups.saved)
        val saved = reopened.saveCatalogFood(revisedReference).validate()
        assertFalse(saved.food(cached.key).catalogOnly)
        assertEquals(cached.n, saved.food(cached.key).n)
        assertEquals(reopened.log, saved.log)
        assertEquals(saved, saved.saveCatalogFood(revisedReference))
    }

    @Test
    fun equivalentEntriesRemainAccessible() {
        val duplicate = raw.copy(key = "fdc_7", name = "Egg. • Raw, Whole, Fresh.")
        val distinct = raw.copy(key = "fdc_8", n = raw.n.copy(kcal = 146.0))
        val groups = groupFoodSearch(local, listOf(raw, duplicate, distinct), "egg")
        assertEquals(listOf(raw, distinct), groups.usda)
        assertEquals(listOf(duplicate), groups.other)
        // A numeric identifier resolves exactly, even for a duplicate.
        assertEquals(listOf(duplicate), listOf(raw, duplicate, distinct).matched("7"))
    }

    @Test
    fun artworkIdentity() {
        assertEquals(R.drawable.ic_egg, foodIcon(raw))
        assertNotEquals(foodIcon(raw), foodIcon(plant))
        assertNotEquals(foodIcon(raw), foodIcon(nog))
        assertNotEquals(foodIcon(raw), foodIcon(roll))
        assertNotEquals(foodIcon(raw), foodIcon(item("noodle", "Noodles. • Egg, Cooked.")))
        assertNotEquals(R.drawable.ic_apple, foodIcon(item("pine", "Pineapple.")))
        assertEquals(
            R.drawable.ic_salad,
            foodIcon(item("unknown", "Unrecognized food.")),
        )
    }
}
