package dev.mirafit

import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.google.gson.JsonParser
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Which icon and color a meal has, and how a choice is kept. */
class MealLooksTest {
    private val d = seed()

    private fun Diary.looks() = categories.indices.map { mealIcon(it).name to mealColor(it).name }

    @Test
    fun everyMealStartsWithAColorOfItsOwn() {
        assertEquals(
            listOf("sunrise" to "gold", "apple" to "green", "sun" to "blue", "coffee" to "brown", "sunset" to "pink", "moon" to "violet"),
            d.looks(),
        )
        // More meals than there are icons to start with.
        val many = d.copy(categories = d.categories + (1..20).map { "Meal $it" })
        assertEquals(9, (0..8).map { many.mealColor(it).name }.toSet().size)
        assertEquals("sunrise", many.mealIcon(6).name)
        assertEquals(26, many.looks().size)
    }

    @Test
    fun aChoiceIsKeptOnlyWhereItDiffers() {
        val pink = d.withMealLook(0, color = "pink")
        assertEquals(mapOf(0 to MealLook(color = "pink")), pink.mealLooks)
        assertEquals("sunrise" to "pink", pink.looks()[0])
        assertEquals(d.looks().drop(1), pink.looks().drop(1))
        val both = pink.withMealLook(0, icon = "pizza")
        assertEquals(MealLook("pizza", "pink"), both.mealLooks!!.getValue(0))
        // Back at the first ones, the diary is as it was, so that older versions open it without a word.
        assertEquals(d, both.withFirstMealLook(0))
        assertEquals(d, pink.withMealLook(0, color = "gold"))
        assertEquals(setOf(4), both.withMealLook(4, icon = "fish").withFirstMealLook(0).mealLooks!!.keys)
        assertEquals(d, d.withMealLook(99, icon = "pizza"))
        // The name and the place in the Diary have nothing to do with it.
        assertEquals("pizza" to "pink", both.withMealName(0, "Brunch").withMealToggled(0).looks()[0])
    }

    @Test
    fun theyAreInTheDiaryAndItsBackup() {
        val chosen = d.withMealLook(4, "utensils", "teal").withMealLook(5, color = "theme")
        assertEquals(chosen, decode(encode(chosen)))
        val opened = openBackup(backup(chosen, "fixture-only"), "fixture-only")
        assertEquals(chosen, opened.diary)
        assertEquals(emptySet<String>(), opened.unknown)
        assertFalse(JsonParser.parseString(encode(d)).asJsonObject.has("mealLooks"))
    }

    @Test
    fun aBrokenOrUnknownChoiceGivesWayToTheFirstOne() {
        fun with(looks: String) = JsonParser.parseString(encode(d)).asJsonObject
            .apply { add("mealLooks", JsonParser.parseString(looks)) }.toString()
        // Made by a later version, with an icon and a color that this one doesn't have. They stay saved.
        val later = with("""{"1":{"icon":"spaceship","color":"plaid"}}""")
        assertFalse(openDiary(later).repaired)
        assertEquals(d.looks(), openDiary(later).diary.looks())
        assertEquals("spaceship", openDiary(later).diary.mealLooks!!.getValue(1).icon)
        for (looks in listOf("""{"0":null}""", """{"0":{}}""", """{"77":{"icon":"pizza"}}""", "{}"))
            assertEquals(looks, d.looks(), openDiary(with(looks)).diary.looks())
        // What isn't a choice at all is left out, and the others stay.
        val broken = openDiary(with("""{"0":"pink","4":{"color":"teal"},"lunch":{"icon":"pizza"}}"""))
        assertTrue(broken.repaired)
        assertEquals(mapOf(4 to MealLook(color = "teal")), broken.diary.mealLooks)
        assertEquals(d, openDiary(with("7")).diary)
    }

    @Test
    fun savedNamesStayTheSame() {
        assertEquals(
            "sunrise sun sunset moon coffee friedegg croissant sandwich salad soup pot utensils pizza drumstick fish carrot apple " +
                "banana cookie cake icecream drink dumbbell star",
            mealIcons.joinToString(" ") { it.name },
        )
        assertEquals("theme gold orange red pink violet blue teal green brown", mealColors.joinToString(" ") { it.name })
        assertEquals(mealIcons.size, mealIcons.map { it.image }.toSet().size)
    }
}

