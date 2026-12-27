package dev.mirafit

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val PRODUCTS = "https://world.openfoodfacts.org/api/v2/product/"

/** The page about a product, for people. */
internal const val PRODUCT_PAGE = "https://world.openfoodfacts.org/product/"

/** Open Food Facts asks every app to say what it is. This names no person and no phone. */
private const val CALLER = "MiraFit (Android)"

/** Where the numbers of a scanned product come from. Its license asks for the name. */
const val PRODUCT_SOURCE = "Open Food Facts"

/** Open Food Facts has too much to do, or something is wrong there. */
class ProductsBusy : IOException()

/** What Open Food Facts knows about a barcode. */
data class Product(
    val code: String,
    val title: FoodTitle,
    /** Null when the calories are missing or can't be right. */
    val food: Food?,
    /** Why there is no [food], or what to look at. */
    val doubt: Doubt? = null,
)

enum class Doubt {
    /** No calories are listed. */
    NO_NUMBERS,

    /** More than 100 g of nutrients in 100 g, or more calories than pure fat has. */
    IMPOSSIBLE,

    /** The calories are far from what the nutrients add up to. */
    UNEVEN,
}

/** What Open Food Facts answers about a [code], or null when it doesn't list it. Tests put something else here. */
internal var askForProduct: suspend (String) -> String? = { code -> withContext(Dispatchers.IO) { download(code) } }

private fun download(code: String): String? {
    require(code.all { it in '0'..'9' })
    val fields =
        "code,product_name,product_name_en,brands,quantity,product_quantity_unit,serving_size,serving_quantity," +
            "serving_quantity_unit,nutriments"
    val h = URL("$PRODUCTS$code?fields=$fields").openConnection() as HttpURLConnection
    try {
        h.connectTimeout = 10000
        h.readTimeout = 15000
        h.instanceFollowRedirects = false
        h.setRequestProperty("User-Agent", CALLER)
        h.setRequestProperty("Accept", "application/json")
        return when (h.responseCode) {
            200 -> h.inputStream.bufferedReader().use { it.readText() }
            // Shampoo and pet food are listed elsewhere, and the answer only points there.
            404, in 300..399 -> null
            else -> throw ProductsBusy()
        }
    } finally {
        h.disconnect()
    }
}

/** Looks a barcode up. Null when Open Food Facts doesn't list it. */
internal suspend fun findProduct(code: String): Product? {
    val text =
        try {
            askForProduct(code) ?: return null
        } catch (e: SocketTimeoutException) {
            // There is a connection, only no answer.
            throw ProductsBusy()
        }
    return try {
        readProduct(code, text)
    } catch (e: RuntimeException) {
        throw ProductsBusy()
    }
}

private fun JsonObject.text(name: String): String =
    get(name)?.takeIf { it.isJsonPrimitive }?.asString.orEmpty().filterNot { it.isISOControl() }.trim()

/** Numbers arrive as numbers or as text. */
private fun JsonObject.number(name: String): Double? =
    get(name)?.takeIf { it.isJsonPrimitive }?.asString?.trim()?.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }

private val milliliters = Regex("""\d\s*(ml|cl|dl|l|lt|ltr|litre|liter|fl\.? ?oz)\b""", RegexOption.IGNORE_CASE)

private val grams = Regex("""\d\s*(g|gm|gms|gram|grams|kg|oz)\b""", RegexOption.IGNORE_CASE)

/** The signs that separate the parts of a stored name can't be inside one of them. */
private fun plain(s: String) = s.replace('•', ' ').replace(". ", " ").replace(Regex("\\s+"), " ").trim().trimEnd('.').take(120)

