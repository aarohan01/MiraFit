package dev.mirafit

import com.google.gson.Gson
import org.junit.Assert.*
import org.junit.Test

/** Additional nutrients, units from a label, and other names. */
class MoreNutrientsTest {
    private val milk =
        """
        about 56 servings per container
        Serving size 1/4 Cup (23g)
        Amount per serving
        Calories 80
        % Daily Value*
        Total Fat 0g 0%
        Saturated Fat 0g 0%
        Trans Fat 0g
        Cholesterol 5mg 2%
        Sodium 105mg 5%
        Total Carbohydrate 12g 4%
        Dietary Fiber 0g 0%
        Total Sugars 11g
        Includes 0g Added Sugars 0%
        Protein 8g 16%
        Vitamin D 2.5mcg 15%
        Calcium 270mg 20%
        Iron 0mg 0%
        Potassium 350mg 8%
        Vitamin A 150mcg 15%
        Vitamin C 2%
        Riboflavin 25%
        Vitamin B12 30%
        Pantothenic Acid 10%
        Phosphorus 20%
        Magnesium 4%
        *The % Daily Value (DV) tells you how much a nutrient in a serving of food contributes to a daily diet. 2,000 calories a day is used for general nutrition advice.
        """
            .trimIndent()

    private fun LabelDraft.of(x: More, percent: Boolean = false) = fields.getOrElse(x.field(percent)) { "" }

    /** The milk powder of the label, filled in and saved. */
    private fun powder(text: String = milk): Food {
        val draft = parseNutrition(text)
        val forms = ServingForms()
        val form = forms.openFor(UnitAmount(draft.unit, draft.amount.toDouble()))
        draft.fields.forEachIndexed { i, v -> if (v.isNotBlank()) form.write(i, v) }
        forms.alongside(draft.along)
        while (forms.open != null) assertNull(forms.keep())
        return forms.food("Dry Milk Powder. Swiss Miss. • Nonfat.", "Package label", null)
    }

    @Test
    fun theWholeLabelIsRead() {
        val d = parseNutrition(milk)
        assertEquals(listOf("80", "8", "12", "0", "0"), d.nutrients)
        assertEquals("23" to "g", d.amount to d.unit)
        assertEquals(listOf(UnitAmount("cup", .25), UnitAmount("serving", 1.0)), d.along)
        val amounts =
            mapOf(
                More.SATURATED to "0", More.TRANS to "0", More.CHOLESTEROL to "5", More.SODIUM to "105", More.SUGARS to "11",
                More.ADDED_SUGARS to "0", More.VITAMIN_D to "2.5", More.CALCIUM to "270", More.IRON to "0", More.POTASSIUM to "350",
                More.VITAMIN_A to "150",
            )
        val percents =
            mapOf(
                More.VITAMIN_C to "2", More.RIBOFLAVIN to "25", More.VITAMIN_B12 to "30", More.PANTOTHENIC_ACID to "10",
                More.PHOSPHORUS to "20", More.MAGNESIUM to "4",
            )
        for (x in More.entries) {
            assertEquals(x.title, amounts[x].orEmpty(), d.of(x))
            assertEquals(x.title, percents[x].orEmpty(), d.of(x, percent = true))
        }
    }

    @Test
    fun otherWaysToPrintThem() {
        val short =
            parseNutrition(
                "Nutrition Facts Serving Size 2 cookies (30g), Calories 150, Total Fat 7g, Sat. Fat 2.5g (13% DV), Cholest. <5mg, " +
                    "Sodium 1,105mg, Total Carb. 20g, Incl. 9g Added Sugars, Protein 2g, Vit. D 25mcg 15%, Potas. 60mg, Vitamin B 12 10%"
            )
        assertEquals("2.5", short.of(More.SATURATED))
        assertEquals("2.5", short.of(More.CHOLESTEROL))
        assertEquals("1105", short.of(More.SODIUM))
        assertEquals("9", short.of(More.ADDED_SUGARS))
        assertEquals("The percentage brings the lost point back", "2.5", short.of(More.VITAMIN_D))
        assertEquals("60", short.of(More.POTASSIUM))
        assertEquals("10", short.of(More.VITAMIN_B12, percent = true))
        assertEquals(listOf(UnitAmount("cookie", 2.0), UnitAmount("serving", 1.0)), short.along)
        // A footnote names nutrients without saying anything about them, and international units are no weight.
        val none = parseNutrition("Nutrition Facts\nCalories 10\nVitamin A 500 IU\nNot a significant source of trans fat, vitamin D, iron")
        assertTrue(none.more.all { it.isEmpty() })
    }

