package dev.mirafit

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import java.time.LocalDate
import java.time.ZonedDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

class ReviewFixesTest {
    private val day = LocalDate.parse("2026-12-18")
    private val today = LocalDate.parse("2026-12-20")

    @Test
    fun oneFoodWithoutNutrientsDoesNotHideTheOthers() {
        val foods = listOf(Nutrition(200.0, 20.0, 10.0, 5.0, 3.0), Nutrition(60.0, missing = 7))
        val protein = foods.known(Nutrient.PROTEIN)
        assertEquals(20.0, protein.value!!, 0.0)
        assertEquals(Stated("20 g", "+ 1 item unknown"), protein.text())
        assertEquals("20 g + 1 item unknown", protein.text().toString())
        assertEquals("20 g protein + 1 item unknown", protein.proteinText())
        assertEquals(Stated("3 g", "+ 1 item unknown"), foods.text().amounts.getValue(Nutrient.FIBER))
        assertEquals(Stated("Unknown"), foods.drop(1).text().amounts.getValue(Nutrient.CARBS))
        assertEquals(Stated("0 g"), emptyList<Nutrition>().known(Nutrient.FAT).text())
    }

    @Test
    fun averagesUseOnlyTheDaysThatStateTheNutrient() {
        val d = seed()
            .put(day.toString(), 0, Portion("egg", 1.0, "egg"))
            .put(day.plusDays(1).toString(), 0, Portion("egg", 2.0, "egg"))
            .quick(day.plusDays(1), 1, "Biscuit", 60.0, null)
        val report = Report(d, day, day.plusDays(1), today)
        assertEquals(mapOf(day.toString() to 6.3), report.completeDays(Nutrient.PROTEIN))
        val average = averageRows(report, null, GoalDays(d, NO_HEALTH, today.atStartOfDay(java.time.ZoneId.of("UTC"))))
        assertEquals("147 kcal", average[0].amount)
        assertEquals("6.3 g", average[1].amount)
        assertEquals(12.6, report.known(day.plusDays(1).toString(), Nutrient.PROTEIN)!!.amount, 1e-9)
    }

    @Test
    fun healthSourcesHaveReadableNames() {
        fun shown(text: String) = SourceNames.inText(text)
        assertEquals("This phone", shown("com.android.healthconnect.phone.jd5bdd37e1a8d3667a05d0abebfc4a89e"))
        assertEquals("Watch", shown("com.android.healthconnect.watch.a1"))
        assertEquals("Health Connect", shown("com.google.android.apps.healthdata"))
        assertEquals("Health Connect", shown("com.healthconnect.anything"))
        assertEquals("Zepp, This phone", shown("com.huami.watch.hmwatchmanager, com.android.healthconnect.phone.x1"))
        assertEquals("Example", shown("com.example.stepcounter"))
        assertEquals("Example, VeSync · includes earlier values",
            shown("com.example.stepcounter, com.etekcity.vesyncplatform · includes earlier values"))
        for (plain in listOf("Manual", "Health Connect", "Zepp", "Health Connect · includes earlier values"))
            assertEquals(plain, shown(plain))
        val old = Reading(steps = 10.0, source = "Health Connect", stepsSource = "com.android.healthconnect.phone.x1")
        assertEquals("This phone", savedHealthSample(old, HealthMetric.STEPS, day)!!.source)
        val month = HealthMonth(
            listOf(HealthSample(5.0, day, "com.android.healthconnect.phone.x1")), day.atStartOfDay())
        val key = HealthMonthKey(HealthMetric.STEPS, java.time.YearMonth.from(day))
        assertEquals("This phone",
            decodeHealthMonths(encodeHealthMonths(mapOf(key to month), today)).getValue(key).samples.single().source)
    }

    @Test
    fun skimMilkPowderIsGoneButTheCoffeeAndOldMealsKeepIt() {
        val logged = seed().put(day.toString(), 0, Portion("skim", 6.0, "g"))
        val d = logged.copy(favorites = logged.favorites + "skim").catalogUpdate().validate()
        assertTrue(d.food("skim").deleted)
        assertFalse("skim" in d.favorites)
        assertTrue(d.suggestions(0, "skim milk powder", 0).none { it.key == "skim" })
        assertTrue(d.suggestions(null, "", 0).none { it.key == "skim" })
        assertEquals(logged.food("cup").n, d.food("cup").n)
        assertEquals(logged.log, d.log)
        val usda = fromUSDA("172195\tMilk, dry, nonfat, regular, with added vitamin A and vitamin D\t362\t36.16\t51.98\t0.77\t0")
        assertEquals(listOf(usda), listOf(usda).matched("skim milk powder"))
    }

