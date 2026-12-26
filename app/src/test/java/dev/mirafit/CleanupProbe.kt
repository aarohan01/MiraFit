package dev.mirafit

// TESTING ONLY. Pictures of the screens that the code clean-up touches, to compare before and after. Never merge.

import androidx.compose.ui.semantics.*
import androidx.compose.ui.test.*
import java.time.LocalDate
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CleanupProbe : ReviewBase() {
    private val today = LocalDate.now()

    private fun first(m: SemanticsMatcher) = ui.onAllNodes(m).onFirst()
    private fun press(s: String) { first(hasText(s) and hasClickAction()).let { runCatching { ui.reveal(it) }; it.performClick() }; ui.waitForIdle() }
    private fun type(field: String, s: String) { first(hasSetTextAction() and hasText(field)).performTextInput(s); ui.waitForIdle() }
    private fun end() { runCatching { ui.onAllNodes(hasScrollAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)).onFirst()
        .performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 9000f) } }; ui.waitForIdle() }
    private fun add(food: String) { first(hasContentDescription("Add ", substring = true) and hasContentDescription(food, substring = true, ignoreCase = true)).performClick(); ui.waitForIdle() }
    private fun gone() { ui.mainClock.advanceTimeBy(15000); ui.waitForIdle() }

    private fun diary(): Diary {
        var d = seed().catalogUpdate()
        for (ago in 0L..20L) {
            val day = today.minusDays(ago)
            fun add(cat: Int, food: String, amount: Double, unit: String) { d = d.put(day.toString(), cat, Portion(food, amount, unit)) }
            add(0, "cup", 1.0, "cup"); add(0, "bowl", 1.0, "serving")
            if (ago > 0) { add(2, "gravy", 1.0, "serving"); add(2, "rice", 150.0, "g"); add(4, "atta", 60.0, "g"); add(4, "toor", 40.0, "g") }
        }
        return d.validate()
    }

    private fun tour(prefix: String, theme: Int? = null) {
        val p = "$prefix-clean"
        load(diary(), theme)
        step("diary") {
            icon("Select date"); snap("$p-01-calendar"); press("Today")
            icon("Change theme"); snap("$p-02-themes"); press("Done")
            icon("Previous day"); snap("$p-03-yesterday"); icon("Next day")
        }
        step("entry") {
            press("Protein oats"); snap("$p-05-entry"); press("Replace food"); snap("$p-06-replace"); press("Recent"); snap("$p-07-replace-recent")
            type("Search foods and recipes", "dal"); ui.waitForIdle(); snap("$p-08-replace-search"); icon("Clear search"); press("Frequent")
            add("apple"); snap("$p-09-replaced"); back()
        }
        step("add") {
            back(); icon("Add to Breakfast"); snap("$p-10-add"); press("Recipes"); snap("$p-11-add-recipes"); press("Favorites"); snap("$p-12-add-favorites"); press("Frequent")
            icon("Meal category"); snap("$p-13-meals"); press("Dinner"); snap("$p-14-dinner"); press(today.format(java.time.format.DateTimeFormatter.ofPattern("MMM d"))); snap("$p-15-day"); press("Today")
        }
        step("add-quick") {
            press("Quick add"); snap("$p-16-quick"); press("Repeat all of yesterday’s meals"); snap("$p-17-repeat"); press("Cancel")
            type("Description", "Biscuit"); type("Calories", "60"); snap("$p-18-quick-typed"); icon("Close"); snap("$p-19-quick-leave"); press("Discard")
        }
        step("add-search") {
            icon("Add to Breakfast"); type("Search foods and recipes", "rice"); snap("$p-20-search"); type("rice", "zzz"); snap("$p-21-nothing")
            press("New ingredient"); snap("$p-22-new"); type("Ingredient name", "Test"); icon("Back to foods"); snap("$p-23-new-leave"); press("Discard"); icon("Clear search")
        }
        step("add-two") {
            icon("Add Protein oats"); snap("$p-24-one"); end(); snap("$p-25-one-end"); icon("Deselect Protein oats"); snap("$p-26-none")
            icon("Add Protein oats"); type("Search foods and recipes", "apple"); snap("$p-27-review"); press("Review selected foods")
        }
        step("add-portion") { icon("Change Protein oats"); snap("$p-28-portion"); press("Remove food"); snap("$p-29-removed") }
        step("add-scan") { icon("Scan package"); snap("$p-30-scan"); back(); icon("Close"); if (shown("Discard")) press("Discard") }
        step("log") { icon("Add to Breakfast"); icon("Add Protein oats"); press("Log portion"); snap("$p-31-logged") }
        step("kitchen") {
            tab("Kitchen"); snap("$p-40-kitchen"); icon("Add to Kitchen"); snap("$p-41-kitchen-sheet")
        }
        step("recipe-new") {
            press("New recipe"); snap("$p-42-recipe-empty"); type("Name", "My curry"); snap("$p-43-recipe-named")
            press("Add ingredient"); snap("$p-44-pick"); press("Recipes"); snap("$p-45-pick-recipes"); press("Frequent"); type("Add ingredient", "atta"); snap("$p-46-pick-search")
            add("atta"); snap("$p-47-picked"); press("Review ingredients"); snap("$p-48-review")
        }
        step("recipe-nothing") { type("Add ingredient", "zzzz"); snap("$p-49-nothing"); press("New ingredient"); snap("$p-50-recipe-ingredient"); back(); icon("Clear search") }
        step("recipe-list") { press("Done"); snap("$p-51-list"); end(); snap("$p-52-list-end"); press("Total weight"); snap("$p-53-weight"); press("Done"); press("All nutrients"); snap("$p-54-nutrients"); press("Done") }
        step("recipe-quantity") { first(hasContentDescription("Change ", substring = true) and hasContentDescription("atta", substring = true, ignoreCase = true)).performClick(); ui.waitForIdle(); snap("$p-55-quantity"); press("Remove ingredient"); snap("$p-56-removed"); press("Undo"); snap("$p-57-back") }
        step("recipe-scan") { icon("Scan package"); snap("$p-58-scan"); back() }
        step("recipe-discard") { press("Discard"); snap("$p-59-discard"); press("Cancel"); back(); snap("$p-60-draft") }
        step("recipe-save") { press("My curry"); snap("$p-61-draft-open"); press("Save recipe"); ui.waitForIdle(); snap("$p-62-saved"); gone() }
        step("recipe-edit") {
            press("My curry"); snap("$p-63-recipe"); press("Edit"); snap("$p-64-edit"); back(); back()
            press("Chicken gravy • example"); snap("$p-65-gravy"); press("Edit"); snap("$p-66-gravy-edit"); end(); snap("$p-67-gravy-end"); back(); back()
        }
        step("food-copy") { press("Foods"); press("Whole Wheat Atta."); snap("$p-70-food"); press("Copy"); snap("$p-71-copy"); back(); back() }
        step("settings") {
            tab("Settings"); snap("$p-80-settings"); for (s in listOf("Privacy", "Version", "Meals", "Appearance")) { press(s); snap("$p-81-${s.lowercase()}"); end(); snap("$p-81-${s.lowercase()}-end"); back() }
        }
        step("charts") {
            tab("Reports"); snap("$p-90-health"); press("Week"); snap("$p-91-week"); end(); snap("$p-92-week-end")
            press("Nutrition"); snap("$p-93-nutrition"); icon("Previous reading"); snap("$p-94-previous"); press("Average"); snap("$p-95-average"); press("Actual"); snap("$p-96-only-average")
            end(); snap("$p-97-nutrition-end"); press("Custom"); snap("$p-98-custom")
        }
    }

    @Test fun dark() = tour("dark")
    @Test fun light() = tour("light", 6)
    @Test fun large() { waitFor("Breakfast"); RuntimeEnvironment.setFontScale(1.5f); tour("large"); RuntimeEnvironment.setFontScale(1f) }

    @Test
    @Config(qualifiers = "w280dp-h653dp-xhdpi")
    fun narrow() = tour("narrow")
}
