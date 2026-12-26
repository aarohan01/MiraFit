package dev.mirafit

// TESTING ONLY. Pictures of the scan and of the search. Never merge.

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.test.*
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FoodProbe : ReviewBase() {
    private val listed = PRODUCT

    private fun press(s: String) { ui.onAllNodes(hasText(s) and hasClickAction()).onFirst().performClick(); ui.waitForIdle() }

    private var view by mutableStateOf(listOf<Seen>())
    private var place by mutableStateOf(Alignment.BottomCenter)

    private fun tour(prefix: String, theme: Int? = null) {
        val drawn = BitmapFactory.decodeStream(javaClass.getResourceAsStream("/package.jpg")).asImageBitmap()
        packageCamera = { m, seen, _ ->
            val now = view
            LaunchedEffect(now) { now.forEach(seen) }
            Image(drawn, null, m, place, ContentScale.Crop)
        }
        shadowOf(ui.activity.application as android.app.Application).grantPermissions(android.Manifest.permission.CAMERA)
        load(seed().catalogUpdate(), theme)
        askForProduct = { listed }
        step("scan") {
            icon("Add to Breakfast"); snap("$prefix-1-add"); targets("Add food")
            view = emptyList(); icon("Scan package"); waitFor("Point at", true); snap("$prefix-2-scan"); targets("Scan package")
            place = Alignment.TopCenter; view = listOf(Seen.LabelNear); waitFor("Hold still", true); snap("$prefix-3-label")
            view = emptyList(); press("Type barcode"); snap("$prefix-4-typing"); press("Scan again")
            view = listOf(Seen.Code(CODE)); waitFor("Correct the numbers"); snap("$prefix-5-found"); back()
        }
        step("dishes") {
            load(seed().catalogUpdate(), theme); icon("Add to Breakfast")
            for ((i, q) in listOf("dal", "roti", "chicken", "aloo gobi").withIndex()) {
                ui.onNode(hasSetTextAction()).performTextReplacement(q); waitFor("Indian dishes", true); snap("$prefix-d$i-search")
            }
            ui.onNode(hasSetTextAction()).performTextReplacement("roti"); waitFor("Roti.", true)
        }
        step("refused") {
            shadowOf(ui.activity.application as android.app.Application).denyPermissions(android.Manifest.permission.CAMERA)
            view = emptyList(); icon("Scan package"); snap("$prefix-6-refused"); back()
            shadowOf(ui.activity.application as android.app.Application).grantPermissions(android.Manifest.permission.CAMERA)
        }
        step("kitchen") { load(seed().catalogUpdate(), theme); tab("Kitchen"); icon("Add to Kitchen"); snap("$prefix-a-kitchen") }
    }

    @Test fun ranks() {
        val read = java.io.File("src/main/assets/dishes.tsv").readLines().map(::fromDish)
        dishWords = read.associate { (f, w) -> f.key to w }
        val all = read.map { it.first } + java.io.File("src/main/assets/usda.tsv").readLines().map(::fromUSDA)
        for (q in listOf("dal", "daal", "toor dal", "roti", "chapati", "chole", "rajma", "aloo", "aloo gobi", "paneer", "chicken", "curry", "rice", "biryani", "naan", "tea", "chai", "butter", "ghee", "bread", "potato", "yogurt", "dahi", "lassi", "poha", "pav", "tikka", "butter chicken", "sabzi", "gulab", "cheese", "spinach", "lentils")) {
            val g = groupFoodSearch(emptyList(), all.matched(q), q)
            println("PROBE| RANK $q first=${g.dishesFirst} dishes ${g.dishes.size}: ${g.dishes.take(4).map { it.name }} usda ${g.usda.size}: ${g.usda.take(2).map { it.name }}")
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
