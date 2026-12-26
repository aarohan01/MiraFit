package dev.mirafit

// TESTING ONLY. Pictures of the scan and of the search. Never merge.

import androidx.compose.ui.test.*
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FoodProbe : ReviewBase() {
    private val listed = PRODUCT

    private fun press(s: String) { ui.onAllNodes(hasText(s) and hasClickAction()).onFirst().performClick(); ui.waitForIdle() }

    private fun tour(prefix: String, theme: Int? = null) {
        load(seed().catalogUpdate(), theme)
        scanBarcode = { CODE }
        step("found") {
            icon("Add to Breakfast"); snap("$prefix-1-add"); targets("Add food")
            askForProduct = { listed }
            icon("Scan barcode"); waitFor("Correct the numbers"); snap("$prefix-2-found"); targets("Found")
            press("Select food"); snap("$prefix-3-selected")
        }
        step("correct") { icon("Scan barcode"); waitFor("in your Kitchen", true); snap("$prefix-4-known"); back(); press("Close"); }
        step("unknown") {
            load(seed().catalogUpdate(), theme); icon("Add to Breakfast"); askForProduct = { null }
            icon("Scan barcode"); waitFor("Not listed yet"); snap("$prefix-5-unknown"); tap("Type another number"); snap("$prefix-6-typing"); back()
            askForProduct = { throw java.io.IOException() }; icon("Scan barcode"); waitFor("No connection"); snap("$prefix-7-offline"); back()
        }
        step("choice") {
            scanAsSheet = true; ui.onNodeWithText("Search foods and recipes").performClick(); snap("$prefix-8-one-icon"); icon("Scan label"); snap("$prefix-9-sheet"); scanAsSheet = false
        }
        step("kitchen") {
            load(seed().catalogUpdate(), theme); tab("Kitchen"); icon("Add to Kitchen"); snap("$prefix-a-kitchen"); askForProduct = { listed }
            tap("Scan barcode"); waitFor("Save ingredient"); snap("$prefix-b-kitchen-found")
        }
    }

    @Test fun dark() = tour("dark")
    @Test fun light() = tour("light", 6)
    @Test fun large() { waitFor("Breakfast"); RuntimeEnvironment.setFontScale(1.5f); tour("large"); RuntimeEnvironment.setFontScale(1f) }
}

// As Open Food Facts listed it on 2026-12-25 (ODbL).
private const val CODE = "8901719134845"
private const val PRODUCT = """{"code":"8901719134845","status":1,"product":{"product_name":"Parle-G Biscuit","brands":"Parle","quantity":"45gm",
"serving_size":"15 g","serving_quantity":15,"serving_quantity_unit":"g","nutriments":{"energy-kcal_100g":448,"proteins_100g":7,"carbohydrates_100g":78.4,"fat_100g":11.8,"fiber_100g":0.7}}}"""
