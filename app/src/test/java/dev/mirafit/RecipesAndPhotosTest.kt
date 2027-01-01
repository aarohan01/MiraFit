package dev.mirafit

import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

class RecipesInGramsTest {
    private val d = seed().catalogUpdate()

    @Test
    fun everyRecipeCanBeLoggedInGramsAndServingsAreNotOffered() {
        for (f in d.foods.filter { it.recipe }) {
            assertTrue(f.name, "g" in f.units && "oz" in f.units)
            assertTrue(f.name, f.unitChoices().none { it.startsWith("serving") })
            assertEquals("batch", f.unitChoices().last())
        }
        val gravy = d.food("gravy")
        assertEquals(listOf("g", "oz", "batch"), gravy.unitChoices())
        assertEquals(Portion("gravy", 100.0, "g"), gravy.standard())
        assertEquals(gravy.n.kcal / 6, d.calc(gravy.standard()).kcal, 1e-9)
        assertFalse(gravy.weightIsEstimated)
        // A recipe that people count keeps its own unit first.
        assertEquals(Portion("cup", 1.0, "cup"), d.food("cup").standard())
    }

    @Test
    fun aMissingRecipeWeightIsAddedUpWithMillilitersAsGrams() {
        val cup = d.food("cup")
        assertTrue(cup.weightIsEstimated)
        assertEquals(226.0, cup.units.getValue("g"), 1e-9)
        // Nothing to add up when an ingredient has neither a weight nor a volume.
        val pill = Food("pill", "Vitamin", Nutrition(5.0), mapOf("unit" to 1.0))
        val x = d.copy(foods = d.foods + pill)
        val mix = x.recipe("Mix", listOf(Portion("pill", 1.0, "unit"), Portion("milk", 100.0, "ml")), 1.0, "serving", null)
        val saved = (x.foods + mix).withRecipeWeights().last()
        assertEquals(setOf("serving", "batch"), saved.units.keys)
        assertEquals(listOf("batch"), saved.unitChoices())
        assertEquals(Portion(mix.key, 1.0, "batch"), saved.standard())
        assertEquals("1 recipe", saved.standard().shortLabel())
    }

    @Test
    fun oldServingEntriesStayAndTheNextOneIsInGrams() {
        val day = LocalDate.of(2026, 12, 20)
        val old = d.put(day.toString(), 2, Portion("gravy", 1.0, "serving"))
        val reopened = decode(encode(old)).catalogUpdate()
        assertEquals(old.log, reopened.log)
        val gravy = reopened.food("gravy")
        // Editing the old entry still shows its own unit.
        assertTrue("serving" in gravy.unitChoices("serving"))
        assertEquals(Portion("gravy", 300.0, "g"), reopened.suggestedPortion(gravy))
        assertEquals(Portion("gravy", 250.0, "g"), gravy.offered(Portion("gravy", 250.0, "g")))
    }

    @Test
    fun typedReadingsKeepTheSourceOfWhatStaysTheSame() {
        val day = LocalDate.of(2026, 12, 20)
        val synced = Reading(
            kg = 84.0, steps = 8000.0, active = 300.0, burn = 2300.0, source = "Health Connect",
            sleepMinutes = 420.0, sleepSource = "Zepp", weightSource = "VeSync", stepsSource = "Zepp",
            workoutCalories = 150.0, workoutSource = "Zepp",
        )
        val next = synced.typed(83.5, 8000.0, null, 2300.0, 420.0)
        assertEquals("Manual", next.weightSource)
        assertEquals("Zepp", next.stepsSource)
        assertEquals("Zepp", next.sleepSource)
        assertEquals("Health Connect", next.source)
        assertEquals(150.0, next.workoutCalories!!, 0.0)
        assertNull(next.active)
        val diary = d.withReadings(day, next)
        assertEquals(next, decode(encode(diary)).health.getValue(day.toString()))
        assertEquals(HealthSample(8000.0, day, "Zepp"), savedHealthSample(next, HealthMetric.STEPS, day))
        assertTrue(diary.withReadings(day, Reading()).health.isEmpty())
    }

