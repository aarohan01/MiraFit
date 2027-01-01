package dev.mirafit

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.*
import java.text.Normalizer
import java.util.Locale
import kotlinx.coroutines.*

data class FoodTitle(val main: String, val brand: String = "", val traits: String = "") {
    private val parts
        get() = listOf(main, brand).map { it.trim().trimEnd('.') }.filter { it.isNotBlank() }

    /** The first line, with the brand before the name. A name that begins with its brand says it only once. */
    val first
        get() = (if (parts.size == 2 && (parts[0] + " ").startsWith(parts[1] + " ", ignoreCase = true)) parts[0] else parts.asReversed().joinToString(" ")) + "."

    /** The part of [first] that is the brand, when it stands before the name. */
    val brandLength
        get() = if (parts.size == 2 && !(parts[0] + " ").startsWith(parts[1] + " ", ignoreCase = true)) parts[1].length else 0

    val second
        get() = traits.trim().trimEnd('.').let { if (it.isBlank()) "" else "$it." }

    /** How a food keeps it, with the brand after the name, so that the parts can be told apart again. */
    fun stored() = parts.joinToString(". ", postfix = ".") + (if (second.isBlank()) "" else " • " + second)
}

fun titleWords(s: String) =
    s.trim().split(Regex("\\s+")).joinToString(" ") {
        it.replaceFirstChar { c -> c.titlecase(Locale.US) }
    }

fun descriptors(s: String) =
    s.split(",")
        .map { it.trim().trimEnd('.') }
        .filter { it.isNotEmpty() }
        .joinToString(", ") { it.replaceFirstChar { c -> c.titlecase(Locale.US) } }

/** Whether two names say the same. Without a word in them, such as with only a picture, they have to be equal. */
internal fun sameName(a: String, b: String): Boolean {
    val words = tokens(a)
    return if (words.isEmpty()) a.trim() == b.trim() else words == tokens(b)
}

fun formatLabel(name: String, brand: String, detail: String) =
    FoodTitle(titleWords(name.trimEnd('.')), brand.trim(), descriptors(detail))

fun parseTitle(raw: String): FoodTitle {
    val s = raw.substringBefore('•').trim().trimEnd('.')
    return formatLabel(
        s.substringBefore(". "),
        s.substringAfter(". ", ""),
        raw.substringAfter('•', ""),
    )
}

fun usdaTitle(raw: String): FoodTitle {
    val seg = raw.substringBefore(" (Includes foods for USDA").split(", ").toMutableList()
    val root = seg.removeAt(0)
    val brand =
        seg.firstOrNull { it in setOf("CHOBANI", "DANNON OIKOS", "YOPLAIT", "FAGE", "DANNON") }
    if (brand != null) seg.remove(brand)
    val main =
        when {
            root == "Yogurt" && seg.remove("Greek") -> "Greek Yogurt"
            root == "Milk" && seg.remove("chocolate") -> "Chocolate Milk"
            root == "Chicken" && seg.contains("thigh") -> {
                seg.remove("thigh")
                if (seg.remove("meat only")) seg.addAll(listOf("skinless", "boneless"))
                "Chicken Thighs"
            }
            root == "Spices" && seg.isNotEmpty() -> seg.removeAt(0)
            else -> root
        }
    return formatLabel(main, brand ?: "", seg.joinToString(", "))
}

/** A recipe has no brand, so its name is kept as it is, with the details after it like those of an ingredient. */
internal fun recipeTitle(name: String) =
    FoodTitle(name.substringBefore(RECIPE_DETAILS).trim(), traits = descriptors(name.substringAfter(RECIPE_DETAILS, "")))

internal fun recipeName(name: String, details: String): String =
    name.trim() + FoodTitle("", traits = descriptors(details)).second.let { if (it.isEmpty()) "" else RECIPE_DETAILS + it }

private const val RECIPE_DETAILS = " • "

/** The parts of the food's name. */
internal val Food.parsedTitle: FoodTitle
    get() = if (recipe) recipeTitle(name) else if (note == "Quick add") FoodTitle(name) else parseTitle(name)

/** Other names, as they are typed with commas between them. */
internal fun otherNames(typed: String, main: String): List<String>? =
    typed.split(",").map { titleWords(it.trim().trimEnd('.')) }
        .filter { it.isNotBlank() && !it.equals(main.trim(), ignoreCase = true) }
        .distinctBy { it.lowercase() }
        .ifEmpty { null }

