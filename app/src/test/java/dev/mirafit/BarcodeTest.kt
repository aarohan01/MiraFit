package dev.mirafit

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

/** Reading barcodes, and what Open Food Facts answers about them. The products here are made up. */
class BarcodeTest {
    private val asked = askForProduct

    @After
    fun reset() {
        askForProduct = asked
    }

    private fun answer(nutriments: String, more: String = "", name: String = "Acme Masala Oats", brand: String = "Acme, Acme Foods") =
        """{"code":"8901234567890","status":1,"product":{"product_name":"$name","brands":"$brand",$more"nutriments":{$nutriments}}}"""

    private val full = """"energy-kcal_100g":390,"energy_100g":1632,"proteins_100g":11.5,"carbohydrates_100g":65,"fat_100g":"8.2","fiber_100g":9"""

    private fun read(json: String) = readProduct("8901234567890", json)!!

    @Test
    fun aNumberCountsOnlyWhenItsLastDigitFits() {
        assertEquals("8901234567890", productCode("8901234567890"))
        assertEquals("8901234567890", productCode(" 890-1234 567890 "))
        assertNull(productCode("8901234567891"))
        assertNull(productCode("8901234567809"))
        assertNull(productCode("0000000000000"))
        assertNull(productCode("https://example.org"))
        assertNull(productCode("٨٩٠١٢٣٤٥٦٧٨٩٠"))
        assertNull(productCode(""))
    }

    @Test
    fun theSameProductHasOneNumberHoweverItIsRead() {
        assertEquals("0036000291452", productCode("036000291452"))
        assertEquals("0036000291452", productCode("0036000291452"))
        assertEquals("96385074", productCode("96385074"))
        // Short codes from the United States leave zeros out.
        assertEquals("0042100005264", productCode("04252614", short = true))
        assertNull(productCode("04252613", short = true))
    }

    @Test
    fun aProductBringsItsNameNumbersAndSource() {
        val p = read(answer(full, """"serving_quantity":"40","serving_size":"40 g","""))
        val f = p.food!!
        assertEquals("Masala Oats. Acme.", f.name)
        assertEquals(Nutrition(390.0, 11.5, 65.0, 8.2, 9.0), f.n)
        assertEquals("g", f.units.keys.first())
        assertEquals("Open Food Facts · 8901234567890", f.note)
        assertEquals("8901234567890", f.barcode)
        assertEquals(156.0, f.firstPortion().of(f).kcal, 1e-9)
        assertNull(p.doubt)
    }

    @Test
    fun aDrinkIsMeasuredInMilliliters() {
        assertEquals("ml", read(answer(full, """"quantity":"1 L",""")).food!!.units.keys.first())
        assertEquals("ml", read(answer(full, """"quantity":"200 g","product_quantity_unit":"ml",""")).food!!.units.keys.first())
        assertEquals("ml", read(answer(full, """"quantity":"600 ml","serving_quantity":"200","serving_quantity_unit":"g",""")).food!!.units.keys.first())
        assertEquals("g", read(answer(full, """"quantity":"850 g","serving_size":"15 ml",""")).food!!.units.keys.first())
        assertEquals("g", read(answer(full, """"quantity":"1 Laddu 40 g",""")).food!!.units.keys.first())
    }

    @Test
    fun whatIsNotListedStaysUnknown() {
        val f = read(answer(""""energy-kcal_100g":390,"carbohydrates_100g":65""")).food!!
        assertNull(f.n.knownProtein)
        assertEquals(65.0, f.n.knownCarbs!!, 0.0)
        assertNull(f.n.knownFat)
        assertNull(f.n.fiber)
        assertEquals(1.0, f.standard().amount / 100, 0.0)
    }

    @Test
    fun kilojoulesAreCalories() =
        assertEquals(100.0, read(answer(""""energy_100g":418.4""")).food!!.n.kcal, 1e-9)

    @Test
    fun numbersThatCantBeRightAreNotUsed() {
        assertEquals(Doubt.NO_NUMBERS, read(answer("")).doubt)
        assertNull(read(answer("")).food)
        assertEquals("Masala Oats", read(answer("")).title.main)
        assertEquals(Doubt.IMPOSSIBLE, read(answer(""""energy-kcal_100g":1632""")).doubt)
        assertEquals(Doubt.IMPOSSIBLE, read(answer(""""energy-kcal_100g":390,"proteins_100g":50,"carbohydrates_100g":65""")).doubt)
        assertEquals(Doubt.NO_NUMBERS, read(answer(""""energy-kcal_100g":-5""")).doubt)
        val uneven = read(answer(""""energy-kcal_100g":39,"proteins_100g":11,"carbohydrates_100g":65,"fat_100g":8"""))
        assertEquals(Doubt.UNEVEN, uneven.doubt)
        assertNotNull(uneven.food)
    }

    @Test
    fun aNameCantBreakTheParts() {
        val f = read(answer(full, name = "Dr. Oats • 5. Grain", brand = "")).food!!
        assertEquals("Dr Oats 5 Grain.", f.name)
        assertEquals("Product 8901234567890.", read(answer(full, name = "", brand = "")).food!!.name)
        assertEquals("Product 8901234567890.", read(answer(full, name = "8901234567890", brand = "")).food!!.name)
        assertEquals("Maggi.", read(answer(full, name = "maggi", brand = "Maggi")).food!!.name)
    }

    @Test
    fun aProductThatIsNotListed() = runBlocking {
        askForProduct = { null }
        assertNull(findProduct("8901234567890"))
        askForProduct = { """{"status":0}""" }
        assertNull(findProduct("8901234567890"))
        askForProduct = { "<html>" }
        assertThrows(ProductsBusy::class.java) { runBlocking { findProduct("8901234567890") } }
        Unit
    }

    @Test
    fun aBarcodeLeadsToTheFoodInKitchenAlsoAfterAnEdit() {
        val food = read(answer(full)).food!!
        val d = seed().copy(foods = seed().foods + food)
        assertEquals(food.key, d.withBarcode("8901234567890")!!.key)
        assertNull(d.withBarcode("0036000291452"))
        val forms = ServingForms(food)
        assertFalse(forms.changed)
        val renamed = d.editIngredient(food, food.copy(key = id(), name = "Oats."))
        assertEquals("Oats.", renamed.withBarcode("8901234567890")!!.name)
        val next = d.editIngredient(food, food.copy(key = id(), n = food.n.copy(kcal = 400.0)))
        assertEquals(400.0, next.withBarcode("8901234567890")!!.n.kcal, 0.0)
        assertEquals(400.0, openDiaryAgain(next).withBarcode("8901234567890")!!.n.kcal, 0.0)
    }

    private fun openDiaryAgain(d: Diary) = decode(encode(d))
}
