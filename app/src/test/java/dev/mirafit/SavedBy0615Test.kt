package dev.mirafit

import com.google.gson.JsonParser
import java.time.LocalDate
import java.time.ZonedDateTime
import org.junit.Assert.*
import org.junit.Test

/**
 * A diary that the released 0.6.15 saved must open with everything in it. The files were written by its own code:
 * foods with four kinds of units, an edited and a deleted ingredient, a recipe in a recipe, a food on a later day,
 * goals, renamed and hidden meals, and health readings.
 */
class SavedBy0615Test {
    private val json = javaClass.getResourceAsStream("/saved0615.json")!!.bufferedReader().readText()
    private val saved = decode(json)
    private val today = LocalDate.parse("2026-12-25")
    private val opened = saved.catalogUpdate().tidyTrash(today)

    private fun kcal(d: Diary, day: String) = LocalDate.parse(day).let { Report(d, it, it, today).totals.kcal }

    @Test
    fun nothingIsLostOrChanged() {
        // Every value of the file is still there, also after it is opened and saved again.
        assertEquals(JsonParser.parseString(json), JsonParser.parseString(encode(saved)))
        assertEquals(saved, opened)
        assertEquals(saved, decode(encode(opened)))
        assertEquals(12, saved.log.size)
        assertEquals(651.0929, kcal(opened, "2026-12-19"), 1e-3)
        assertEquals(1209.5, kcal(opened, "2026-12-20"), 1e-9)
        assertEquals(223.2, kcal(opened, "2026-12-21"), 1e-9)
        val week = Report(opened, LocalDate.parse("2026-12-14"), today, today)
        assertEquals(694.5976, week.average!!.kcal, 1e-3)
        assertEquals("Midnight", opened.categories[5])
        assertEquals(setOf(3), opened.hidden)
        assertEquals(431.0, opened.health.getValue("2026-12-19").sleepMinutes!!, 0.0)
        assertTrue("oatbowl" !in opened.favorites && opened.latest("oatbowl")!!.key in opened.favorites)
    }

    @Test
    fun theGoalsStayAsTheyWere() {
        val days = GoalDays(opened, HealthTimeline(HealthAccess(false, emptySet())), ZonedDateTime.parse("2026-12-25T18:00:00-07:00"))
        for (day in listOf("2026-12-19", "2026-12-20", "2026-12-25")) {
            val goals = days.on(LocalDate.parse(day))
            assertEquals(2150.0, goals.kcal, 0.0)
            assertEquals(listOf(155.0, 210.0, 72.0, 34.0), listOf(goals.protein, goals.carbs, goals.fat, goals.fiber))
            assertNull(goals.steps)
            assertNull(goals.sleep)
            assertFalse(goals.waiting)
        }
    }

    @Test
    fun unitsCountTheSame() {
        val old = opened.food("myoats")
        assertEquals(307.0, Portion("myoats", 1.0, "cup").of(old).kcal, 1e-9)
        val oats = opened.latest("myoats")!!
        assertEquals(300.0, Portion(oats.key, 1.0, "cup").of(oats).kcal, 1e-9)
        assertEquals(372.0, Portion(oats.key, 100.0, "g").of(oats).kcal, 1e-9)
        assertEquals(150.0, Portion(oats.key, 1.0, "scoop").of(oats).kcal, 1e-9)
        val bread = opened.food("mybread")
        assertEquals(100.0, Portion("mybread", 1.0, "slice").of(bread).kcal, 1e-9)
        // Opened on the new page and saved without a change, a food stays what it is.
        for (food in listOf(oats, bread, opened.food("myjuice"))) {
            val same = ServingForms(food).food(food.name, food.note, food.icon)
            val after = opened.editIngredient(food, same)
            for (unit in food.units.keys)
                assertEquals(
                    Portion(food.key, 1.0, unit).of(food).kcal,
                    after.latest(food.key)!!.let { Portion(it.key, 1.0, unit).of(it).kcal },
                    1e-9,
                )
            assertEquals(opened.log, after.log)
        }
    }

    @Test
    fun changesWorkOnIt() {
        val later = opened.laterEntries(today).single()
        assertEquals("2099-03-04", later.date)
        val oats = opened.latest("myoats")!!
        val next = opened.trashEntry(opened.log.first(), today).trashFood(oats.key, today).validate()
        assertEquals(2, next.trashCount)
        assertEquals(opened.log.size - 1, next.log.size)
        val back = next.trashed(today).fold(next) { d, item -> d.restore(item) }.validate()
        assertEquals(opened.log.toSet(), back.log.toSet())
        assertEquals(opened.foods.map { it.key }.toSet(), back.foods.map { it.key }.toSet())
        assertEquals(opened.favorites, back.favorites)
        assertEquals(opened.log, decode(encode(opened.withFast(today, true))).log)
    }

    @Test
    fun itsBackupComesBack() {
        val bytes = javaClass.getResourceAsStream("/saved0615.mfit")!!.readBytes()
        var photos = emptyMap<String, ByteArray>()
        val restored = restore(bytes, "fixture-only", seed().copy(health = saved.health)) { photos = it }
        assertEquals(saved, restored)
        assertArrayEquals(byteArrayOf(1, 2, 3), photos.getValue("photo-1"))
        assertEquals(saved.copy(health = emptyMap()), recoverDiaryBackup(bytes, "fixture-only", emptyMap()))
    }
}
