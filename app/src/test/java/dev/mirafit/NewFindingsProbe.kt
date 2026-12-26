package dev.mirafit

// TESTING ONLY. Checks the suspected faults of the 0.6.18 review. Never merge.

import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.semantics.*
import androidx.compose.ui.test.*
import com.google.gson.*
import java.io.File
import java.time.*
import kotlinx.coroutines.*
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowToast

private fun say(s: String) = println("NEW| $s")

class NewFacts {
    private val day = LocalDate.now()

    @Test fun search() {
        val dishes = File("src/main/assets/dishes.tsv").readLines().map(::fromDish)
        dishWords = dishes.associate { (f, w) -> f.key to w }
        val rows = (dishes.map { it.first } + File("src/main/assets/usda.tsv").readLines().map(::fromUSDA)).map(::SearchRow)
        for (q in listOf("strawberry", "strawberries", "blueberry", "blueberries", "raspberry", "cherry", "cherries", "potato", "potatoes", "tomato", "tomatoes",
            "almond", "almonds", "walnut", "walnuts", "peanut", "peanuts", "egg", "eggs", "grape", "grapes", "carrot", "carrots", "mango", "mangoes", "mangos", "date", "dates",
            "fig", "figs", "peach", "peaches", "mushroom", "mushrooms", "cookie", "cookies", "radish", "radishes", "lentil", "lentils", "bean", "beans", "olive", "olives",
            "jalapeno", "jalapeño", "crème fraiche", "creme fraiche", "purée", "puree", "berry", "berries", "curry", "anchovy", "cranberry", "blackberry", "leaf", "loaf")) {
            val found = rankFoods(rows, q)
            say("SEARCH $q: ${found.size} | " + found.take(3).joinToString(" | ") { it.name })
        }
        say("TOKENS hindi ${tokens("दाल मखनी")} other ${tokens("पनीर")} equal ${tokens("दाल मखनी") == tokens("पनीर")} accent ${tokens("Jalapeño")} ${tokens("Crème")}")
    }

    @Test fun order() {
        for (keys in listOf(listOf("rice", "egg", "banana", "apple", "milk", "toor"), listOf("fdc_171688", "fdc_173944", "fdc_2707427", "fdc_168880"))) {
            val m = mutableStateMapOf<String, Int>()
            keys.forEachIndexed { i, k -> m[k] = i }
            say("ORDER put $keys gives ${m.keys.toList()}")
        }
    }

    @Test fun nulls() {
        val full = JsonParser.parseString(encode(seed().put(day.toString(), 0, Portion("rice", 100.0, "g")))).asJsonObject
        say("NULL literal: " + runCatching { openDiary("null") }.exceptionOrNull() + " decode " + runCatching { decode("null") }.exceptionOrNull())
        for (key in full.keySet().toList()) {
            val json = Gson().newBuilder().serializeNulls().create().toJson(full.deepCopy().apply { add(key, JsonNull.INSTANCE) })
            val d = runCatching { openDiary(json).diary }
            val use = d.mapCatching { x -> x.favorites.size; x.applied.size; x.hidden.size; x.complete.size; x.health.size; x.log.size; encode(x); x.forExport(day); x.catalogUpdate(); rows(x) }
            say("NULL $key opened=${d.isSuccess} used=${use.isSuccess} ${use.exceptionOrNull()?.javaClass?.simpleName ?: ""}")
        }
        for (part in listOf("foods", "log")) for (key in full.getAsJsonArray(part)[0].asJsonObject.keySet().toList()) {
            val copy = full.deepCopy()
            copy.getAsJsonArray(part)[0].asJsonObject.add(key, JsonNull.INSTANCE)
            val d = runCatching { openDiary(Gson().newBuilder().serializeNulls().create().toJson(copy)) }
            say("NULL $part.$key opened=${d.isSuccess} ${d.exceptionOrNull()?.javaClass?.simpleName ?: ""} lost=${d.getOrNull()?.repairs?.lost} used=" + d.mapCatching { it.diary.catalogUpdate().forExport(day); it.diary.foods.forEach { f -> SearchRow(f); f.note.length; f.recipe } }.isSuccess)
        }
        for (op in listOf("null", """{"id":"abcdef1","op":null}""", """{"id":"abcdef1","op":"log","category":"Breakfast","date":null,"parts":[{"food":"rice","amount":1,"unit":"g"}]}""",
            """{"id":"abcdef1","op":"log","category":"Breakfast","date":"2026-01-01","parts":null}""", """{"id":"abcdef1","op":"log","category":"Breakfast","date":"2026-01-01","parts":[null]}"""))
            say("REQUEST $op request=" + runCatching { request(op) }.let { r -> r.exceptionOrNull()?.toString() ?: ("ok, apply " + r.mapCatching { seed().describe(it) }.exceptionOrNull()) })
    }