    @Test
    fun chartSourcesNameEachAppOnce() {
        assertEquals("Source: Zepp", chartSources(listOf("Total" to "Zepp", "Active" to "Zepp")))
        assertEquals("Source: Zepp", chartSources(listOf("Total" to "Zepp", "Active" to null)))
        assertEquals("Sources: Zepp (total), Fitbit (active)",
            chartSources(listOf("Total" to "Zepp", "Active" to "Fitbit")))
        assertNull(chartSources(listOf("Total" to null)))
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FoodPicturesTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val app = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val folder
        get() = File(app.filesDir, "food-photos")

    @After
    fun reset() {
        draftPrefs(app).edit().clear().commit()
        ingredientDrafts(app).edit().clear().commit()
        folder.deleteRecursively()
        runBlocking(Dispatchers.IO) { LocalDb.open(app).snapshots().clearRows() }
    }

    private fun shown(s: String) = ui.onAllNodesWithText(s, substring = true).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(s: String) = ui.waitUntil(20000) { shown(s) }

    private fun tap(s: String) = ui.reveal(ui.onNodeWithText(s)).performClick()

    /** What is stored now. A new diary is stored with its first change. */
    private fun saved(): Diary =
        runBlocking(Dispatchers.IO) { LocalDb.open(app).snapshots().get() }?.let { decode(it.json) } ?: seed()

    private fun newRecipe() {
        ui.onNode(hasText("Kitchen") and hasClickAction()).performClick()
        ui.onNodeWithContentDescription("Add to Kitchen").performClick()
        ui.onNodeWithText("New recipe").performClick()
    }

    /** A wide picture, red on the left and right and green in the middle. */
    private fun picture(): Uri {
        val image = Bitmap.createBitmap(1200, 600, Bitmap.Config.ARGB_8888)
        android.graphics.Canvas(image).apply {
            drawColor(Color.RED)
            drawRect(300f, 0f, 900f, 600f, android.graphics.Paint().apply { color = Color.GREEN })
        }
        val file = File(app.cacheDir, "sample.png")
        file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return Uri.fromFile(file)
    }

    @Test
    fun aPhotoIsKeptSmallAndTravelsWithTheEncryptedBackup() {
        val icon = FoodPhotos.keep(app, picture())!!
        val id = photoId(icon)!!
        val file = folder.listFiles()!!.single()
        val kept = android.graphics.BitmapFactory.decodeFile(file.path)
        assertEquals(288, kept.width)
        assertEquals(288, kept.height)
        assertTrue(Color.green(kept.getPixel(4, 144)) > 200 && Color.red(kept.getPixel(4, 144)) < 80)

        val pass = "synthetic-photo-key"
        val diary = seed().catalogUpdate().withIcon("rice", icon).withIcon("egg", "egg")
        val photos = FoodPhotos.read(app, encode(diary))
        assertEquals(setOf(id), photos.keys)
        val bytes = backup(diary, pass, photos)
        val before = file.readBytes()
        file.delete()
        assertEquals(diary, restore(bytes, pass, seed()) { FoodPhotos.restore(app, it) })
        assertArrayEquals(before, file.readBytes())
        file.delete()
        assertEquals(diary, recoverDiaryBackup(bytes, pass, emptyMap()) { FoodPhotos.restore(app, it) })
        assertArrayEquals(before, file.readBytes())
        // Backups without photos still open.
        var found: Map<String, ByteArray>? = null
        assertEquals(diary, restore(backup(diary, pass), pass, seed()) { found = it })
        assertTrue(found!!.isEmpty())
    }

    @Test
    fun onlyUnusedOldPhotosAreRemoved() {
        val icons = List(3) { FoodPhotos.keep(app, picture())!! }
        val old = System.currentTimeMillis() - 3 * 86_400_000L
        fun file(icon: String) = File(folder, photoId(icon) + ".jpg")
        file(icons[0]).setLastModified(old)
        file(icons[1]).setLastModified(old)
        FoodPhotos.clean(app, listOf(encode(seed().withIcon("rice", icons[0]))))
        assertEquals(listOf(true, false, true), icons.map { file(it).exists() })
        // A damaged or missing picture is refused instead of saved.
        assertNull(FoodPhotos.keep(app, Uri.fromFile(File(app.cacheDir, "missing.png"))))
        assertNull(photoId("photo:../../etc"))
        assertNull(photoId("egg"))
    }

    @Test
    fun aNewRecipeStartsWithItsNameAndEnterGoesToTheIngredients() {
        waitFor("Breakfast")
        newRecipe()
        val name = ui.onNode(hasSetTextAction() and hasText("Recipe name"))
        name.assertIsFocused()
        name.performTextInput("Lemon rice")
        name.performImeAction()
        ui.onNode(hasSetTextAction() and hasText("Add ingredient")).assertIsFocused()
        ui.onNodeWithText("Done").performClick()
        // An existing recipe opens without the keyboard.
        ui.onNodeWithContentDescription("Back").performClick()
        ui.onNodeWithContentDescription("Actions for Chicken gravy • example").performScrollTo().performClick()
        ui.onNodeWithText("Edit").performClick()
        ui.onNode(hasSetTextAction() and hasText("Chicken gravy")).assertIsNotFocused()
    }

    @Test
    fun theIconCanBeChosenWhileCreatingAndChangedLater() {
        waitFor("Breakfast")
        newRecipe()
        ui.onNodeWithText("Recipe name").performTextInput("Test soup")
        ui.onNodeWithContentDescription("Change icon").performClick()
        waitFor("Icon or photo")
        assertTrue(shown("Take photo") && shown("Choose photo"))
        ui.onNodeWithContentDescription("Coffee").performClick()
        ui.waitUntil(20000) { !shown("Icon or photo") }
        ui.onNodeWithText("Add ingredient").performClick()
        ui.onNodeWithContentDescription("Add Egg. • Boiled.").performScrollTo().performClick()
        ui.onNodeWithText("Done").performClick()
        // It has an icon already, so nothing is asked.
        ui.onNodeWithText("Save recipe").performClick()
        waitFor("Recipe saved")
        assertEquals("coffee", saved().foods.last().icon)
        // The notice lies over the end of the page for a moment.
        ui.waitUntil(20000) { !shown("Recipe saved") }

        // The same for an ingredient that is already saved.
        ui.onNodeWithText("Foods").performClick()
        tap("Whole Wheat Atta.")
        ui.onNodeWithContentDescription("Change icon").performClick()
        waitFor("Icon or photo")
        ui.onNodeWithContentDescription("Leaf").performClick()
        ui.waitForSave { saved().food("atta").icon == "leaf" }
        ui.onNodeWithContentDescription("Change icon").performClick()
        ui.onNodeWithText("Use the automatic icon").performClick()
        ui.waitForSave { saved().food("atta").icon == null }
    }

    @Test
    fun aRecipeStartsLikeAnIngredient() {
        waitFor("Breakfast")
        newRecipe()
        fun top(label: String) =
            listOf(ui.onNodeWithContentDescription("Change icon"), ui.onNode(hasSetTextAction() and hasText(label)))
                .map { it.fetchSemanticsNode().boundsInRoot }.map { listOf(it.left, it.width, it.height) }
        val recipe = top("Recipe name")
        ui.onNodeWithContentDescription("Back").performClick()
        ui.onNodeWithContentDescription("Add to Kitchen").performClick()
        ui.onNodeWithText("New ingredient").performClick()
        waitFor("Ingredient name")
        assertEquals(top("Ingredient name"), recipe)
    }

    @Test
    fun aRecipeHasDetailsAndOtherNames() {
        waitFor("Breakfast")
        newRecipe()
        fun field(s: String) = ui.onNode(hasSetTextAction() and hasText(s))
        field("Recipe name").performTextInput("Milk tea")
        assertFalse(shown("Details"))
        ui.onNodeWithText("Add details, other names or a picture").performClick()
        // Enter goes from line to line, and then to the ingredients.
        field("Details, e.g. spicy, no sugar").assertIsFocused().performTextInput("ginger, no sugar")
        field("ginger, no sugar").performImeAction()
        field("Other names, e.g. masala chai").assertIsFocused().performTextInput("masala chai, adrak chai")
        field("masala chai, adrak chai").performImeAction()
        field("Add ingredient").assertIsFocused()
        ui.onNodeWithContentDescription("Add Egg. • Boiled.").performScrollTo().performClick()
        ui.onNodeWithText("Done").performClick()
        ui.onNodeWithText("Save recipe").performClick()
        waitFor("Recipe saved")
        val tea = saved().foods.last()
        assertEquals("Milk tea • Ginger, No sugar.", tea.name)
        assertEquals(listOf("Masala Chai", "Adrak Chai"), tea.otherNames)

        // Its page shows them, and editing starts with them in sight.
        ui.onNodeWithText("Milk tea").performScrollTo().performClick()
        waitFor("Also called Masala Chai and Adrak Chai")
        ui.onNodeWithText("Ginger, No sugar.").assertExists()
        ui.onNodeWithText("Edit").performScrollTo().performClick()
        waitFor("Save recipe")
        field("Milk tea").assertExists()
        field("Masala Chai, Adrak Chai").performTextReplacement("")
        field("Ginger, No sugar").performTextReplacement("strong")
        ui.onNodeWithText("Save recipe").performClick()
        ui.waitForSave { saved().latest(tea.key)?.name == "Milk tea • Strong." }
        assertNull(saved().latest(tea.key)!!.otherNames)
    }

    @Test
    fun aPhotoIsAnOptionInTheFormAndSavingAsksNothing() {
        waitFor("Breakfast")
        newRecipe()
        ui.onNodeWithText("Add details, other names or a picture").performClick()
        ui.onNodeWithText("Food picture (optional)").assertExists()
        ui.onNodeWithText("Add picture").performClick()
        waitFor("Icon or photo")
        assertTrue(shown("Take photo") && shown("Choose photo"))
        ui.onNodeWithContentDescription("Coffee").performClick()
        ui.waitUntil(20000) { !shown("Icon or photo") }
        ui.onNodeWithText("Add picture").performClick()
        ui.onNodeWithText("Use the automatic icon").performClick()
        ui.waitUntil(20000) { !shown("Icon or photo") }
        ui.onNodeWithText("Recipe name").performTextInput("Quiet recipe")
        ui.onNodeWithText("Add ingredient").performClick()
        ui.onNodeWithContentDescription("Add Egg. • Boiled.").performScrollTo().performClick()
        ui.onNodeWithText("Done").performClick()
        ui.onNodeWithText("Save recipe").performClick()
        waitFor("Recipe saved")
        assertEquals("Quiet recipe", saved().foods.last().name)
        assertNull(saved().foods.last().icon)
    }

    @Test
    fun anUnsavedRecipeIsSwipedAwayAndComesBackWithUndo() {
        waitFor("Breakfast")
        newRecipe()
        ui.onNodeWithText("Recipe name").performTextInput("Lemon rice")
        waitFor("Draft, not saved yet")
        ui.onNodeWithContentDescription("Back").performClick()
        waitFor("Not saved yet")
        // The words are narrower than the swipe, which counts anywhere on the row.
        ui.onNodeWithText("Lemon rice").pull()
        waitFor("Unsaved recipe deleted")
        assertFalse(shown("Lemon rice") || shown("Not saved yet"))
        assertTrue(draftPrefs(app).all.isEmpty())
        ui.onNodeWithText("Undo").performClick()
        waitFor("Lemon rice")
        ui.onNodeWithText("Continue").performClick()
        ui.onNodeWithText("Recipe name").assertTextContains("Lemon rice")
    }

    @Test
    fun anIngredientIsDeletedWithASwipeOrFromItsPage() {
        waitFor("Breakfast")
        ui.onNode(hasText("Kitchen") and hasClickAction()).performClick()
        ui.onNodeWithText("Foods").performClick()
        ui.reveal(ui.onNodeWithText("Whole Wheat Atta.")).pull()
        ui.confirmDelete("Whole Wheat Atta")
        waitFor("Ingredient deleted")
        assertFalse(shown("Whole Wheat Atta."))
        ui.onNodeWithText("Undo").performClick()
        waitFor("Whole Wheat Atta.")
        tap("Whole Wheat Atta.")
        tap("Delete ingredient")
        ui.confirmDelete("Whole Wheat Atta")
        waitFor("Ingredient deleted")
        assertTrue(saved().food("atta").deleted)
    }
}