    @Test
    fun columnsKeepTheirOwn() {
        val d = parseNutrition("2 servings per container\nServing size 1 cup (228g)\nPer serving Per container\nCalories 250 500\nTotal Fat 12g 24g\nTotal Carbohydrate 31g 62g\nProtein 5g 10g\nSodium 470mg 20% 940mg 41%\nVitamin C 2% 4%")
        val (serving, whole) = d.columns.map(d::pick)
        assertEquals("470" to "940", serving.of(More.SODIUM) to whole.of(More.SODIUM))
        assertEquals("2" to "4", serving.of(More.VITAMIN_C, true) to whole.of(More.VITAMIN_C, true))
        assertEquals(listOf("cup", "serving"), serving.along.map { it.unit })
        assertTrue("A whole package is no serving", whole.along.isEmpty())
    }

    @Test
    fun servingSizes() {
        fun sizes(text: String) = householdSizes(text).singleOrNull()?.let { it.unit to it.amount }
        assertEquals("cup" to 2.0 / 3, sizes("2/3 cup (55g)"))
        assertEquals("cup" to 1.5, sizes("1 1/2 cups (40g)"))
        assertEquals("cup" to .25, sizes("¼ cup (23g)"))
        assertEquals("cup" to 1.0 / 3, sizes("0.33 cup"))
        assertEquals("tbsp" to 2.0, sizes("2 tablespoons (32g)"))
        assertEquals("unit" to 3.0, sizes("3 pieces (40g)"))
        assertEquals("bar" to 2.0, sizes("2 fun size bars (30g)"))
        assertEquals("chip" to 15.0, sizes("1 oz (28g/about 15 chips)"))
        assertNull(sizes("(23g)"))
        assertNull(sizes("100 g"))
        // Without a weight the cup itself is the amount.
        val cup = parseNutrition(milk.replace("1/4 Cup (23g)", "1/4 Cup"))
        assertEquals("0.25" to "cup", cup.amount to cup.unit)
        assertEquals(listOf("serving"), cup.along.map { it.unit })
        // 14 cups don't weigh 23 g.
        assertEquals(listOf("serving"), parseNutrition(milk.replace("1/4", "14")).along.map { it.unit })
    }

    @Test
    fun aScanSavesWeightCupAndServing() {
        val f = powder()
        for ((amount, unit) in listOf(23.0 to "g", .25 to "cup", 1.0 to "serving", 4.0 to "tbsp")) {
            val n = Portion(f.key, amount, unit).of(f)
            assertEquals(unit, 80.0, n.kcal, 1e-6)
            assertEquals(unit, 270.0, n.moreOf(More.CALCIUM)!!.value, 1e-6)
        }
        assertEquals(listOf("g", "oz"), f.unitChoices().take(2))
        assertTrue(f.unitChoices().containsAll(listOf("cup", "serving")))
        // Opened again, every kind has its line, and the numbers stay the same.
        val again = ServingForms(f)
        assertEquals(listOf(RowState.SAVED, RowState.SAVED, RowState.ADD, RowState.SAVED, RowState.ADD), again.rows.map { it.state })
        assertEquals(f.n, again.food(f.name, f.note, null).n)
    }

    @Test
    fun aRescanAddsWhatWasMissing() {
        val old = Food(name = "Dry Milk Powder. Swiss Miss.", n = Nutrition(80.0, 8.0, 12.0, 0.0, 0.0), units = mapOf("g" to 23.0), note = "Package label").withPortions()
        val forms = ServingForms(old)
        forms.openFor(UnitAmount("g", 23.0))
        assertFalse(forms.open!!.toSave)
        forms.alongside(parseNutrition(milk).along)
        assertTrue("The cup alone can be saved", forms.open!!.toSave)
        while (forms.open != null) assertNull(forms.keep())
        val f = forms.food(old.name, old.note, null)
        assertEquals(old.n, f.n)
        assertEquals(.25, f.units.getValue("cup"), 1e-9)
        // Nothing but units came along, so recipes and meals keep the same food.
        val d = seed().copy(foods = seed().foods + old).editIngredient(old, f)
        assertTrue("serving" in d.food(old.key).units)
    }