    @Test fun requests() {
        val d = seed().put("2026-01-01", 0, Portion("rice", 100.0, "g"), "e1")
        val typed = Food("own", "Own", Nutrition(100.0, 1.0, 1.0, 1.0, 1.0), mapOf("g" to 100.0)).withPortions()
        val asked = d.applyRequest(request("""{"id":"food-01","op":"food","name":"Muesli","count":100,"unit":"g","nutrition":{"kcal":100,"protein":1,"carbs":1,"fat":1},"source":"label"}""")).foods.last()
        say("MIRA food units ${asked.units.keys}; typed food ${typed.units.keys}")
        val cup = d.applyRequest(request("""{"id":"food-02","op":"food","name":"Soup","count":1,"unit":"cup","nutrition":{"kcal":100,"protein":1,"carbs":1,"fat":1},"source":"label"}""")).foods.last()
        say("MIRA cup food units ${cup.units.keys}; later catalogUpdate ${d.copy(foods = d.foods + cup).catalogUpdate().foods.last().units.keys}")
        for (op in listOf("remove", "correct")) {
            val r = runCatching { d.applyRequest(request("""{"id":"noexp-1","op":"$op","target":"e1","date":"2026-01-01","category":"Breakfast","parts":[{"food":"rice","amount":5,"unit":"g"}]}""")) }
            say("MIRA $op without expected: applied=${r.isSuccess} text=" + runCatching { d.describe(request("""{"id":"noexp-1","op":"$op","target":"e1","date":"2026-01-01","category":"Breakfast","parts":[{"food":"rice","amount":5,"unit":"g"}]}""")) }.getOrNull()?.replace("\n", " / "))
        }
        say("MIRA recipe in oz: " + runCatching { d.applyRequest(request("""{"id":"rec-0001","op":"recipe","name":"X","count":4,"unit":"oz","parts":[{"food":"rice","amount":5,"unit":"g"}]}""")) }.exceptionOrNull())
        val cooked = d.applyRequest(request("""{"id":"rec-0002","op":"recipe","name":"X","count":2,"unit":"serving","grams":0,"parts":[{"food":"rice","amount":5,"unit":"g"}]}""").copy(grams = null))
        say("MIRA recipe ok ${cooked.foods.last().units}")
        val half = Food("f", "Half", Nutrition(100.0, 1.0, 1.0, 1.0, null), mapOf("g" to 100.0))
        val more = d.copy(foods = d.foods + half)
        val sum = listOf(more.calc(Portion("rice", 100.0, "g")), more.calc(Portion("f", 100.0, "g")))
        say("FIBER day text ${sum.known(Nutrient.FIBER).text()} recipe fiber ${sum.total().fiber} protein ${sum.total().protein}")
    }

    @Test fun readings() {
        val d = seed().withReadings(day, Reading().typed(9_999_999.0, 9_999_999.0, 1e7, 1e7, null))
        say("READINGS 9,999,999 kg kept: " + runCatching { d.validate() }.isSuccess)
        say("READINGS recordWeight 1001: " + runCatching { d.recordWeight(day, 1001.0) }.exceptionOrNull())
        val bytes = healthFile(seed().copy(health = mapOf(day.toString() to Reading(sleepMinutes = -5.0, workoutCalories = -3.0))), "long enough")
        val read = runCatching { readHealthFile(bytes, "long enough") }
        say("HEALTH FILE minus sleep read=${read.isSuccess} saved=" + read.mapCatching { seed().copy(health = it).validate() }.isSuccess)
        say("CSV " + csv(seed().let { it.copy(foods = it.foods + Food("t", "\t=1+1", Nutrition(1.0), mapOf("g" to 1.0)) + Food("r", "\rx", Nutrition(1.0), mapOf("g" to 1.0))) }.put("2026-01-01", 0, Portion("t", 1.0, "g")).put("2026-01-01", 0, Portion("r", 1.0, "g"))).replace("\t", "<TAB>").replace("\r", "<CR>").replace("\n", "<LF>"))
    }