    @Test
    fun onlyFoodsWithBonesOrPeelAskAboutThem() {
        val d = seed()
        for (key in listOf("thigh", "breast", "roast")) assertTrue(key, d.food(key).hasWaste())
        for (key in listOf("skim", "rice", "oats", "milk", "sugar", "egg", "banana", "pine", "bowl", "oil"))
            assertFalse(key, d.food(key).hasWaste())
    }

    @Test
    fun kitchenMessagesNameWhatChanged() {
        val d = seed()
        val shake = d.recipe("Shake", listOf(Portion("milk", 200.0, "ml")), 1.0, "serving", null)
        assertEquals("Recipe saved", kitchenMessage(d, d.copy(foods = d.foods + shake)))
        assertEquals("Recipe saved",
            kitchenMessage(d, d.reviseForFuture(d.food("bowl"), d.recipe("Bowl", d.food("bowl").parts, 1.0, "serving", null))))
        assertEquals("Recipe deleted", kitchenMessage(d, d.deleteRecipe("plate")))
        assertEquals("Ingredient saved",
            kitchenMessage(d, d.copy(foods = d.foods + Food(name = "Soy", n = Nutrition(1.0), units = mapOf("g" to 1.0)))))
    }

    @Test
    fun everyWeightAndEveryVolumeConverts() {
        for (kind in listOf(listOf("g", "oz"), listOf("ml", "fl oz", "tsp", "tbsp", "cup")))
            for (unit in kind) {
                assertEquals(unit, (kind - unit).toSet(), unitsLike(unit).toSet())
                val saved = Food(name = "Food", n = Nutrition(60.0), units = mapOf(unit to 2.0)).withPortions()
                assertTrue(unit, saved.units.keys.containsAll(kind))
                assertEquals(unit, listOf(UnitAmount(unit, 2.0)), saved.unitGroups())
            }
        assertEquals(1.0, equalAmount(mapOf("fl oz" to 1.0), "ml")!! / 30, 1e-9)
        assertEquals(3.0, equalAmount(mapOf("tbsp" to 1.0), "tsp")!!, 1e-9)
        // A weight says nothing about a volume, and a count converts to neither.
        assertNull(equalAmount(mapOf("g" to 100.0), "ml"))
        assertNull(equalAmount(mapOf("unit" to 1.0), "g"))
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReviewScreensTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @After
    fun reset() {
        val c = RuntimeEnvironment.getApplication()
        draftPrefs(c).edit().clear().commit()
        recoverySnapshotFile(c).delete()
        runBlocking(Dispatchers.IO) { LocalDb.open(c).snapshots().clearRows() }
    }

    private fun shown(s: String) = ui.onAllNodesWithText(s, substring = true).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(s: String) = ui.waitUntil(20000) { shown(s) }

    private fun tap(s: String) = ui.reveal(ui.onNodeWithText(s)).performClick()

    private fun SemanticsNodeInteraction.reveal() = ui.reveal(this)

    private fun load(d: Diary) {
        waitFor("Breakfast")
        val c = ui.activity.applicationContext
        runBlocking(Dispatchers.IO) { LocalDb.open(c).snapshots().save(Snapshot(json = encode(d))) }
        ui.activityRule.scenario.recreate()
        waitFor("Breakfast")
        ui.waitForIdle()
    }

    private fun saved(): Diary {
        val c = ui.activity.applicationContext
        return decode(runBlocking(Dispatchers.IO) { LocalDb.open(c).snapshots().get()!!.json })
    }

    @Test
    fun anOpenDiaryMovesToTheNewDayAtMidnight() {
        var time = ZonedDateTime.now().withHour(23).withMinute(58)
        ui.activityRule.scenario.onActivity { activity ->
            activity.setContentView(androidx.compose.ui.platform.ComposeView(activity).apply {
                setContent { MiraTheme { Tracker { time } } }
            })
        }
        waitFor("Breakfast")
        waitFor("Today")
        val before = time.toLocalDate()
        ui.onNodeWithContentDescription(before.toString()).assertIsSelected()
        time = time.plusMinutes(5)
        ui.mainClock.advanceTimeBy(1000)
        // Coming back to the app reads the clock again, like the minute timer does.
        ui.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.STARTED)
        ui.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        ui.waitUntil(20000) {
            ui.onAllNodesWithContentDescription(before.plusDays(1).toString()).fetchSemanticsNodes().isNotEmpty()
        }
        ui.waitForIdle()
        ui.onNodeWithContentDescription(before.plusDays(1).toString()).assertIsSelected()
        ui.onNodeWithText("Today").assertExists()
    }