/** The food's name as one line of text, with the brand first. */
internal val Food.titleLine: String
    get() = parsedTitle.let { if (recipe || note == "Quick add") it.main else it.first.trimEnd('.') }

/** Says what the food is also called. The lists show only its own name, and a search also the one it was found by. */
@Composable
internal fun OtherNames(f: Food) {
    if (!f.otherNames.isNullOrEmpty()) Hint("Also called " + listed(f.otherNames))
}

/** What is searched for, so that a food found by another name can say so. */
internal val LocalSearched = compositionLocalOf { emptyList<String>() }

/** The [name] that a search found the food by, when it isn't the one above. */
@Composable
private fun FoundAs(name: String?) {
    if (name != null)
        Text(
            "Also called $name",
            fontFamily = dmMedium,
            fontSize = TextSize.SMALL,
            lineHeight = TextSize.SMALL_LINE,
            color = MaterialTheme.colorScheme.onSurface,
        )
}

@Composable
fun FoodName(f: Food, modifier: Modifier = Modifier, title: Boolean = false) {
    val size = if (title) TextSize.TITLE else TextSize.NORMAL
    val line = if (title) TextSize.TITLE_LINE else TextSize.NORMAL_LINE
    val searched = LocalSearched.current
    val other = remember(f, searched) { if (title || searched.isEmpty() || f.otherNames.isNullOrEmpty()) null else SearchRow(f).foundAs(searched) }
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val plain = f.recipe || f.note == "Quick add"
    val t = remember(f.name, plain) { f.parsedTitle }
    Column(modifier) {
        Text(
            if (plain) AnnotatedString(t.main)
            else
                buildAnnotatedString {
                    withStyle(SpanStyle(fontWeight = FontWeight.Normal, color = quiet)) { append(t.first.take(t.brandLength)) }
                    append(t.first.drop(t.brandLength))
                },
            fontWeight = FontWeight.Bold,
            fontSize = size,
            letterSpacing = (-0.25).sp,
            lineHeight = line,
        )
        if (t.second.isNotBlank())
            Text(t.second, fontWeight = FontWeight.Normal, fontSize = TextSize.SMALL, lineHeight = TextSize.SMALL_LINE, color = quiet)
        FoundAs(other)
    }
}

