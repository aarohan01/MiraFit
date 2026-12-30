package dev.mirafit

import org.junit.Assert.*
import org.junit.Test

class AgentExamplesTest {
    @Test fun sampleMealIsAddedOnce() {
        val d = AgentExamples()
        assertEquals(1170, d.total)
        val added = d.decide(true)
        assertEquals(1510, added.total)
        assertEquals(added, added.decide(true))
        assertEquals(1170, added.reverse(setOf("gravy")).total)
        assertEquals(1170, d.decide(false).decide(true).total)
    }

    @Test fun pausedBlockedAndRemovedAgentsCannotAdd() {
        val d = AgentExamples(name = "Luma")
        val paused = d.copy(enabled = false)
        assertEquals(paused, paused.decide(true))
        val blocked = d.grant(ExampleAccess())
        assertFalse(blocked.allowed)
        val removed = d.remove("Luma")
        assertFalse(removed.waiting)
        assertEquals(removed, removed.decide(true))
        assertEquals(d.events, removed.events)
    }

    @Test fun protectedAndStaleSelectionsFailTogether() {
        val d = AgentExamples()
        for (key in listOf("coffee", "unknown", "read", "gravy"))
            assertEquals(d, d.reverse(setOf("rice", key)))
        val after = d.reverse(setOf("rice"))
        assertEquals(1105, after.total)
        assertEquals(after, after.reverse(setOf("rice", "breakfast")))
    }

    @Test fun undoAndRedoLeaveOtherChangesInPlace() {
        val d = AgentExamples().decide(true)
        val undo = d.reverse(d.recent)
        assertEquals(1085, undo.total)
        assertTrue(undo.recent.isEmpty())
        assertEquals(d, undo.reverse(d.recent, redo = true))
        assertEquals(d, d.reverse(d.recent, redo = true))
    }

    @Test fun presetsDoNotShareHealthAndAreIndependent() {
        val d = AgentExamples()
        for (i in 0..3) {
            val a = ExampleAccess(reads = exampleReads.toSet()).choose(i)
            assertTrue(a.reads.intersect(exampleReads.drop(4).toSet()).isEmpty())
            assertEquals(d.grants["Luma"], d.grant(a).grants["Luma"])
            assertNotEquals("Auto", a.actions.last())
        }
        assertEquals("Auto", d.access.actions.first())
        assertEquals("Ask", d.access.actions[1])
    }

    @Test fun filtersSeparateReadsAndEdits() {
        val d = AgentExamples()
        assertEquals(listOf("read"), d.copy(kind = "Read").visible.map { it.key })
        assertEquals(listOf("coffee"), d.copy(period = "Yesterday", filter = "Mira").visible.map { it.key })
        assertEquals(listOf("rice"), d.copy(period = "Today", kind = "Correction").visible.map { it.key })
    }
}
