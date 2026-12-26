package dev.mirafit

import org.junit.Assert.*
import org.junit.Test

/** How the camera tells a barcode from a nutrition label. */
class PackageWatchTest {
    private val code = "8901234567890"
    private val label = "Nutritional information per 100 g\nEnergy 390 kcal\nProtein 11.5 g\nCarbohydrate 65 g\nFat 8.2 g"

    @Test
    fun aBarcodeCountsOnceItIsReadTwice() {
        val watch = PackageWatch()
        assertEquals(Seen.Nothing, watch.saw(code, "", 0))
        assertEquals(Seen.Nothing, watch.saw(null, "", 100))
        assertEquals(Seen.Code(code), watch.saw(code, "", 200))
    }

    @Test
    fun twoDifferentReadingsAreNotTrusted() {
        val watch = PackageWatch()
        watch.saw("96385074", "", 0)
        assertEquals(Seen.Nothing, watch.saw(code, "", 100))
        assertEquals(Seen.Code(code), watch.saw(code, "", 200))
    }

    @Test
    fun aLabelCountsAfterItWasHeld() {
        val watch = PackageWatch()
        assertEquals(Seen.LabelNear, watch.saw(null, label, 1000))
        assertEquals(Seen.LabelNear, watch.saw(null, "", 1300))
        assertEquals(Seen.LabelNear, watch.saw(null, label, 2000))
        assertEquals(Seen.Label, watch.saw(null, label, 2500))
    }

    @Test
    fun aLabelThatPassesByDoesNotCount() {
        val watch = PackageWatch()
        watch.saw(null, label, 1000)
        assertEquals(Seen.Nothing, watch.saw(null, "", 1600))
        assertEquals(Seen.LabelNear, watch.saw(null, label, 2600))
    }

    @Test
    fun aBarcodeBesideTheLabelWins() {
        val watch = PackageWatch()
        watch.saw(null, label, 0)
        assertEquals(Seen.Nothing, watch.saw(code, "", 1400))
        assertEquals(Seen.LabelNear, watch.saw(null, label, 1600))
        assertEquals(Seen.Code(code), watch.saw(code, "", 1700))
    }

    @Test
    fun onlyANutritionLabelLooksLikeOne() {
        assertTrue(looksLikeLabel(label))
        assertTrue(looksLikeLabel("Nutrition Facts\nCalories 80\nTotal Fat 0g\nTotal Carbohydrate 7g"))
        assertFalse(looksLikeLabel("Ingredients: sugar, palm fat, whey protein, dietary fibre, salt"))
        assertFalse(looksLikeLabel("High protein. Low fat. Ready in 2 minutes"))
        assertFalse(looksLikeLabel(""))
    }
}
