package dev.mirafit

import org.junit.*
import org.junit.Assert.*

/** Weight, volume, a count, and one's own units: each kind has its own nutrition, and the rest is worked out. */
class UnitsTest {
    private val base =
        Food("x", "Yogurt", Nutrition(60.0, 10.0, 4.0, 1.0, 0.5), mapOf("g" to 100.0), note = "Label").withPortions()
    private val cup = Serving("cup", 1.0, Nutrition(150.0, 24.0, 10.0, 2.0, 1.0))
    private val food = base.withServing(cup)

    private fun kcal(f: Food, amount: Double, unit: String) = Portion(f.key, amount, unit).of(f).kcal

    @Test
    fun aWeightBringsTheOtherWeightsAndACupTheOtherVolumes() {
        assertEquals(listOf("g", "oz"), base.unitChoices())
        assertEquals(60 * 28.35 / 100, kcal(base, 1.0, "oz"), 1e-9)
        assertTrue(runCatching { kcal(base, 1.0, "cup") }.isFailure)
        assertEquals(setOf("g", "oz", "cup", "ml", "fl oz", "tsp", "tbsp"), food.unitChoices().toSet())
        // The typed values, not the ones for 100 g.
        assertEquals(cup.n, Portion("x", 1.0, "cup").of(food))
        assertEquals(24.0 / 240, Portion("x", 1.0, "ml").of(food).protein, 1e-9)
        assertEquals(150.0 / 16, kcal(food, 1.0, "tbsp"), 1e-9)
        assertEquals(33.0, kcal(food, 0.22, "cup"), 1e-9)
        for (unit in listOf("g", "oz")) assertEquals(kcal(base, 7.0, unit), kcal(food, 7.0, unit), 0.0)
        assertEquals(base.n, food.n)
    }

    @Test
    fun aCountAndAnOwnUnitAreAddedTheSameWay() {
        val more =
            food.withServing(Serving("unit", 2.0, Nutrition(90.0))).withServing(Serving("scoop", 1.0, Nutrition(30.0)))
        assertEquals(45.0, kcal(more, 1.0, "unit"), 1e-9)
        assertEquals(15.0, kcal(more, 0.5, "scoop"), 1e-9)
        assertEquals(
            listOf(UnitAmount("g", 100.0), UnitAmount("cup", 1.0), UnitAmount("unit", 2.0), UnitAmount("scoop", 1.0)),
            more.unitGroups(),
        )
        assertEquals(listOf(more.n) + more.servings!!.map { it.n }, more.servingList().map { it.n })
        // A unit, or one that is worked out from another, can't be there twice.
        for (unit in listOf("oz", "tbsp", "unit", "scoop"))
            assertTrue(unit, runCatching { more.withServing(Serving(unit, 1.0, Nutrition(5.0))) }.isFailure)
        assertTrue(runCatching { food.copy(servings = listOf(cup, cup)).check() }.isFailure)
        assertTrue(runCatching { base.copy(servings = listOf(cup)).check() }.isFailure)
    }

    @Test
    fun caloriesTellWhatACupWeighs() {
        assertEquals(250.0, Portion("x", 1.0, "cup").gramsOf(food)!!, 1e-9)
        val d = seed().let { it.copy(foods = it.foods + food) }
        assertEquals(125.0, d.estimatedWeight(listOf(Portion("x", 0.5, "cup")))!!, 1e-9)
        // Without calories on either side, 1 mL counts as 1 g.
        val water = Food("w", "Water", Nutrition(), mapOf("g" to 100.0)).withPortions()
        val glass = water.withServing(Serving("cup", 1.0, Nutrition()))
        assertEquals(240.0, Portion("w", 1.0, "cup").gramsOf(glass)!!, 1e-9)
    }

    @Test
    fun whatIsLeftEmptyIsWorkedOutFromTheCalories() {
        assertNull(nutritionFrom(listOf(null, 1.0, 1.0, 1.0, null), base.n))
        assertEquals(
            Nutrition(150.0, 25.0, 9.0, 2.5, 1.25),
            nutritionFrom(listOf(150.0, null, 9.0, null, null), base.n),
        )
        // What the first amount doesn't state stays unknown.
        val partly = nutritionFrom(listOf(120.0, null, null, null, null), Nutrition(60.0, 10.0, missing = 6))!!
        assertEquals(20.0, partly.knownProtein!!, 1e-9)
        assertNull(partly.knownCarbs)
        assertNull(partly.knownFat)
        assertNull(partly.fiber)
        assertEquals(Nutrition(5.0, missing = 1), nutritionFrom(listOf(5.0, null, null, null, null), Nutrition(0.0, 2.0)))
    }

