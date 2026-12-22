package dev.mirafit

import org.junit.Assert.*
import org.junit.Test

class Integration60Test {
    private val d = seed().catalogUpdate()

    @Test
    fun firstCharacterAndRelated() {
        for (q in listOf("e", "eg", "egg")) assertEquals("egg", d.foods.matched(q).first().key)
        assertTrue(d.foods.matched("a").any { it.key == "apple" })
        assertTrue(d.foods.matched("dairy").any { it.key == "greek" })
        assertEquals("nut", d.foods.matched("kaju").first().key)
        assertTrue(d.foods.matched("raw cooked chicken").isEmpty())
        assertTrue(d.foods.matched("raw chicken").none { it.key == "roast" })
        assertEquals("apple", d.foods.matched("applle").first().key)
    }

    @Test
    fun equivalentPortions() {
        val f = d.food("gravy")
        val p = Portion(f.key, 1.0, "batch")
        val converted = p.convert(f, "serving")
        assertEquals(2.0, converted.amount, 1e-9)
        assertEquals(p.of(f).kcal, converted.of(f).kcal, 1e-8)
        val apple = d.food("apple")
        assertEquals(446.0, Portion(apple.key, 2.0, "large apple").convert(apple, "g").amount, 1e-8)
        val egg = d.food("egg")
        assertEquals(78.0, Portion(egg.key, 50.0, "g").convert(egg, "egg").of(egg).kcal, 1e-8)
        val oil = d.food("oil")
        assertEquals(
            Portion(oil.key, 1.0, "tbsp").of(oil).kcal,
            Portion(oil.key, 3.0, "tsp").of(oil).kcal,
            1e-8,
        )
        val raw = d.food("thigh")
        assertEquals(50.0, Portion(raw.key, 100.0, "g", 50.0).convert(raw, "g").amount, 1e-8)
        assertEquals(100.0, d.estimatedWeight(listOf(Portion("milk", 100.0, "ml")))!!, 1e-8)
        assertEquals(150.0, d.estimatedWeight(listOf(Portion("egg", 3.0, "egg")))!!, 1e-8)
    }

    @Test
    fun futureParentVersions() {
        val logged = d.put("2026-12-20", 2, d.food("plate").standard())
        val old = logged.food("tikka")
        val v =
            logged.recipe(
                old.name,
                old.parts.map { it.copy(amount = it.amount * 2) },
                4.0,
                "serving",
                null,
            )
        val next = logged.reviseForFuture(old, v)
        assertEquals(logged.log, next.log)
        assertEquals(logged.food("plate").n, next.food("plate").n)
        val parent = next.foods.single { !it.deleted && it.name == logged.food("plate").name }
        assertTrue(parent.n.kcal > logged.food("plate").n.kcal)
        assertEquals(next, decode(encode(next)))
    }
}
