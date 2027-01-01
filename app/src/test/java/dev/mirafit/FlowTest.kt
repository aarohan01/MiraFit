package dev.mirafit

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.room.Room
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h850dp-xhdpi")
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
class FlowTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test
    fun newControls() {
        waitFor("Breakfast")
        ui.onNodeWithContentDescription("Open Health Connect").reveal().performClick()
        text("Unavailable on this device").assertIsDisplayed()
        ui.onNodeWithContentDescription("Back").performClick()
        settings("Mira requests")
        text("Open a request file").assertIsDisplayed()
        goBack()
        settings("Backup")
        text("Turn on automatic backups").assertIsDisplayed().assertIsEnabled()
        text("Save a backup file").assertIsDisplayed()
        goBack()
        settings("Health Connect")
        text("Load readings from a file").performScrollTo().assertIsEnabled()
        text("Save readings to a file").performScrollTo().assertIsNotEnabled()
    }

    @After
    fun clearSimulatedDiary() {
        val c = ui.activity.applicationContext
        draftPrefs(c).edit().clear().commit()
        ingredientDrafts(c).edit().clear().commit()
        kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
            LocalDb.open(c).snapshots().clearRows()
        }
    }

    fun text(s: String) = ui.onNodeWithText(s)

    fun waitFor(s: String) {
        ui.waitUntil(20000) { ui.onAllNodesWithText(s).fetchSemanticsNodes().isNotEmpty() }
    }

    fun tap(s: String) = text(s).reveal().performClick()

    /** Opens a page of Settings from any tab. */
    fun settings(page: String) {
        // On the Settings tab, its title says the same.
        ui.onNode(hasText("Settings") and hasClickAction()).performClick()
        tap(page)
    }

    fun goBack() = ui.onNodeWithContentDescription("Back").performClick()

    fun SemanticsNodeInteraction.reveal(): SemanticsNodeInteraction = ui.reveal(this)

    /** Picks a meal in Move to or Copy to, which open over the Diary. */
    fun intoMeal(name: String) =
        ui.onNode(hasText(name) and hasAnyAncestor(hasTestTag("entry destination"))).reveal().performClick()

    private fun lastFelt(feel: Feel) = ui.runOnIdle { ui.activity.lastFelt(feel) }

    fun plus(name: String) =
        ui.onAllNodesWithContentDescription("Add " + name)
            .onFirst()
            .performScrollTo()
            .performClick()

    fun searchRecipe(q: String) {
        text("Add ingredient").performClick()
        ui.onNode(hasSetTextAction() and hasText("Add ingredient")).performTextInput(q)
    }

    @Test
    fun deleteAndUndo() {
        waitFor("Breakfast")
        text("Kitchen").performClick()
        text("Recipes").performClick()
        val action = ui.onNodeWithContentDescription("Actions for Chicken gravy • example")
        action.performScrollTo().performClick()
        text("Delete").performClick()
        ui.confirmDelete("Chicken gravy")
        waitFor("Undo")
        text("Chicken gravy").assertDoesNotExist()
        text("Gravy & rice").assertExists()
        text("Undo").performClick()
        waitFor("Chicken gravy")
    }

    @Test
    fun deleteOnTheRecipePageAndUndo() {
        waitFor("Breakfast")
        text("Kitchen").performClick()
        tap("Chicken gravy")
        tap("Delete recipe")
        ui.confirmDelete("Chicken gravy")
        // The page closes, and Kitchen offers Undo.
        waitFor("Undo")
        text("Recipe deleted").assertExists()
        text("Chicken gravy").assertDoesNotExist()
        text("Undo").performClick()
        waitFor("Chicken gravy")
    }

    @Test
    fun nutrientNames() {
        waitFor("Breakfast")
        ui.onNodeWithContentDescription("Add to Breakfast").reveal().performClick()
        plus("Protein oats")
        ui.waitForIdle()
        for (n in listOf("Protein", "Carbs", "of which fiber", "Fat")) {
            ui.onNode(hasText(n) and hasAnyAncestor(hasTestTag("Selected nutrition")))
                .performScrollTo()
                .assertIsDisplayed()
        }
    }

    @Test
    fun usdaAndLongDiary() {
        waitFor("Breakfast")
        text("Kitchen").performClick()
        text("USDA search").performClick()
        text("Search USDA foods").performTextInput("173627")
        waitFor("Save to kitchen")
        tap("Save to kitchen")
        waitFor("In kitchen")
        text("Undo").performClick()
        waitFor("Save to kitchen")
        val c = ui.activity.applicationContext
        val foods =
            c.assets.open("usda.tsv").bufferedReader().use { it.readLines() }.map(::fromUSDA)
        Assert.assertEquals(7793, foods.distinctBy { it.key }.size)
        Assert.assertEquals(121.0, foods.single { it.key == "fdc_173627" }.n.kcal, 1e-6)
        val db =
            Room.inMemoryDatabaseBuilder(c, LocalDb::class.java).allowMainThreadQueries().build()
        val large = "a".repeat(99999) + "🍚" + "z".repeat(2300000)
        db.snapshots().save(Snapshot(json = large))
        Assert.assertEquals(large, db.snapshots().get()!!.json)
        db.close()
    }

    @Test
    fun navigationAndLog() {
        waitFor("Breakfast")
        ui.onNodeWithContentDescription("Add to Breakfast").reveal().performClick()
        plus("Protein oats")
        ui.waitForIdle()
        Assert.assertTrue(lastFelt(Feel.ON))
        text("Log portion").performClick()
        waitFor("Reports")
        Assert.assertTrue(lastFelt(Feel.DONE))
        text("Protein oats").assertExists()
        text("Undo").assertDoesNotExist()
        text("Reports").performClick()
        text("Undo").assertDoesNotExist()
        tap("Nutrition")
        text("By meal").assertExists()
        tap("Year")
        text(reportLabel(ReportPeriod.YEAR)).assertExists()
        ui.onNodeWithContentDescription("Later").assertIsNotEnabled()
        ui.onNodeWithContentDescription("Earlier").performClick()
        text(reportLabel(ReportPeriod.YEAR, pages = -1)).assertExists()
        // An arrow is a tap, and only a swipe to another period is felt.
        Assert.assertFalse(lastFelt(Feel.TURN))
        ui.onNodeWithContentDescription("Later").assertIsEnabled().performClick()
        text(reportLabel(ReportPeriod.YEAR)).assertExists()
        tap("Month")
        tap("Day")
        text("Diary").performClick()
        ui.onNodeWithContentDescription("Open Health Connect").reveal().performClick()
        text("Health Connect").assertExists()
        text("Unavailable on this device").assertExists()
        text("Manual entries").assertExists()
        ui.onNodeWithContentDescription("Back").performClick()
        text("Settings").performClick()
        text("Your data").performScrollTo().assertIsDisplayed()
        text("Diary").performClick()
        text("Undo").assertDoesNotExist()
        text("Protein oats").assertExists()
    }

    @Test
    fun recipeEditor() {
        waitFor("Breakfast")
        text("Kitchen").performClick()
        ui.onNodeWithContentDescription("Add to Kitchen").performClick()
        text("New recipe").performClick()
        text("Recipe name").performTextInput("Rice combo")
        searchRecipe("white rice cooked")
        plus("White Rice. • Cooked.")
        text("Done").performClick()
        tap("Save recipe")
        waitFor("Undo")
        waitFor("Rice combo")
        text("Rice combo").assertExists()
    }

    @Test
    fun pinnedRecipeAndDraft() {
        waitFor("Breakfast")
        text("Kitchen").performClick()
        ui.onNodeWithContentDescription("Add to Kitchen").performClick()
        text("New recipe").performClick()
        text("Recipe name").performTextInput("Test draft")
        text("Egg.").assertDoesNotExist()
        val trigger = text("Add ingredient").assertIsDisplayed()
        val idle = trigger.getUnclippedBoundsInRoot().top
        Assert.assertTrue(idle > text("Total weight").getUnclippedBoundsInRoot().bottom)
        Assert.assertTrue(idle < text("Save recipe").getUnclippedBoundsInRoot().top)
        captureSearch("Recipe-add-ingredient-docked")
        trigger.performClick()
        val query = ui.onNode(hasSetTextAction() and hasText("Add ingredient"))
        query.assertIsFocused().performTextInput("e")
        text("Save recipe").assertDoesNotExist()
        val top = query.getUnclippedBoundsInRoot().top
        Assert.assertTrue(top < idle)
        ui.onNodeWithContentDescription("Add Egg. • Boiled.").assertIsDisplayed()
        query.performTextInput("g")
        ui.onNodeWithContentDescription("Add Egg. • Boiled.").assertIsDisplayed()
        plus("Egg. • Boiled.")
        ui.onNodeWithText("1 ingredient · ", substring = true).assertIsDisplayed()
        text("Done").performClick()
        text("Egg.").assertExists()
        ui.onNodeWithTag("recipe add ingredient bar").assertIsDisplayed()
        ui.onNodeWithContentDescription("Back").performClick()
        // A new recipe starts empty, and the one that was left waits in Kitchen.
        ui.onNodeWithContentDescription("Add to Kitchen").performClick()
        text("New recipe").performClick()
        text("Test draft").assertDoesNotExist()
        ui.onNodeWithContentDescription("Back").performClick()
        waitFor("Not saved yet · 1 ingredient")
        text("Continue").performClick()
        text("Test draft").assertExists()
        text("Egg.").assertExists()
        tap("Save recipe")
        waitFor("Test draft")
    }

    private fun captureSearch(name: String) {
        ui.waitForIdle()
        val b =
            ui.runOnIdle {
                val v = ui.activity.window.decorView
                val image =
                    android.graphics.Bitmap.createBitmap(
                        v.width,
                        v.height,
                        android.graphics.Bitmap.Config.ARGB_8888,
                    )
                v.draw(android.graphics.Canvas(image))
                image
            }
        val file = java.io.File("build/previews/" + name + ".png")
        file.parentFile!!.mkdirs()
        file.outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun consistentSearchInAllThreeScreens() {
        waitFor("Breakfast")
        ui.onNodeWithContentDescription("Add to Breakfast").reveal().performClick()
        ui.onNode(hasSetTextAction() and hasText("Search foods and recipes"))
            .performTextInput("egg")
        waitFor("USDA foods")
        text("Your kitchen").assertExists()
        val other = ui.onNodeWithText("Other USDA matches (", substring = true)
        other.assertExists()
        text("Eggplant.").assertDoesNotExist()
        ui.onNodeWithContentDescription("Add Egg. • Boiled.").assertExists()
        // Expand and confirm that related whole-word matches are accessible.
        other.performScrollTo().performClick()
        text("Other USDA matches").assertExists()
        text("Eggplant.").assertDoesNotExist()
        ui.onNodeWithContentDescription("Close").performClick()
        text("Kitchen").performClick()
        text("Search your kitchen").performTextInput("egg")
        waitFor("USDA foods")
        text("Your kitchen").assertExists()
        text("Eggplant.").assertDoesNotExist()
        captureSearch("Kitchen-egg-search")
        text("Search your kitchen").performTextReplacement("eggp")
        waitFor("Eggplant.")
        text("Search your kitchen").performTextReplacement("")
        ui.onNodeWithContentDescription("Add to Kitchen").performClick()
        text("New recipe").performClick()
        text("Recipe name").performTextInput("Search test")
        searchRecipe("egg")
        waitFor("USDA foods")
        text("Your kitchen").assertExists()
        text("Eggplant.").assertDoesNotExist()
        captureSearch("Recipe-egg-search")
        plus("Egg. • Boiled.")
        text("Done").performClick()
        text("1 ingredient").assertExists()
        tap("Save recipe")
        waitFor("Search test")
    }

    @Test
    fun miraReview() {
        waitFor("Breakfast")
        settings("Mira requests")
        val r =
            """{"id":"test-log-123","op":"log","date":"2026-12-18","category":"Breakfast","parts":[{"food":"cup","amount":2,"unit":"cup","edible":100}]}"""
        tap("Paste a request")
        text("Request").performScrollTo().performTextInput(r)
        tap("Add to my diary")
        waitFor("Undo")
        text("Request").assertDoesNotExist()
        tap("Paste a request")
        text("Request").performScrollTo().performTextInput(r)
        text("Already applied").assertExists()
        text("Undo").performClick()
        ui.waitUntil(10000) {
            ui.onAllNodesWithText("Already applied").fetchSemanticsNodes().isEmpty()
        }
    }

    @Test
    fun manualHealth() {
        waitFor("Breakfast")
        ui.onNodeWithContentDescription("Open Health Connect").reveal().performClick()
        captureSearch("Health-connection")
        ui.onNode(hasSetTextAction() and hasText("Steps"))
            .performScrollTo()
            .performTextInput("7400")
        tap("Save readings")
        waitFor("Undo")
        text("Undo").performClick()
        ui.waitUntil(10000) {
            ui.onAllNodes(hasSetTextAction() and hasText("7400")).fetchSemanticsNodes().isEmpty()
        }
        ui.onNode(hasSetTextAction() and hasText("Steps"))
            .performScrollTo()
            .performTextInput("7400")
        tap("Save readings")
        waitFor("Undo")
        ui.onNodeWithContentDescription("Back").performClick()
        text("Reports").performClick()
        ui.onNodeWithText("7,400").performScrollTo().assertIsDisplayed()
        text("Undo").assertDoesNotExist()
    }

    @Test
    fun diaryHealthLayoutsAndReportsWeight() {
        waitFor("Breakfast")
        ui.onNodeWithTag("Diary health grid", useUnmergedTree = true).assertExists()
        settings("Diary and Reports")
        val off = hasText("Off") and hasAnyAncestor(hasTestTag("Diary health layout settings"))
        ui.onNode(off).performScrollTo().performClick()
        ui.waitUntil(10000) {
            ui.onAllNodes(off and isSelected()).fetchSemanticsNodes().isNotEmpty()
        }
        goBack()
        text("Diary").performClick()
        ui.onNodeWithTag("Diary health grid", useUnmergedTree = true).assertDoesNotExist()
        ui.onNodeWithTag("Diary health compact", useUnmergedTree = true).assertDoesNotExist()
        settings("Diary and Reports")
        tap("Row")
        ui.waitUntil(10000) {
            ui.onAllNodes(hasText("Row") and isSelected())
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        goBack()
        text("Diary").performClick()
        text("Undo").assertDoesNotExist()
        val compact = ui.onNodeWithTag("Diary health compact", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val compactBar =
            ui.onNodeWithContentDescription("Burn breakdown unavailable", useUnmergedTree = true)
                .fetchSemanticsNode().boundsInRoot
        Assert.assertTrue(compactBar.left - compact.left < compact.width * 0.05f)
        captureSearch("Diary-health-compact")
        tap("Activity")
        text("Health").assertIsSelected()
        text("Week").assertIsSelected()
        text("Calories burned").assertExists()
        tap("Log weight")
        ui.onNode(hasSetTextAction() and hasText("Weight (kg)")).performScrollTo().performTextInput("86.7")
        tap("Save weight")
        waitFor("Undo")
        Assert.assertTrue(lastFelt(Feel.DONE))
        ui.onNodeWithContentDescription("Weight graph, 1 recorded days").assertExists()
        captureSearch("Reports-weight")
        ui.onAllNodesWithText("Sleep").onFirst().reveal().assertIsDisplayed()
    }

    @Test
    fun diaryWeekVisibilitySwipesAndReportExclusion() {
        waitFor("Breakfast")
        val today = java.time.LocalDate.now()
        val yesterday = today.minusDays(1)
        val snapshot = seed().quick(yesterday, 0, "Example breakfast", 400.0, 20.0)
            .copy(health = mapOf(today.toString() to Reading(active = 150.0, burn = 1500.0)))
        val context = ui.activity.applicationContext
        kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
            LocalDb.open(context).snapshots().save(Snapshot(json = encode(snapshot)))
        }
        ui.activityRule.scenario.recreate()
        waitFor("Breakfast")
        ui.onNodeWithTag("Diary week strip").assertExists()
        val bar = ui.onNodeWithContentDescription(
            "Active burn, passive burn, and day remaining",
            useUnmergedTree = true,
        ).fetchSemanticsNode().boundsInRoot
        val total = ui.onNodeWithText("Burned so far", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val active = ui.onNodeWithText("Active calories", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        Assert.assertEquals(total.left, bar.left, 1f)
        Assert.assertTrue(bar.top > total.bottom && bar.bottom < active.top)
        captureSearch("Diary-activity-grid")
        text("Mark day complete").assertDoesNotExist()

        settings("Diary and Reports")
        ui.onNodeWithTag("Diary week strip setting").performScrollTo().performClick()
        ui.waitUntil(10000) {
            ui.onAllNodes(hasTestTag("Diary week strip setting") and isOff()).fetchSemanticsNodes().isNotEmpty()
        }
        // The page of Settings is still open afterwards.
        ui.activityRule.scenario.recreate()
        waitFor("Diary and Reports")
        goBack()
        text("Diary").performClick()
        waitFor("Breakfast")
        ui.onNodeWithTag("Diary week strip").assertDoesNotExist()
        ui.onNodeWithContentDescription("Select date", useUnmergedTree = true).assertExists()
        val diary = ui.onNodeWithTag("Diary day navigation")
        diary.performTouchInput {
            swipe(Offset(left + 24f, top + 40f), Offset(right - 24f, top + 40f))
        }
        text("Yesterday").assertIsDisplayed()
        diary.performTouchInput {
            swipe(Offset(right - 24f, top + 40f), Offset(left + 24f, top + 40f))
        }
        text("Today").assertIsDisplayed()
        diary.performTouchInput {
            swipe(Offset(right - 24f, top + 40f), Offset(left + 24f, top + 40f))
        }
        text("Today").assertIsDisplayed()
        diary.performTouchInput {
            swipe(Offset(left + 24f, top + 40f), Offset(right - 24f, top + 40f))
        }
        text("Reports").performClick()
        tap("Nutrition")
        tap("Week")
        // A tap on a day opens its nutrients, and the switch leaves it out of the averages.
        // The graphs name the same day, but only its row can be tapped.
        ui.onNode(hasText(yesterday.named()) and hasClickAction()).reveal().performClick()
        val counts = ui.onNode(hasText("Count in averages") and isToggleable())
        counts.reveal().assertIsOn().performClick()
        ui.waitUntil(20000) { ui.onAllNodes(hasText("Count in averages") and isOff()).fetchSemanticsNodes().isNotEmpty() }
        ui.onNode(hasText("Not counted", substring = true)).assertExists()
        Assert.assertTrue(lastFelt(Feel.OFF))
        // From there it is one tap to the day itself.
        tap("Open in Diary")
        text("Yesterday").assertIsDisplayed()
    }

    @Test
    fun diaryShowsTotalOnlyBarAndAcceptsSleepOnTheSelectedDate() {
        waitFor("Breakfast")
        val date = java.time.LocalDate.now().toString()
        val sample = seed().copy(health = mapOf(date to Reading(burn = 2011.0)))
        val context = ui.activity.applicationContext
        kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
            LocalDb.open(context).snapshots().save(Snapshot(json = encode(sample)))
        }
        ui.activityRule.scenario.recreate()
        waitFor("Breakfast")
        ui.onNodeWithContentDescription("Total burned and day remaining").assertExists()
        // Readings belong to the card, so a tap on any of them opens Reports.
        val sleep = ui.onNodeWithText("Sleep", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center
        val pages = ui.onNodeWithTag("Diary day navigation")
        val corner = pages.fetchSemanticsNode().positionInRoot
        pages.performTouchInput { click(sleep - corner) }
        text("Health").assertIsSelected()
        text("Week").assertIsSelected()
        text("Diary").performClick()
        // The heart leads to Health, where a night can be typed for that day.
        ui.onNodeWithContentDescription("Open Health Connect").reveal().performClick()
        ui.onNode(hasSetTextAction() and hasText("Sleep (h)")).performScrollTo().performTextInput("7")
        ui.onNode(hasSetTextAction() and hasText("Sleep (min)")).performScrollTo().performTextInput("15")
        captureSearch("Health-manual-entries")
        tap("Save readings")
        waitFor("Undo")
        val saved = kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
            decode(LocalDb.open(context).snapshots().get()!!.json).health.getValue(date)
        }
        Assert.assertEquals(435.0, saved.sleepMinutes!!, 0.0)
        Assert.assertEquals("Manual", saved.sleepSource)
        Assert.assertEquals(2011.0, saved.burn!!, 0.0)
        ui.onNodeWithContentDescription("Back").performClick()
        ui.waitUntil(20000) {
            ui.onAllNodesWithText("7h 15m", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun reportChartsReadFromTheSelectedRange() {
        waitFor("Breakfast")
        val c = ui.activity.applicationContext
        val today = java.time.LocalDate.now()
        val seeded =
            (0L..5L).fold(seed()) { diary, daysAgo ->
                val day = today.minusDays(5 - daysAgo)
                diary
                    .quick(day, 0, "Example breakfast", 1050.0 + 110 * daysAgo, 85.0 + daysAgo)
                    .recordWeight(day, 86.0 + 0.17 * daysAgo)
            }
        kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
            LocalDb.open(c).snapshots().save(Snapshot(json = encode(seeded)))
        }
        ui.activityRule.scenario.recreate()
        waitFor("Breakfast")
        text("Reports").performClick()
        text("3 mo").assertIsSelected()
        tap("Month")
        tap("Nutrition")
        val graph = ui.onNodeWithContentDescription("Calorie intake graph, 6 recorded days")
        // The numbers come first, and the graphs follow them.
        fun top(node: SemanticsNodeInteraction) = node.fetchSemanticsNode().positionInRoot.y
        Assert.assertTrue(top(ui.onNodeWithTag("Daily average")) < top(ui.onNodeWithTag("Sources")))
        Assert.assertTrue(top(ui.onNodeWithTag("Sources")) < top(ui.onNodeWithTag("Days")))
        Assert.assertTrue(top(ui.onNodeWithTag("Days")) < top(graph))
        captureSearch("Reports-nutrition")
        // Today is unfinished, so five of the six logged days count.
        // The cards below the graph show the same average.
        val inGraph = !hasAnyAncestor(hasTestTag("Daily average") or hasTestTag("Sources") or hasTestTag("Days"))
        fun averages() = ui.onAllNodes(hasText("1,270 kcal") and inGraph)
        averages().onFirst().assertExists()
        // Both are on at first. Either can go off, but never both.
        chartButton("Calorie intake", "Actual").assertIsOn()
        chartButton("Calorie intake", "Average").assertIsOn().performClick().assertIsOff()
        // Each chart has its own switches.
        chartButton("Protein", "Average").assertIsOn()
        averages().assertCountEquals(0)
        chartButton("Calorie intake", "Actual").performClick().assertIsOn()
        captureSearch("Reports-nutrition-actual")
        chartButton("Calorie intake", "Average").performClick()
        chartButton("Calorie intake", "Actual").performClick().assertIsOff()
        chartButton("Calorie intake", "Average").performClick().assertIsOn()
        averages().onFirst().assertExists()
        captureSearch("Reports-nutrition-average")
        chartButton("Calorie intake", "Actual").performClick()
        tap("Health")
        val chart = ui.onNodeWithContentDescription("Weight graph, 6 recorded days")
        chart.reveal().assertIsDisplayed()
        tap("Year")
        text(reportLabel(ReportPeriod.YEAR)).assertIsDisplayed()
        chart.reveal().assertIsDisplayed()
        // The period and dates stay in view above the charts.
        text(reportLabel(ReportPeriod.YEAR)).assertIsDisplayed()
        text("Health").assertIsDisplayed()
        captureSearch("Reports-weight-year")
        chartButton("Weight", "Actual").reveal().performClick()
        ui.onNodeWithContentDescription("Weight graph, 5 recorded days").reveal().assertIsDisplayed()
        captureSearch("Reports-weight-year-average")
        // Day has no average, so the choice goes away and the reading stays.
        tap("Day")
        ui.onNodeWithTag("Weight switches").assertDoesNotExist()
        ui.onNodeWithContentDescription("Weight graph, 1 recorded days").assertExists()
        tap("Year")
        chartButton("Weight", "Actual").reveal().performClick()
        ui.onNodeWithContentDescription("Custom range").performClick()
        text("Report dates").assertIsDisplayed()
        text("From").assertIsDisplayed()
        text("To").assertIsDisplayed()
        text("Apply dates").performClick()
        text("Report dates").assertDoesNotExist()
    }

    private fun chartButton(chart: String, name: String) =
        ui.onNode(hasText(name) and isToggleable() and hasAnyAncestor(hasTestTag("$chart switches"))).reveal()

    @Test
    fun reportsCompareWithTheEarlierPeriodAndShortenTheDayList() {
        waitFor("Breakfast")
        val today = java.time.LocalDate.now()
        // Six finished days this week at 8,000 steps, and the same six days a week earlier at 6,400.
        val health = (0L..13L).associate { daysAgo ->
            today.minusDays(daysAgo).toString() to Reading(steps = if (daysAgo < 7) 8000.0 else 6400.0)
        }
        val diary = (0L..9L).fold(seed().copy(health = health)) { diary, daysAgo ->
            diary.quick(today.minusDays(daysAgo), 0, "Example breakfast", 1200.0, 80.0)
        }
        val context = ui.activity.applicationContext
        kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
            LocalDb.open(context).snapshots().save(Snapshot(json = encode(diary)))
        }
        ui.activityRule.scenario.recreate()
        waitFor("Breakfast")
        text("Reports").performClick()
        tap("Week")
        ui.onAllNodesWithText("8,000").onFirst().assertIsDisplayed()
        text("25% more than the period before").assertIsDisplayed()
        captureSearch("Reports-week-summary")

        tap("Month")
        tap("Nutrition")
        val oldest = hasText(today.minusDays(9).named(today))
        ui.onNode(oldest).assertDoesNotExist()
        text("Days").reveal().assertIsDisplayed()
        text(reportLabel(ReportPeriod.MONTH)).assertIsDisplayed()
        captureSearch("Reports-by-day")
        tap("Show all 10 days")
        ui.onNode(oldest).assertExists()
        tap("Show fewer days")
        ui.onNode(oldest).assertDoesNotExist()
    }

    @Test
    fun reportsEndTodaySwipeBetweenPeriodsAndFollowTheCalendarSetting() {
        waitFor("Breakfast")
        val today = java.time.LocalDate.now()
        val health = (0L..60L).associate { daysAgo ->
            today.minusDays(daysAgo).toString() to
                Reading(steps = 6000.0 + 90 * daysAgo, active = 260.0 + 7 * (daysAgo % 9), burn = 2100.0 + 12 * (daysAgo % 5))
        }
        val context = ui.activity.applicationContext
        kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
            LocalDb.open(context).snapshots()
                .save(Snapshot(json = encode(seed().copy(health = health))))
        }
        ui.activityRule.scenario.recreate()
        waitFor("Breakfast")
        // The tab opens on today even while the Diary shows another date.
        ui.onNodeWithTag("Diary day navigation").performTouchInput {
            swipe(Offset(left + 24f, top + 40f), Offset(right - 24f, top + 40f))
        }
        text("Yesterday").assertIsDisplayed()
        text("Reports").performClick()
        text(reportLabel(ReportPeriod.THREE_MONTHS)).assertIsDisplayed()
        captureSearch("Reports-three-months-rolling")
        tap("Week")
        text(reportLabel(ReportPeriod.WEEK)).assertIsDisplayed()
        ui.onNodeWithContentDescription("Later").assertIsNotEnabled()
        ui.onNodeWithContentDescription("Steps graph, 7 recorded days").assertExists()
        captureSearch("Reports-week-rolling")
        chartButton("Steps", "Average").assertExists()

        // Steps come before calories.
        val steps = ui.onNodeWithContentDescription("Steps graph, 7 recorded days").fetchSemanticsNode().positionInRoot.y
        val calories = ui.onNodeWithContentDescription("Calories burned graph, 7 recorded days")
            .fetchSemanticsNode().positionInRoot.y
        Assert.assertTrue(steps < calories)

        // Right opens the earlier page, left comes back, and left stops at today.
        val pages = ui.onNodeWithTag("Report pages")
        fun swipePage(left: Boolean) = pages.performTouchInput {
            val from = Offset(if (left) right - 24f else 24f, top + 40f)
            val to = Offset(if (left) 24f else right - 24f, top + 40f)
            swipe(from, to)
        }
        swipePage(left = false)
        text(reportLabel(ReportPeriod.WEEK, pages = -1)).assertIsDisplayed()
        Assert.assertTrue(lastFelt(Feel.TURN))
        swipePage(left = true)
        text(reportLabel(ReportPeriod.WEEK)).assertIsDisplayed()
        swipePage(left = true)
        text(reportLabel(ReportPeriod.WEEK)).assertIsDisplayed()

        // Sliding along a chart reads its days and leaves the page where it is.
        val chart = ui.onNodeWithContentDescription("Steps graph, 7 recorded days").reveal()
        text("6,000").assertExists()
        chart.performTouchInput {
            down(Offset(left + 8f, centerY))
            moveTo(Offset(left + 80f, centerY))
            moveTo(center)
        }
        text("6,270").assertExists()
        Assert.assertTrue(lastFelt(Feel.STEP))
        captureSearch("Reports-chart-slide")
        chart.performTouchInput {
            moveTo(Offset(right - 8f, centerY))
            up()
        }
        text("6,000").assertExists()
        text(reportLabel(ReportPeriod.WEEK)).assertExists()

        // A tap on the dates returns to today.
        ui.onNodeWithContentDescription("Earlier").performScrollTo().performClick()
        text(reportLabel(ReportPeriod.WEEK, pages = -1)).performScrollTo().performClick()
        text(reportLabel(ReportPeriod.WEEK)).assertIsDisplayed()

        settings("Diary and Reports")
        val calendar = hasText("Calendar") and hasAnyAncestor(hasTestTag("Report dates setting"))
        ui.onNode(calendar).performScrollTo().performClick()
        ui.waitUntil(10000) { ui.onAllNodes(calendar and isSelected()).fetchSemanticsNodes().isNotEmpty() }
        captureSearch("Settings-report-dates")
        goBack()
        text("Reports").performClick()
        for (period in listOf(ReportPeriod.WEEK, ReportPeriod.MONTH, ReportPeriod.YEAR)) {
            tap(period.label)
            text(reportLabel(period, ReportDates.CALENDAR)).assertIsDisplayed()
            ui.onNodeWithContentDescription("Later").assertIsNotEnabled()
        }
        tap("Month")
        captureSearch("Reports-month-calendar")
    }

    @Test
    fun totalActiveAndTheAverageSwitchOnTheirOwnAndOneStaysOn() {
        waitFor("Breakfast")
        val today = java.time.LocalDate.now()
        val health = (0L..6L).associate { daysAgo ->
            today.minusDays(daysAgo).toString() to Reading(active = 310.0 + 20 * daysAgo, burn = 2150.0 + daysAgo)
        }
        val context = ui.activity.applicationContext
        kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
            LocalDb.open(context).snapshots()
                .save(Snapshot(json = encode(seed().copy(health = health))))
        }
        ui.activityRule.scenario.recreate()
        waitFor("Breakfast")
        tap("Activity")
        text("Week").assertIsSelected()
        val total = chartButton("Calories burned", "Total")
        val active = chartButton("Calories burned", "Active")
        total.reveal().assertIsOn()
        active.assertIsOn()
        chartButton("Calories burned", "Average").assertIsOn()
        text("2,150 kcal").assertExists()
        text("310 kcal").assertExists()
        captureSearch("Reports-calories-total")
        total.performClick().assertIsOff()
        active.assertIsOn()
        text("2,150 kcal").assertDoesNotExist()
        text("310 kcal").assertExists()
        captureSearch("Reports-calories-active-only")

        // The choice stays while moving between weeks.
        ui.onNodeWithContentDescription("Earlier").performScrollTo().performClick()
        ui.onNodeWithContentDescription("Later").performClick()
        total.reveal().assertIsOff()
        total.performClick().assertIsOn()
        text("2,150 kcal").assertExists()
        // The last one that is on stays on.
        active.performClick().assertIsOff()
        chartButton("Calories burned", "Average").performClick().assertIsOff()
        total.performClick().assertIsOn()
    }

    @Test
    fun invalidDiaryOpensRecoveryAndCanRetry() {
        waitFor("Breakfast")
        val context = ui.activity.applicationContext
        val badSnapshot = "{broken"
        kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
            LocalDb.open(context).snapshots().save(Snapshot(json = badSnapshot))
        }
        ui.activityRule.scenario.recreate()
        waitFor("Diary recovery")
        text("Retry opening diary").assertIsDisplayed()
        text("Export recovery copy").assertExists()
        text("Choose backup").assertExists()
        kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
            val storage = LocalDb.open(context).snapshots()
            Assert.assertEquals(badSnapshot, storage.get()!!.json)
            storage.save(Snapshot(json = encode(seed())))
        }
        text("Retry opening diary").performClick()
        waitFor("Breakfast")
        text("Diary recovery").assertDoesNotExist()
    }

    @Test
    fun database() {
        val c = ui.activity.applicationContext
        val d = seed().put("2026-12-18", 1, Portion("plate", 0.5, "plate"))
        val name = "test-" + id()
        fun open() =
            Room.databaseBuilder(c, LocalDb::class.java, name).allowMainThreadQueries().build()
        val db = open()
        db.snapshots().save(Snapshot(json = encode(d)))
        db.close()
        val again = open()
        Assert.assertEquals(d, decode(again.snapshots().get()!!.json))
        again.close()
        c.deleteDatabase(name)
    }

    @Test
    fun batchAndExpand() {
        waitFor("Breakfast")
        text("Kitchen").performClick()
        tap("Chicken gravy")
        // Nutrition is for 100 g. The ingredients below make the whole recipe.
        text("Nutrition for 100 g").assertExists()
        text("146 kcal").assertExists()
        text("Makes 600 g · 878 kcal").assertExists()
        text("622 kcal").assertExists()
        tap("Tikka")
        text("Chicken Thighs.").assertExists()
        ui.onNodeWithText("serving", substring = true, ignoreCase = true).assertDoesNotExist()
        // The same page as Add food, with this recipe selected.
        tap("Log portion")
        waitFor("Selected foods")
        ui.onNodeWithContentDescription("Change Chicken gravy • example").reveal().performClick()
        ui.onNodeWithTag("Amount wheel").assertIsDisplayed()
        ui.onNodeWithTag("Unit wheel").assertExists()
        tap("Apply amount")
        text("Log portion").performClick()
        waitFor("Meals")
        text("Chicken gravy").assertExists()
        text("Recipe").assertExists()
    }

    @Test
    fun duplicateRecipe() {
        waitFor("Breakfast")
        text("Kitchen").performClick()
        tap("Chicken gravy")
        tap("Copy")
        tap("Save recipe")
        waitFor("Undo")
        waitFor("Search your kitchen")
        waitFor("Chicken gravy copy")
        text("Chicken gravy").assertExists()
    }

    @Test
    fun multiMeal() {
        waitFor("Breakfast")
        text("1,800").assertExists()
        ui.onNodeWithContentDescription("Add to Breakfast").reveal().performClick()
        plus("Usual coffee • estimate")
        ui.onNodeWithContentDescription("Change Usual coffee • estimate")
            .performScrollTo()
            .performClick()
        ui.onNode(hasClickAction() and isSelected() and hasAnyAncestor(hasTestTag("Amount wheel")))
            .performClick()
        ui.onNodeWithContentDescription("Amount (cup)").performTextReplacement("2")
        tap("Apply amount")
        plus("Egg. • Boiled.")
        plus("Apple. • With skin.")
        text("Log 3 items · 324 kcal").performClick()
        waitFor("1,476")
        text("Undo").assertDoesNotExist()
        tap("Breakfast")
        text("Egg.").assertDoesNotExist()
        tap("Breakfast")
        text("Egg.").assertExists()
        ui.onNodeWithContentDescription("Actions for Egg.", substring = true).reveal().performClick()
        text("Copy to").performClick()
        intoMeal("Lunch")
        waitFor("Food copied")
        text("Undo").performClick()
        ui.waitUntil(10000) {
            ui.onAllNodesWithContentDescription("Actions for Egg.", substring = true)
                .fetchSemanticsNodes().size == 1
        }
        ui.onNodeWithContentDescription("Actions for Egg.", substring = true).reveal().performClick()
        text("Move to").performClick()
        // The meal it is in now can't be picked, unless the day changes.
        ui.onNode(hasText("It is here now")).assertIsNotEnabled()
        intoMeal("Lunch")
        waitFor("Food moved")
        text("1,476").assertExists()
    }

    @Test
    fun quickAndThemes() {
        waitFor("Breakfast")
        text("1,800").assertExists()
        ui.onNodeWithContentDescription("Change theme").performClick()
        tap("OLED Black")
        text("Done").performClick()
        Assert.assertEquals(
            1,
            ui.activity.getSharedPreferences("appearance", 0).getInt("nightPalette", -1),
        )
        tap("Quick add")
        text("Description").performTextInput("Snack bar")
        text("Calories").performTextInput("202")
        text("Add to diary").performClick()
        waitFor("1,598")
        text("Snack bar").assertExists()
    }

    @Test
    fun swipeRecipeAndUndo() {
        waitFor("Breakfast")
        text("Kitchen").performClick()
        text("Chicken gravy").performScrollTo().pull()
        ui.confirmDelete("Chicken gravy")
        waitFor("Undo")
        text("Chicken gravy").assertDoesNotExist()
        text("Undo").performClick()
        waitFor("Chicken gravy")
    }

    @Test
    fun kitchenRecipeMenuCopiesIntoADraft() {
        waitFor("Breakfast")
        text("Kitchen").performClick()
        ui.onNodeWithContentDescription("Actions for Chicken gravy • example").performScrollTo().performClick()
        text("Copy").performClick()
        ui.onNode(hasSetTextAction() and hasText("Chicken gravy copy")).assertExists()
        tap("Save recipe")
        ui.waitUntil(10000) {
            ui.onAllNodesWithContentDescription("Actions for Chicken gravy copy • Example.").fetchSemanticsNodes().isNotEmpty()
        }
        text("Chicken gravy").assertExists()
    }

    @Test
    fun sleepCountsSessionOnlyOnceWhenProviderPhasesOverlap() {
        val start = java.time.Instant.parse("2026-12-20T06:00:00Z")
        val end = start.plusSeconds(8 * 3600L)
        val light = android.health.connect.datatypes.SleepSessionRecord.StageType.STAGE_TYPE_SLEEPING_LIGHT
        val awake = android.health.connect.datatypes.SleepSessionRecord.StageType.STAGE_TYPE_AWAKE
        fun stage(from: Long, to: Long, type: Int) =
            android.health.connect.datatypes.SleepSessionRecord.Stage(start.plusSeconds(from), start.plusSeconds(to), type)
        Assert.assertEquals(8 * 3600L, sleepSeconds(start, end, emptyList()))
        Assert.assertEquals(7 * 3600L, sleepSeconds(start, end, listOf(stage(1800, 5400, awake))))
        Assert.assertEquals(7 * 3600L,
            sleepSeconds(start, end, listOf(stage(0, 14400, light), stage(10800, 25200, light))))
    }

    @Test
    fun repeatOnNextDate() {
        waitFor("Breakfast")
        val today = java.time.LocalDate.now()
        val base = today.minusDays(1)
        ui.onNodeWithContentDescription(today.toString()).assertIsSelected()
        ui.onNodeWithContentDescription(today.plusDays(1).toString()).assertDoesNotExist()
        ui.onNodeWithContentDescription(base.toString()).performClick()
        ui.onNodeWithContentDescription("Add to Breakfast").reveal().performClick()
        plus("Egg. • Boiled.")
        text("Log portion").performClick()
        ui.waitUntil(10000) {
            ui.onAllNodesWithContentDescription(base.plusDays(1).toString())
                .fetchSemanticsNodes().isNotEmpty()
        }
        text("Diary").performClick()
        ui.waitForIdle()
        ui.onNodeWithContentDescription(base.plusDays(1).toString()).performClick()
        tap("Quick add")
        tap("Repeat all of yesterday’s meals")
        text("Repeat").performClick()
        waitFor("Egg.")
        text("1,722").assertExists()
        ui.onNodeWithContentDescription("Actions for Egg.", substring = true).reveal().performClick()
        text("Delete").performClick()
        ui.waitUntil(10000) { ui.onAllNodesWithText("Egg.").fetchSemanticsNodes().isEmpty() }
        text("1,800").assertExists()
        text("Undo").performClick()
        waitFor("Egg.")
    }

    @Test
    fun labelReview() {
        waitFor("Breakfast")
        text("Kitchen").performClick()
        ui.onNodeWithContentDescription("Add to Kitchen").performClick()
        text("Scan package").performClick()
        text("Scan label").performClick()
        text("Camera").assertExists()
        text("Choose photo").assertExists()
        tap("Paste label text")
        text("Nutrition facts text")
            .performScrollTo()
            .performTextInput(
                "Kroger CARBmaster Chocolate Milk Nonfat\nNutrition Facts\nServing size 8 fl oz (240mL)\nCalories 80\nTotal Fat 0g\nTotal Carbohydrate 7g\nDietary Fiber 1g\nProtein 11g"
            )
        tap("Fill fields")
        // The label is for a volume, so that unit opens with its numbers. They count once it is saved.
        waitFor("240 mL")
        text("Read from the label. Check the amount and every number before you save.").assertExists()
        text("Save ingredient").assertDoesNotExist()
        text("Ingredient name").performScrollTo().performTextReplacement("My Cocoa")
        text("Brand (optional)").assertTextContains("Kroger CARBmaster")
        tap("Paste label text")
        text("Nutrition facts text")
            .performScrollTo()
            .performTextReplacement(
                "Nutrition Facts\nServing size 240 ml\nCalories 80\nProtein 11g"
            )
        tap("Fill fields")
        text("Carbs (g)").assertTextContains("7")
        text("Dietary Fiber").assertDoesNotExist()
        text("Fat (g)").assertTextContains("0")
        tap("Paste label text")
        text("Nutrition facts text")
            .performScrollTo()
            .performTextReplacement("Nutrition Facts\nServing size 240 ml\nProtein 12g")
        tap("Fill fields")
        text("Review rescan").assertExists()
        text("Keep edits").performClick()
        text("Protein (g)").assertTextContains("11")
        text("Save").performClick()
        waitFor("80 kcal · 11 g protein")
        // The serving that the label also names is open now.
        text("Calories (kcal)").assertTextContains("80")
        text("Save").performClick()
        text("Includes 240 mL and 1 serving").assertExists()
        text("Save ingredient").performClick()
        waitFor("Undo")
        text("Foods").performClick()
        waitFor("Kroger CARBmaster My Cocoa.")
        tap("Kroger CARBmaster My Cocoa.")
        // The label is for 240 mL.
        text("Nutrition for 100 mL").assertExists()
        text("33 kcal").assertExists()
    }

    @Test
    fun theUnitsOfALabelComeOneAfterTheOther() {
        waitFor("Breakfast")
        text("Kitchen").performClick()
        ui.onNodeWithContentDescription("Add to Kitchen").performClick()
        text("Scan package").performClick()
        text("Scan label").performClick()
        tap("Paste label text")
        text("Nutrition facts text")
            .performScrollTo()
            .performTextInput("Nutrition Facts\nServing size 1/4 Cup (23g)\nCalories 80\nTotal Fat 0g\nTotal Carbohydrate 12g\nProtein 8g")
        tap("Fill fields")
        waitFor("The label also names ¼ cup and 1 serving, which come next.")
        ui.onAllNodesWithText("From the label, not saved yet").assertCountEquals(2)
        text("Ingredient name").performScrollTo().performTextReplacement("Dry milk powder")
        text("Add brand, other names or a picture").performScrollTo().performClick()
        text("Brand (optional)").performScrollTo().performTextInput("Swiss Miss")
        text("Other names, e.g. milk powder").performScrollTo().performTextInput("skimmed milk, doodh")
        text("Save").performClick()
        ui.onAllNodesWithText("From the label, not saved yet").assertCountEquals(1)
        text("¼ cup").assertExists()
        text("Protein (g)").assertTextContains("8")
        text("Save").performClick()
        ui.onAllNodesWithText("From the label, not saved yet").assertCountEquals(0)
        text("Leave out").performScrollTo().performClick()
        text("Includes 23 g and ¼ cup").assertExists()
        text("Save ingredient").performClick()
        waitFor("Undo")
        text("Foods").performClick()
        text("Search your kitchen").performTextInput("doodh")
        waitFor("Also called Doodh")
        ui.onNodeWithText("Skimmed Milk", substring = true).assertDoesNotExist()
        text("Swiss Miss Dry Milk Powder.").assertExists()
        text("doodh").performTextReplacement("milk powder")
        waitFor("Swiss Miss Dry Milk Powder.")
        ui.onNodeWithText("Also called", substring = true).assertDoesNotExist()
        // The label says 23 g and ¼ cup. Saved foods are shown for 100 g and 1 cup.
        ui.onNodeWithText("100 g · 348 kcal", substring = true).assertExists()
        text("Swiss Miss Dry Milk Powder.").performClick()
        waitFor("Nutrition for 100 g")
        text("1 cup").performScrollTo().assertExists()
        text("320 kcal · 32 g protein").assertExists()
    }

    @Test
    fun aLabelWithoutAnAmountAsksForIt() {
        waitFor("Breakfast")
        text("Kitchen").performClick()
        ui.onNodeWithContentDescription("Add to Kitchen").performClick()
        text("New ingredient").performClick()
        text("Scan label").performClick()
        tap("Paste label text")
        text("Nutrition facts text")
            .performScrollTo()
            .performTextInput("Nutrition Facts\nCalories 80\nTotal Fat 0g\nTotal Carbohydrate 7g\nProtein 11g")
        tap("Fill fields")
        waitFor("The label’s amount could not be read. Fill it in.")
        // The page moves on to what was read.
        ui.onNodeWithTag("amount panel").assertIsDisplayed()
        text("Save").performClick()
        text("Amount").assertIsFocused().performTextInput("40")
        waitFor("40 g")
        text("Save").performClick()
        waitFor("Includes 40 g")
        text("Save ingredient").performClick()
        waitFor("The ingredient needs a name.")
        text("Ingredient name").assertIsFocused().performTextInput("Oat bar")
        text("Save ingredient").performClick()
        waitFor("Undo")
    }

    @Test
    fun labelColumnChoice() {
        waitFor("Breakfast")
        text("Kitchen").performClick()
        ui.onNodeWithContentDescription("Add to Kitchen").performClick()
        text("Scan package").performClick()
        text("Scan label").performClick()
        tap("Paste label text")
        text("Nutrition facts text")
            .performScrollTo()
            .performTextInput(
                "Nutrition Facts\n5 servings per container\nServing size 1 pouch (48g)\nPer serving Per container\nCalories 130 670\nTotal Fat 3.5g 4% 18g 23%\nTotal Carbohydrate 24g 9% 118g 43%\nProtein <1g 12g"
            )
        tap("Fill fields")
        text("This label has 2 columns. Choose the one you want to use.").assertExists()
        text("Per serving · 48 g · 130 kcal").assertExists()
        tap("Per container · 240 g · 670 kcal")
        text("Per serving · 48 g · 130 kcal").assertDoesNotExist()
        text("Calories (kcal)").performScrollTo().assertTextContains("670")
        text("Protein (g)").assertTextContains("12")
        text("Carbs (g)").assertTextContains("118")
        text("Fat (g)").assertTextContains("18")
        text("240 g").assertExists()
    }

    @Test
    fun ingredientFromLocalCatalog() {
        waitFor("Breakfast")
        text("Kitchen").performClick()
        ui.onNodeWithContentDescription("Add to Kitchen").performClick()
        text("New recipe").performClick()
        text("Recipe name").performTextInput("Test chicken")
        searchRecipe("173627")
        waitFor("Chicken Thighs.")
        tap("Chicken Thighs.")
        tap("Add ingredient")
        text("Done").performClick()
        tap("Save recipe")
        waitFor("Undo")
        waitFor("Test chicken")
        tap("Test chicken")
        ui.onAllNodesWithText("121 kcal").assertCountEquals(2)
        text("Chicken Thighs.").assertExists()
        ui.onNodeWithContentDescription("Back").performClick()
        text("USDA search").performClick()
        text("Search USDA foods").performTextInput("173627")
        waitFor("Save to kitchen")
        text("In kitchen").assertDoesNotExist()
    }

    @Test
    fun kitchenBrand() {
        waitFor("Breakfast")
        settings("Appearance")
        tap("Light")
        tap("Daylight")
        goBack()
        text("Kitchen").performClick()
        text("Search your kitchen").performTextInput("karbmaster")
        waitFor("Kroger CARBmaster Chocolate Milk.")
        ui.waitUntil(20000) {
            ui.onAllNodesWithText("Searching USDA…").fetchSemanticsNodes().isEmpty()
        }
        ui.waitForIdle()
        val b =
            ui.runOnIdle {
                val v = ui.activity.window.decorView
                val image =
                    android.graphics.Bitmap.createBitmap(
                        v.width,
                        v.height,
                        android.graphics.Bitmap.Config.ARGB_8888,
                    )
                v.draw(android.graphics.Canvas(image))
                image
            }
        val file = java.io.File("build/previews/Carbmaster.png")
        file.parentFile!!.mkdirs()
        file.outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        tap("Kroger CARBmaster Chocolate Milk.")
        text("Nutrition for 100 mL").assertExists()
        text("33 kcal").assertExists()
    }

    @Test
    fun addedIngredientsKeepTheirTickLikeFoodsInTheDiary() {
        waitFor("Breakfast")
        text("Kitchen").performClick()
        ui.onNodeWithContentDescription("Add to Kitchen").performClick()
        text("New recipe").performClick()
        text("Recipe name").performTextInput("Ticks")
        searchRecipe("egg")
        waitFor("USDA foods")
        plus("Egg. • Boiled.")
        // It stays in the results with a tick, and the total follows.
        val ticked = ui.onNodeWithContentDescription("Deselect Egg. • Boiled.")
        ticked.assertExists()
        ui.onNodeWithText("1 ingredient · ", substring = true).assertIsDisplayed()
        captureSearch("Diary-recipe-ticks")
        ticked.performScrollTo().performClick()
        ticked.assertDoesNotExist()
        ui.onNodeWithText("1 ingredient · ", substring = true).assertDoesNotExist()
        plus("Egg. • Boiled.")

        // Without a search, added ingredients come first and foods to add follow.
        text("Review ingredients").performClick()
        ticked.assertExists()
        text("Frequent").assertExists()
        captureSearch("Diary-recipe-suggestions")
        text("Recipes").performScrollTo().performClick()
        plus("Tikka • example")
        ui.onNodeWithContentDescription("Deselect Tikka • example").assertExists()
        ui.onNodeWithText("2 ingredients · ", substring = true).assertIsDisplayed()

        // Changing an added amount changes that ingredient and does not add another.
        ui.onNodeWithContentDescription("Change Egg. • Boiled.").performScrollTo().performClick()
        text("Apply amount").assertIsDisplayed().performClick()
        ui.onNodeWithText("2 ingredients · ", substring = true).assertIsDisplayed()
        text("Done").performClick()
        text("2 ingredients").assertExists()
    }

    @Test
    fun aRecipeIsNotOfferedToItselfOrToWhatItIsMadeFrom() {
        Assert.assertEquals(setOf("tikka", "gravy", "plate"), seed().dependents("tikka"))
        waitFor("Breakfast")
        text("Kitchen").performClick()
        ui.onNodeWithContentDescription("Actions for Chicken gravy • example").performScrollTo().performClick()
        text("Edit").performClick()
        text("Add ingredient").performClick()
        text("Recipes").performScrollTo().performClick()
        ui.onNodeWithContentDescription("Add Protein oats").assertExists()
        ui.onNodeWithContentDescription("Add Chicken gravy • example").assertDoesNotExist()
        ui.onNodeWithContentDescription("Add Gravy & rice • example").assertDoesNotExist()
    }

    @Test
    fun scanWithinDraft() {
        waitFor("Breakfast")
        text("Kitchen").performClick()
        ui.onNodeWithContentDescription("Add to Kitchen").performClick()
        text("New ingredient").assertExists()
        text("New recipe").performClick()
        text("Recipe name").performTextInput("My shake")
        text("Add ingredient").performClick()
        ui.onNodeWithContentDescription("Scan package").performClick()
        text("Scan label").performClick()
        tap("Paste label text")
        text("Nutrition facts text")
            .performScrollTo()
            .performTextInput(
                "Greek Yogurt Nonfat\nNutrition Facts\nServing size 170g\nCalories 100\nTotal Fat 0g\nTotal Carbohydrate 6g\nProtein 17g"
            )
        tap("Fill fields")
        text("Ingredient name").performScrollTo().performTextReplacement("My Greek yogurt")
        text("Save").performClick()
        waitFor("Leave out")
        text("Save").performClick()
        waitFor("Includes 170 g and 1 serving")
        text("Save ingredient").performClick()
        waitFor("My Greek Yogurt.")
        val c = ui.activity.applicationContext
        // UI idling does not await Room IO; explicitly await the committed ingredient.
        ui.waitForSave {
            kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) {
                LocalDb.open(c)
                    .snapshots()
                    .get()
                    ?.let { decode(it.json) }
                    ?.foods
                    ?.any { it.name.startsWith("My Greek Yogurt.") } == true
            }
        }
        // The search stays open with the new ingredient ticked.
        ui.waitUntil(20000) {
            ui.onAllNodesWithContentDescription("Deselect My Greek Yogurt.", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        text("Done").performClick()
        tap("Save recipe")
        waitFor("Undo")
        tap("My shake")
        // Ingredients start at 100 g, also when the label is for 170 g.
        text("Nutrition for 100 g").assertExists()
        ui.onAllNodesWithText("59 kcal").assertCountEquals(2)
        text("Makes about 100 g · 59 kcal").assertExists()
        text("My Greek Yogurt.").assertExists()
    }
}