    @Test
    fun aUnitChangesNothingThatWasLoggedBeforeAndSurvivesSaving() {
        val before = seed().let { it.copy(foods = it.foods + base) }
            .put("2026-12-20", 0, Portion("x", 80.0, "g"))
        val after = before.copy(foods = before.foods.map { if (it.key == "x") food else it })
            .put("2026-12-21", 0, Portion("x", 0.22, "cup"))
        assertEquals(before.log, after.log.dropLast(1))
        val reopened = decode(encode(after)).catalogUpdate()
        assertEquals(after.food("x"), reopened.food("x"))
        assertEquals(33.0, reopened.log.last().n.kcal, 1e-9)
        assertEquals("[" + com.google.gson.Gson().toJson(cup) + "]", rows(after).getValue("Foods").first { it.first() == "x" }.last())
        // Diaries from before this say nothing about it.
        assertFalse("servings" in encode(before))
    }

    @Test
    fun amountsStartAtAHundredOrOne() {
        val d = seed().catalogUpdate()
        assertEquals(Portion("x", 100.0, "g"), base.start())
        assertEquals(Portion("carb_choc", 100.0, "ml"), d.food("carb_choc").start())
        assertEquals(Portion("egg", 1.0, "egg"), d.food("egg").start())
        assertEquals(Portion("oil", 1.0, "tbsp"), d.food("oil").start())
        assertEquals(Portion("gravy", 100.0, "g"), d.food("gravy").start())
        val amounts = wheelAmounts("cup", 1.0).map(::wheelNumber)
        assertTrue(amounts.containsAll(listOf("¼", "⅓", "½", "⅔", "¾", "1")))
        assertTrue("0.22" in wheelAmounts("cup", 0.22).map(::wheelNumber))
    }

    private fun ServingForm.type(vararg values: String) = values.forEachIndexed { i, v -> fields[i] = v }

    private fun ServingForms.now() = checkNotNull(open)

    private fun ServingForms.states() = rows.map { it.state }

    /** A new ingredient whose 100 g are saved. */
    private fun yogurt() = ServingForms().apply {
        start(UnitKind.WEIGHT)
        now().type("60", "10", "4", "1")
        assertNull(keep())
    }

    @Test
    fun everyUnitIsSavedOnItsOwn() {
        val forms = ServingForms()
        // Nothing opens by itself. Every line waits for a tap on Add.
        assertNull(forms.open)
        assertEquals(List(5) { RowState.ADD }, forms.states())
        assertFalse(forms.changed || forms.unfinished)
        assertTrue(runCatching { forms.food("Yogurt", "Label", null) }.isFailure)
        forms.start(UnitKind.WEIGHT)
        assertEquals("100 g", forms.now().label)
        assertEquals(listOf(RowState.OPEN, RowState.ADD, RowState.ADD, RowState.ADD, RowState.ADD), forms.states())
        // Save waits for a change, and then says what is missing.
        assertFalse(forms.now().changed)
        forms.now().type("60")
        assertTrue(forms.now().changed)
        assertEquals(Missing(1, "Fill in protein for 100 g. Type 0 if there is none."), forms.keep())
        assertTrue(forms.kept.isEmpty() && forms.unfinished)
        forms.now().type("60", "10", "4", "1")
        assertNull(forms.keep())
        assertNull(forms.open)
        assertFalse(forms.unfinished)
        assertEquals(listOf(RowState.SAVED, RowState.ADD, RowState.ADD, RowState.ADD, RowState.ADD), forms.states())
        // A second one needs only its calories.
        forms.start(UnitKind.VOLUME)
        assertEquals("1 cup", forms.now().label)
        assertFalse(forms.now().changed)
        assertEquals(Missing(0, "Fill in the calories for 1 cup."), forms.missing())
        forms.now().type("150")
        assertEquals(Nutrition(150.0, 25.0, 10.0, 2.5), forms.nutrition(forms.now()))
        assertNull(forms.keep())
        assertEquals(listOf("100 g", "1 cup"), forms.kept.map { it.label })
        val made = forms.food("Yogurt", "Label", null)
        assertEquals(listOf(Serving("cup", 1.0, Nutrition(150.0, 25.0, 10.0, 2.5))), made.servings)
        assertEquals(60.0, made.n.kcal, 0.0)
    }

