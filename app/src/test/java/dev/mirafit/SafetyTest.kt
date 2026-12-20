package dev.mirafit

import org.junit.Assert.*
import org.junit.Test

class SafetyTest {
    @Test
    fun roundingDifferencesStillValidate() {
        val d = seed()
        val p = d.log.firstOrNull()?.portion ?: Portion("egg", 3.0, "egg")
        val exact = d.calc(p)
        // Same value computed in a different order can differ in the last bits.
        val nudged = exact.copy(kcal = Math.nextUp(exact.kcal), protein = Math.nextDown(exact.protein))
        assertTrue(exact.near(nudged))
        val entry = Entry(date = "2026-12-18", category = 0, portion = p, n = nudged)
        d.copy(log = d.log + entry).validate()
    }

    @Test
    fun realChangesAreStillRejected() {
        val d = seed()
        val p = Portion("egg", 3.0, "egg")
        val exact = d.calc(p)
        assertFalse(exact.near(exact.copy(kcal = exact.kcal + 0.01)))
        assertFalse(exact.near(exact.copy(missing = 1)))
        assertFalse(exact.near(exact.copy(fiber = null)))
        val wrong = Entry(date = "2026-12-18", category = 0, portion = p, n = exact * 1.001)
        assertTrue(runCatching { d.copy(log = d.log + wrong).validate() }.isFailure)
    }
}
