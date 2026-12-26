package dev.mirafit

import android.graphics.Bitmap
import android.graphics.RectF
import android.os.Bundle
import android.util.SizeF
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZonedDateTime
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What the widgets say, and whether it fits at every size. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidgetDrawingTest {
    private val c = RuntimeEnvironment.getApplication()
    private val today = LocalDate.now()
    private val sample = widgetSample(today)

    private fun at(hour: Int, minute: Int = 0) = ZonedDateTime.now().with(today).with(LocalTime.of(hour, minute))

    private fun health(checkedAt: LocalDateTime?, vararg granted: HealthMetric, samples: Map<HealthMetric, List<HealthSample>> = emptyMap()) =
        HealthTimeline(HealthAccess(true, granted.toSet()), samples, checkedAt = checkedAt)

    private fun draw(
        kind: WidgetKind,
        w: Int,
        h: Int,
        scale: Float = 1f,
        facts: WidgetFacts = sample,
        look: WidgetLook = WidgetLook(),
        palette: Palette = palettes[0],
        shapes: WidgetShapes = WidgetShapes(Corners()),
    ) =
        drawWidget(
            kind, facts, look, palette, widgetFonts(c), shapes, w.toFloat(), h.toFloat(), 2f, scale, 16f,
            { checkNotNull(c.getDrawable(it)).mutate() },
        )

    @Test
    fun theyShowTheNumbersOfTheDiary() {
        val now = at(13, 10)
        val goals = sample.d.goalsOn(today, now, sample.health)
        assertEquals(goals, sample.goals)
        assertEquals(goals.kcal - 880, sample.left, 0.0)
        assertEquals(listOf("310", "120", "450", null, null, null), sample.meals.map { (_, kcal) -> kcal?.let(::whole) })
        assertEquals("4 of 6 days met", sample.weekText)
        assertEquals("5,240" to "8,000", sample.steps.reached)
        assertEquals("6h 20m" to "7h 30m", sample.sleep.reached)
        assertEquals("880" to whole(goals.kcal), sample.calories.reached)
        assertEquals("62" to "140 g", sample.macros[0].reached)
        assertEquals("Protein 62 of 140 g", sample.macros[0].said)
        assertEquals("4.4", sample.weight!!.gap)
        assertNull(sample.note)
        assertEquals("Lunch", sample.mealName)

        val over = WidgetFacts(sample.d.quick(today, 4, "Pizza", 1500.0, 90.0), sample.health, now)
        assertEquals(sample.left - 1500, over.left, 0.0)
        // More protein than the goal is fine, more calories are not.
        assertEquals(Intake.REACHED, over.macros[0].level)
        assertEquals(WidgetDay.State.OVER, over.week.last().state)
        assertEquals(Intake.ABOVE, over.calories.level)
        val fresh = WidgetFacts(seed().catalogUpdate(), HealthTimeline(HealthAccess(true, emptySet())), now)
        assertEquals("No finished days yet", fresh.weekText)
        assertTrue(fresh.week.all { it.share == null })
        // A fast counts as a day of 0 kcal, as on Progress. Food logged on it later ends it.
        val fasted = WidgetFacts(fresh.d.withFast(today.minusDays(2), true).withFast(today, true), fresh.health, now)
        assertEquals("1 of 1 day met", fasted.weekText)
        assertEquals(listOf(null, null, null, null, 0f, null, 0f), fasted.week.map { it.share })
        val eaten = WidgetFacts(fasted.d.quick(today.minusDays(2), 4, "Pizza", 5000.0, 90.0), fresh.health, now)
        assertEquals("0 of 1 day met", eaten.weekText)
        assertNull(fresh.weight)
        assertEquals("–" to null, fresh.steps.reached)
        assertNull(fresh.note)
    }

    @Test
    fun theyAgreeWithTheDiaryInSpecialCases() {
        val now = at(13, 10)
        val none = HealthTimeline(HealthAccess(true, emptySet()))
        val d = seed().catalogUpdate().copy(goal = 2000.0)
        // The Diary rounds what is left, not the goal and the food apart.
        val half = WidgetFacts(d.quick(today, 1, "Soup", 1500.5, 90.0), none, now)
        assertTrue(draw(WidgetKind.TODAY, 360, 184, facts = half).label.startsWith(whole(2000 - 1500.5) + " kcal left"))
        val exact = WidgetFacts(d.quick(today, 1, "Soup", 2000.2, 90.0), none, now)
        assertTrue(draw(WidgetKind.TODAY, 360, 184, facts = exact).label.startsWith("0 kcal left"))
        // A hidden meal stays in sight on a day with food in it.
        val hidden = d.copy(hidden = setOf(1, 3))
        assertEquals(listOf(0, 2, 4, 5), WidgetFacts(hidden, none, now).meals.map { it.first })
        assertEquals(listOf(0, 1, 2, 4, 5), WidgetFacts(hidden.quick(today, 1, "Soup", 300.0, 9.0), none, now).meals.map { it.first })
    }

    @Test
    fun aChangedPlanStartsANewPart() {
        val change = today.minusDays(10)
        val before = sample.d.planFor(today)
        val d = sample.d.copy(plans = listOf(before, before.copy(from = change.toString(), kg = 84.9)))
        assertEquals(1, sample.weight!!.plan.size)
        val parts = WidgetFacts(d, sample.health, sample.now).weight!!.plan
        assertEquals(d.planParts(today), parts)
        assertEquals(listOf(change, change), listOf(parts[0].last().first, parts[1].first().first))
        assertEquals(84.9, parts[1].first().second, 0.0)
    }

    @Test
    fun oldReadingsSayFromWhen() {
        val burn = arrayOf(HealthMetric.TOTAL, HealthMetric.ACTIVE)
        val now = at(15)
        fun facts(read: LocalDateTime?) = WidgetFacts(sample.d, health(read, *burn), now)
        assertNull(facts(today.atTime(14, 30)).note)
        assertNull(facts(today.atTime(14, 30)).readAt)
        val stale = facts(today.atTime(9, 5))
        assertEquals("With your activity until " + today.atTime(9, 5).clock(), stale.note)
        val yesterday = facts(today.minusDays(1).atTime(20, 0))
        assertEquals("Open MiraFit to read today’s activity", yesterday.note)
        assertNull(yesterday.readAt)
        // They are drawn again when the readings are no longer from now.
        assertEquals(at(15, 30), facts(today.atTime(14, 30)).stale)
        for (read in listOf(null, today.atTime(9, 5), today.atTime(14, 0), today.minusDays(1).atTime(20, 0))) assertNull(facts(read).stale)
    }

    @Test
    fun theNextChangeIsTheNextMealOrMidnight() {
        assertEquals(at(10), nextChange(at(0)))
        assertEquals(at(10), nextChange(at(9, 59)))
        assertEquals(at(12), nextChange(at(10)))
        assertEquals(at(22), nextChange(at(18, 1)))
        assertEquals(at(0).plusDays(1), nextChange(at(22)))
        assertEquals(listOf(0, 0, 1, 2, 2, 3, 4, 5), listOf(0, 9, 10, 12, 15, 16, 18, 22).map { seed().mealAt(it) })
        assertEquals(1, seed().copy(hidden = setOf(0, 2)).mealAt(13))
    }

    @Test
    fun theSizesComeFromTheHomeScreen() {
        val usual = SizeF(180f, 110f)
        assertEquals(listOf(usual), widgetSizes(Bundle(), usual))
        val edges = Bundle().apply {
            putInt("appWidgetMinWidth", 160)
            putInt("appWidgetMaxWidth", 300)
            putInt("appWidgetMinHeight", 80)
            putInt("appWidgetMaxHeight", 190)
        }
        assertEquals(listOf(SizeF(160f, 190f), SizeF(300f, 80f)), widgetSizes(edges, usual))
        edges.putParcelableArrayList("appWidgetSizes", arrayListOf(SizeF(170f, 200f), SizeF(0f, 0f), SizeF(170f, 200f)))
        assertEquals(listOf(SizeF(170f, 200f)), widgetSizes(edges, usual))
    }

    @Test
    fun tapsKeepWhatTheyAreFor() {
        for (tap in listOf(WidgetTap.Open(Shortcut.SEARCH, 2), WidgetTap.Open(Shortcut.DIARY))) {
            val intent = openIntent(c, tap)
            assertEquals(tap, intent.widgetTap())
            assertEquals(MainActivity::class.java.name, intent.component!!.className)
            // Opened again from the list of recent apps.
            assertNull(intent.addFlags(android.content.Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY).widgetTap())
        }
        val odd = WidgetTap.Log("usda:12/3 ?&", 4)
        assertEquals(7 to odd, tapIntent(c, 7, odd).logTap())
        assertEquals(7 to WidgetTap.Undo("a/b"), tapIntent(c, 7, WidgetTap.Undo("a/b")).logTap())
        // Two taps of one widget never stand in for each other.
        assertFalse(tapIntent(c, 7, odd).filterEquals(tapIntent(c, 7, odd.copy(meal = 3))))
        assertFalse(tapIntent(c, 7, odd).filterEquals(tapIntent(c, 8, odd)))
        assertNull(android.content.Intent(android.content.Intent.ACTION_MAIN).widgetTap())
        assertNull(openIntent(c, WidgetTap.Open(Shortcut.ADD)).setData(android.net.Uri.parse("mirafit-widget:/ELSEWHERE/1")).widgetTap())
    }

    @Test
    fun everySizeFitsAndCanBePressed() {
        val sizes = listOf(57 to 57, 84 to 88, 176 to 88, 268 to 88, 360 to 88, 176 to 184, 160 to 300, 268 to 184, 360 to 184, 360 to 280, 700 to 90, 700 to 400)
        for (kind in WidgetKind.entries) for ((w, h) in sizes) for (scale in listOf(.85f, 1f, 1.3f, 2f)) {
            val name = "$kind $w x $h at $scale"
            val picture = draw(kind, w, h, scale)
            assertEquals(name, w * 2, picture.image.width)
            assertEquals(name, h * 2, picture.image.height)
            assertTrue(name, picture.label.isNotBlank())
            val areas = picture.touches.map { it.area }
            for (area in areas) assertTrue(name, area.left >= 0 && area.top >= 0 && area.right <= w * 2 && area.bottom <= h * 2)
            for (i in areas.indices) for (j in 0 until i)
                assertFalse("$name: ${areas[i]} and ${areas[j]}", RectF(areas[i]).apply { inset(1f, 1f) }.intersect(RectF(areas[j]).apply { inset(1f, 1f) }))
            // A finger needs some space.
            if (w >= 160 && h >= 80 && scale <= 1.3f)
                for (touch in picture.touches) assertTrue("$name ${touch.label} ${touch.area}", touch.area.width() >= 80 && touch.area.height() >= 76)
        }
    }

    @Test
    fun largeTextKeepsSleepBelowTheSteps() {
        val nights = sample.health.samples.getValue(HealthMetric.SLEEP).map { it.copy(value = it.value * .8) }
        val short = WidgetFacts(sample.d, sample.health.copy(samples = sample.health.samples + (HealthMetric.SLEEP to nights)), sample.now)
        assertNotEquals(sample.sleep.shown, short.sleep.shown)
        for (scale in listOf(1f, 1.15f, 1.3f)) {
            fun picture(facts: WidgetFacts) = draw(WidgetKind.ACTIVITY, 168, 176, scale, facts).image
            assertFalse("Sleep is missing at $scale", picture(sample).sameAs(picture(short)))
        }
    }

    @Test
    fun theyFollowTheThemeTheCornersAndTheBackground() {
        fun Bitmap.color(x: Int, y: Int) = getPixel(x, y)
        fun surface(p: Palette) = p.colors.surface.let { android.graphics.Color.rgb(Math.round(it.red * 255), Math.round(it.green * 255), Math.round(it.blue * 255)) }
        for (p in palettes) assertEquals(p.name, surface(p), draw(WidgetKind.MACROS, 176, 184, palette = p).image.color(176, 6))
        val usual = draw(WidgetKind.MACROS, 176, 184).image
        assertEquals(0, usual.color(0, 0))
        assertEquals(255, android.graphics.Color.alpha(usual.color(6, 6)))
        // The corner of this phone is 16 dp, so there the same place is outside.
        assertEquals(0, draw(WidgetKind.MACROS, 176, 184, look = WidgetLook(phoneCorners = true)).image.color(6, 6))
        val round = WidgetShapes(Corners(cards = 12))
        assertEquals(0, draw(WidgetKind.MACROS, 176, 184, shapes = round).image.color(5, 5))
        val clear = draw(WidgetKind.MACROS, 176, 184, look = WidgetLook(seeThrough = true)).image
        assertEquals(SEE_THROUGH * 255, android.graphics.Color.alpha(clear.color(176, 6)).toFloat(), 1f)
    }

    @Test
    fun afterATapTheFoodsStayAndOfferUndo() {
        val foods = sample.usual(3)
        val logged = sample.d.addMeal(today, 0, listOf(foods[1].portion))
        val entry = logged.log.last().key
        val added = WidgetAdded(Long.MAX_VALUE, 0, mapOf(foods[1].food.key to entry), foods.map { it.food.key })
        val after = WidgetFacts(logged, sample.health, at(13), added)
        // Also when the next meal has begun since.
        assertEquals("Breakfast", after.mealName)
        assertEquals(foods.map { it.food.key }, after.usual(3).map { it.food.key })
        val taps = draw(WidgetKind.FOODS, 360, 184, facts = after).touches.map { it.tap }
        assertEquals(listOf(WidgetTap.Log(foods[0].food.key, 0), WidgetTap.Undo(entry), WidgetTap.Log(foods[2].food.key, 0)), taps)
        // Deleted in the app since, so there is nothing to undo.
        val deleted = WidgetFacts(sample.d, sample.health, at(13), added)
        assertTrue(draw(WidgetKind.FOODS, 360, 184, facts = deleted).touches.all { it.tap is WidgetTap.Log })
    }

    @Test
    fun theReadingsOfTodayAreKeptForAClosedApp() {
        val file = File.createTempFile("readings", ".txt").apply { delete() }
        val kept = ReadingsOfToday(file)
        val time = today.atTime(9, 0)
        fun steps(value: Double, day: LocalDate = today) = HealthSample(value, day, "Zepp")
        val open = health(time, HealthMetric.STEPS, HealthMetric.SLEEP, samples = mapOf(HealthMetric.STEPS to listOf(steps(8000.0, today.minusDays(1)), steps(3000.0))))
        assertEquals(open, kept.complete(open, today))
        // The app was closed, and only finished days came back.
        val closed = open.copy(samples = mapOf(HealthMetric.STEPS to listOf(steps(8000.0, today.minusDays(1)))), checkedAt = null)
        val filled = kept.complete(closed, today)
        assertEquals(listOf(8000.0, 3000.0), filled.samples.getValue(HealthMetric.STEPS).map { it.value })
        assertEquals(time, filled.checkedAt)
        // A newer reading replaces it.
        val later = open.copy(samples = mapOf(HealthMetric.STEPS to listOf(steps(5000.0))), checkedAt = time.plusHours(2))
        assertEquals(later, kept.complete(later, today))
        assertEquals(5000.0, kept.complete(closed, today).samples.getValue(HealthMetric.STEPS).last().value, 0.0)
        // Nothing outlives its permission or its day.
        val refused = health(null)
        assertEquals(refused, kept.complete(refused, today))
        assertEquals(closed, kept.complete(closed, today.plusDays(1)))
        kept.forget()
        assertEquals(closed, kept.complete(closed, today))
        file.delete()
    }

    /** The pictures in Android's list of widgets come from here. After a change of the look, copy them to drawable-nodpi. */
    @Test
    fun picturesForTheListOfWidgets() {
        val sizes = mapOf(
            WidgetKind.TODAY to (344 to 268), WidgetKind.FOODS to (344 to 176), WidgetKind.ADD to (168 to 176), WidgetKind.MEALS to (344 to 84),
            WidgetKind.MACROS to (168 to 176), WidgetKind.ACTIVITY to (168 to 176), WidgetKind.WEEK to (344 to 176), WidgetKind.WEIGHT to (344 to 176),
        )
        assertEquals(WidgetKind.entries.toSet(), sizes.keys)
        val folder = File("build/previews").apply { mkdirs() }
        for ((kind, size) in sizes) {
            val image = draw(kind, size.first, size.second).image
            File(folder, "widget_" + kind.name.lowercase() + ".png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val listed = c.resources.getIdentifier("widget_" + kind.name.lowercase(), "drawable", c.packageName)
            assertNotEquals(kind.name, 0, listed)
        }
    }
}
