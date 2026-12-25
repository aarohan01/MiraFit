package dev.mirafit

import java.time.LocalDate
import java.util.Base64
import org.junit.Test

/** TESTING ONLY. Runs on the released 0.6.16 and writes the files that later versions must open. */
class WriteSaved0616 {
    private fun day(d: Int, month: Int = 12) = LocalDate.of(2026, month, d)

    @Test
    fun write() {
        val today = day(25)
        var d = decode(javaClass.getResourceAsStream("/saved0615.json")!!.bufferedReader().readText()).catalogUpdate().tidyTrash(today)
        val health = (1L..30L).map { today.minusDays(it) }.filter { it.toString() !in d.health }.associate {
            val ago = java.time.temporal.ChronoUnit.DAYS.between(it, today)
            it.toString() to Reading(
                kg = 81.0 + ago * .05, steps = 8000.0 + ago * 10, active = 400.0, burn = 2400.0, source = "Zepp",
                sleepMinutes = 440.0, sleepSource = "Zepp",
            )
        }
        d = d.copy(health = d.health + health)
            .withPlan(day(5)) { copy(goal = 2050.0) }
            .withDirection(day(10), 81.8, Direction.LOSE)
            .withTarget(day(10), 81.8, 76.0)
            .withPlan(day(10)) { copy(steps = 9000.0, sleep = 450.0) }
            .withUntil(day(15), 81.5, day(15, 3).plusYears(1))
            .withPlan(day(18)) { copy(correction = 90.0) }
            .copy(weightAnswer = "2026-12-18")
            .withDeficit(day(20), 81.2, 600.0)
            .withFast(day(23), true)
        d = d.trashEntry(d.log.first(), today)
        d = d.trashFood("myjuice", today).validate()
        fun put(name: String, bytes: ByteArray) {
            println("FILE $name")
            Base64.getEncoder().encodeToString(bytes).chunked(4000).forEach { println("B64 $it") }
        }
        put("saved0616.json", encode(d).toByteArray())
        put("saved0616.mfit", backup(d, "fixture-only", mapOf("photo-1" to byteArrayOf(1, 2, 3))))
        println("FILE end")
    }
}
