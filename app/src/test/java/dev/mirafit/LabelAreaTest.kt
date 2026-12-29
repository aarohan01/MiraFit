package dev.mirafit

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.*
import org.junit.Test

/** Finding the nutrition table on a photo that shows more than the table. */
class LabelAreaTest {
    private val table =
        listOf(
            "Nutrition Facts",
            "Serving size 1 cup (55g)",
            "Calories 230",
            "Total Fat 8g",
            "Total Carbohydrate 37g",
            "Dietary Fiber 4g",
            "Protein 3g",
        )

    private fun piece(text: String, x: Double, y: Double, line: Double) =
        LabelPiece(text, x + text.length * line * .25, y + line / 2, text.length * line * .5, line, 0.0)

    /** The table with its top left corner at 1000, 800, and lines of 40. */
    private fun rows(gap: Double = 50.0) = table.mapIndexed { i, text -> piece(text, 1000.0, 800 + i * gap, 40.0) }

    private fun turned(pieces: List<LabelPiece>, degrees: Double): List<LabelPiece> {
        val a = Math.toRadians(degrees)
        return pieces.map { it.copy(x = it.x * cos(a) - it.y * sin(a), y = it.x * sin(a) + it.y * cos(a), angle = a) }
    }

    private fun LabelArea.holds(piece: LabelPiece): Boolean {
        val dx = piece.x - x
        val dy = piece.y - y
        return abs(dx * cos(angle) + dy * sin(angle)) + piece.width / 2 <= width / 2 &&
            abs(dy * cos(angle) - dx * sin(angle)) + piece.height / 2 <= height / 2
    }

    @Test
    fun theTableIsFoundBesideOtherText() {
        val name = piece("Crunchy oats", 200.0, 100.0, 90.0)
        val claim = piece("3g protein", 2600.0, 2400.0, 60.0)
        val area = labelArea(rows() + name + claim)!!
        rows().forEach { assertTrue(it.text, area.holds(it)) }
        assertFalse(area.holds(name))
        assertFalse(area.holds(claim))
        assertEquals(40.0, area.line, 1.0)
    }

    @Test
    fun aTurnedTableIsFoundWithItsAngle() {
        for (degrees in listOf(12.0, -20.0, 90.0)) {
            val pieces = turned(rows(), degrees)
            val area = labelArea(pieces)!!
            assertEquals(Math.toRadians(degrees), area.angle, 1e-6)
            pieces.forEach { assertTrue("$degrees ${it.text}", area.holds(it)) }
        }
    }

    @Test
    fun amountsInAColumnOfTheirOwnBelongToTheTable() {
        val names = listOf("Energy", "Protein", "Carbohydrate", "Fat", "Fibre").mapIndexed { i, s -> piece(s, 1000.0, 800 + i * 50.0, 40.0) }
        val amounts = listOf("230 kcal", "3 g", "37 g", "8 g", "4 g").mapIndexed { i, s -> piece(s, 1500.0, 800 + i * 50.0, 40.0) }
        val area = labelArea(names + amounts)!!
        amounts.forEach { assertTrue(it.text, area.holds(it)) }
    }

    @Test
    fun withoutATableThereIsNoArea() {
        assertNull(labelArea(emptyList()))
        assertNull(labelArea(listOf(piece("20g protein", 100.0, 100.0, 60.0), piece("Low fat", 100.0, 400.0, 60.0))))
    }

    @Test
    fun theReadingWithMoreValuesThatFitIsUsed() {
        val full = table.joinToString("\n")
        val poor = "Nutrition Facts\nCalories 230\nTotal Fat 8g"
        val misread = full.replace("37g", "3g")
        assertEquals(full, betterLabel(poor, full))
        assertEquals(full, betterLabel(full, poor))
        assertEquals(full, betterLabel(misread, full))
        assertEquals(full, betterLabel(full, misread))
        assertEquals(full, betterLabel(full, ""))
        // Between equals, the closer look counts.
        assertEquals("$full\nclose", betterLabel(full, "$full\nclose"))
    }

    @Test
    fun oneReadingFillsTheGapsOfTheOther() {
        val full = table.joinToString("\n")
        val noProtein = full.replace("Protein 3g", "Prot")
        val noFat = full.replace("Total Fat 8g", "Tot")
        assertEquals(listOf("230", "3", "37", "8", "4"), parseNutrition(betterLabel(noProtein, noFat)).nutrients)
        // A value that doesn't fit the calories stays out, and what was read twice stays as it was.
        val wrongFat = full.replace("Total Fat 8g", "Total Fat 80g").replace("Protein 3g", "")
        assertEquals(listOf("230", "3", "37", "", "4"), parseNutrition(betterLabel(wrongFat, noFat)).nutrients)
    }
}