    /** The label of the milk powder, right after its scan. */
    private fun scanned(forms: ServingForms = ServingForms()): ServingForms {
        val draft = parseNutrition(milk)
        val form = forms.openFor(UnitAmount("g", 23.0))
        draft.fields.forEachIndexed { i, v -> if (v.isNotBlank()) form.write(i, v) }
        forms.alongside(draft.along)
        return forms
    }

    private val ServingForms.lines
        get() = rows.filter { it.form != null }.map { it.form!!.label to it.state }

    @Test
    fun theUnitsOfALabelAreSavedOneAfterTheOther() {
        val forms = scanned()
        assertEquals(listOf("23 g" to RowState.OPEN, "¼ cup" to RowState.WAITING, "1 serving" to RowState.WAITING), forms.lines)
        // A number that is corrected before saving counts for the next units too.
        forms.open!!.write(0, "90")
        assertNull(forms.keep())
        assertEquals(listOf("23 g" to RowState.SAVED, "¼ cup" to RowState.OPEN, "1 serving" to RowState.WAITING), forms.lines)
        assertEquals("The line that was just saved glows", "23 g", forms.latest!!.label)
        assertEquals(listOf("90", "8", "12", "0", "0"), forms.open!!.fields.take(5))
        assertEquals("270", forms.open!!.fields[More.CALCIUM.field(false)])
        assertTrue(forms.open!!.toSave)
        // Android can end the app in between.
        val again = ServingForms.open(null, Gson().fromJson(Gson().toJson(ServingForms.keep(forms)), ServingForms.Companion.Kept::class.java))
        for (f in listOf(forms, again)) {
            assertNull(f.keep())
            assertEquals("1 serving", f.open!!.label)
            assertNull(f.keep())
            assertNull(f.open)
            assertFalse(f.unfinished)
            assertEquals(listOf("23 g", "¼ cup", "1 serving").map { it to RowState.SAVED }, f.lines)
            // The others follow the weight when that is corrected later.
            f.change(f.first)
            f.open!!.write(0, "46")
            assertNull(f.keep())
            val powder = f.food("Milk Powder.", "", null)
            assertEquals(46.0, Portion(powder.key, .25, "cup").of(powder).kcal, 1e-6)
        }
    }

    @Test
    fun aUnitOfALabelCanBeLeftOutOrChanged() {
        val forms = scanned()
        assertNull(forms.keep())
        forms.cancel()
        assertEquals("1 serving", forms.open!!.label)
        forms.open!!.write(0, "100")
        assertNull(forms.keep())
        val f = forms.food("Milk Powder.", "", null)
        assertFalse("cup" in f.units)
        assertEquals(100.0, Portion(f.key, 1.0, "serving").of(f).kcal, 1e-6)
        assertEquals(80.0, Portion(f.key, 23.0, "g").of(f).kcal, 1e-6)
        // Without the unit that the label is about, nothing of it stays.
        val none = scanned()
        none.cancel()
        assertFalse(none.unfinished)
        // Another one can go first.
        val cup = scanned()
        cup.resume(cup.rows.first { it.form?.label == "¼ cup" }.form!!)
        assertEquals("80", cup.open!!.fields[0])
        assertNull(cup.keep())
        assertNull(cup.keep())
        assertEquals(listOf("23 g" to RowState.WAITING, "¼ cup" to RowState.SAVED, "1 serving" to RowState.SAVED), cup.lines)
    }

    @Test
    fun aSearchSaysTheOtherName() {
        val f = powder().copy(otherNames = listOf("Skimmed Milk", "Doodh Powder"))
        fun found(q: String) = SearchRow(f).foundAs(tokens(q))
        assertEquals("Skimmed Milk", found("skimmed milk"))
        assertEquals("Doodh Powder", found("dood"))
        assertEquals("Doodh Powder", found("swiss miss doodh"))
        for (own in listOf("", "milk", "milk powder", "swiss", "nonfat")) assertNull(own, found(own))
        assertEquals("Swiss Miss".length, parseTitle(f.name).brandLength)
        assertEquals(0, FoodTitle("Swiss Miss Cocoa", "Swiss Miss").brandLength)
        assertEquals(0, FoodTitle("Eggs").brandLength)
    }

