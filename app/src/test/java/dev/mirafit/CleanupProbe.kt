package dev.mirafit

// TESTING ONLY. Pictures of the screens that the code clean-up touches, to compare before and after. Never merge.

import androidx.compose.ui.semantics.*
import androidx.compose.ui.test.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CleanupProbe(private val look: String) : ReviewBase() {
    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun looks() = listOf(arrayOf<Any>("dark"), arrayOf<Any>("light"), arrayOf<Any>("large"), arrayOf<Any>("narrow"))
    }

    private val today = LocalDate.now()
    private var last = ""

    private fun act(what: String, m: SemanticsMatcher) {
        last = what
        ui.onAllNodes(m).onFirst().let { runCatching { ui.reveal(it) }; it.performClick() }
        ui.waitForIdle()
    }
    private fun press(s: String) = act("press $s", hasText(s) and hasClickAction())
    private fun answer(s: String) { last = "answer $s"; ui.onAllNodes(hasText(s) and hasClickAction()).onLast().performClick(); ui.waitForIdle() }
    /** Saving goes on in the background, and then the page [s] closes. */
    private fun left(s: String) { ui.waitUntil(20000) { !shown(s) }; ui.waitForIdle() }
    private fun sign(s: String) = act("sign $s", hasContentDescription(s))
    private fun signs(vararg s: String) = act("signs ${s.joinToString()}", s.map { hasContentDescription(it, substring = true, ignoreCase = true) }.reduce { a, b -> a and b })
    private fun type(field: String, s: String) { last = "type $field"; ui.onAllNodes(hasSetTextAction() and hasText(field)).onFirst().performTextInput(s); ui.waitForIdle(); ui.waitUntil(20000) { !shown("Searching USDA…") }; ui.waitForIdle() }
    private fun end() { runCatching { ui.onAllNodes(hasScrollAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)).onFirst()
        .performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 9000f) } }; ui.waitForIdle() }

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

    /** Starts from the open Diary each time, so a step that fails doesn't spoil the ones after it. */
    private fun part(name: String, body: () -> Unit) {
        last = "load"
        draftPrefs(ui.activity.applicationContext).edit().clear().commit()
        val at = System.currentTimeMillis()
        val c = ui.activity.applicationContext
        if (look == "light") c.getSharedPreferences("appearance", 0).edit().putInt("theme", 0).putInt("dayPalette", 6).commit()
        kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) { LocalDb.open(c).snapshots().save(Snapshot(json = encode(diary()))) }
        ui.activityRule.scenario.recreate()
        waitFor("Breakfast")
        ui.waitForIdle()
        step("$look $name") { runCatching(body).onFailure { throw IllegalStateException("after $last: ${it.message?.take(60)}") } }
        println("PART $look $name ${System.currentTimeMillis() - at} ms")
    }

    private fun shot(name: String) = snap("$look-clean-$name")

    private fun look(body: () -> Unit) {
        waitFor("Breakfast")
        if (look == "large") RuntimeEnvironment.setFontScale(1.5f)
        if (look == "narrow") RuntimeEnvironment.setQualifiers("+w280dp-h653dp")
        try { body() } finally { RuntimeEnvironment.setFontScale(1f) }
    }

    @Test
    fun diaryAndAdd() = look {
        part("sheets") {
            shot("00-diary"); sign("Select date"); shot("01-calendar")
        }
        part("today") { sign("Select date"); press("Today"); shot("02-today") }
        part("themes") { sign("Change theme"); shot("03-themes"); press("Done"); shot("04-back") }
        part("yesterday") { sign(today.minusDays(1).toString()); shot("05-yesterday") }
        part("entry") { press("Protein oats"); shot("06-entry"); press("Replace food"); shot("07-replace"); press("Recent"); shot("08-replace-recent")
            type("Search foods and recipes", "dal"); shot("09-replace-search"); back(); shot("10-entry-again"); back(); shot("11-diary-again") }
        part("add") { sign("Add to Breakfast"); shot("12-add"); press("Recipes"); shot("13-add-recipes"); press("Favorites"); shot("14-add-favorites"); press("Recent"); shot("15-add-recent") }
        part("add-meal") { sign("Add food"); shot("16-plus"); sign("Meal category"); shot("17-meals"); press("Dinner"); shot("18-dinner") }
        part("add-day") { sign("Add food"); press(today.format(DateTimeFormatter.ofPattern("MMM d"))); shot("19-day") }
        part("quick") { sign("Add food"); press("Quick add"); shot("20-quick"); type("Description", "Biscuit"); type("Calories", "60"); shot("21-quick-typed"); sign("Close"); shot("22-quick-leave"); answer("Discard"); shot("23-quick-left") }
        part("quick-log") { press("Quick add"); shot("24-quick"); type("Calories", "60"); press("Add to diary"); left("Description"); shot("25-quick-logged") }
        part("repeat") { sign("Add food"); press("Quick add"); press("Repeat all of yesterday’s meals"); shot("26-repeated"); answer("Repeat"); left("Description"); shot("26-repeated-all"); press("Undo"); ui.waitUntil(20000) { !shown("Undo") }; shot("26-undone") }
        part("search") { sign("Add to Breakfast"); type("Search foods and recipes", "rice"); shot("27-search"); sign("Clear search"); shot("28-cleared"); type("Search foods and recipes", "zzz"); shot("29-nothing") }
        part("new") { sign("Add to Breakfast"); type("Search foods and recipes", "zzz"); press("New ingredient"); shot("30-new"); type("Ingredient name", "Test"); shot("31-new-typed"); sign("Back to foods"); shot("32-new-leave") }
        part("select") { sign("Add to Breakfast"); signs("Add ", "Protein oats"); shot("33-one"); end(); shot("34-one-end"); signs("Deselect", "Protein oats"); shot("35-none") }
        part("review") { sign("Add to Breakfast"); signs("Add ", "Protein oats"); type("Search foods and recipes", "apple"); shot("36-review"); signs("Add ", "Apple"); shot("37-two"); press("Review selected foods"); shot("38-reviewed"); sign("Close"); shot("39-leave") }
        part("portion") { sign("Add to Breakfast"); signs("Add ", "Protein oats"); signs("Change ", "Protein oats"); shot("40-portion"); press("Remove food"); shot("41-removed") }
        part("portion-new") { sign("Add to Breakfast"); signs("Change ", "Protein oats"); shot("42-portion-new"); press("Select food"); shot("43-selected") }
        part("scan") { sign("Add to Breakfast"); sign("Scan package"); shot("44-scan"); back(); shot("45-scan-back") }
        part("log") { sign("Add to Breakfast"); signs("Add ", "Protein oats"); press("Log portion"); left("Add food"); shot("46-logged") }
    }

    @Test
    fun recipes() = look {
        part("kitchen") { tab("Kitchen"); shot("50-kitchen"); sign("Add to Kitchen"); shot("51-kitchen-sheet"); press("New ingredient"); shot("52-ingredient") }
        part("recipe-new") {
            tab("Kitchen"); sign("Add to Kitchen"); press("New recipe"); shot("53-recipe-empty"); type("Name", "My curry"); shot("54-recipe-named")
            press("Add ingredient"); shot("55-pick"); press("Recipes"); shot("56-pick-recipes"); press("Frequent"); type("Add ingredient", "atta"); shot("57-pick-search")
            signs("Add ", "atta"); shot("58-picked"); press("Review ingredients"); shot("59-review"); press("Done"); shot("60-list"); end(); shot("61-list-end")
            back(); shot("62-draft"); press("Continue"); shot("63-draft-open"); press("Save recipe"); left("Build recipe"); shot("64-saved"); press("Undo"); ui.waitUntil(20000) { !shown("Undo") }; shot("64-undone")
        }
        part("recipe-nothing") { tab("Kitchen"); sign("Add to Kitchen"); press("New recipe"); press("Add ingredient"); type("Add ingredient", "zzzz"); shot("65-nothing"); press("New ingredient"); shot("66-recipe-ingredient"); back(); shot("67-back") }
        part("recipe-scan") { tab("Kitchen"); sign("Add to Kitchen"); press("New recipe"); sign("Scan package"); shot("68-scan"); back(); shot("69-scan-back") }
        part("recipe-page") { tab("Kitchen"); press("Chicken gravy • example"); shot("70-gravy"); end(); shot("71-gravy-end"); press("Edit"); shot("72-gravy-edit"); end(); shot("73-gravy-edit-end") }
        part("recipe-nutrients") { tab("Kitchen"); press("Chicken gravy • example"); press("Edit"); press("All nutrients"); shot("74-nutrients"); press("Done"); shot("75-nutrients-done") }
        part("recipe-quantity") { tab("Kitchen"); press("Chicken gravy • example"); press("Edit"); act("first amount", hasContentDescription("Change ", substring = true) and hasContentDescription("Red Onion", substring = true)); shot("76-quantity"); press("Remove ingredient"); shot("77-removed"); press("Undo"); shot("78-undone") }
        part("recipe-amount") { tab("Kitchen"); press("Chicken gravy • example"); press("Edit"); act("first amount", hasContentDescription("Change ", substring = true) and hasContentDescription("Red Onion", substring = true)); press("Apply amount"); shot("79-applied"); sign("Scan package"); back() }
        part("recipe-discard") { tab("Kitchen"); sign("Add to Kitchen"); press("New recipe"); type("Name", "Other"); press("Discard"); shot("80-discard"); answer("Discard"); left("Build recipe"); shot("81-discarded") }
        part("recipe-copy") { tab("Kitchen"); press("Chicken gravy • example"); press("Copy"); shot("82-copy"); press("Save recipe"); left("Build recipe"); shot("83-copied") }
        part("recipe-delete") { tab("Kitchen"); press("Chicken gravy • example"); press("Delete recipe"); shot("84-delete"); answer("Delete"); left("Recipe"); shot("85-deleted") }
        part("recipe-swipe") { press("Protein oats"); press("Save entry"); left("Edit entry"); shot("86-entry-saved") }
    }

    @Test
    fun pages() = look {
        part("food") { tab("Kitchen"); press("Foods"); shot("90-foods"); act("atta", hasText("Whole Wheat Atta", substring = true) and hasClickAction()); shot("91-food"); end(); shot("92-food-end"); press("Copy"); shot("93-copy"); end(); shot("94-copy-end") }
        part("food-edit") { tab("Kitchen"); press("Foods"); signs("Actions for", "atta"); shot("95-menu"); press("Edit"); shot("96-edit"); end(); shot("97-edit-end"); back(); shot("98-back") }
        part("food-log") { tab("Kitchen"); press("Foods"); act("atta", hasText("Whole Wheat Atta", substring = true) and hasClickAction()); press("Log portion"); shot("99-log") }
        part("food-leave") { tab("Kitchen"); press("Foods"); act("atta", hasText("Whole Wheat Atta", substring = true) and hasClickAction()); press("Copy"); type("Ingredient name", "Mine"); back(); shot("a0-leave") }
        for (s in listOf("Goals", "Meals", "Appearance", "Diary and Reports", "Health Connect", "Backup", "Trash", "Mira requests", "Privacy", "Version"))
            part("settings-$s") { tab("Settings"); act("open $s", hasText(s) and hasClickAction()); shot("a1-${s.lowercase().replace(' ', '-')}"); end(); shot("a1-${s.lowercase().replace(' ', '-')}-end"); back(); shot("a2-${s.lowercase().replace(' ', '-')}-back") }
        for (range in listOf("Day", "Week", "Month", "3 mo", "Year"))
            part("charts-$range") {
                tab("Reports"); press("Nutrition"); press(range); val r = range.lowercase().replace(' ', '-')
                shot("b0-$r"); end(); shot("b1-$r-end")
            }
        part("charts-read") { tab("Reports"); press("Nutrition"); press("Week"); sign("Previous reading"); shot("b2-previous"); sign("Next reading"); shot("b3-next"); press("Average"); shot("b4-average"); press("Actual"); shot("b5-only-average") }
        part("charts-earlier") { tab("Reports"); press("Nutrition"); press("Week"); sign("Earlier"); shot("b6-earlier"); press("Goals"); shot("b7-goals"); sign("Custom range"); shot("b8-custom") }
    }

    /** A field in a dialog keeps this simulation busy for good, so its clock stands still. */
    @Test
    fun weight() = look {
        part("recipe-weight") {
            tab("Kitchen"); press("Chicken gravy • example"); press("Edit")
            ui.mainClock.autoAdvance = false
            last = "weight"
            ui.onAllNodes(hasContentDescription("Change total weight")).onFirst().performSemanticsAction(SemanticsActions.OnClick)
            ui.mainClock.advanceTimeBy(1000)
            shot("c0-weight")
        }
    }
}
