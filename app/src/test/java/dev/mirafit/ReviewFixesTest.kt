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
        val usda = fromUSDA("172195\tMilk, dry, nonfat, regular, with added vitamin A and vitamin D\t362\t36.16\t51.98\t0.77\t0\t")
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
        ingredientDrafts(c).edit().clear().commit()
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

    private fun type(label: String, value: String) =
        ui.onNode(hasSetTextAction() and hasText(label)).performScrollTo().performTextReplacement(value)

    private fun line(title: String) = ui.onNode(hasText(title) and hasClickAction()).reveal()

    @Test
    fun aNewIngredientTakesSeveralUnits() {
        waitFor("Breakfast")
        ui.onNodeWithText("Kitchen").performClick()
        ui.onNodeWithContentDescription("Add to Kitchen").performClick()
        ui.onNodeWithText("New ingredient").performClick()
        waitFor("Units and nutrition")
        // Nothing is open, and there is nothing to save yet.
        ui.onNodeWithTag("unit editor").assertDoesNotExist()
        ui.onAllNodesWithText("Add").assertCountEquals(5)
        ui.onNodeWithText("Save").assertDoesNotExist()
        ui.onNodeWithText("Save ingredient").assertIsNotEnabled()
        type("Ingredient name", "Test yogurt")
        ui.onNodeWithText("Save ingredient").assertIsEnabled().performClick()
        waitFor("Add at least one unit with its nutrition.")
        assertFalse(shown("Ingredient saved"))
        // Each unit has a Save of its own. It waits for a change and then says what is missing.
        line("Weight").performClick()
        waitFor("100 g")
        ui.onNode(hasSetTextAction() and hasText("Calories (kcal)")).assertIsFocused()
        ui.onNodeWithText("Save").assertIsNotEnabled()
        ui.onNodeWithText("Save ingredient").assertDoesNotExist()
        type("Calories (kcal)", "60")
        ui.onNodeWithText("Save").assertIsEnabled().performClick()
        waitFor("Fill in protein for 100 g. Type 0 if there is none.")
        ui.onNode(hasSetTextAction() and hasText("Protein (g)")).assertIsFocused().performTextInput("10")
        assertFalse(shown("Fill in protein"))
        for ((label, value) in listOf("Carbs (g)" to "4", "Fat (g)" to "0")) type(label, value)
        ui.onNodeWithText("Save").performClick()
        waitFor("60 kcal · 10 g protein")
        ui.onNodeWithText("Also in oz").assertExists()
        ui.onNodeWithText("Saved").assertExists()
        ui.onNodeWithText("Includes 100 g").assertExists()
        ui.onNodeWithText("Save ingredient").assertIsEnabled()
        // A cup comes next, in its place in the list. Its calories are enough.
        line("Volume").performClick()
        ui.onNodeWithText("1 cup").assertExists()
        assertFalse(shown("= "))
        ui.onNodeWithText("Save").assertIsNotEnabled()
        type("Calories (kcal)", "150")
        for (s in listOf("25 g, worked out", "10 g, worked out", "0 g, worked out"))
            ui.onAllNodes(hasStateDescription(s)).fetchSemanticsNodes().isNotEmpty().let { assertTrue(s, it) }
        type("Protein (g)", "24")
        // Another unit can be opened meanwhile. What was typed waits, also when the page is left.
        line("Count").performClick()
        waitFor("Not saved yet")
        ui.onNodeWithText("1 piece").assertExists()
        ui.onNodeWithContentDescription("Back").performClick()
        waitFor("Kept in Kitchen, not saved yet")
        ui.onNodeWithText("Foods").performClick()
        ui.onNodeWithText("Continue").performClick()
        waitFor("Draft, not saved yet")
        ui.onNodeWithText("1 piece").assertExists()
        ui.onNodeWithText("Cancel").reveal().performClick()
        // The ingredient isn't saved without it either.
        ui.onNodeWithText("Save ingredient").performClick()
        waitFor("Save or cancel 1 cup first.")
        ui.onNode(hasSetTextAction() and hasText("Protein (g)")).assertTextContains("24")
        ui.onNodeWithText("Save").performClick()
        waitFor("150 kcal · 24 g protein")
        ui.onNodeWithText("Also in mL, fl oz, tsp and tbsp").assertExists()
        ui.onNodeWithText("Includes 100 g and 1 cup").assertExists()
        assertFalse(shown("Not saved yet"))
        // A saved unit opens again with its values, and Cancel changes nothing.
        line("1 cup").performClick()
        ui.onNode(hasSetTextAction() and hasText("Calories (kcal)")).assertTextContains("150")
        ui.onNodeWithText("Save").assertIsNotEnabled()
        type("Calories (kcal)", "999")
        ui.onNodeWithText("Cancel").reveal().performClick()
        waitFor("150 kcal · 24 g protein")
        // It can go, and Undo brings it back.
        line("1 cup").performClick()
        ui.onNodeWithText("Remove").reveal().performClick()
        waitFor("1 cup removed")
        assertFalse(shown("150 kcal"))
        ui.onNodeWithText("Undo").performClick()
        waitFor("150 kcal · 24 g protein")
        ui.onNodeWithText("Save ingredient").performClick()
        waitFor("Ingredient saved")
        val food = saved().foods.last()
        assertEquals(100.0, food.units.getValue("g"), 0.0)
        assertEquals(listOf(Serving("cup", 1.0, Nutrition(150.0, 24.0, 10.0, 0.0))), food.servings)
        assertEquals(150.0 / 16, Portion(food.key, 1.0, "tbsp").of(food).kcal, 1e-9)
        assertEquals(60.0, food.n.kcal, 0.0)
    }

    @Test
    fun theAmountIsChosenWithTapsAndNeverByScrolling() {
        waitFor("Breakfast")
        ui.onNodeWithText("Kitchen").performClick()
        ui.onNodeWithContentDescription("Add to Kitchen").performClick()
        ui.onNodeWithText("New ingredient").performClick()
        waitFor("Units and nutrition")
        ui.onAllNodesWithTag("Unit wheel").assertCountEquals(0)
        line("Volume").performClick()
        line("1 cup").performClick()
        val panel = hasAnyAncestor(hasTestTag("amount panel"))
        ui.onNode(hasText("½") and panel).reveal().performClick()
        waitFor("½ cup")
        ui.onNode(hasText("tbsp") and panel).reveal().performClick()
        waitFor("½ tbsp")
        ui.onNode(hasText("1") and hasClickAction() and !hasSetTextAction() and panel).performClick()
        ui.onNode(hasText("mL") and panel and hasClickAction() and !hasSetTextAction()).performClick()
        waitFor("100 mL")
        type("Amount", "240")
        waitFor("240 mL")
        type("Calories (kcal)", "120")
        ui.onNodeWithTag("unit editor").performTouchInput { swipeUp(centerY, top, 200) }
        ui.waitForIdle()
        ui.onNodeWithText("240 mL").assertExists()
        ui.onNode(hasSetTextAction() and hasText("Calories (kcal)")).assertTextContains("120")
        // One of one's own needs a name. A name that MiraFit knows is that unit.
        ui.onNodeWithText("Cancel").reveal().performClick()
        ui.onNodeWithTag("unit editor").assertDoesNotExist()
        line("Your own").performClick()
        // Until it has one, it isn't called a piece, which is another unit.
        waitFor("1 unit")
        type("Calories (kcal)", "80")
        ui.onNodeWithText("Save").performClick()
        waitFor("Your unit needs a name.")
        ui.onNode(hasSetTextAction() and hasText("Name of your unit, e.g. slice")).assertIsFocused().performTextInput("slice")
        waitFor("1 slice")
        assertFalse(shown("needs a name"))
        // What a unit still needs is no longer said once it is closed.
        ui.onNodeWithText("Save").performClick()
        waitFor("Fill in protein for 1 slice.")
        ui.onNodeWithText("Cancel").reveal().performClick()
        waitFor("Add at least one unit with its nutrition.")
        assertFalse(shown("Fill in protein"))
    }

    @Test
    fun aSavedIngredientGetsACupAndARecipeCountsWithIt() {
        load(seed().catalogUpdate())
        ui.onNodeWithText("Kitchen").performClick()
        ui.onNodeWithText("Foods").performClick()
        tap("Ginger Garlic Paste.")
        val before = saved().food("gg")
        ui.onNodeWithText("Also in oz").assertExists()
        tap("Add or change units")
        waitFor("Edit ingredient")
        ui.onNodeWithText("Save ingredient").assertIsNotEnabled()
        line("Volume").performClick()
        type("Calories (kcal)", "455")
        // Leaving keeps what was typed.
        ui.onNodeWithContentDescription("Back").performClick()
        waitFor("Kept in Kitchen, not saved yet")
        tap("Edit")
        waitFor("Draft, not saved yet")
        ui.onNodeWithText("Save").performClick()
        waitFor("Includes 100 g and 1 cup")
        ui.onNodeWithText("Save ingredient").performClick()
        waitFor("Search your kitchen")
        // The unit is added to the ingredient itself, so meals that were logged before can use it too.
        val paste = saved().food("gg")
        assertFalse(paste.deleted)
        assertEquals(before.n, paste.n)
        assertEquals(before.units, paste.units.filterKeys { it in before.units })
        assertEquals(455.0, Portion("gg", 1.0, "cup").of(paste).kcal, 1e-9)

        ui.onNodeWithContentDescription("Add to Kitchen").performClick()
        ui.onNodeWithText("New recipe").performClick()
        ui.onNodeWithText("Recipe name").performTextInput("Roti")
        ui.onNodeWithText("Add ingredient").performClick()
        ui.onNode(hasSetTextAction() and hasText("Add ingredient")).performTextInput("garlic paste")
        ui.waitUntil(20000) {
            ui.onAllNodesWithContentDescription("Change Ginger Garlic Paste.").fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithContentDescription("Change Ginger Garlic Paste.").performScrollTo().performClick()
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
        assertEquals(listOf(Portion("gg", 0.22, "cup")), roti.parts)
        assertEquals(100.1, roti.n.kcal, 1e-9)
        ui.waitUntil(20000) { !shown("Recipe saved") }
        ui.onNodeWithText("Foods").performClick()
        tap("Ginger Garlic Paste.")
        // Its page shows what a cup holds, below the 100 g.
        line("1 cup").performClick()
        ui.waitUntil(20000) { ui.onAllNodesWithText("455 kcal").fetchSemanticsNodes().isNotEmpty() }
        // Other numbers for the cup count from now on, also in the recipe.
        tap("Add or change units")
        waitFor("Edit ingredient")
        line("1 cup").performClick()
        type("Calories (kcal)", "500")
        ui.onNodeWithText("Save").performClick()
        ui.onNodeWithText("Save ingredient").performClick()
        ui.waitForSave { saved().foods.last { it.name == "Roti" }.n.kcal in 109.9..110.1 }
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
        ui.onNodeWithText("Recipe name").performTextInput("Lemon rice")
        waitFor("Draft, not saved yet")
        ui.onNodeWithContentDescription("Back").performClick()
        waitFor("Not saved yet")
        ui.onNodeWithText("Continue").performClick()
        ui.onNodeWithText("Recipe name").assertTextContains("Lemon rice")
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
        ui.waitForSave { saved().log.size == 1 }
    }
}