    @Test
    fun leavingAddFoodAsksBeforeDroppingIt() {
        waitFor("Breakfast")
        ui.reveal(ui.onNodeWithContentDescription("Add to Breakfast")).performClick()
        tap("Quick add")
        // Nothing was typed, so Close does not ask.
        ui.onNodeWithText("Description").performTextInput("Biscuit")
        ui.onNodeWithContentDescription("Close").performClick()
        waitFor("Leave without saving?")
        ui.onNodeWithText("Keep editing").performClick()
        ui.onNodeWithText("Description").assertTextContains("Biscuit")
        ui.onNodeWithContentDescription("Close").performClick()
        ui.onNodeWithText("Discard").performClick()
        waitFor("Calories remaining")
        ui.reveal(ui.onNodeWithContentDescription("Add to Breakfast")).performClick()
        ui.onNodeWithContentDescription("Close").performClick()
        ui.waitForIdle()
        assertFalse(shown("Leave without saving?"))
        waitFor("Calories remaining")
    }

    @Test
    fun aNewIngredientTakesSeveralUnits() {
        waitFor("Breakfast")
        ui.onNodeWithText("Kitchen").performClick()
        ui.onNodeWithContentDescription("Add to Kitchen").performClick()
        ui.onNodeWithText("New ingredient").performClick()
        waitFor("Still needed: a name, calories, protein, carbs, fat.")
        ui.onNodeWithText("Ingredient name").performTextInput("Test yogurt")
        ui.onNodeWithText("Nutrition for 100 g").assertExists()
        ui.onNodeWithText("Also oz").assertExists()
        // The other units are worked out from the first one, so that comes before them.
        ui.onNodeWithText("Add another unit").assertIsNotEnabled()
        fun type(label: String, value: String) = ui.onNodeWithText(label).performScrollTo().performTextInput(value)
        for ((label, value) in listOf("Calories (kcal)" to "60", "Protein (g)" to "10", "Carbs (g)" to "4", "Fat (g)" to "0"))
            type(label, value)
        assertFalse(shown("Still needed"))
        waitFor("60 kcal · 10 g protein")
        // A cup comes next, on a sheet with a button of its own.
        tap("Add another unit")
        waitFor("Add a unit")
        ui.onNodeWithText("mL, fl oz, tsp, and tbsp are added with it.").assertExists()
        assertFalse(shown("= "))
        ui.onNodeWithText("Add 1 cup").assertIsNotEnabled()
        val sheet = hasAnyAncestor(hasTestTag("unit sheet"))
        ui.onNodeWithText("Calories in 1 cup").performTextInput("150")
        waitFor("Worked out from 100 g")
        for (s in listOf("25 g", "10 g", "0 g")) ui.onNode(hasText(s) and sheet).assertExists()
        ui.onNodeWithText("Type them myself").performScrollTo().performClick()
        ui.onNode(hasText("Protein (g)") and sheet).performScrollTo().performTextInput("24")
        waitFor("Worked out: 10 g carbs, 0 g fat.")
        // Closing the sheet keeps what was typed, and leaving the page asks first.
        ui.onNodeWithTag("unit sheet").performTouchInput { swipeDown(top, bottom, 200) }
        ui.waitUntil(20000) { !shown("Add a unit") }
        waitFor("What you typed for 1 cup is not added yet.")
        ui.onNodeWithContentDescription("Back").performClick()
        waitFor("Leave without saving?")
        ui.onNodeWithText("Keep editing").performClick()
        tap("Add another unit")
        ui.onNode(hasText("Protein (g)") and sheet).assertTextContains("24")
        ui.onNodeWithText("Add 1 cup").performClick()
        waitFor("150 kcal · 24 g protein")
        ui.onNodeWithText("Also mL, fl oz, tsp, tbsp").assertExists()
        assertFalse(shown("is not added yet"))
        // A row opens again with its values, and closing it changes nothing.
        tap("1 cup")
        waitFor("Change 1 cup")
        ui.onNodeWithText("Calories in 1 cup").assertTextContains("150")
        ui.onNodeWithText("Save 1 cup").assertIsEnabled()
        // It can go, and Undo brings it back.
        ui.onNodeWithText("Remove this unit").performClick()
        waitFor("1 cup removed")
        assertFalse(shown("150 kcal"))
        ui.onNodeWithText("Undo").reveal().performClick()
        waitFor("150 kcal · 24 g protein")
        tap("Save ingredient")
        waitFor("Ingredient saved")
        val food = saved().foods.last()
        assertEquals(100.0, food.units.getValue("g"), 0.0)
        assertEquals(listOf(Serving("cup", 1.0, Nutrition(150.0, 24.0, 10.0, 0.0))), food.servings)
        assertEquals(150.0 / 16, Portion(food.key, 1.0, "tbsp").of(food).kcal, 1e-9)
        assertEquals(60.0, food.n.kcal, 0.0)
    }

