package dev.mirafit

import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import org.junit.Assert.*
import org.junit.Test

class LabelTextTest {
    private val label =
        """
        Oat Squares
        Nutrition Facts
        8 servings per container
        Serving size 2/3 cup (55g)
        Amount per serving
        Calories 230
        % Daily Value*
        Total Fat 8g 10%
        Saturated Fat 1g 5%
        Trans Fat 0g
        Sodium 160mg 7%
        Total Carbohydrate 37g 13%
        Dietary Fiber 4g 14%
        Total Sugars 12g
        Includes 10g Added Sugars 20%
        Protein 3g
        """
            .trimIndent()

    private fun read(text: String) = parseNutrition(text).nutrients

    @Test
    fun standardLabel() {
        val d = parseNutrition(label)
        assertEquals("Oat Squares", d.title.main)
        assertEquals("55" to "g", d.amount to d.unit)
        assertEquals(listOf("230", "3", "37", "8", "4"), d.nutrients)
        assertFalse(d.ambiguous)
        assertTrue(caloriesAgree(d.nutrients))
    }

    @Test
    fun misreadUnits() {
        // Recognition reads 0g as Og, 1g as lg, and a final g as 9 or 0.
        assertEquals("0", read(label.replace("Total Fat 8g 10%", "Total Fat Og 0%"))[3])
        assertEquals("1", read(label.replace("Fiber 4g 14%", "Fiber lg 4%"))[4])
        assertEquals("8", read(label.replace("Total Fat 8g", "Total Fat 89"))[3])
        assertEquals("37", read(label.replace("37g", "379"))[2])
        assertEquals("3", read(label.replace("Protein 3g", "Protein 39"))[1])
        assertEquals("55", parseNutrition(label.replace("(55g)", "(559)")).amount)
        // Without a percentage or matching calories there is nothing to decide by.
        assertEquals("", read("Nutrition Facts\nProtein 39")[1])
    }

    @Test
    fun misreadNames() {
        val text =
            label
                .replace("Total Fat", "Tota1 Fat")
                .replace("Protein", "Proteln")
                .replace("Dietary Fiber", "Dietary Flber")
                .replace("Carbohydrate", "Carbohydrato")
        assertEquals(listOf("230", "3", "37", "8", "4"), read(text))
    }

    @Test
    fun lessThanOneGram() {
        val text =
            label.replace("Protein 3g", "Protein less than 1g").replace("Fiber 4g", "Fiber <1g")
        assertEquals(listOf("230", "0.5", "37", "8", "0.5"), read(text))
    }

    @Test
    fun otherLayouts() {
        assertEquals(
            listOf("450", "8.5", "60", "20", "5"),
            read(
                "Per 100 g\nEnergy (kcal) 450\nProtein (g) 8.5\nCarbohydrate (g) 60\nTotal Fat (g) 20\nDietary Fibre (g) 5"
            ),
        )
        val short =
            parseNutrition(
                "Per 100g\nEnergy 1880kJ / 450kcal\nFat 20g\nof which saturates 9g\nCarbohydrate 60g\nof which sugars 30g\nFibre 5g\nProtein 8.5g"
            )
        assertEquals(listOf("450", "8.5", "60", "20", "5"), short.nutrients)
        assertEquals("100" to "g", short.amount to short.unit)
        assertEquals(
            listOf("110", "11", "16", "0", "0.5"),
            read(
                "Nutrition Facts Serving Size 1 Container (150g), Amount Per Serving: Calories 110, Fat Cal. 0, Total Fat 0g (0% DV), Sat. Fat 0g (0% DV), Total Carb. 16g (5% DV), Dietary Fiber <1g (3% DV), Sugars 14g, Protein 11g (22% DV)"
            ),
        )
        assertEquals(
            listOf("150", "1", "16", "9", "1"),
            read(
                "Nutrition Facts/Datos de Nutrición\nCalories/Calorías 150\nTotal Fat/Grasa total 9g 12%\nTotal Carbohydrate/Carbohidratos totales 16g 6%\nDietary Fiber/Fibra dietética 1g 2%\nProtein/Proteína 1g"
            ),
        )
    }

