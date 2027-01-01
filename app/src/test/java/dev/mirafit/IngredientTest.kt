package dev.mirafit

import org.junit.Assert.*
import org.junit.Test

class IngredientTest {
    val diary = seed().catalogUpdate()

    @Test
    fun brands() {
        for (q in
            listOf(
                "karbmaster",
                "carb master",
                "Fry's chocolate milk",
                "kroger CARBmaster Chocolate",
                "carbmaster choc",
                "chocolate milk nonfat",
            )) {
            assertEquals(q, "carb_choc", diary.foods.matched(q).first().key)
        }
        assertEquals("carb_original", diary.foods.matched("original carbmaster").first().key)
        assertEquals(40.0, diary.calc(Portion("carb_choc", 120.0, "ml")).kcal, 0.0)
        assertEquals(11.0, diary.calc(Portion("carb_choc", 1.0, "cup")).protein, 0.0)
    }

    @Test
    fun words() {
        for (q in
            listOf(
                "skinless raw chicken thighs",
                "boneless thigh chicken",
                "chicken thig",
                "raw thighs boneless",
            )) {
            assertEquals(q, "thigh", diary.foods.matched(q).first().key)
        }
        assertEquals("greek", diary.foods.matched("non fat yoghurt greek").first().key)
        assertEquals("toor", diary.foods.matched("tur daal").first().key)
        assertEquals(diary, diary.catalogUpdate())
        assertEquals(seed().food("plate").n, diary.food("plate").n)
        assertEquals("Chicken Thighs.", parseTitle(diary.food("thigh").name).first)
        assertEquals("Raw, Skinless, Boneless.", parseTitle(diary.food("thigh").name).second)
        assertEquals(
            "Kroger CARBmaster Chocolate Milk.",
            parseTitle(diary.food("carb_choc").name).first,
        )
    }

    @Test
    fun usdaRecipe() {
        val f =
            fromUSDA(
                "173627\tChicken, broilers or fryers, dark meat, thigh, meat only, raw\t121\t19.66\t0\t4.12\t0\t"
            )
        val p = Portion(f.key, 200.0, "g")
        assertEquals(f, listOf(f).matched("skinless chicken thighs").single())
        val with = diary.include(listOf(f), listOf(p))
        val recipe = with.recipe("Test", listOf(p), 2.0, "pack", null)
        val result = with.revise(null, recipe).validate()
        assertEquals(121.0, result.calc(Portion(recipe.key, 1.0, "pack")).kcal, 0.0)
        assertEquals(result, result.include(listOf(f), listOf(p)))
        assertEquals(diary, diary.include(listOf(f), listOf()))
    }

    @Test
    fun carton() {
        val d =
            parseNutrition(
                "Kroger CARBmaster Chocolate Milk Nonfat\nNutrition Facts\n8 servings per container\nServing size 8 fl oz (240mL)\nCalories 80\nTotal Fat 0g 0%\nSaturated Fat 0g\nTotal Carbohydrate 7g 2%\nDietary Fiber 1g\nProtein 11g"
            )
        assertEquals("Chocolate Milk", d.title.main)
        assertEquals("Kroger CARBmaster", d.title.brand)
        assertEquals("240", d.amount)
        assertEquals("ml", d.unit)
        assertEquals(listOf("80", "11", "7", "0", "1"), d.nutrients)
    }

    @Test
    fun incomplete() {
        val d =
            parseNutrition(
                "Nutrition Facts\nServing size 2/3 cup (170 g)\nCalories\n100\nTotal Fat 0.5 g\nSaturated Fat 0g\nTotal Carbohydrate 6 g\nDietary Fiber <1g\nProtein 17g"
            )
        assertEquals("170", d.amount)
        assertEquals("g", d.unit)
        assertEquals(listOf("100", "17", "6", "0.5", "0.5"), d.nutrients)
        assertEquals("", parseNutrition("Saturated Fat 4g\nTotal Sugars 3g").nutrients[3])
        assertTrue(
            parseNutrition("Nutrition Facts\nPer serving Per container\nCalories 120 340").ambiguous
        )
        assertTrue(
            parseNutrition("Per serving Per package\nCalories 120 340").nutrients.all {
                it.isEmpty()
            }
        )
    }
}
