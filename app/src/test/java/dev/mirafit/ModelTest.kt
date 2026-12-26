package dev.mirafit

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class ModelTest {
    val d = seed()
    val day = "2026-12-18"
    val rice = Portion("rice", 150.0, "g")

    @Test
    fun starter() {
        assertEquals(48, d.foods.size)
        assertTrue(d.log.isEmpty())
        assertEquals(195.0, d.calc(rice).kcal, 0.00001)
    }

    @Test
    fun nested() {
        fun food(k: String, kcal: Double) =
            Food(k, k, Nutrition(kcal, kcal / 10), mapOf("g" to 100.0))
        var x = Diary(foods = listOf(food("chicken", 240.0), food("extra", 300.0), d.food("rice")))
        val tik = x.recipe("Tikka", listOf(Portion("chicken", 1000.0, "g")), 4.0, "pack", null)
        x = x.copy(foods = x.foods + tik)
        val gravy =
            x.recipe(
                "Gravy",
                listOf(Portion(tik.key, 1.0, "pack"), Portion("extra", 100.0, "g")),
                3.0,
                "serving",
                750.0,
            )
        x = x.copy(foods = x.foods + gravy)
        val slice = Portion(gravy.key, 250.0, "g")
        assertEquals(300.0, x.calc(slice).kcal, 1e-6)
        assertEquals(30.0, x.calc(slice).protein, 1e-6)
        val plate = x.recipe("Plate", listOf(slice, rice), 1.0, "plate", null)
        x = x.copy(foods = x.foods + plate)
        assertTrue(x.log.isEmpty())
        val logged = x.put(day, 2, Portion(plate.key, 1.0, "plate"))
        val revised =
            logged.recipe("Gravy v2", listOf(Portion(tik.key, 2.0, "pack")), 2.0, "serving", null)
        assertEquals(
            495.0,
            decode(encode(logged.copy(foods = x.foods + revised))).log.single().n.kcal,
            1e-6,
        )
        assertEquals(300.0, x.calc(Portion(tik.key, 0.5, "pack")).kcal, 0.0)
    }

    @Test
    fun invalid() {
        listOf(
                rice.copy(amount = 0.0),
                rice.copy(amount = Double.NaN),
                rice.copy(unit = "cup"),
                rice.copy(edible = 105.0),
                Portion("tikka", 100.0, "g"),
            )
            .forEach { assertTrue(runCatching { d.calc(it) }.isFailure) }
        assertTrue(runCatching { d.recipe("r", listOf(rice), 1.0, "pack", 0.0) }.isFailure)
        assertTrue(runCatching { d.recipe("r", listOf(rice), 1.0, "pack", null, "rice") }.isFailure)
        val circular =
            d.recipe("r", listOf(rice), 1.0, "pack", null)
                .copy(key = "cycle", parts = listOf(Portion("cycle", 1.0, "pack")))
        assertTrue(runCatching { d.copy(foods = d.foods + circular).validate() }.isFailure)
    }

    @Test
    fun weights() {
        assertEquals(97.5, d.calc(rice.copy(edible = 50.0)).kcal, 1e-6)
        assertEquals(238.0, d.calc(Portion("oil", 27.0, "g")).kcal, 1e-6)
        assertEquals(390.0, d.recipe("two", listOf(rice, rice), 1.0, "bowl", null).n.kcal, 1e-6)
        assertNull((Nutrition() + d.calc(rice)).fiber)
    }

    @Test
    fun diary() {
        val a = d.put(day, 2, rice)
        val b = a.put(day, 4, rice.copy(amount = 200.0), a.log.first().key)
        assertEquals(4, b.log.single().category)
        assertEquals(260.0, b.log.first().n.kcal, 1e-6)
        assertEquals(195.0, a.log.first().n.kcal, 1e-6)
        assertEquals(2, b.put(day, 2, rice).log.size)
        assertTrue(csv(a).contains("195.0"))
    }

    @Test
    fun periods() {
        val m = LocalDate.parse("2024-02-02")
        assertEquals(29, range(m, 2).second.dayOfMonth)
        assertEquals("2025-12-29", range(LocalDate.parse("2026-01-01"), 1).first.toString())
        val x =
            d.put(day, 2, Portion("sugar", 400.0, "g"))
                .put("2026-12-19", 0, Portion("sugar", 500.0, "g"))
                .copy(complete = setOf(day, "2026-12-19"))
        val (a, b) = range(LocalDate.parse(day), 1)
        val report = Report(x, a, b, LocalDate.parse("2026-12-20"))
        assertEquals(1800.0, report.average!!.kcal, 0.0)
        assertEquals(3600.0, report.totals.kcal, 0.0)
        assertEquals(1600.0, report.entries.filter { it.category == 2 }.map { it.n }.total().kcal, 0.0)
        assertEquals(2, report.days.size)
        assertNull(Report(d, a, b).average)
    }

    @Test
    fun reportsIncludePastLogsAndPersistExplicitExclusions() {
        val past = LocalDate.of(2026, 12, 18)
        val today = past.plusDays(2)
        val excluded = past.plusDays(1)
        val previous = d.put(past.toString(), 2, rice)
            .put(excluded.toString(), 2, rice)
            .put(today.toString(), 2, rice)
            .put(today.plusDays(1).toString(), 2, rice)
            .copy(complete = setOf(today.toString()))
        val old = decode(encode(previous))
        assertEquals(setOf(past.toString(), excluded.toString()), old.reportableDays(today))

        val new = decode(encode(old.includeDayInReports(excluded.toString(), false)))
        val report = Report(new, past.minusDays(1), today.plusDays(1), today)
        assertEquals(4, report.days.size)
        assertEquals(listOf(past.toString()), report.includedDays)
        assertEquals(195.0, report.average!!.kcal, 0.0)
        assertEquals(780.0, report.totals.kcal, 0.0)
        assertEquals(old.reportableDays(today), new.includeDayInReports(excluded.toString(), true).reportableDays(today))
    }

    @Test
    fun energy() {
        assertEquals(
            600.0,
            Reading(active = 500.0, burn = 2400.0).deficit(Nutrition(1800.0))!!,
            0.0,
        )
        assertNull(Reading(active = 500.0).deficit(Nutrition(1800.0)))
    }

    @Test
    fun recovery() {
        val x = d.put(day, 0, rice).copy(health = mapOf(day to Reading(85.0)))
        val pass = "synthetic password"
        val b = backup(x, pass)
        assertEquals(x, restore(b, pass, d))
        assertEquals(x, restore(b, pass, x))
        assertTrue(runCatching { restore(b, "wrong password", d) }.isFailure)
        b[40] = (b[40] + 1).toByte()
        assertTrue(runCatching { restore(b, pass, d) }.isFailure)
        assertFalse(encode(x.copy(health = emptyMap())).contains("Manual"))
    }
}
