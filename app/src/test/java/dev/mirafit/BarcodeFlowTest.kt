package dev.mirafit

import android.Manifest.permission.CAMERA
import android.app.Application
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Scanning a package from Add food, Kitchen, and a recipe. The product is made up, and nothing goes online. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BarcodeFlowTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private val code = "8901234567890"
    private val listed =
        """{"product":{"product_name":"Masala Oats","brands":"Acme","quantity":"400 g","serving_quantity":40,"nutriments":
            {"energy-kcal_100g":390,"proteins_100g":11.5,"carbohydrates_100g":65,"fat_100g":8.2,"fiber_100g":9}}}"""
    private val camera = packageCamera
    /** What the camera sees, one after the other. Null when it can't be opened. */
    private var view by mutableStateOf<List<Seen>?>(listOf(Seen.Code(code)))
    private val asked = askForProduct
    private val questions = mutableListOf<String>()

    @Before
    fun start() {
        packageCamera = { _, seen, failed ->
            val now = view
            LaunchedEffect(now) { now?.forEach(seen) ?: failed() }
        }
        shadowOf(ui.activity.application as Application).grantPermissions(CAMERA)
        answers { listed }
        waitFor("Breakfast")
    }

    @After
    fun reset() {
        packageCamera = camera
        askForProduct = asked
        val app = ui.activity.applicationContext
        draftPrefs(app).edit().clear().commit()
        runBlocking(Dispatchers.IO) { LocalDb.open(app).snapshots().clearRows() }
    }

    private fun answers(answer: () -> String?) {
        askForProduct = {
            questions += it
            answer()
        }
    }

    private fun shown(s: String) = ui.onAllNodesWithText(s, substring = true).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(s: String) = ui.waitUntil(20000) { shown(s) }

    private fun tap(s: String) {
        ui.onAllNodes(hasText(s) and hasClickAction()).onLast().performSemanticsAction(SemanticsActions.OnClick)
        ui.waitForIdle()
    }

    private fun icon(s: String) {
        ui.onAllNodesWithContentDescription(s).onFirst().performSemanticsAction(SemanticsActions.OnClick)
        ui.waitForIdle()
    }

    private fun saved(): Diary? {
        val app = ui.activity.applicationContext
        return runBlocking(Dispatchers.IO) { LocalDb.open(app).snapshots().get() }?.let { decode(it.json) }
    }

    /** The ingredient with the barcode, once it is saved. */
    private fun savedFood(): Food {
        ui.waitForSave { saved()?.withBarcode(code) != null }
        return saved()!!.withBarcode(code)!!
    }

    private fun kitchen() = ui.onAllNodes(hasText("Kitchen") and hasClickAction()).onFirst().performClick().let { ui.waitForIdle() }

    @Test
    fun aProductIsLoggedAndFoundInKitchenTheNextTime() {
        icon("Add to Breakfast")
        icon("Scan package")
        waitFor("Masala Oats. Acme.")
        assertTrue(ui.runOnIdle { ui.activity.lastFelt(Feel.DONE) })
        assertTrue(shown("A serving is 40 g."))
        assertTrue(shown("156 kcal"))
        tap("Select food")
        tap("Log portion")
        val food = savedFood()
        assertEquals(156.0, saved()!!.log.last().n.kcal, 1e-9)
        assertFalse(food.catalogOnly)
        kitchen()
        icon("Add to Kitchen")
        tap("Scan package")
        waitFor("Open Food Facts · $code")
        assertEquals(listOf(code), questions)
    }

    @Test
    fun aProductThatIsNotListedIsTypedOnceAndKnownAfterwards() {
        answers { null }
        kitchen()
        icon("Add to Kitchen")
        tap("Scan package")
        waitFor("Not listed yet")
        assertTrue(ui.runOnIdle { ui.activity.lastFelt(Feel.FAILED) })
        tap("Type the numbers")
        ui.onNode(hasSetTextAction() and hasText("Ingredient name")).performTextInput("Oats from the market")
        tap("Weight")
        for ((field, value) in listOf("Calories (kcal)" to "400", "Protein (g)" to "11", "Carbs (g)" to "66", "Fat (g)" to "8"))
            ui.onNode(hasSetTextAction() and hasText(field)).performScrollTo().performTextInput(value)
        tap("Save")
        tap("Save ingredient")
        assertEquals("Package label", savedFood().note)
        icon("Add to Kitchen")
        tap("Scan package")
        waitFor("Oats From The Market.")
        assertEquals(listOf(code), questions)
    }

    @Test
    fun withoutInternetNothingIsLostAndItCanBeTriedAgain() {
        answers { throw IOException() }
        icon("Add to Breakfast")
        icon("Scan package")
        waitFor("No connection")
        assertTrue(ui.runOnIdle { ui.activity.lastFelt(Feel.FAILED) })
        answers { throw ProductsBusy() }
        tap("Try again")
        waitFor("isn’t answering")
        answers { listed }
        tap("Try again")
        waitFor("Masala Oats. Acme.")
        assertEquals(3, questions.size)
    }

    @Test
    fun aNumberCanBeTypedAndIsCheckedFirst() {
        view = emptyList()
        icon("Add to Breakfast")
        icon("Scan package")
        waitFor("Point at the barcode or the nutrition label.")
        tap("Type barcode")
        val field = ui.onNode(hasSetTextAction() and hasText("Number below the barcode"))
        field.performTextInput("8901234567891")
        assertTrue(shown("One of the digits isn’t right."))
        assertTrue(questions.isEmpty())
        field.performTextReplacement(code)
        tap("Look up")
        waitFor("Masala Oats. Acme.")
    }

    @Test
    fun aLabelInViewOpensTheLabelScan() {
        view = listOf(Seen.LabelNear)
        icon("Add to Breakfast")
        icon("Scan package")
        waitFor("Nutrition label found. Hold still.")
        view = listOf(Seen.LabelNear, Seen.Label, Seen.Label)
        waitFor("New ingredient")
        waitFor("Nutrition facts")
        assertTrue(ui.runOnIdle { ui.activity.lastFelt(Feel.DONE) })
        assertTrue(questions.isEmpty())
    }

    @Test
    fun aLabelInViewOpensTheLabelScanInKitchen() {
        view = listOf(Seen.Label)
        kitchen()
        icon("Add to Kitchen")
        tap("Scan package")
        waitFor("New ingredient")
        waitFor("Nutrition facts")
    }

    @Test
    fun theSameBarcodeSeenAgainIsLookedUpOnce() {
        view = List(3) { Seen.Code(code) }
        icon("Add to Breakfast")
        icon("Scan package")
        waitFor("Masala Oats. Acme.")
        assertEquals(listOf(code), questions)
        // The camera opens anew.
        view = emptyList()
        tap("Scan again")
        waitFor("Point at the barcode or the nutrition label.")
    }

    @Test
    fun aCameraThatDoesNotOpenLeavesTheOtherWays() {
        view = null
        icon("Add to Breakfast")
        icon("Scan package")
        waitFor("The camera didn’t open")
        assertTrue(shown("Scan label"))
        view = listOf(Seen.Code(code))
        tap("Try again")
        waitFor("Masala Oats. Acme.")
    }

    @Test
    fun withoutTheCameraAPackageCanStillBeAdded() {
        shadowOf(ui.activity.application as Application).denyPermissions(CAMERA)
        icon("Add to Breakfast")
        icon("Scan package")
        waitFor("Type barcode")
        assertFalse(shown("Point at the barcode"))
        assertTrue(questions.isEmpty())
        tap("Scan label")
        waitFor("New ingredient")
    }

    @Test
    fun correctedNumbersAreNoLongerThoseOfTheList() {
        kitchen()
        icon("Add to Kitchen")
        tap("Scan package")
        waitFor("Save ingredient")
        tap("100 g")
        ui.onNode(hasSetTextAction() and hasText("Protein (g)")).performScrollTo().performTextReplacement("12")
        tap("Save")
        tap("Save ingredient")
        val food = savedFood()
        assertEquals("Open Food Facts · $code · edited", food.note)
        assertEquals(12.0, food.n.protein, 0.0)
        assertEquals(156.0, food.firstPortion().of(food).kcal, 1e-6)
    }

    @Test
    fun aProductGoesIntoARecipe() {
        kitchen()
        icon("Add to Kitchen")
        tap("New recipe")
        icon("Scan package")
        waitFor("Masala Oats. Acme.")
        tap("Add ingredient")
        waitFor("1 serving")
        assertTrue(shown("156 kcal"))
    }
}
