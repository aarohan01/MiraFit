package dev.mirafit

// TESTING ONLY. The main screens in every theme. Never merge.

import androidx.compose.ui.semantics.*
import androidx.compose.ui.test.*
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private val today: LocalDate = LocalDate.now()

/** Invented. Most days a little below the goal, some above it, and today half eaten with one nutrient close to its goal. */
private fun themed(): Diary {
    val start = today.minusDays(38)
    val d = sample(95).withDirection(start, 79.6, Direction.LOSE).withDeficit(start, 79.6, 550.0).withTarget(start, 79.6, 74.0)
        .withPlan(start) { copy(steps = 8000.0, sleep = 420.0) }
        .put(today.toString(), 2, Portion("gravy", 1.0, "serving")).put(today.toString(), 2, Portion("rice", 220.0, "g"))
        .put(today.toString(), 3, Portion("apple", 1.0, "medium apple"))
    val health = d.health.mapValues { (day, r) ->
        val ago = ChronoUnit.DAYS.between(LocalDate.parse(day), today)
        if (r.kg == null) r else r.copy(kg = 77.0 + ago * .068 + (ago * 7 % 5 - 2) * .08)
    }
    val totals = d.log.groupBy { it.date }.mapValues { (_, e) -> e.sumOf { it.n.kcal } }
    return d.copy(health = health, log = d.log.map { e ->
        val day = LocalDate.parse(e.date)
        if (day == today) return@map e
        val w = (day.toEpochDay() % 5).toInt()
        val over = day.dayOfWeek.value == 6 || day.toEpochDay() % 11 == 4L
        val short = day.dayOfWeek.value == 3
        val f = (health.getValue(e.date).burn!! - 550 + if (over) 90 + 60 * w else if (short) -700 else -30 - 25 * w) / totals.getValue(e.date)
        val portion = e.portion.copy(amount = Math.round(e.portion.amount * f * 100) / 100.0)
        e.copy(portion = portion, n = portion.of(d.food(portion.food)))
    })
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ThemeProbe : ReviewBase() {
    private fun page() = ui.onAllNodes(hasScrollAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)).onFirst()

    private fun scroll(dp: Float) {
        page().performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, dp * ui.density.density) }
        ui.waitForIdle()
    }

    private fun press(s: String) { ui.onAllNodes(hasText(s) and hasClickAction()).onFirst().performClick(); ui.waitForIdle() }

    private fun home() { repeat(5) { if (runCatching { tab("Diary") }.isSuccess) return; if (shown("Discard")) press("Discard") else back() } }

    private fun screens(theme: Int, p: String = "t%02d".format(theme)) {
        load(themed(), theme)
        step("$p-diary") { snap("$p-01-diary"); scroll(520f); snap("$p-02-meals"); scroll(-9000f) }
        step("$p-later") { icon(today.minusDays(1).toString()); snap("$p-03-yesterday"); icon(today.toString()) }
        step("$p-kitchen") { tab("Kitchen"); snap("$p-04-kitchen"); icon("Actions for Tikka • example"); press("Delete"); snap("$p-05-delete"); press("Cancel") }
        step("$p-new") {
            icon("Add to Kitchen"); snap("$p-06-sheet"); tap("New ingredient"); ui.onAllNodes(hasText("Weight") and hasClickAction()).onFirst().performScrollTo().performClick(); ui.waitForIdle()
            snap("$p-07-ingredient"); back(); if (!shown("Settings")) back(); if (shown("Discard")) tap("Discard")
        }
        step("$p-add") {
            tab("Diary"); ui.waitForIdle(); icon("Add to Breakfast"); icon("Add Protein oats"); snap("$p-08-add"); icon("Close"); press("Discard")
        }
        step("$p-amount") {
            home(); icon("Add to Breakfast"); ui.onAllNodesWithContentDescription("Change Protein oats").onFirst().performScrollTo().performClick(); ui.waitForIdle()
            snap("$p-19-quantity"); back(); icon("Close"); if (shown("Discard")) press("Discard")
        }
        step("$p-food") {
            home(); tab("Kitchen"); tap("Foods"); snap("$p-25-foods"); tap("Favorites"); snap("$p-21-favorites"); tap("Recipes"); ui.onNode(hasSetTextAction() and hasText("Search your kitchen")).performTextInput("apple"); waitFor("Apple."); tap("Apple."); snap("$p-20-food"); back(); icon("Clear search")
            tap("Tikka • example"); snap("$p-22-recipe"); back(); tab("Diary")
        }
        step("$p-entry") {
            home(); press("Protein oats"); snap("$p-23-entry"); back()
        }
        step("$p-reports") {
            home(); tab("Reports"); tap("Health"); tap("Week"); snap("$p-09-health"); scroll(620f); snap("$p-10-health-more"); scroll(-9000f)
            tap("Nutrition"); snap("$p-11-nutrition"); scroll(620f); snap("$p-12-nutrition-more"); scroll(-9000f)
            tap("Month"); tap("Goals"); snap("$p-13-goals"); scroll(9000f); snap("$p-14-days"); scroll(-9000f)
        }
        step("$p-settings") {
            tab("Settings"); snap("$p-15-settings"); tap("Goals"); snap("$p-16-goals"); scroll(9000f); snap("$p-24-goals-end"); back()
            tap("Appearance"); snap("$p-17-appearance"); back(); tap("Diary and Reports"); snap("$p-18-display"); back()
        }
        runCatching { tab("Diary") }.onFailure { back(); runCatching { tab("Diary") } }
        ui.waitForIdle()
    }

    private fun lists(theme: Int, p: String) {
        load(themed(), theme); tab("Kitchen"); ui.waitForIdle()
        for (part in listOf("Recipes", "Foods")) {
            tap(part)
            for ((name, look) in trials) { trial = look; ui.waitForIdle(); snap("$p-$part-$name") }
        }
    }
    @Test @Config(qualifiers = "w384dp-h832dp-xhdpi") fun listsLight() = lists(6, "light")
    @Test @Config(qualifiers = "w384dp-h832dp-xhdpi") fun listsDark() = lists(1, "dark")
    @Test @Config(qualifiers = "w360dp-h780dp-xhdpi") fun listsNarrow() = lists(6, "slim")
    @Test fun day() = screens(6, "day")
    @Test fun night() = screens(0, "night")
    @Test @Config(qualifiers = "w360dp-h780dp-xhdpi") fun usual() = screens(6, "usual")
    @Test @Config(qualifiers = "w384dp-h832dp-xhdpi") fun phone() = screens(6, "phone")
    @Test fun dark() = darkThemes.forEach { screens(it) }
    @Test fun light() = lightThemes.forEach { screens(it) }
    @Test @Config(qualifiers = "w320dp-h640dp-xhdpi") fun narrow() = screens(6, "narrow")
    @Test @Config(qualifiers = "w360dp-h780dp-xhdpi", fontScale = 1.5f) fun large() = screens(0, "large")
}