/** Says at the right end of a row that this food is a recipe. An ingredient has nothing there. */
@Composable
fun RecipeMark(f: Food, modifier: Modifier = Modifier) {
    if (f.recipe)
        Text(
            "Recipe",
            modifier,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = TextSize.TINY,
            lineHeight = TextSize.TINY_LINE,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
}

val namedMilk =
    listOf(
        Food(
            "carb_choc",
            "Chocolate Milk. Kroger CARBmaster. • Nonfat, Lactose Free.",
            Nutrition(80.0, 11.0, 7.0, 0.0, 1.0),
            linkedMapOf("ml" to 240.0, "cup" to 1.0),
            note = "Kroger · 0001111050769 · 240 ml · verify your carton",
        ),
        Food(
            "carb_original",
            "Milk. Kroger CARBmaster. • Original, Nonfat, Lactose Free.",
            Nutrition(60.0, 11.0, 3.0, 0.0, 0.0),
            linkedMapOf("ml" to 240.0, "cup" to 1.0),
            note = "Kroger · 0001111050767 · 240 ml · verify your carton",
        ),
    )
private val starterNames =
    mapOf(
        "thigh" to "Chicken Thighs. • Raw, Skinless, Boneless.",
        "roast" to "Chicken Thighs. • Cooked, Skinless.",
        "rice" to "White Rice. • Cooked.",
        "whey" to "Whey Isolate. • Estimate, Check ISO100 Label.",
        "choc" to "Chocolate Milk. • Generic.",
    )

fun Diary.catalogUpdate(): Diary {
    val adjusted =
        foods.map { f ->
            if (f.recipe || f.deleted) f
            // Kept only for the coffee recipe and meals that already use it.
            else if (f.key == "skim" && f.note == STARTER_NOTE) f.copy(deleted = true)
            else if (f.note == STARTER_NOTE)
                f.copy(name = starterNames[f.key] ?: parseTitle(f.name).stored())
            else if (f.key.startsWith("fdc_") && " • " !in f.name && !f.name.endsWith("."))
                f.copy(name = usdaTitle(f.name).stored())
            else f
        }
    return copy(
        foods =
            (adjusted + namedMilk.filter { v -> foods.none { it.key == v.key } })
                .map { it.withPortions() }
                .withRecipeWeights(),
        favorites = favorites - adjusted.filter { it.deleted }.map { it.key }.toSet(),
    )
}

private val aliases =
    mapOf(
        "thighs" to "thigh",
        "eggs" to "egg",
        "eggplants" to "eggplant",
        "oats" to "oat",
        "peas" to "pea",
        "nuts" to "nut",
        "bananas" to "banana",
        "pineapples" to "pineapple",
        "oils" to "oil",
        "apples" to "apple",
        "onions" to "onion",
        "cashews" to "cashew",
        "tomatoes" to "tomato",
        "potatoes" to "potato",
        "chilli" to "chili",
        "chillies" to "chili",
        "chilies" to "chili",
        "yoghurt" to "yogurt",
        "karbmaster" to "carbmaster",
        "daal" to "dal",
        "dhal" to "dal",
        "dahl" to "dal",
        "chapatti" to "chapati",
        "chappatti" to "chapati",
        "aubergine" to "eggplant",
        "brinjal" to "eggplant",
        "subji" to "sabzi",
        "sabji" to "sabzi",
        "biriyani" to "biryani",
        "khichadi" to "khichdi",
        "khichri" to "khichdi",
        "mung" to "moong",
        "gujerati" to "gujarati",
        "garbanzo" to "chickpea",
        "chickpeas" to "chickpea",
        "capsicum" to "pepper",
        "cilantro" to "coriander",
        "mangos" to "mango",
        "mangoes" to "mango",
        "avocados" to "avocado",
        "quiches" to "quiche",
        "ceviches" to "ceviche",
    )

// They don't end in "y" when there is one of them.
internal val otherIes =
    setOf(
        "cookies", "brownies", "smoothies", "veggies", "calories", "movies", "hoagies", "sweeties", "smokies",
        "species", "series",
    )

/** Berries and berry, or peaches and peach, are one word. So is what is typed on the way, such as berrie. */
private fun singular(word: String): String =
    when {
        word.length < 5 || word in otherIes -> word
        word.endsWith("ies") -> word.dropLast(3) + "y"
        word.endsWith("rrie") -> word.dropLast(2) + "y"
        word.endsWith("rri") -> word.dropLast(1) + "y"
        word.endsWith("ches") || word.endsWith("shes") -> word.dropLast(2)
        else -> word
    }

private val accents = Regex("[\\u0300-\\u036f]+")

/** Jalapeño as jalapeno. The signs of Hindi and other scripts stay, because they are part of the word there. */
internal fun withoutAccents(text: String): String =
    if (text.all { it.code < 128 }) text
    else Normalizer.normalize(Normalizer.normalize(text, Normalizer.Form.NFD).replace(accents, ""), Normalizer.Form.NFC)
private val extras =
    mapOf(
        "thigh" to "meat only",
        "dahi" to "plain yogurt curd dairy",
        "greek" to "fat free 0% dahi curd dairy",
        "toor" to "arhar tur pigeon pea lentils",
        "matar" to "white peas dried",
        "chana" to "chickpeas garbanzo",
        "chick" to "chana",
        "gg" to "gg adrak lasun",
        "whey" to "iso 100",
        "dry" to "raw uncooked",
        "skim" to "nonfat dry",
        "rice" to "cooked white chawal",
        "nut" to "nut nuts kaju",
        "apple" to "fruit seb",
        "banana" to "fruit kela",
        "egg" to "anda",
        "onion" to "pyaaz pyaz kanda",
        "oil" to "tel",
    )
private val space = Regex("[^\\p{L}\\p{M}\\p{Nd}%]+")
private val carbSpace = Regex("\\b[ck]arb\\s*master\\b")
private val nonfat = Regex("\\b(non[ -]*fat|fat[ -]*free|0%[ -]*fat)\\b")

fun tokens(text: String) =
    withoutAccents(text)
        .lowercase(Locale.US)
        .replace("'", "")
        .replace("’", "")
        .replace(carbSpace, "carbmaster")
        .replace(nonfat, "nonfat")
        .split(space)
        .filter { it.isNotEmpty() }
        .map { aliases[it] ?: singular(it) }

private fun nearWord(a: String, b: String): Boolean {
    if (a.length < 5 || b.length < 5 || kotlin.math.abs(a.length - b.length) > 1) return false
    if (a.length == b.length)
        return a.indices.count { a[it] != b[it] } == 1 ||
            (0 until a.lastIndex).any { i -> a.replaceRange(i, i + 2, "${a[i+1]}${a[i]}") == b }
    val long = if (a.length > b.length) a else b
    val short = if (a.length > b.length) b else a
    return long.indices.any { long.removeRange(it, it + 1) == short }
}

private val exactTraits =
    setOf(
        "raw",
        "cooked",
        "boneless",
        "skinless",
        "nonfat",
        "roasted",
        "salted",
        "unsalted",
        "dry",
        "drained",
    )

// Complete common ingredient words should not expand into unrelated compounds.
private val completeIngredients =
    setOf(
        "egg",
        "eggplant",
        "eggnog",
        "apple",
        "pineapple",
        "rice",
        "milk",
        "nut",
        "pea",
        "oat",
        "oil",
        "chicken",
        "banana",
        "onion",
        "cashew",
        "yogurt",
        "corn",
        "beef",
        "pork",
        "fish",
        "salt",
        "tea",
        "coffee",
    )

private fun literalMatch(word: String, candidate: String): Boolean =
    word == candidate || (word !in completeIngredients && candidate.startsWith(word))

data class SearchRow(val f: Food) {
    /** The same food under each of its other names. */
    private val others: List<SearchRow> =
        f.otherNames.orEmpty().map { other ->
            val title = f.parsedTitle
            SearchRow(f.copy(name = if (f.recipe) recipeName(other, title.traits) else title.copy(main = other).stored(), otherNames = null))
        }

    private val main = tokens(f.name.substringBefore(". ").substringBefore('•'))
    val title = tokens(f.name)
    private val tags =
        tokens(
            (extras[f.key] ?: "") +
                " " +
                dishWords[f.key].orEmpty() +
                " " +
                (if ("yogurt" in title && "soy" !in title && "almond" !in title) " dairy curd dahi"
                else "") +
                (if (
                    "milk" in main &&
                        title.none {
                            it in setOf("soy", "almond", "coconut", "oat", "rice", "plant")
                        }
                )
                    " dairy doodh"
                else "") +
                (if ("milk" in main && "dry" in title) " powder" + if ("nonfat" in title) " skim" else ""
                else "") +
                (if ("cashew" in main) " nut kaju" else "") +
                (if ("chicken" in main) " poultry" else "") +
                (if (main.any { it in setOf("apple", "banana", "orange", "pear", "pineapple") })
                    " fruit"
                else "") +
                (if (f.key.startsWith("carb_"))
                    " frys 0% " + f.note.substringAfter("·").substringBefore("·")
                else "") +
                " " +
                f.key.removePrefix("fdc_")
        )

    // A dish is also called by its other names, such as aloo gobi.
    private val names = title + tokens(dishWords[f.key].orEmpty())

    fun related(q: List<String>): Boolean = relatedHere(q) && others.all { it.related(q) }

    private fun relatedHere(q: List<String>) =
        q.any { w -> names.none { literalMatch(w, it) } && w != f.key.removePrefix("fdc_") }

    // Egg-containing dishes are secondary to actual eggs.
    fun primary(q: List<String>): Boolean = primaryHere(q) || others.any { it.primary(q) }

    private fun primaryHere(q: List<String>): Boolean {
        if (q.size == 1 && q[0].all { it.isDigit() }) return true
        if (q == listOf("egg"))
            return (main == listOf("egg") || main == listOf("chicken", "egg")) &&
                title.none {
                    it in
                        setOf(
                            "duck",
                            "goose",
                            "quail",
                            "turkey",
                            "dried",
                            "frozen",
                            "substitute",
                            "mixture",
                        )
                }
        return !relatedHere(q) && q.any { w -> main.any { literalMatch(w, it) } }
    }

    /** The lower, the better. Below 0 it doesn't match. Every name counts alike. */
    fun score(q: List<String>): Int {
        val own = scoreHere(q)
        return if (others.isEmpty()) own else (others.map { it.score(q) } + own).filter { it >= 0 }.minOrNull() ?: -1
    }

    /** The other name that fits the words [q] best, when the food's own name doesn't have them. */
    fun foundAs(q: List<String>): String? {
        if (q.isEmpty() || others.isEmpty() || scoreHere(q) >= 0 && !relatedHere(q)) return null
        val best = others.indices.map { it to others[it] }.filter { (_, name) -> name.score(q) >= 0 && !name.related(q) }.minByOrNull { (_, name) -> name.score(q) }
        return best?.let { f.otherNames!![it.first] }
    }

    private fun scoreHere(q: List<String>): Int {
        if (q.isEmpty()) return 0
        if (q.size == 1 && q[0].all { it.isDigit() })
            return if (q[0] == f.key.removePrefix("fdc_")) 0 else -1
        if (q == main) {
            val specialty =
                setOf(
                    "dried",
                    "frozen",
                    "powder",
                    "powdered",
                    "salted",
                    "pasteurized",
                    "duck",
                    "goose",
                    "quail",
                    "turkey",
                    "substitute",
                    "mixture",
                )
            return (if ("raw" in title) 0 else 1) +
                title.count { it in specialty } * 8 +
                title.count { it in setOf("white", "yolk") } * 3
        }
        if (q == title) return 1
        if (q.any { it in exactTraits && it !in title }) return -1
        var penalty = 3
        for (w in q) {
            penalty +=
                when {
                    w in main -> 0
                    w in title -> 1
                    w.isNotEmpty() && main.any { literalMatch(w, it) } -> 2
                    w.isNotEmpty() && title.any { literalMatch(w, it) } -> 4
                    w == f.key.removePrefix("fdc_") -> 2
                    w.length >= 3 && w in tags -> 8
                    w.length >= 3 && tags.any { literalMatch(w, it) } -> 10
                    w.length >= 5 &&
                        w !in completeIngredients &&
                        (main + title + tags).any { nearWord(w, it) } -> 15
                    else -> return -1
                }
        }
        return penalty * 100 +
            (if ("raw" in title) 0 else if ("cooked" in title) 10 else 2) +
            title.size
    }
}

fun rankFoods(rows: List<SearchRow>, query: String): List<Food> {
    val terms = tokens(query)
    if (terms.isEmpty()) return emptyList()
    return rows
        .mapNotNull {
            val v = it.score(terms)
            if (v < 0) null else v to it.f
        }
        .sortedBy { it.first }
        .map { it.second }
}

fun List<Food>.matched(q: String) = if (q.isBlank()) this else rankFoods(map(::SearchRow), q)

private object OfflineFoods {
    @Volatile var rows: List<SearchRow>? = null

    /** The last search, so coming back to it finds its results at once. */
    @Volatile var last: Pair<String, List<Food>>? = null

    fun load(c: android.content.Context) =
        rows
            ?: synchronized(this) {
                rows
                    ?: run {
                            val dishes = c.assets.open("dishes.tsv").bufferedReader().useLines { lines -> lines.map(::fromDish).toList() }
                            // First the words, because every row looks its own up.
                            dishWords = dishes.associate { (food, words) -> food.key to words }
                            dishes.map { SearchRow(it.first) } +
                                c.assets.open("usda.tsv").bufferedReader().useLines { lines -> lines.map { SearchRow(fromUSDA(it)) }.toList() }
                        }
                        .also { rows = it }
            }
}

@Composable
fun offlineMatches(query: String, active: Boolean): List<Food>? {
    val ctx = LocalContext.current.applicationContext
    if (!active || tokens(query).isEmpty()) return emptyList()
    val results =
        key(query) {
            produceState(OfflineFoods.last?.takeIf { it.first == query }?.second, query) {
                if (value != null) return@produceState
                delay(130)
                value =
                    withContext(Dispatchers.Default) { rankFoods(OfflineFoods.load(ctx), query) }
                        .also { OfflineFoods.last = query to it }
            }
        }
    return results.value
}

fun Diary.include(items: Collection<Food>, parts: List<Portion>): Diary {
    val keys = parts.map { it.food }.toSet() - foods.map { it.key }.toSet()
    return copy(foods = foods + items.filter { it.key in keys }.distinctBy { it.key })
}
