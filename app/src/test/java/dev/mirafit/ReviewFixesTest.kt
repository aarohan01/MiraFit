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
        assertEquals("20 g + 1 item unknown", protein.text())
        assertEquals("20 g protein + 1 item unknown", protein.proteinText())
        assertEquals("3 g + 1 item unknown", foods.text().amounts.getValue(Nutrient.FIBER))
        assertEquals("Unknown", foods.drop(1).text().amounts.getValue(Nutrient.CARBS))
        assertEquals("0 g", emptyList<Nutrition>().known(Nutrient.FAT).text())
    }

    @Test
    fun averagesUseOnlyTheDaysThatStateTheNutrient() {
        val d = seed()
            .put(day.toString(), 0, Portion("egg", 1.0, "egg"))
            .put(day.plusDays(1).toString(), 0, Portion("egg", 2.0, "egg"))
            .quick(day.plusDays(1), 1, "Biscuit", 60.0, null)
        val report = Report(d, day, day.plusDays(1), today)
        assertEquals(mapOf(day.toString() to 6.3), report.completeDays(Nutrient.PROTEIN))
        val average = report.averageText()!!
        assertEquals((78.0 * 3 + 60) / 2, average.kcal, 1e-9)
        assertEquals("6.3 g (1 of 2 days)", average.amounts[Nutrient.PROTEIN])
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
    fun anAddedWeightBringsAllWeightsAndAnAddedVolumeAllVolumes() {
        val serving = ServingUnits()
        assertEquals(UnitAmount("g", 100.0), serving.reference)
        serving.add()
        assertFalse("g" in serving.free || "oz" in serving.free)
        assertTrue("cup" in serving.free && "ml" in serving.free)
        val oz = serving.converted(serving.added.single()).single()
        assertEquals("oz", oz.unit)
        assertEquals(100 / 28.35, oz.amount, 1e-9)
        serving.choose("cup")
        assertEquals(1.0, serving.amount, 0.0)
        serving.add()
        assertEquals(listOf("unit"), serving.free)
        assertEquals(
            mapOf("ml" to 240.0, "fl oz" to 8.0, "tsp" to 48.0, "tbsp" to 16.0),
            serving.converted(serving.added.last()).associate { it.unit to it.amount },
        )
        val food = Food(name = "Yogurt", n = Nutrition(60.0), units = serving.units()).withPortions()
        assertEquals("g", food.units.keys.first())
        assertEquals(240.0, food.units.getValue("ml"), 1e-9)
        assertEquals(8.0, food.units.getValue("fl oz"), 1e-9)
        assertEquals(setOf(UnitAmount("g", 100.0), UnitAmount("cup", 1.0)), food.servingUnits().toSet())
        assertEquals(2, food.servingUnits().size)
        // Without the first amount, the nutrition is for the next one.
        serving.remove(UnitAmount("g", 100.0))
        assertEquals(UnitAmount("cup", 1.0), serving.reference)
        serving.clear()
        assertNull(serving.reference)
    }

    @Test
    fun everyWeightAndEveryVolumeConverts() {
        for (kind in listOf(listOf("g", "oz"), listOf("ml", "fl oz", "tsp", "tbsp", "cup")))
            for (unit in kind) {
                val serving = ServingUnits(listOf(UnitAmount(unit, 2.0)))
                assertEquals(unit, (kind - unit).toSet(), serving.converted(serving.added.single()).map { it.unit }.toSet())
                val saved = Food(name = "Food", n = Nutrition(60.0), units = serving.units()).withPortions()
                assertTrue(unit, saved.units.keys.containsAll(kind))
                assertEquals(unit, listOf(UnitAmount(unit, 2.0)), saved.servingUnits())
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
        tap("Add 100 g")
        ui.onNodeWithText("100 g").assertExists()
        ui.onNodeWithText("= 3.53 oz").assertExists()
        // The entry row now sits below the list with another unit.
        assertTrue(
            ui.onNodeWithTag("unit entry").fetchSemanticsNode().positionInRoot.y >
                ui.onNodeWithText("100 g").fetchSemanticsNode().positionInRoot.y)
        ui.reveal(ui.onNodeWithTag("Unit wheel"))
        ui.onNodeWithTag("Unit wheel").performScrollToNode(hasText("cup"))
        ui.onNodeWithText("cup").performClick()
        ui.waitUntil(20000) { shown("Add 1 cup") }
        tap("Add 1 cup")
        ui.onNodeWithText("= 1 cup").assertExists()
        ui.onNodeWithText("= 240 mL · 8 fl oz · 48 tsp · 16 tbsp").assertExists()
        for ((label, value) in listOf("Calories (kcal)" to "60", "Protein (g)" to "10", "Carbs (g)" to "4", "Fat (g)" to "0"))
            ui.onNodeWithText(label).performScrollTo().performTextInput(value)
        ui.onNodeWithContentDescription("Back").performClick()
        waitFor("Leave without saving?")
        ui.onNodeWithText("Keep editing").performClick()
        assertFalse(shown("Still needed"))
        tap("Save ingredient")
        waitFor("Add a photo?")
        ui.onNodeWithText("Save without a photo").performClick()
        waitFor("Ingredient saved")
        val food = saved().foods.last()
        assertEquals(100.0, food.units.getValue("g"), 0.0)
        assertEquals(1.0, food.units.getValue("cup"), 0.0)
        assertEquals(16.0, food.units.getValue("tbsp"), 1e-9)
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
        tap("Go back to this copy")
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
