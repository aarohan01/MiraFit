package dev.mirafit

import org.junit.*
import org.junit.Assert.*

class RequestTest {
    val d = seed()
    val json =
        """{"id":"demo-1234","op":"log","date":"2026-12-18","category":"Breakfast","parts":[{"food":"cup","amount":2,"unit":"cup"}]}"""

    @Test
    fun skillSample() {
        val r =
            request(
                """{"id":"breakfast-20261218-b82f6c91","op":"log","date":"2026-12-18","category":"Breakfast","parts":[{"food":"cup","amount":2,"unit":"cup","edible":100},{"food":"egg","amount":2,"unit":"egg","edible":100}]}"""
            )
        assertEquals(2, d.applyRequest(r).log.size)
    }

    @Test
    fun twice() {
        val req = request(json)
        val new = d.applyRequest(req)
        assertSame(new, new.applyRequest(req))
        assertEquals(2.0, new.log.single().portion.amount, 0.0)
        assertEquals(d.food("cup").n.kcal * 2, new.log.single().n.kcal, 0.0)
        assertEquals(1, new.log.size)
        val modified =
            new.applyRequest(
                req.copy(
                    op = "correct",
                    id = "correct-1",
                    target = new.log.first().key,
                    expected = new.log.first(),
                    parts = listOf(Portion("egg", 2.0, "egg")),
                )
            )
        assertEquals(156.0, modified.log.single().n.kcal, 0.0)
        assertEquals(
            0,
            modified
                .applyRequest(
                    req.copy(op = "remove", id = "remove-1", target = new.log.first().key, expected = modified.log.first())
                )
                .log
                .size,
        )
    }

    @Test
    fun noDayThatIsStillToCome() {
        val tomorrow = java.time.LocalDate.now().plusDays(1).toString()
        val later = request(json).copy(date = tomorrow)
        assertTrue(runCatching { d.applyRequest(later) }.isFailure)
        // One that is there already can still be corrected.
        val old = d.put(tomorrow, 0, Portion("egg", 1.0, "egg"), "there")
        val correct =
            later.copy(op = "correct", target = "there", expected = old.log.single(), parts = listOf(Portion("egg", 2.0, "egg")))
        assertEquals(2.0, old.applyRequest(correct).log.single().portion.amount, 0.0)
        val moved = old.put("2026-12-18", 0, Portion("egg", 1.0, "egg"), "there")
        assertTrue(runCatching { moved.applyRequest(correct) }.isFailure)
    }

    @Test
    fun aCorrectionSaysWhatItReplaces() {
        val new = d.applyRequest(request(json))
        val entry = new.log.single()
        val there =
            """{"key":"${entry.key}","date":"2026-12-18","category":0,"portion":{"food":"cup","amount":2,"unit":"cup","edible":100}}"""
        fun remove(expected: String) =
            request("""{"id":"remove-2","op":"remove","target":"${entry.key}"$expected}""")
        // As the Diary tab of the Sheet has it, without nutrition, and as an export has it.
        for (expected in listOf(there, com.google.gson.Gson().toJson(entry)))
            assertTrue(new.applyRequest(remove(""","expected":$expected""")).log.isEmpty())
        for (wrong in listOf("", ""","expected":${there.replace(":2,", ":3,")}""", ""","expected":${there.replace("-18", "-17")}""")) {
            assertTrue(wrong, runCatching { new.applyRequest(remove(wrong)) }.isFailure)
            assertTrue(wrong, runCatching { new.applyRequest(remove(wrong).copy(op = "correct")) }.isFailure)
        }
        assertTrue(runCatching { d.applyRequest(request(json).copy(expected = entry)) }.isFailure)
    }

    @Test
    fun aNewFoodHasEveryUnitThatFollows() {
        val food =
            request(
                """{"op":"food","name":"Sample","id":"sample-food","count":100,"unit":"g","nutrition":{"kcal":60,"protein":5,"carbs":10,"fat":0},"source":"example"}"""
            )
        assertEquals(setOf("g", "oz"), d.applyRequest(food).foods.last().units.keys)
    }

    @Test
    fun build() {
        val food =
            request(
                """{"op":"food","name":"Sample","id":"sample-food","count":100,"unit":"g","nutrition":{"kcal":60,"protein":5,"carbs":10,"fat":0},"source":"example"}"""
            )
        val recipe =
            request(
                """{"op":"recipe","name":"Double","id":"example-batch","count":2,"unit":"pack","parts":[{"food":"req_sample-food","amount":200,"unit":"g"}]}"""
            )
        val new = d.applyRequest(food).applyRequest(recipe)
        assertEquals(120.0, new.foods.last().n.kcal, 0.0)
        assertEquals(60.0, new.calc(Portion("req_example-batch", 1.0, "pack")).kcal, 0.0)
        assertTrue(new.log.isEmpty())
    }

    @Test
    fun privacy() {
        val x =
            d.copy(
                health = mapOf("2026-12-18" to Reading(79.01, 11111.0, source = "Secret provider"))
            )
        assertFalse(rows(x).toString().contains("Secret provider"))
        assertTrue(
            runCatching { d.applyRequest(request(json.replace("Breakfast", "Fake"))) }.isFailure
        )
    }
}
