package dev.mirafit

import org.junit.Assert.*
import org.junit.Test

class SalvageTest {
    @Test
    fun healthIsSalvagedFromUnreadableDiary() {
        val good = Reading(80.0, 9000.0, 300.0, 2300.0, "Manual")
        val raw =
            encode(seed().copy(health = mapOf("2026-12-18" to good)))
                .replace("\"version\":1", "\"version\":9")
        assertTrue(runCatching { decode(raw) }.isFailure)
        assertEquals(mapOf("2026-12-18" to good), salvageHealth(raw))
        val mixed = seed().copy(health = mapOf("2026-12-18" to good, "not-a-date" to good))
        assertEquals(setOf("2026-12-18"), salvageHealth(encode(mixed)).keys)
        assertTrue(salvageHealth(null).isEmpty())
        assertTrue(salvageHealth("{broken").isEmpty())
    }
}
