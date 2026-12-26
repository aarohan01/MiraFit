package dev.mirafit

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** What a new ingredient starts with after a scan. [food] has the listed numbers, and with [label] the photo comes next. */
data class Scanned(val code: String, val title: FoodTitle, val food: Food? = null, val doubt: Doubt? = null, val label: Boolean = false)

/** What there is to know about numbers from Open Food Facts before they are used, with a link to the product there. */
@Composable
internal fun SourceHint(code: String, doubt: Doubt?) {
    val c = MaterialTheme.colorScheme
    Text(
        buildAnnotatedString {
            append("From ")
            withLink(LinkAnnotation.Url(PRODUCT_PAGE + code, TextLinkStyles(SpanStyle(color = c.primary)))) { append(PRODUCT_SOURCE) }
            append(", where anyone can add and change products. Compare the numbers with the package.")
        },
        color = c.onSurfaceVariant,
        fontSize = 14.sp,
        lineHeight = 18.sp,
    )
    if (doubt == Doubt.UNEVEN) Problem("The calories don’t fit the other values, so one of them may be wrong.")
}

/** How much a serving is, as the package says it. */
internal fun Food.servingSize(): String? {
    val share = units[SERVING] ?: return null
    val (unit, amount) = units.entries.firstOrNull { it.key == "g" || it.key == "ml" } ?: return null
    return "A serving is " + (amount / share).shown() + " " + displayUnit(unit) + "."
}

/** The amount that was logged last, or else what the package calls a serving. */
private fun Diary.usualPortion(f: Food): Portion =
    if (log.any { it.portion.food == f.key || it.portion.food in f.former.orEmpty() }) suggestedPortion(f) else f.firstPortion()

private sealed interface Step {
    /** Google's scanner is open, or was closed. */
    data object Scanning : Step

    data class Looking(val code: String) : Step

    /** [saved] says that it was in Kitchen already, so nothing was looked up. */
    data class Found(val food: Food, val portion: Portion, val doubt: Doubt?, val saved: Boolean) : Step

    data class Unknown(val code: String, val title: FoodTitle, val doubt: Doubt?) : Step

    /** Not looked up. With a [code] it can be tried again. */
    data class Failed(val title: String, val text: String, val code: String? = null) : Step
}

/**
 * Scans the barcode of a package and shows the product. A product in Kitchen is used as it is saved there. Others are
 * looked up at Open Food Facts, which receives nothing but the number. [use] gets the food and how much of it. Without
 * it, as in Kitchen, a found product goes on to [fill], and one that is there already to [view].
 */
@Composable
fun BarcodePage(
    d: Diary,
    back: () -> Unit,
    fill: (Scanned) -> Unit,
    action: String = "",
    view: (Food) -> Unit = {},
    backLabel: String = "Back",
    chosen: (Food) -> Portion? = { null },
    use: ((Food, Portion) -> Unit)? = null,
) {
    val activity = LocalActivity.current
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf<Step>(Step.Scanning) }
    var typing by remember { mutableStateOf(false) }
    var typed by remember { mutableStateOf("") }

    suspend fun look(code: String) {
        d.withBarcode(code)?.let {
            if (use == null) view(it) else step = Step.Found(it, chosen(it) ?: d.usualPortion(it), null, true)
            return
        }
        step = Step.Looking(code)
        try {
            val product = findProduct(code)
            val food = product?.food
            if (food == null) step = Step.Unknown(code, product?.title ?: FoodTitle(""), product?.doubt)
            else if (use == null) fill(Scanned(code, product.title, food, product.doubt))
            else step = Step.Found(food, food.firstPortion(), product.doubt, false)
        } catch (e: ProductsBusy) {
            step = Step.Failed("$PRODUCT_SOURCE isn’t answering", "Try again in a minute, or use the nutrition label.", code)
        } catch (e: IOException) {
            step = Step.Failed("No connection", "New products are looked up online. The nutrition label works without internet.", code)
        }
    }
    suspend fun scan() {
        step = Step.Scanning
        typing = false
        val raw =
            try {
                scanBarcode(activity ?: return)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                step = Step.Failed("The scanner didn’t open", "Google Play services may still be loading it. Try again in a minute, or type the number.")
                typing = true
                return
            }
        if (raw == null) return back()
        val code = productCode(raw)
        if (code == null) {
            step = Step.Failed("That wasn’t read correctly", "Hold the phone closer to the barcode, or type the number below it.")
            typing = true
        } else look(code)
    }
    LaunchedEffect(Unit) { scan() }

    Column(Modifier.fillMaxSize()) {
        PageHeader("Scan barcode", back, backLabel) {
            if (step !is Step.Scanning && step !is Step.Looking)
                TextAction({ scope.launch { scan() } }, edge = Edge.END) { Text("Scan again") }
        }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 10.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            when (val now = step) {
                Step.Scanning -> {}
                is Step.Looking ->
                    Row(
                        Modifier.padding(vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(Modifier.size(20.dp))
                        Text("Looking up " + now.code + "…")
                    }
                is Step.Found -> {
                    Panel { PortionEditor(now.food, now.portion, action, open = true) { use?.invoke(now.food, it) } }
                    now.food.servingSize()?.let { Hint(it) }
                    if (now.saved) Hint("You already have this one, so it wasn’t looked up.")
                    else {
                        SourceHint(now.food.barcode.orEmpty(), now.doubt)
                        TextAction({ fill(Scanned(now.food.barcode.orEmpty(), parseTitle(now.food.name), now.food, now.doubt)) }) {
                            Text("Correct the numbers")
                        }
                    }
                }
                is Step.Unknown ->
                    Panel {
                        Heading(now.title.main.ifBlank { "Not listed yet" })
                        Text(
                            when (now.doubt) {
                                null -> "$PRODUCT_SOURCE doesn’t know the barcode ${now.code}."
                                Doubt.NO_NUMBERS -> "$PRODUCT_SOURCE lists this product without its calories."
                                else -> "The numbers that $PRODUCT_SOURCE lists for this product can’t be right."
                            } + " Add it once, and MiraFit knows the barcode from then on.",
                            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                        Action("Scan nutrition label") { fill(Scanned(now.code, now.title, label = true)) }
                        SecondAction("Type the numbers") { fill(Scanned(now.code, now.title)) }
                    }
                is Step.Failed ->
                    Panel {
                        Heading(now.title)
                        Text(now.text, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                        val code = now.code
                        if (code != null) {
                            Action("Try again") { scope.launch { look(code) } }
                            SecondAction("Scan nutrition label") { fill(Scanned(code, FoodTitle(""), label = true)) }
                        }
                    }
            }
            if (step is Step.Unknown || step is Step.Failed) {
                if (!typing) TextAction({ typing = true }) { Text("Type another number") }
                else {
                    val field = remember { FocusRequester() }
                    val code = productCode(typed)
                    Panel {
                        Input("Number below the barcode", typed, true, Modifier.fillMaxWidth().focusRequester(field), enter = Enter.CLOSE) {
                            typed = it
                        }
                        if (code == null && typed.count { it.isDigit() } >= 12) Problem("One of the digits isn’t right.")
                        Action("Look up", code != null) {
                            typing = false
                            scope.launch { look(code!!) }
                        }
                    }
                }
            }
        }
    }
}