    @Test
    fun aWrongNumberIsNamed() {
        val forms = yogurt()
        forms.start(UnitKind.VOLUME)
        forms.now().type("150", "1.2.3")
        assertEquals(Missing(1, "Check protein for 1 cup."), forms.keep())
        forms.now().type("150", "")
        forms.now().amountText = ""
        assertEquals(Missing(Missing.AMOUNT, "Fill in the amount."), forms.keep())
        forms.now().amountText = "2"
        assertNull(forms.keep())
        assertEquals("2 cup", forms.kept.last().label)
    }

    @Test
    fun whatIsHalfTypedWaitsWhileAnotherUnitIsOpen() {
        val forms = yogurt()
        forms.start(UnitKind.VOLUME)
        // One that was only opened leaves nothing behind.
        forms.start(UnitKind.COUNT)
        assertEquals("1 piece", forms.now().label)
        assertEquals(listOf(RowState.SAVED, RowState.ADD, RowState.OPEN, RowState.ADD, RowState.ADD), forms.states())
        forms.now().type("30")
        val piece = forms.now()
        forms.change(forms.kept.first())
        assertEquals(listOf(RowState.OPEN, RowState.ADD, RowState.WAITING, RowState.ADD, RowState.ADD), forms.states())
        assertEquals(piece, forms.waiting)
        forms.cancel()
        assertTrue(forms.unfinished)
        forms.resume(piece)
        assertEquals("30", forms.now().fields[0])
        assertNull(forms.waiting)
        assertNull(forms.keep())
        assertFalse(forms.unfinished)
    }

    @Test
    fun aChangeCountsOnceItIsSaved() {
        val forms = yogurt()
        val first = forms.kept.single()
        forms.change(first)
        assertFalse(forms.now().changed)
        forms.now().type("80")
        forms.cancel()
        assertEquals("60", forms.kept.single().fields[0])
        forms.change(first)
        forms.now().type("80")
        // Back to the saved number is no change.
        forms.now().type("60")
        assertFalse(forms.now().changed)
        forms.now().type("80")
        assertNull(forms.keep())
        assertEquals(80.0, forms.food("Yogurt", "Label", null).n.kcal, 0.0)
        // Without any saved unit, Cancel closes the line as well.
        val fresh = ServingForms()
        fresh.start(UnitKind.VOLUME)
        fresh.now().type("150")
        fresh.cancel()
        assertNull(fresh.open)
        assertEquals(List(5) { RowState.ADD }, fresh.states())
        assertFalse(fresh.unfinished)
    }

    @Test
    fun theAmountAndTheUnitAreChosenBeforeTheNumbers() {
        val forms = yogurt()
        forms.start(UnitKind.VOLUME)
        val form = forms.now()
        form.set(1.0 / 3)
        assertEquals("⅓ cup", form.label)
        assertEquals(1.0 / 3, form.amount, 0.0)
        form.choose("tbsp")
        assertEquals("⅓ tbsp", form.label)
        form.set(1.0)
        // An amount that nobody chose is the usual one of the new unit.
        form.choose("ml")
        assertEquals("100 mL", form.label)
        form.choose("cup")
        assertEquals("1 cup", form.label)
        form.amountText = "0.22"
        assertEquals(0.22, form.amount, 0.0)
        assertEquals("0.22 cup", form.label)
    }

    @Test
    fun workedOutNumbersLookLikeThoseInTheList() {
        assertEquals("116", workedOut(0, 115.96))
        assertEquals("0.7", workedOut(1, 0.669))
        assertEquals("10", workedOut(2, 10.0))
    }

    @Test
    fun aUnitOfOnesOwnNeedsAName() {
        val forms = yogurt()
        forms.start(null)
        // It isn't called a piece, which is another unit.
        assertEquals("1 unit", forms.now().label)
        assertEquals(Missing(Missing.NAME, "Your unit needs a name."), forms.keep())
        assertFalse(forms.now().changed)
        forms.now().rename("slice ")
        assertTrue(forms.now().changed)
        assertEquals("1 slice", forms.now().label)
        forms.now().type("20")
        assertNull(forms.keep())
        // A typed name that MiraFit knows is that unit, and each kind is there once.
        forms.start(null)
        forms.now().rename("Pieces")
        forms.now().type("30")
        assertNull(forms.keep())
        assertEquals("unit", forms.kept.last().unit)
        assertEquals(listOf(RowState.SAVED, RowState.ADD, RowState.SAVED, RowState.ADD, RowState.SAVED, RowState.ADD), forms.states())
        forms.start(null)
        forms.now().type("5")
        for ((typed, there) in listOf("Slice" to "slice", "ounce" to null, "OZ" to "oz")) {
            forms.now().rename(typed)
            val expected = there?.let { Missing(Missing.NAME, "This ingredient already has $it.") }
            assertEquals(typed, expected, forms.missing())
        }
    }