    @Test
    fun recipesAddThemUpAndSayWhatIsMissing() {
        val f = powder()
        val sugar = Food(name = "Sugar", n = Nutrition(400.0, 0.0, 100.0, 0.0, 0.0), units = mapOf("g" to 100.0))
        val d = seed().copy(foods = seed().foods + f + sugar)
        val recipe = d.recipe("Coffee", listOf(Portion(f.key, 2.0, "serving"), Portion(sugar.key, 10.0, "g")), 1.0, "serving", 200.0)
        assertEquals(200.0, recipe.n.kcal, 1e-6)
        assertEquals(MoreAmount(540.0), recipe.n.moreOf(More.CALCIUM))
        assertEquals(MoreAmount(50.0, percent = true), recipe.n.moreOf(More.RIBOFLAVIN))
        assertTrue(More.CALCIUM.key in recipe.n.partly!!)
        assertNull("Nothing is made up", recipe.n.moreOf(More.ZINC))
        val (lines, note) = listOf(recipe.n).moreText()
        assertEquals("540 mg", lines.first { it.title == "Calcium" }.stated.toString())
        assertEquals("50% DV", lines.first { it.title == "Riboflavin" }.stated.toString())
        assertEquals("+ some ingredients unknown", note)
        // An amount and a percentage add up as percentages.
        val both = listOf(Nutrition(more = mapOf("vitaminC" to 45.0)), Nutrition(more = mapOf("vitaminC%" to 10.0))).total()
        assertEquals(MoreAmount(60.0, percent = true), both.moreOf(More.VITAMIN_C))
    }

    @Test
    fun theyNeverBreakARecipeOrAnEntry() {
        val f = powder()
        val start = seed().copy(foods = seed().foods + f)
        val recipe = start.recipe("Coffee", listOf(Portion(f.key, 2.0, "serving")), 1.0, "serving", 200.0)
        val d = start.copy(foods = start.foods + recipe).put("2026-12-27", 0, Portion(recipe.key, 100.0, "g")).validate()
        assertNull("The food says it, so the entry doesn't repeat it", d.log.single().n.more)
        assertEquals(270.0, d.detailed(d.log.single()).moreOf(More.CALCIUM)!!.value, 1e-6)
        val opened = decode(encode(d))
        assertEquals(d, opened)
        // Even when they don't agree, as after an older version left them out of one of the two.
        val without = d.copy(foods = d.foods.map { if (it.key == f.key) it.copy(n = it.n.copy(more = null)) else it }).validate()
        assertEquals(recipe.n.kcal, without.food(recipe.key).n.kcal, 0.0)
        assertTrue(openDiary(encode(without)).repairs.let { !it.any })
    }

    @Test
    fun aFoodIsFoundByAllItsNames() {
        val f = powder().copy(otherNames = otherNames("milk powder, doodh powder, Dry Milk Powder", "Dry Milk Powder"))
        assertEquals(listOf("Milk Powder", "Doodh Powder"), f.otherNames)
        assertNull(otherNames(" , ", "x"))
        val shake = Food(name = "Protein Powder.", n = Nutrition(100.0), units = mapOf("g" to 30.0))
        for (q in listOf("dry milk", "milk powder", "doodh", "swiss miss milk powder", "doodh pow"))
            assertEquals(q, f, listOf(shake, f).matched(q).first())
        assertFalse(SearchRow(f).related(tokens("doodh powder")))
        assertTrue(listOf(f.copy(otherNames = null)).matched("doodh powder nonfat x").isEmpty())
        assertEquals(f, decode(encode(seed().copy(foods = seed().foods + f))).food(f.key))
    }

    @Test
    fun otherNamesGoOnTheSavedFood() {
        val f = powder()
        val d = seed().copy(foods = seed().foods + f)
        val next = d.editIngredient(f, f.copy(key = id(), otherNames = listOf("Milk Powder")))
        assertEquals(listOf("Milk Powder"), next.food(f.key).otherNames)
        assertEquals(d.foods.size, next.foods.size)
    }

