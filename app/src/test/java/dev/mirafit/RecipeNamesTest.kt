package dev.mirafit

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Details and other names of recipes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RecipeNamesTest {
    private val c get() = RuntimeEnvironment.getApplication()
    private val today = LocalDate.of(2027, 1, 1)

    /** A diary with Milk Tea, a recipe with details and two other names. */
    private val d = seed().let { d ->
        val tea =
            d.recipe(recipeName("Milk Tea", "ginger, no sugar"), listOf(d.food("milk").standard()), 1.0, "serving", 200.0, "tea")
                .copy(otherNames = listOf("Masala Chai", "Adrak Chai"))
        d.copy(foods = d.foods + tea).validate()
    }
    private val tea = d.food("tea")

    private fun Diary.recipeNow() = latest("tea")!!

    @Test
    fun detailsAreKeptInTheName() {
        assertEquals("Milk Tea • Ginger, No sugar.", tea.name)
        assertEquals(FoodTitle("Milk Tea", "", "Ginger, No sugar"), recipeTitle(tea.name))
        assertEquals("Milk Tea", recipeName(" Milk Tea ", " , "))
        // A recipe has no brand, so a point in its name stays where it is.
        assertEquals(FoodTitle("Dr. Oat's bowl"), recipeTitle("Dr. Oat's bowl"))
        assertEquals("Tikka", d.foods.first { it.recipe && it.name == "Tikka • example" }.titleLine)
        assertEquals("Milk Tea", tea.titleLine)
        assertEquals(d, decode(encode(d)))
    }

    @Test
    fun aRecipeIsFoundByItsDetailsAndOtherNames() {
        for (q in listOf("milk tea", "ginger tea", "masala chai", "adrak", "masala chai ginger"))
            assertTrue(q, d.foods.matched(q).contains(tea))
        fun found(q: String) = SearchRow(tea).foundAs(tokens(q))
        assertEquals("Adrak Chai", found("adrak"))
        assertEquals("Masala Chai", found("masala ginger"))
        assertNull(found("milk tea"))
    }

    @Test
    fun theDetailsDontChooseThePicture() {
        assertEquals(foodIcon("Milk shake", true), foodIcon("Milk shake • With coffee.", true))
        assertEquals(foodIcon("Coffee", true), foodIcon("Coffee • Cold.", true))
    }

    @Test
    fun anEditedIngredientLeavesTheNamesAlone() {
        val milk = d.food("milk")
        val next = d.editIngredient(milk, milk.copy(key = id(), n = milk.n * 1.1))
        assertNotEquals("tea", next.recipeNow().key)
        assertEquals(tea.name, next.recipeNow().name)
        assertEquals(tea.otherNames, next.recipeNow().otherNames)
    }

    @Test
    fun aRecipeBackFromTrashKeepsItsNames() {
        val milk = d.food("milk")
        val trashed = d.trashFood("tea", today)
        val edited = trashed.editIngredient(milk, milk.copy(key = id(), n = milk.n * 1.1))
        val next = edited.restore(edited.trash!!.single())
        assertNotEquals("tea", next.recipeNow().key)
        assertEquals(tea.name, next.recipeNow().name)
        assertEquals(tea.otherNames, next.recipeNow().otherNames)
    }

    @Test
    fun aDraftHoldsTheNamesApart() {
        val start = startingDraft(tea, true)
        assertEquals(listOf("Milk Tea", "Ginger, No sugar", "Masala Chai, Adrak Chai"), listOf(start.name, start.details, start.others))
        assertEquals("Milk Tea copy", startingDraft(tea, false).name)
        assertFalse(start.differsFrom(start))
        assertTrue(start.copy(details = "ginger").differsFrom(start))
        assertTrue(start.copy(others = "").differsFrom(start))
        writeDraft(c, "tea", start)
        assertEquals(start, readDraft(c, "tea", d))
    }

    @Test
    fun aDraftOfAnEarlierVersionStillOpens() {
        // Until 0.7.11 a draft had the details in its name, and nothing about other names.
        draftPrefs(c).edit().putString("tea", """{"name":"Milk Tea • Ginger.","count":"1","weight":"","parts":[],"foods":[]}""").commit()
        val draft = readDraft(c, "tea", d)!!
        assertEquals("Milk Tea", draft.name)
        assertEquals("Ginger", draft.details)
        assertEquals("", draft.others.orEmpty())
    }
}