    @Test
    fun olderFootnoteIsIgnored() {
        val text =
            label.replace("Calories 230", "Calories 230 Calories from Fat 70") +
                "\nCalories: 2,000 2,500\nTotal Fat Less than 65g 80g\nTotal Carbohydrate 300g 375g\nDietary Fiber 25g 30g"
        assertEquals(listOf("230", "3", "37", "8", "4"), read(text))
    }

    @Test
    fun columnsAreOffered() {
        val d =
            parseNutrition(
                "Nutrition Facts\n5 servings per container\nServing size 1 pouch (48g)\nPer serving Per container\nCalories 130 670\nTotal Fat 3.5g 4% 18g 23%\nTotal Carbohydrate 24g 9% 118g 43%\nDietary Fiber 0g 0% 2g 9%\nProtein 2g 12g"
            )
        assertTrue(d.ambiguous)
        assertTrue(d.nutrients.all { it.isEmpty() })
        assertEquals(
            listOf(
                LabelColumn("Per serving", "48", "g", listOf("130", "2", "24", "3.5", "0"), along = listOf(UnitAmount("pouch", 1.0), UnitAmount("serving", 1.0))),
                LabelColumn("Per container", "240", "g", listOf("670", "12", "118", "18", "2")),
            ),
            d.columns,
        )
        val picked = d.pick(d.columns[1])
        assertFalse(picked.ambiguous)
        assertEquals("240", picked.amount)
        assertEquals("670", picked.nutrients[0])
    }

    @Test
    fun columnsWithoutTitles() {
        val d =
            parseNutrition(
                "Nutrition Facts\nServing size 1 cup (42g)\nCalories 160 210\nTotal Fat 2g 2% 2g 2%\nTotal Carb. 33g 12% 41g 15%\nProtein 4g 9g"
            )
        assertEquals(listOf("Column 1", "Column 2"), d.columns.map { it.title })
        // Only the first column is known to be one serving.
        assertEquals(listOf("42", ""), d.columns.map { it.amount })
    }

    @Test
    fun cerealWithMilk() {
        val text =
            label.replace("Calories 230", "Calories 230 290") +
                "\n* Amount in cereal. A serving with milk provides 9g total fat, 7g protein."
        assertEquals(listOf("230", "3", "37", "8", "4"), read(text))
    }

    @Test
    fun caloriesAreChecked() {
        assertFalse(caloriesAgree(listOf("23", "3", "37", "8", "4")))
        assertTrue(caloriesAgree(listOf("", "3", "37", "8", "4")))
        // Large calories can land on the row above their name.
        assertEquals("230", read(label.replace("Calories 230", "230\nCalories"))[0])
        assertEquals("230", read(label.replace("Calories 230", "230\nCalories 2023 Foods"))[0])
    }

    /** Lays out names on the left and values on the right, then turns the page. */
    private fun photo(degrees: Double, bend: Double = 0.0): List<LabelPiece> {
        val angle = Math.toRadians(degrees)
        return label.lines().flatMapIndexed { i, row ->
            val split = row.indexOfFirst(Char::isDigit).takeIf { it > 6 } ?: row.length
            listOf(row.take(split).trim() to 40, row.drop(split).trim() to 620)
                .filter { it.first.isNotEmpty() }
                .map { (text, left) ->
                    val top = 60 + i * 46 + bend * left * left / 1000
                    val right = left + text.length * 16
                    labelPiece(
                        text,
                        listOf(left to top, right to top, right to top + 30, left to top + 30)
                            .map { (x, y) ->
                                (x * cos(angle) - y * sin(angle)).roundToInt() to
                                    (x * sin(angle) + y * cos(angle)).roundToInt()
                            },
                    )
                }
        }
    }

    @Test
    fun tiltedPhotoKeepsItsRows() {
        for (degrees in listOf(0.0, 4.0, -4.0, 12.0, -12.0, 90.0)) assertEquals(
            "$degrees degrees",
            listOf("230", "3", "37", "8", "4"),
            read(labelRows(photo(degrees))),
        )
        assertEquals("", labelRows(emptyList()))
    }
}