    @Test fun goalAgain() {
        val start = day.minusDays(70)
        val lose = seed().withDirection(start, 80.0, Direction.LOSE).withDeficit(start, 80.0, 550.0).withTarget(start, 80.0, 74.0)
        val fixed = lose.withPlan(day.minusDays(50)) { copy(goal = 2200.0) }
        val again = fixed.withGoalByWeight(day)
        fun Diary.at(x: LocalDate) = planParts(day).flatten().lastOrNull { it.first == x }?.second
        say("AGAIN parts=${again.planParts(day).size} start 80.0, plan on the day fixed began ${again.at(day.minusDays(50))}, plan today ${again.at(day)}, until ${again.weightGoal?.until} today $day")
        say("AGAIN fixedFor ${ChronoDays(fixed)}; late: until ${lose.copy(weightGoal = lose.weightGoal!!.copy(until = day.minusDays(3).toString())).withPlan(day.minusDays(50)) { copy(goal = 2200.0) }.withGoalByWeight(day).let { it.weightGoal!!.until + " active " + (it.activeWeightGoal(day) != null) }}")
        val gain = seed().withDirection(day, 60.0, Direction.GAIN).withDeficit(day, 60.0, -1500.0).withTarget(day, 60.0, 70.0)
        say("GAIN 1500: until ${gain.weightGoal?.until} a week ${perWeek(-1500.0)} warning ${paceWarning(-1500.0, 3800.0)}; lose 1200 warning ${paceWarning(1200.0, 1800.0)}")
    }
    private fun ChronoDays(d: Diary) = d.plans.orEmpty().joinToString { it.from + " goal=" + it.goal + " deficit=" + it.deficit }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NewScreens : ReviewBase() {
    private fun press(s: String) { ui.onAllNodes(hasText(s) and hasClickAction()).onFirst().performClick(); ui.waitForIdle() }
    private fun field(s: String) = ui.onNode(hasSetTextAction() and hasText(s)).performScrollTo()
    private fun saved(): Diary = runBlocking(Dispatchers.IO) { decode(LocalDb.open(RuntimeEnvironment.getApplication()).snapshots().get()!!.json) }
    private fun words() = ui.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text)).fetchSemanticsNodes().flatMap { it.config[SemanticsProperties.Text] }.map { it.text }.take(14)

    @Test fun ingredientAfterRecreate() {
        load(seed().catalogUpdate()); tab("Kitchen"); icon("Add to Kitchen"); tap("New ingredient")
        field("Ingredient name").performTextInput("Greek yogurt"); ui.waitForIdle()
        say("RECREATE ingredient before: page=${shown("Save ingredient")} name=${shown("Greek yogurt")}")
        ui.activityRule.scenario.recreate(); ui.waitUntil(20000) { shown("Kitchen") }; ui.waitForIdle()
        say("RECREATE ingredient after: page=${shown("Save ingredient")} name=${shown("Greek yogurt")} screen=${words()}")
    }

    @Test fun foodsAfterRecreate() {
        load(seed().catalogUpdate()); icon("Add to Breakfast")
        val adds = ui.onAllNodes(hasContentDescription("Add ", substring = true) and hasClickAction()).fetchSemanticsNodes().map { it.config[SemanticsProperties.ContentDescription].first() }.filter { it.startsWith("Add ") }
        say("ADDS $adds")
        icon(adds.first { it.contains("oats") }); val chosen = shown("Log portion")
        ui.activityRule.scenario.recreate(); ui.waitUntil(20000) { shown("Breakfast") }; ui.waitForIdle()
        say("RECREATE foods chosen=$chosen after: page=${shown("Log portion")} log=${saved().log.size} screen=${words()}")
    }

    @Test fun orderOfFoods() {
        load(seed().catalogUpdate()); icon("Add to Breakfast")
        val names = ui.onAllNodes(hasContentDescription("Add ", substring = true) and hasClickAction()).fetchSemanticsNodes().map { it.config[SemanticsProperties.ContentDescription].first() }.filter { it.startsWith("Add ") }.distinct().take(6)
        names.forEach { icon(it) }
        snap("new-order")
        press(ui.onAllNodes(hasText("Log ", substring = true) and hasClickAction()).fetchSemanticsNodes().first().config[SemanticsProperties.Text].first().text)
        ui.waitUntil(20000) { runCatching { saved().log.size == names.size }.getOrDefault(false) }
        saved().let { d -> say("TICKED ${names.map { it.removePrefix("Add ") }}"); say("LOGGED ${d.log.map { d.food(it.portion.food).name }}") }
    }

    @Test fun twoQuickChanges() {
        load(seed().catalogUpdate()); tab("Kitchen")
        val hearts = ui.onAllNodes(hasContentDescription("Favorite ", substring = true) and hasClickAction()).fetchSemanticsNodes().map { it.config[SemanticsActions.OnClick].action!! }
        val before = saved().favorites.size
        ui.runOnUiThread { hearts[2](); hearts[3]() }
        Thread.sleep(1500); ui.waitForIdle()
        say("QUICK favorites before=$before after=${saved().favorites.size} toast=${ShadowToast.getTextOfLatestToast()}")
    }
}