    @Test
    fun aSavedIngredientGetsACupAndARecipeCountsWithIt() {
        load(seed().catalogUpdate())
        ui.onNodeWithText("Kitchen").performClick()
        ui.onNodeWithText("Foods").performClick()
        tap("Whole Wheat Atta.")
        val before = saved().food("atta")
        ui.onNodeWithText("Also oz").assertExists()
        tap("Add another unit")
        waitFor("Add a unit")
        ui.onNodeWithText("Add 1 cup").assertIsNotEnabled()
        ui.onNodeWithText("Calories in 1 cup").performTextInput("455")
        // Leaving now would lose what was typed.
        ui.onNodeWithTag("unit sheet").performTouchInput { swipeDown(top, bottom, 200) }
        ui.waitUntil(20000) { !shown("Add a unit") }
        ui.onNodeWithContentDescription("Back").performClick()
        waitFor("The new unit has not been saved.")
        ui.onNodeWithText("Keep editing").performClick()
        tap("Add another unit")
        ui.onNodeWithText("Add 1 cup").performClick()
        waitFor("Also mL, fl oz, tsp, tbsp")
        ui.waitUntil(20000) { saved().food("atta").servings?.size == 1 }
        val atta = saved().food("atta")
        assertEquals(before.n, atta.n)
        assertEquals(before.units, atta.units.filterKeys { it in before.units })
        assertEquals(455.0, Portion("atta", 1.0, "cup").of(atta).kcal, 1e-9)
        // Nothing uses it yet, so it can go, and Undo brings it back.
        tap("1 cup")
        ui.onNodeWithText("Remove this unit").performClick()
        waitFor("1 cup removed")
        ui.waitUntil(20000) { saved().food("atta").servings == null }
        assertEquals(before, saved().food("atta"))
        ui.onNodeWithText("Undo").reveal().performClick()
        waitFor("Also mL, fl oz, tsp, tbsp")
        ui.onNodeWithContentDescription("Back").performClick()

        ui.onNodeWithContentDescription("Add to Kitchen").performClick()
        ui.onNodeWithText("New recipe").performClick()
        ui.onNodeWithText("Name").performTextInput("Roti")
        ui.onNodeWithText("Add ingredient").performClick()
        ui.onNode(hasSetTextAction() and hasText("Add ingredient")).performTextInput("atta")
        ui.waitUntil(20000) {
            ui.onAllNodesWithContentDescription("Change Whole Wheat Atta.").fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithContentDescription("Change Whole Wheat Atta.").performScrollTo().performClick()
        val amount = hasAnyAncestor(hasTestTag("Amount wheel")) and isSelected()
        ui.onNode(amount and hasText("100")).assertExists()
        ui.onNodeWithTag("Unit wheel").performScrollToNode(hasText("cup"))
        ui.onNodeWithText("cup").performClick()
        ui.waitUntil(20000) { ui.onAllNodes(amount and hasText("1")).fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("Amount wheel").performScrollToNode(hasText("⅓"))
        ui.onNodeWithText("⅓").performClick()
        ui.waitUntil(20000) { shown("152 kcal") }
        ui.onNode(amount and hasClickAction()).performClick()
        ui.onNodeWithContentDescription("Amount (cup)").performTextReplacement("0.22")
        ui.onNodeWithText("Done").performClick()
        waitFor("100 kcal")
        tap("Add ingredient")
        ui.onNodeWithText("Done").performClick()
        ui.onNodeWithText("Save recipe").performClick()
        waitFor("Recipe saved")
        val roti = saved().foods.last()
        assertEquals(listOf(Portion("atta", 0.22, "cup")), roti.parts)
        assertEquals(100.1, roti.n.kcal, 1e-9)
        // Now the recipe needs the cup.
        ui.onNodeWithText("Foods").performClick()
        tap("Whole Wheat Atta.")
        tap("1 cup")
        waitFor("A meal or a recipe uses this unit")
        assertFalse(shown("Remove this unit"))
        // Other numbers for it count from now on, also in the recipe.
        ui.onNodeWithText("Calories in 1 cup").performTextReplacement("500")
        ui.onNodeWithText("Save 1 cup").performClick()
        ui.waitUntil(20000) { saved().foods.last { it.name == "Roti" }.n.kcal in 109.9..110.1 }
        waitFor("500 kcal")
    }

    @Test
    fun anUnsavedRecipeStaysInSight() {
        waitFor("Breakfast")
        ui.onNodeWithText("Kitchen").performClick()
        ui.onNodeWithContentDescription("Add to Kitchen").performClick()
        ui.onNodeWithText("New recipe").performClick()
        waitFor("Still needed: an ingredient, a name.")
        assertFalse(shown("Draft, not saved yet"))
        ui.onNodeWithContentDescription("Back").performClick()
        waitFor("Search your kitchen")
        assertFalse(shown("Not saved yet"))
        ui.onNodeWithContentDescription("Add to Kitchen").performClick()
        ui.onNodeWithText("New recipe").performClick()
        ui.onNodeWithText("Name").performTextInput("Lemon rice")
        waitFor("Draft, not saved yet")
        ui.onNodeWithContentDescription("Back").performClick()
        waitFor("Not saved yet")
        ui.onNodeWithText("Continue").performClick()
        ui.onNodeWithText("Name").assertTextContains("Lemon rice")
    }

    @Test
    fun goingBackToTheRecoveryCopyKeepsTheCurrentDiary() {
        val old = seed().put(LocalDate.now().toString(), 0, Portion("egg", 1.0, "egg"))
        val current = seed().put(LocalDate.now().toString(), 0, Portion("rice", 300.0, "g"))
        keepRecoverySnapshot(recoverySnapshotFile(RuntimeEnvironment.getApplication()), encode(old))
        load(current)
        ui.onNodeWithText("Settings").performClick()
        tap("Backup")
        tap("Undo the last restore")
        waitFor("Replace diary?")
        ui.onNodeWithText("Replace diary").performClick()
        waitFor("Backup restored")
        assertEquals("egg", saved().log.single().portion.food)
        val copy = recoverySnapshotFile(RuntimeEnvironment.getApplication())
            .openRead().bufferedReader().use { it.readText() }
        assertEquals("rice", decode(copy).log.single().portion.food)
    }

    @Test
    fun quickAddKeepsTheKnownNutrientsInSight() {
        val today = LocalDate.now()
        load(seed().put(today.toString(), 0, Portion("egg", 2.0, "egg")).quick(today, 0, "Biscuit", 60.0, null))
        waitFor("12.6 g · 127.4 g left")
        assertEquals(4, ui.onAllNodesWithText("+ 1 item unknown").fetchSemanticsNodes().size)
        ui.onNodeWithText("216 kcal · 12.6 g protein + 1 item unknown").assertExists()
        // The card at the top keeps two nutrients side by side. Only lists have one per line.
        val (protein, carbs, fat, fiber) = listOf("Protein", "Carbs", "Fat", "Fiber").map {
            ui.onNodeWithText(it).fetchSemanticsNode().boundsInRoot
        }
        assertEquals(protein.top, carbs.top)
        assertEquals(fat.top, fiber.top)
        assertTrue(protein.right < carbs.left && protein.bottom < fat.top)
    }

    @Test
    fun aLoggedFoodOpensWithAllItsNutrients() {
        load(seed().put(LocalDate.now().toString(), 0, Portion("egg", 2.0, "egg")))
        val nutrients = hasTestTag("Nutrients")
        fun open() = ui.reveal(ui.onNodeWithText("Egg.")).performClick()
        open()
        waitFor("156 kcal · 12.6 g protein")
        // One below the other, with the amounts ending at the same edge.
        val rows = listOf("Protein", "Carbs", "of which fiber", "Fat").map {
            ui.onNode(hasText(it) and hasAnyAncestor(nutrients), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        }
        assertEquals(rows.map { it.top }.distinct().sorted(), rows.map { it.top })
        tap("Hide nutrients")
        ui.onNode(nutrients).assertDoesNotExist()
        ui.onNodeWithText("156 kcal · 12.6 g protein").assertExists()
        // They are open again on the next visit.
        ui.onNodeWithContentDescription("Back").performClick()
        waitFor("Breakfast")
        open()
        waitFor("Hide nutrients")
        ui.onNode(nutrients).assertExists()
    }

    @Test
    fun repeatingYesterdaysMealCanBeUndone() {
        val today = LocalDate.now()
        load(seed().put(today.minusDays(1).toString(), 0, Portion("egg", 2.0, "egg")))
        ui.reveal(ui.onNodeWithContentDescription("Add to Breakfast")).performClick()
        tap("Repeat yesterday’s meal · 1 item")
        waitFor("Yesterday’s meals added")
        ui.onNodeWithText("Undo").performClick()
        ui.waitUntil(20000) { saved().log.size == 1 }
    }
}
