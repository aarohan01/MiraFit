package dev.mirafit

import java.time.LocalDate
import org.junit.*
import org.junit.Assert.*

class RecoveryTest {
    val key = "test-only-recovery"
    val stamp = "2026-12-18"
    val manual = Reading(84.0, 8200.0, 210.0, 2090.0)
    val d = seed().copy(health = mapOf(stamp to manual))

    @Test
    fun healthRoundTrip() {
        val bytes = healthFile(d, key)
        assertEquals(d.health, readHealthFile(bytes, key))
        assertTrue(runCatching { restore(bytes, key, d) }.isFailure)
        assertTrue(runCatching { readHealthFile(bytes, "wrong-password") }.isFailure)
        bytes[35] = 0
        bytes[36] = (bytes[36].toInt() xor 1).toByte()
        assertTrue(runCatching { readHealthFile(bytes, key) }.isFailure)
    }

    @Test
    fun backupsHoldReadingsAndExportsDont() {
        val bytes = backup(d, key)
        assertEquals(d.health, restore(bytes, key, seed()).health)
        assertEquals(d.health, restore(bytes, key, d).health)
        assertTrue(runCatching { readHealthFile(bytes, key) }.isFailure)
    }

    @Test
    fun validationToleratesOnlyFloatingPointNoiseAndKeepsSavedValues() {
        val diary = seed().put(stamp, 0, Portion("egg", 1.0, "egg"), "old-entry")
        val entry = diary.log.single()
        val close = entry.n.copy(kcal = Math.nextUp(entry.n.kcal))
        val old = diary.copy(log = listOf(entry.copy(n = close)))
        assertEquals(close, decode(encode(old)).log.single().n)
        val changed = entry.n.copy(kcal = entry.n.kcal + 0.01)
        assertThrows(IllegalArgumentException::class.java) {
            diary.copy(log = listOf(entry.copy(n = changed))).validate()
        }
        assertThrows(IllegalArgumentException::class.java) {
            diary.copy(log = listOf(entry.copy(n = entry.n.copy(fiber = null)))).validate()
        }
        val gravy = diary.food("gravy")
        val recipe = gravy.copy(n = gravy.n.copy(kcal = Math.nextUp(gravy.n.kcal)))
        val revised =
            diary.copy(foods = diary.foods.map { if (it.key == recipe.key) recipe else it })
        assertEquals(recipe.n, decode(encode(revised)).food(recipe.key).n)
    }

    @Test
    fun healthAccessStates() {
        assertEquals("Not connected", HealthAccess(true, emptySet()).label)
        assertEquals("Limited access", HealthAccess(true, setOf(HealthMetric.STEPS)).label)
        assertEquals("Connected", HealthAccess(true, HealthMetric.entries.toSet()).label)
        assertEquals("Unavailable on this device", HealthAccess(false, emptySet()).label)
    }

    @Test
    fun keepDailyAndMonthly() {
        val dates = (0L..364L).map { LocalDate.parse(stamp).minusDays(it).toString() }.reversed()
        val history = dates.map { Checkpoint(it, it) } + Checkpoint(stamp, "new")
        val saved = retained(history)
        assertTrue(Checkpoint(stamp, "new") in saved)
        assertFalse(Checkpoint(stamp, stamp) in saved)
        assertEquals(6, saved.map { it.day.take(7) }.distinct().size)
        assertTrue(saved.map { it.day }.containsAll(dates.takeLast(14)))
        assertEquals(19, saved.size)
    }

    @Test
    fun incompleteWrite() {
        val store =
            object : BackupStore {
                override fun write(name: String, bytes: ByteArray) = "new"

                override fun read(ref: String, limit: Int) = byteArrayOf(1)

                override fun drop(ref: String) = error("No pruning")
            }
        assertTrue(runCatching { safeWrite(store, "copy", byteArrayOf(1, 2)) }.isFailure)
        assertEquals("new", safeWrite(store, "copy", byteArrayOf(1)))
    }

    @Test
    fun staleCorrection() {
        val f = d.foods.first()
        val e = d.put(stamp, 0, Portion(f.key, 1.0, f.units.keys.first()), "entry")
        val r =
            Request(id = "change123", op = "remove", target = "entry", expected = e.log.single())
        assertEquals(0, e.applyRequest(r).log.size)
        assertTrue(
            runCatching { e.applyRequest(r.copy(expected = r.expected!!.copy(category = 1))) }
                .isFailure
        )
    }
}