    @Test
    fun workedOutNumbersStayWorkedOut() {
        // A cup that was saved with calories alone, and one whose protein was typed.
        fun open(protein: Double) = ServingForms(base.withServing(Serving("cup", 1.0, Nutrition(150.0, protein, 10.0, 2.5, 1.25))))
        val forms = open(25.0)
        forms.change(forms.kept[1])
        assertEquals(listOf("150", "", "", "", ""), forms.now().fields.take(MAIN_FIELDS))
        forms.now().type("300")
        assertEquals(Nutrition(300.0, 50.0, 20.0, 5.0, 2.5), forms.nutrition(forms.now()))
        assertNull(forms.keep())
        assertEquals(50.0, forms.food("Yogurt", "Label", null).servings!!.single().n.protein, 1e-9)
        val typed = open(24.0)
        typed.change(typed.kept[1])
        assertEquals(listOf("150", "24", "", "", ""), typed.now().fields.take(MAIN_FIELDS))
        typed.now().type("300")
        assertEquals(24.0, typed.nutrition(typed.now())!!.protein, 0.0)
    }

    @Test
    fun whatIsLeftKeepsItsNumbersWhenTheFirstUnitGoes() {
        val forms = yogurt()
        forms.start(UnitKind.VOLUME)
        forms.now().type("150")
        forms.keep()
        forms.change(forms.kept.first())
        val undo = forms.remove()
        assertEquals(listOf("cup"), forms.kept.map { it.unit })
        assertEquals(Nutrition(150.0, 25.0, 10.0, 2.5), forms.food("Yogurt", "Label", null).n)
        undo()
        assertEquals(listOf("g", "cup"), forms.kept.map { it.unit })
        assertEquals(listOf("150", "", "", "", ""), forms.kept[1].fields.take(MAIN_FIELDS))
        // The last one can go too. Then every line offers Add, until Undo.
        forms.change(forms.kept[1])
        forms.remove()
        forms.change(forms.kept[0])
        val back = forms.remove()
        assertTrue(forms.kept.isEmpty())
        assertEquals(List(5) { RowState.ADD }, forms.states())
        back()
        assertEquals(listOf("g"), forms.kept.map { it.unit })
        assertNull(forms.open)
    }

    @Test
    fun aRemovedUnitComesBackToItsPlace() {
        val forms = yogurt()
        for (kind in listOf(UnitKind.VOLUME, UnitKind.COUNT)) {
            forms.start(kind)
            forms.now().type("30")
            forms.keep()
        }
        val before = forms.kept.toList()
        forms.change(forms.kept[1])
        val undo = forms.remove()
        assertEquals(listOf("g", "unit"), forms.kept.map { it.unit })
        undo()
        assertEquals(before, forms.kept.toList())
        // One that was only opened meanwhile gives way.
        forms.change(forms.kept[1])
        val again = forms.remove()
        forms.start(UnitKind.VOLUME)
        again()
        assertNull(forms.open)
        assertEquals(before, forms.kept.toList())
        // Unless another one took it.
        forms.change(forms.kept[1])
        val late = forms.remove()
        forms.start(UnitKind.VOLUME)
        forms.now().type("99")
        forms.keep()
        late()
        assertEquals(listOf("30", "99"), forms.kept.drop(1).map { it.fields[0] })
    }

    @Test
    fun aLabelOpensTheUnitThatItIsFor() {
        val forms = ServingForms()
        // Without a readable amount and with nothing open, it is a weight.
        assertEquals("100 g", forms.openFor(null).label)
        assertSame(forms.now(), forms.openFor(UnitAmount("g", 55.0)))
        assertEquals("240 mL", forms.openFor(UnitAmount("ml", 240.0)).label)
        val full = yogurt()
        full.start(UnitKind.VOLUME)
        full.now().type("150")
        val cup = full.now()
        // One that is saved opens for a change, and one that waits goes on.
        assertEquals("60", full.openFor(UnitAmount("oz", 1.0)).fields[0])
        assertSame(cup, full.openFor(UnitAmount("ml", 240.0)))
        assertSame(cup, full.openFor(null))
        full.keep()
        assertEquals("cookie", full.openFor(UnitAmount("cookie", 2.0)).unit)
        full.cancel()
        assertEquals("g", full.openFor(null).unit)
    }