/** The icons on the screen. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MealIconsTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private val c get() = RuntimeEnvironment.getApplication()

    @After
    fun reset() {
        runBlocking(Dispatchers.IO) { LocalDb.open(c).snapshots().clearRows() }
    }

    private fun shown(s: String) = ui.onAllNodesWithText(s).fetchSemanticsNodes().isNotEmpty()

    private fun saved(): Diary? = runBlocking(Dispatchers.IO) { LocalDb.open(c).snapshots().get() }?.let { decode(it.json) }

    private fun choose(label: String) = ui.onNodeWithContentDescription(label).performScrollTo().performClick()

    @Test
    fun theyCanBeSeenInEveryTheme() {
        for (p in palettes) for (color in mealColors) {
            val colors = p.colors(c)
            val shade = color.on(colors)
            val name = "${p.name}, ${color.name}"
            val box = shade.copy(alpha = MEAL_BOX).compositeOver(colors.surface)
            assertTrue("$name on its box", contrast(shade, box) >= 3.5)
            assertTrue("$name in the list of icons", contrast(shade, colors.surfaceVariant) >= 3)
            if (color.name == "theme") continue
            for (state in Intake.entries) for (bar in listOf(true, false))
                assertNotEquals(name, intakeShade(state, !p.light, bar), shade)
        }
    }

    /** The screen follows a moment after the diary is saved. */
    private fun waitForChoice(color: String) =
        ui.waitUntil(20000) { ui.onAllNodes(hasText(color) and isSelected()).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun anIconAndAColorAreChosenInSettings() {
        ui.waitUntil(20000) { shown("Breakfast") }
        ui.onNodeWithText("Settings").performClick()
        ui.reveal(ui.onNodeWithText("Meals")).performClick()
        ui.waitUntil(20000) { ui.onAllNodesWithContentDescription("Change icon of Dinner").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithContentDescription("Change icon of Dinner").performClick()
        ui.waitUntil(20000) { shown("Icon for Dinner") }
        ui.onNodeWithText("Pink").assertIsSelected()
        ui.onNodeWithContentDescription("Sunset").assertIsSelected()
        ui.onNodeWithText("Use the first icon and color").assertIsNotEnabled()
        val place = ui.onNodeWithText("Teal").fetchSemanticsNode().positionInWindow

        // Both choices are made without opening the sheet twice.
        choose("Knife and fork")
        ui.onNodeWithText("Teal").performScrollTo().performClick()
        ui.waitForSave { saved()?.mealLooks == mapOf(4 to MealLook("utensils", "teal")) }
        waitForChoice("Teal")
        ui.onNodeWithText("Pink").assertIsNotSelected()
        ui.onNodeWithContentDescription("Knife and fork").assertIsSelected()
        assertTrue(shown("Icon for Dinner"))
        assertEquals(place, ui.onNodeWithText("Teal").fetchSemanticsNode().positionInWindow)

        ui.onNodeWithText("Use the first icon and color").performScrollTo().performClick()
        ui.waitForSave { saved()?.let { it.mealLooks == null } == true }
        waitForChoice("Pink")
    }

    @Test
    fun theWidgetHasThemToo() {
        val sample = widgetSample(LocalDate.now())
        fun colorsOf(d: Diary): Set<Int> {
            val facts = WidgetFacts(d, sample.health, sample.now)
            val image = drawWidget(
                WidgetKind.MEALS, facts, WidgetLook(), palettes[0].colors(c), widgetFonts(c), WidgetShapes(Corners()),
                360f, 100f, 2f, 1f, 16f, { checkNotNull(c.getDrawable(it)).mutate() },
            ).image
            val pixels = IntArray(image.width * image.height)
            image.getPixels(pixels, 0, image.width, 0, 0, image.width, image.height)
            return pixels.toSet()
        }
        fun shade(name: String) = mealColors.first { it.name == name }.on(palettes[0].colors(c)).toArgb()
        val first = colorsOf(sample.d)
        for (name in listOf("gold", "green", "blue", "brown", "pink", "violet")) assertTrue(name, shade(name) in first)
        val chosen = colorsOf(sample.d.withMealLook(0, color = "red"))
        assertTrue(shade("red") in chosen && shade("gold") !in chosen)
    }
}
