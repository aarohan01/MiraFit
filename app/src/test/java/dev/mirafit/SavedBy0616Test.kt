package dev.mirafit

import com.google.gson.JsonParser
import java.time.LocalDate
import java.time.ZonedDateTime
import org.junit.Assert.*
import org.junit.Test

/**
 * A diary that the released 0.6.16 saved must open with everything in it. The files were written by its own code: what
 * [SavedBy0615Test] has, with a typed calorie goal, a weight goal that was changed twice, a correction, goals for steps
 * and sleep, a fast, and two things in the trash.
 */
class SavedBy0616Test {
    private val json = javaClass.getResourceAsStream("/saved0616.json")!!.bufferedReader().readText()
    private val saved = decode(json)
    private val today = LocalDate.parse("2026-12-25")
    private val opened = saved.catalogUpdate().tidyTrash(today)
    private val now = ZonedDateTime.parse("2026-12-25T18:00:00-07:00")

    @Test
    fun nothingIsLostOrChanged() {
        // Every value of the file is still there, also after it is opened and saved again.
        assertEquals(JsonParser.parseString(json), JsonParser.parseString(encode(saved)))
        assertEquals(saved, opened)
        assertEquals(saved, decode(encode(opened)))
        assertEquals(11, saved.log.size)
        assertEquals(2, saved.trashCount)
        assertEquals(setOf("2026-12-23"), saved.fastedDays())
        // What came later is absent, and MiraFit asks as before.
        assertNull(saved.planSelf)
        assertNull(saved.planAnswer)
        assertNull(saved.planChange)
        assertTrue(saved.plans!!.all { it.kg == null })
    }

    @Test
    fun everyDayKeepsItsGoals() {
        val days = GoalDays(opened, NO_HEALTH, now)
        fun kcal(day: String) = days.on(LocalDate.parse(day)).kcal
        assertEquals(2150.0, kcal("2026-12-01"), 0.0)
        assertEquals(2050.0, kcal("2026-12-08"), 0.0)
        assertEquals(2400.0 - 500, kcal("2026-12-12"), 0.0)
        assertEquals(2400.0 - 471, kcal("2026-12-16"), 0.0)
        assertEquals(2400.0 - 90 - 600, kcal("2026-12-21"), 0.0)
        val goals = days.on(today)
        assertEquals(9000.0, goals.steps!!, 0.0)
        assertEquals(450.0, goals.sleep!!, 0.0)
        assertTrue(days.result(GoalKind.CALORIES, LocalDate.parse("2026-12-23"))!!.met)
    }

    @Test
    fun itsWeightGoalGoesOn() {
        assertEquals(WeightGoal("2026-12-10", 81.8, 74.6, "2027-03-15"), opened.weightGoal)
        // Its changes have no weight of their own, so the way is one line.
        val way = opened.planParts(today).single()
        assertEquals(81.8, way.first().second, 0.0)
        assertEquals(LocalDate.parse("2027-03-15"), way.last().first)
        assertEquals(74.6, way.last().second, 1e-9)
        // The last change is only five days old.
        assertNull(opened.planCheck(now, NO_HEALTH))
        val next = opened.withUntil(today, 81.0, LocalDate.parse("2027-04-15")).validate()
        assertEquals(2, next.planParts(today).size)
        assertEquals(opened.plans, next.plans!!.dropLast(1))
    }

    @Test
    fun itsBackupComesBack() {
        val bytes = javaClass.getResourceAsStream("/saved0616.mfit")!!.readBytes()
        var photos = emptyMap<String, ByteArray>()
        assertEquals(saved, restore(bytes, "fixture-only", seed().copy(health = saved.health)) { photos = it })
        assertArrayEquals(byteArrayOf(1, 2, 3), photos.getValue("photo-1"))
    }
}