    @Test
    fun aUnitThatWasOnlyAddedChangesTheIngredientItself() {
        val d = seed().catalogUpdate().let { it.copy(foods = it.foods + base) }.put("2026-12-20", 0, Portion("x", 80.0, "g"))
        val forms = ServingForms(base)
        assertFalse(forms.changed)
        forms.start(UnitKind.VOLUME)
        forms.now().type("150")
        forms.keep()
        assertTrue(forms.changed)
        assertFalse(forms.numbersChanged)
        val next = d.editIngredient(base, forms.food(base.name, base.note, base.icon))
        assertEquals(d.foods.size, next.foods.size)
        assertEquals(base.n, next.food("x").n)
        assertEquals(150.0, Portion("x", 1.0, "cup").of(next.food("x")).kcal, 1e-9)
        assertEquals(d.log, next.log)
        // Also a food that MiraFit names. Other numbers make a new version, as before.
        val atta = d.food("atta")
        val more = ServingForms(atta).apply { start(UnitKind.VOLUME); now().type("455"); keep() }
        assertEquals(atta.n, d.editIngredient(atta, more.food(atta.name, atta.note, atta.icon)).food("atta").n)
        forms.change(forms.kept.first())
        forms.now().type("61")
        forms.keep()
        assertTrue(forms.numbersChanged)
        assertTrue(d.editIngredient(base, forms.food(base.name, base.note, base.icon)).food("x").deleted)
    }

    @Test
    fun whatAFoodDoesNotStateStaysUnknown() {
        val partly = Food("p", "Bar", Nutrition(200.0, 10.0, missing = 6), mapOf("g" to 50.0)).withPortions()
        val forms = ServingForms(partly)
        forms.start(UnitKind.COUNT)
        forms.now().type("100")
        assertNull(forms.keep())
        assertEquals(partly.n, forms.food("Bar", "Label", null).n)
        forms.change(forms.kept.first())
        forms.now().type("210")
        assertNull(forms.keep())
        val n = forms.food("Bar", "Label", null).n
        assertEquals(210.0, n.kcal, 0.0)
        assertNull(n.knownCarbs)
    }

    @Test
    fun aNewNameForTheFirstUnitKeepsTheOnesThatFollowIt() {
        val egg = Food("e", "Egg", Nutrition(72.0, 6.0, 0.4, 5.0), mapOf("egg" to 1.0, "g" to 50.0)).withPortions()
        val forms = ServingForms(egg)
        forms.change(forms.kept.first())
        forms.now().rename("large egg")
        assertNull(forms.keep())
        val made = forms.food("Egg", "Label", null)
        assertEquals(1.0, made.units["large egg"]!!, 0.0)
        assertEquals(144.0, Portion(made.key, 100.0, "g").of(made).kcal, 1e-9)
        // A weight that followed gets numbers of its own when they are typed.
        forms.change(forms.kept[1])
        assertEquals("", forms.now().fields[0])
        assertEquals(144.0, forms.nutrition(forms.now())!!.kcal, 1e-9)
        forms.now().type("150")
        assertNull(forms.keep())
        assertEquals("g", forms.food("Egg", "Label", null).servings!!.single().unit)
    }

    @Test
    fun anIngredientOpensForEditingExactlyAsItWasSaved() {
        val d = seed().catalogUpdate()
        for (f in d.foods.filter { !it.recipe && !it.deleted } + food + base) {
            val forms = ServingForms(f)
            val again = forms.food(f.name, f.note, f.icon).copy(key = f.key)
            assertEquals(f.name, f.n, again.n)
            for ((unit, amount) in f.units) assertEquals("${f.name} $unit", amount, again.units[unit] ?: -1.0, 1e-9 * amount)
            assertEquals(f.name, f.servings, again.servings)
        }
        // New calories for 100 g count for the weights only. A cup keeps its own.
        val forms = ServingForms(food)
        forms.first.fields[0] = "80"
        assertTrue(forms.numbersChanged)
        val changed = forms.food("Yogurt", "Label", null)
        assertEquals(80.0, Portion(changed.key, 100.0, "g").of(changed).kcal, 1e-9)
        assertEquals(150.0, Portion(changed.key, 1.0, "cup").of(changed).kcal, 1e-9)
    }
}