    @Test
    fun theBrandComesFirst() {
        val title = parseTitle("Dry Milk Powder. Swiss Miss. • Nonfat.")
        assertEquals("Swiss Miss Dry Milk Powder.", title.first)
        assertEquals("Dry Milk Powder. Swiss Miss. • Nonfat.", title.stored())
        assertEquals("Swiss Miss Cocoa.", FoodTitle("Swiss Miss Cocoa", "Swiss Miss").first)
        assertEquals("White Rice.", parseTitle("White Rice. • Cooked.").first)
    }

    @Test
    fun aBarcodeBringsThemToo() {
        val food =
            readProduct(
                "4006381333931",
                """{"product":{"product_name":"Dry Milk","brands":"Swiss Miss","serving_size":"1/4 cup (23 g)","serving_quantity":23,
                "nutriments":{"energy-kcal_100g":348,"proteins_100g":34.8,"carbohydrates_100g":52.2,"fat_100g":0,"sodium_100g":0.4565,"calcium_100g":1.174,"vitamin-d_100g":0.0000109}}}""",
            )!!.food!!
        val n = Portion(food.key, .25, "cup").of(food)
        assertEquals(80.0, n.kcal, .1)
        assertEquals(105.0, n.moreOf(More.SODIUM)!!.value, .1)
        assertEquals(270.0, n.moreOf(More.CALCIUM)!!.value, .1)
        assertEquals(2.5, n.moreOf(More.VITAMIN_D)!!.value, .01)
        assertEquals("1 serving", food.firstPortion().label())
    }

    @Test
    fun limitsAndSpreadsheets() {
        assertFalse(Reading(steps = 200_001.0).possible)
        assertFalse(Reading(sleepMinutes = 1441.0).possible)
        assertFalse(Reading(burn = 25_001.0).possible)
        assertTrue(Reading(steps = 200_000.0, sleepMinutes = 1440.0, burn = 25_000.0).possible)
        val f = Food(name = "\tTea", n = Nutrition(1.0), units = mapOf("g" to 100.0))
        assertTrue("\"'\tTea\"" in csv(seed().copy(foods = seed().foods + f).put("2026-12-27", 0, Portion(f.key, 1.0, "g"))))
    }

    @Test
    fun aSavedFoodIsShownForUsualAmounts() {
        val f = powder()
        assertEquals(listOf("100 g", "1 cup", "1 serving (23 g)"), f.shownPortions().map { it.shownLabel(f) })
        assertEquals(listOf(348, 320, 80), f.shownPortions().map { Math.round(it.of(f).kcal).toInt() })
        assertEquals(Portion(f.key, 100.0, "g"), f.shownPortion())
        // What the label says stays saved, and the diary still starts with it.
        assertEquals(UnitAmount("g", 23.0), f.unitGroups().first())
        assertEquals(Portion(f.key, 23.0, "g"), f.standard())
        // A serving with other calories than the label's amount has no weight that anyone stated.
        fun typed(n: Nutrition) = f.copy(units = f.units - SERVING, servings = null).withServing(Serving(SERVING, 1.0, n))
        assertEquals("1 serving", typed(f.n * 1.5).let { it.shownPortions().last().shownLabel(it) })
        assertEquals("1 serving (23 g)", typed(f.n).let { it.shownPortions().last().shownLabel(it) })
        // A product found by its barcode states its serving in grams.
        val oats = Food(name = "Oats", n = Nutrition(390.0, 11.5, 65.0, 8.2), units = mapOf("g" to 100.0, SERVING to 2.5))
        assertEquals(listOf("100 g", "1 serving (40 g)"), oats.shownPortions().map { it.shownLabel(oats) })
        val drink = Food(name = "Juice", n = Nutrition(110.0, 0.0, 27.0, 0.0), units = mapOf("ml" to 240.0)).withPortions()
        assertEquals("100 mL", drink.shownPortion().shownLabel(drink))
        assertEquals(110 / 2.4, drink.shownPortion().of(drink).kcal, 1e-9)
    }
}