/** Reads the answer of Open Food Facts. Nutrients that aren't listed stay unknown, and nothing is worked out for them. */
internal fun readProduct(code: String, answer: String): Product? {
    val p = JsonParser.parseString(answer).asJsonObject.get("product")?.takeIf { it.isJsonObject }?.asJsonObject ?: return null
    val listed = plain(p.text("brands").substringBefore(','))
    // Some products are named after their own number.
    val whole = plain(p.text("product_name").ifEmpty { p.text("product_name_en") }).takeUnless { productCode(it) != null }.orEmpty()
    val brand = if (listed.equals(whole, ignoreCase = true)) "" else listed
    // Many names begin with the brand, which has a place of its own.
    val name =
        if (brand.isNotEmpty() && whole.startsWith("$brand ", ignoreCase = true)) whole.drop(brand.length).trim(' ', '-', ',')
        else whole
    val title = formatLabel(name, brand, "")
    val n = p.get("nutriments")?.takeIf { it.isJsonObject }?.asJsonObject ?: JsonObject()
    fun per100(nutrient: String) = n.number(nutrient + "_100g")
    // Only the energy is sometimes given in kilojoules alone.
    val kcal = per100("energy-kcal") ?: (per100("energy-kj") ?: per100("energy"))?.div(4.184)
    if (kcal == null) return Product(code, title, null, Doubt.NO_NUMBERS)
    val nutrients = listOf("proteins", "carbohydrates", "fat").map(::per100)
    val fiber = per100("fiber")
    // Room for rounding on the label.
    if (kcal > 910 || (nutrients + fiber).any { it != null && it > 100 } || nutrients.sumOf { it ?: 0.0 } > 105)
        return Product(code, title, null, Doubt.IMPOSSIBLE)
    // What the package holds says more about that than how it is served: ketchup is poured by the gram.
    val liquid =
        sequenceOf("product_quantity_unit" to "quantity", "serving_quantity_unit" to "serving_size").firstNotNullOfOrNull { (unit, text) ->
            when {
                p.text(unit).isNotEmpty() -> p.text(unit).lowercase() in setOf("ml", "cl", "dl", "l")
                milliliters.containsMatchIn(p.text(text)) -> true
                grams.containsMatchIn(p.text(text)) -> false
                else -> null
            }
        } == true
    val unit = if (liquid) "ml" else "g"
    val serving = p.number("serving_quantity")?.takeIf { it in 1.0..2000.0 }
    // "1/4 cup (23 g)" also says how much a cup is.
    val named =
        if (serving == null) emptyList()
        else householdSizes(p.text("serving_size").lowercase()).filter { !sameKind(it.unit, unit) && (liquid || it.fits(serving)) }
    // Open Food Facts gives all of these in grams.
    val more =
        More.entries.mapNotNull { x ->
            val grams = per100(x.listed)?.takeIf { it <= 100 } ?: return@mapNotNull null
            x.key to grams * when (x.unit) { "mg" -> 1e3; "mcg" -> 1e6; else -> 1.0 }
        }.toMap()
    val food =
        Food(
                name = (if (title.main.isBlank()) title.copy(main = "Product $code") else title).stored(),
                n =
                    Nutrition(
                        kcal,
                        nutrients[0] ?: 0.0,
                        nutrients[1] ?: 0.0,
                        nutrients[2] ?: 0.0,
                        fiber,
                        nutrients.withIndex().sumOf { (i, v) -> if (v == null) 1 shl i else 0 },
                        more.ifEmpty { null },
                    ),
                units =
                    linkedMapOf(unit to 100.0).apply {
                        if (serving != null) put(SERVING, 100.0 / serving)
                        named.forEach { put(it.unit, it.amount * 100.0 / serving!!) }
                    },
                note = "$PRODUCT_SOURCE · $code",
                barcode = code,
            )
            .withPortions()
            .also { it.check() }
    val even = caloriesAgree(values(food.n).map { it?.f().orEmpty() })
    return Product(code, title, food, Doubt.UNEVEN.takeIf { !even })
}

internal const val SERVING = "serving"

/** A product is logged by what its package calls a serving, when that is known. */
internal fun Food.firstPortion(): Portion = if (barcode != null && SERVING in units) Portion(key, 1.0, SERVING) else standard()
