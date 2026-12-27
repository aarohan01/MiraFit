package dev.mirafit

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

/** The units offered for every new ingredient, in the order of the wheel. */
val standardUnits = listOf("g", "oz", "ml", "fl oz", "unit", "tsp", "tbsp", "cup")

private val gramsPerUnit = mapOf("g" to 1.0, "oz" to 28.35)

// Nutrition labels count a cup as 240 ml.
private val mlPerUnit =
    mapOf("ml" to 1.0, "fl oz" to 30.0, "cup" to 240.0, "tbsp" to 15.0, "tsp" to 5.0)

private fun sizesOf(unit: String): Map<String, Double>? =
    listOf(gramsPerUnit, mlPerUnit).firstOrNull { unit in it }

/** Whether both units measure weight, or both measure volume. */
internal fun sameKind(a: String, b: String): Boolean = a == b || sizesOf(a)?.containsKey(b) == true

/** How much of [unit] equals one of the [known] amounts, when both measure weight or both volume. */
fun equalAmount(known: Map<String, Double>, unit: String): Double? {
    val sizes = sizesOf(unit) ?: return null
    val (other, amount) = known.entries.firstOrNull { it.key in sizes } ?: return null
    return amount * sizes.getValue(other) / sizes.getValue(unit)
}

/** Where an amount starts when its unit is chosen. */
internal fun startAmount(unit: String): Double = if (unit == "g" || unit == "ml") 100.0 else 1.0

/** The other units that MiraFit works out by itself from [unit]: weights from a weight, volumes from a volume. */
internal fun unitsLike(unit: String): List<String> = standardUnits.filter { it != unit && sameKind(it, unit) }

/** What a recipe starts with when this food is added to it: 100 g, 100 mL, 1 of its unit, or a dish's own portion. */
internal fun Food.start(): Portion =
    if (recipe || dish) standard() else units.keys.first().let { Portion(key, startAmount(it), it) }

// Every value means quantity of that unit for the existing nutrition reference.
fun Food.withPortions(): Food {
    val g = units["g"]
    val extra = linkedMapOf<String, Double>()
    fun grams(unit: String, weight: Double) {
        if (g != null) extra[unit] = g / weight
    }
    // USDA SR 09003, 09040 edible size conventions. Nut weight is an estimate.
    when (key) {
        "apple",
        "fdc_171688" -> {
            grams("small apple", 149.0)
            grams("medium apple", 182.0)
            grams("large apple", 223.0)
        }
        "banana",
        "fdc_173944" -> {
            grams("small banana", 101.0)
            grams("medium banana", 118.0)
            grams("large banana", 136.0)
        }
        "nut" -> grams("nut", 28.0 / 18.0)
    }
    // A recipe's cup is whatever cup it was made in, so only its weight converts.
    for (unit in if (recipe) gramsPerUnit.keys else gramsPerUnit.keys + mlPerUnit.keys)
        equalAmount(units, unit)?.let { extra[unit] = it }
    return copy(
        units = LinkedHashMap(units).apply { extra.forEach { (k, v) -> putIfAbsent(k, v) } }
    )
}

fun Portion.convert(f: Food, to: String): Portion {
    val n = amount / f.units.getValue(unit) * edible / 100.0
    return copy(amount = n * f.units.getValue(to), unit = to, edible = 100.0)
}

private fun Portion.amountIn(f: Food, to: String): Double? =
    f.units[to]?.let { amount / f.units.getValue(unit) * edible / 100.0 * it }

fun Portion.gramsOf(f: Food): Double? = amountIn(f, "g")

/** Marks recipes whose weight was added up from their ingredients instead of typed. */
private const val ESTIMATED_WEIGHT = "estimated ingredient weight"

val Food.weightIsEstimated
    get() = ESTIMATED_WEIGHT in note

fun Food.withEstimatedNote() = if (weightIsEstimated) this else copy(note = "$note · $ESTIMATED_WEIGHT")

/**
 * What the ingredients weigh together. Water, milk, and other foods measured by volume count as 1 g
 * per mL. Null when an ingredient has neither a weight nor a volume.
 */
internal fun estimatedWeight(parts: List<Portion>, food: (String) -> Food): Double? {
    val weights = parts.map { p -> food(p.food).let { p.gramsOf(it) ?: p.amountIn(it, "ml") } }
    return if (weights.isEmpty() || weights.any { it == null }) null
    else weights.filterNotNull().sum()
}

fun Diary.estimatedWeight(parts: List<Portion>): Double? = estimatedWeight(parts, ::food)

/** Recipes saved without a weight get an estimated one, so they can be logged in grams too. */
internal fun List<Food>.withRecipeWeights(): List<Food> {
    val done = linkedMapOf<String, Food>()
    // Ingredients always precede the recipes that use them.
    for (f in this) {
        val weight =
            if (f.recipe && !f.deleted && "g" !in f.units) estimatedWeight(f.parts, done::getValue) else null
        done[f.key] =
            if (weight?.positive() != true) f
            else f.copy(units = LinkedHashMap(f.units).apply { put("g", weight) }).withEstimatedNote().withPortions()
    }
    return done.values.toList()
}

/** Recipes were once logged in servings. Older entries keep that unit, and new ones don't offer it. */
private fun isServing(unit: String) = unit.lowercase() in setOf("serving", "servings")

/** The units to choose from: units of one kind stand together, and the whole recipe comes last. */
internal fun Food.unitChoices(current: String? = null): List<String> {
    val offered = units.keys.filter { it == current || !recipe || !isServing(it) }
    val order = offered.flatMap { unit -> listOf(unit) + standardUnits.filter { it in offered && sameKind(it, unit) } }
        .distinct()
    return if (recipe) order.sortedBy { it == "batch" } else order
}

/** The same amount in a unit that is still offered. Servings become grams, or a part of the recipe. */
internal fun Food.offered(p: Portion): Portion =
    when {
        !recipe || !isServing(p.unit) -> p
        "g" in units -> p.convert(this, "g").let { it.copy(amount = maxOf(1.0, kotlin.math.round(it.amount))) }
        else -> p.convert(this, "batch")
    }

fun Diary.suggestedPortion(f: Food, category: Int? = null): Portion =
    log.asReversed()
        .firstOrNull {
            (it.portion.food == f.key || it.portion.food in f.former.orEmpty()) &&
                (category == null || it.category == category) &&
                it.portion.unit in f.units
        }
        ?.let { f.offered(it.portion.copy(food = f.key)) } ?: f.standard()

/** Whether it is more than another way to write the [other] one. */
private fun Portion.differs(other: Portion) =
    unit != other.unit || precise(amount) != precise(other.amount) || precise(edible) != precise(other.edible)

fun precise(v: Double) = String.format(Locale.US, "%.8f", v).trimEnd('0').trimEnd('.')

fun displayUnit(u: String) =
    when (u) {
        "batch" -> "recipe"
        "ml" -> "mL"
        "unit" -> "piece"
        else -> u
    }

/** Whether people weigh this food with bones, peel, or a stone that they don't eat. */
internal fun Food.hasWaste(): Boolean {
    val words = tokens(name)
    return words.any { it in foodsWithWaste } && words.none { it in foodsWithoutWaste }
}

private val foodsWithWaste =
    tokens(
            "chicken turkey duck goose beef pork lamb mutton goat veal ham rib fish salmon tuna cod " +
                "trout tilapia mackerel sardine shrimp prawn crab lobster banana orange mango melon " +
                "watermelon pineapple avocado peach plum cherry apricot papaya pomegranate lychee"
        )
        .toSet()

private val foodsWithoutWaste =
    tokens(
            "powder oil juice broth stock soup sauce gravy dry dried canned ground minced boneless " +
                "nugget sausage salami bologna frankfurter egg milk yogurt bread cake pie candy cereal " +
                "beverage drink peeled"
        )
        .toSet()

fun Portion.label() =
    amount.shown() + " " + displayUnit(unit) + if (edible < 100) " • " + edible.f() + "% edible" else ""

fun Portion.shortLabel() =
    amount.shown() + " " + displayUnit(unit) + if (edible < 100) " edible" else ""

@Composable
fun PortionChip(p: Portion, f: Food, muted: Boolean = false, click: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Surface(
        Modifier.clip(ControlShape)
            .pressMotion(interaction)
            .clickable(
                interactionSource = interaction,
                indication = LocalIndication.current,
                onClick = click,
            )
            .semantics { contentDescription = "Change " + f.name }
            .heightIn(min = 44.dp),
        color = if (muted) Color.Transparent else MaterialTheme.colorScheme.primaryContainer,
        shape = ControlShape,
    ) {
        val ink = if (muted) MaterialTheme.colorScheme.onSurfaceVariant
            else MaterialTheme.colorScheme.onPrimaryContainer
        Row(
            Modifier.padding(horizontal = if (muted) 6.dp else 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                p.shortLabel(),
                fontSize = TextSize.SMALL,
                fontWeight = if (muted) FontWeight.Medium else FontWeight.Bold,
                color = ink,
            )
            Icon(
                Icons.Default.KeyboardArrowDown,
                null,
                Modifier.size(17.dp),
                tint = ink,
            )
        }
    }
}

internal fun wheelAmounts(unit: String, exact: Double): List<Double> {
    val common =
        if (unit == "g" || unit == "ml")
            ((1..10).toList() +
                    (15..200 step 5).toList() +
                    (210..500 step 10).toList() +
                    (525..1000 step 25).toList())
                .map { it.toDouble() }
        else
            listOf(0.125, 0.25, 1.0 / 3, 0.5, 2.0 / 3, 0.75) +
                (2..20).map { it / 2.0 } +
                (11..30).map { it.toDouble() }
    return (common + exact).distinct().sorted()
}

internal fun wheelNumber(amount: Double): String =
    when (amount) {
        0.125 -> "⅛"
        0.25 -> "¼"
        1.0 / 3 -> "⅓"
        0.5 -> "½"
        2.0 / 3 -> "⅔"
        0.75 -> "¾"
        else ->
            if (amount < 0.001) precise(amount)
            else String.format(Locale.US, "%,.3f", amount).trimEnd('0').trimEnd('.')
    }

/** The height of one line of a wheel. A wheel shows three. */
@Composable
private fun wheelRowHeight() = 44.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)

/**
 * Takes the place of the wheel of amounts while a number is typed. It is as high as the wheel, and the field stands
 * on the wheel's middle line, so it stays level with the unit beside it. "Done" is below the field.
 */
@Composable
internal fun TypedAmount(
    unit: String,
    text: String,
    valid: Boolean,
    modifier: Modifier = Modifier,
    done: () -> Unit,
    update: (String) -> Unit,
) {
    var typed by remember { mutableStateOf(TextFieldValue(text, TextRange(0, text.length))) }
    val request = remember { FocusRequester() }
    val rowHeight = wheelRowHeight()
    val c = MaterialTheme.colorScheme
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Hint("Amount")
        Spacer(Modifier.height(rowHeight))
        BasicTextField(
            typed,
            {
                val next = withDot(it.text, typed.text)
                val changed = next != typed.text
                typed = if (next == it.text) it else TextFieldValue(next, if (next.length == it.text.length) it.selection else TextRange(next.length))
                if (changed) update(next)
            },
            Modifier.fillMaxWidth()
                .height(rowHeight)
                .focusRequester(request)
                .semantics { contentDescription = "Amount" + if (unit.isEmpty()) "" else " (" + displayUnit(unit) + ")" },
            textStyle =
                LocalTextStyle.current.copy(
                    color = c.onPrimaryContainer,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                ),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { done() }),
            singleLine = true,
            cursorBrush = SolidColor(c.primary),
        ) { field ->
            Box(
                Modifier.fillMaxSize()
                    .background(c.primaryContainer, ControlShape)
                    .border(2.dp, c.primary, ControlShape)
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                field()
            }
        }
        Box(Modifier.height(rowHeight), contentAlignment = Alignment.Center) {
            TextAction(done, enabled = valid, edge = null) { Text("Done") }
        }
        StartTyping(request)
    }
}

@Composable
internal fun <T> PortionWheel(
    choices: List<T>,
    current: T,
    label: String,
    modifier: Modifier = Modifier,
    // A new value turns the wheel back to [current], also when the choices stay the same.
    reset: Any? = null,
    format: (T) -> String,
    onCenterTap: (() -> Unit)? = null,
    onChoose: (T) -> Unit,
) {
    key(choices, reset) {
        val state = rememberLazyListState(choices.indexOf(current).coerceAtLeast(0))
        val snap = rememberSnapFlingBehavior(state)
        val scope = rememberCoroutineScope()
        val choose by rememberUpdatedState(onChoose)
        val moves = moves()
        val haptics = LocalHaptics.current
        val centered by remember {
            derivedStateOf {
                val layout = state.layoutInfo
                val middle = (layout.viewportStartOffset + layout.viewportEndOffset) / 2
                layout.visibleItemsInfo.minByOrNull { abs(it.offset + it.size / 2 - middle) }?.index
            }
        }
        // Every value that a finger turns past can be felt.
        LaunchedEffect(state) {
            snapshotFlow { centered.takeIf { state.isScrollInProgress } }
                .filterNotNull()
                .distinctUntilChanged()
                .drop(1)
                .collect { haptics.play(Feel.STEP) }
        }
        LaunchedEffect(state) {
            snapshotFlow { if (state.isScrollInProgress) null else centered }
                .filterNotNull()
                .collect { choose(choices[it]) }
        }
        val rowHeight = wheelRowHeight()
        Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
            Hint(label)
            Box(Modifier.fillMaxWidth().height(rowHeight * 3)) {
                Box(
                    Modifier.align(Alignment.Center)
                        .fillMaxWidth()
                        .height(rowHeight)
                        .clip(ControlShape)
                        .background(MaterialTheme.colorScheme.primaryContainer)
                )
                LazyColumn(
                    modifier = Modifier.fillMaxSize().semantics { testTag = label + " wheel" },
                    state = state,
                    contentPadding = PaddingValues(vertical = rowHeight),
                    flingBehavior = snap,
                    userScrollEnabled = choices.size > 1,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    itemsIndexed(choices) { index, value ->
                        val active = (centered ?: state.firstVisibleItemIndex) == index
                        val click =
                            if (active && onCenterTap != null)
                                Modifier.clickable(
                                    onClickLabel = "Type exact amount",
                                    onClick = onCenterTap,
                                )
                            else if (!active)
                                Modifier.clickable {
                                    scope.launch { if (moves) state.animateScrollToItem(index) else state.scrollToItem(index) }
                                }
                            else Modifier
                        Box(
                            Modifier.fillMaxWidth().height(rowHeight).then(click).semantics {
                                selected = active
                            },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                format(value),
                                Modifier.padding(horizontal = 6.dp),
                                color =
                                    if (active) MaterialTheme.colorScheme.onPrimaryContainer
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (active && onCenterTap != null)
                                Icon(
                                    Icons.Default.Edit,
                                    null,
                                    Modifier.align(Alignment.CenterEnd)
                                        .padding(end = 8.dp)
                                        .size(14.dp),
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                        }
                    }
                }
            }
        }
    }
}

/** Sets how much of a food. With [open] all nutrients are in sight from the start, on every visit. */
@Composable
fun PortionEditor(
    f: Food,
    original: Portion?,
    action: String,
    open: Boolean = false,
    /** Asks before a changed amount is dropped, and one of a food that was [replaced] in any case. */
    guard: LeaveGuard? = null,
    replaced: Boolean = false,
    /** Opens the food itself to change it. It gets the amount that is set so far. */
    edit: ((Portion) -> Unit)? = null,
    submit: (Portion) -> Unit,
) {
    var p by rememberSaveable(f.key, original, saver = keptState(Portion::class.java)) { mutableStateOf(original ?: f.standard()) }
    var exact by rememberSaveable(f.key, original) { mutableDoubleStateOf(p.amount) }
    var qty by rememberSaveable(f.key, original) { mutableStateOf(precise(p.amount)) }
    var editAmount by rememberSaveable(f.key, original) { mutableStateOf(false) }
    var waste by rememberSaveable(f.key, original) { mutableStateOf(p.edible < 100) }
    var edible by rememberSaveable(f.key, original) { mutableStateOf(precise(p.edible)) }
    var showNutrients by rememberSaveable(f.key, original) { mutableStateOf(open) }
    // Going back to a unit brings back the amount that was set in it.
    val amounts = remember(f.key, original) { mutableMapOf<String, Double>() }
    val cur =
        p.copy(
            amount =
                if (editAmount && qty != precise(p.amount)) qty.toDoubleOrNull() ?: 0.0
                else p.amount,
            edible = if (p.unit == "g" && waste) edible.toDoubleOrNull() ?: 0.0 else p.edible,
        )
    guard?.Watch(replaced || cur.differs(original ?: f.standard()))
    val units = remember(f, original) { f.unitChoices(original?.unit) }
    val keyboard = LocalSoftwareKeyboardController.current
    fun finishAmount() {
        keyboard?.hide()
        if (!cur.amount.positive()) return
        exact = cur.amount
        p = p.copy(amount = cur.amount)
        editAmount = false
    }
    Liner {
        Column(Modifier.weight(1f)) {
            FoodName(f, title = true)
            OtherNames(f)
        }
        RecipeMark(f)
        if (edit != null)
            TextAction({
                keyboard?.hide()
                edit(if (cur.amount.positive()) cur else p)
            }, edge = Edge.END) {
                Text("Edit")
            }
    }
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (editAmount) {
            TypedAmount(p.unit, qty, cur.amount.positive(), Modifier.weight(1f), ::finishAmount) { qty = it }
        } else {
            PortionWheel(
                wheelAmounts(p.unit, exact),
                p.amount,
                "Amount",
                Modifier.weight(1f),
                reset = p.unit,
                format = ::wheelNumber,
                onCenterTap = {
                    qty = precise(p.amount)
                    editAmount = true
                },
                onChoose = { if (p.amount != it) p = p.copy(amount = it) },
            )
        }
        PortionWheel(
            units,
            p.unit,
            "Unit",
            Modifier.weight(1f),
            format = ::displayUnit,
        ) { unit ->
            if (unit != p.unit) {
                if (cur.amount.positive()) amounts[p.unit] = cur.amount
                val amount = amounts[unit] ?: startAmount(unit)
                p = Portion(f.key, amount, unit)
                exact = amount
                qty = precise(amount)
                edible = "100"
                waste = false
            }
        }
    }
    if (p.unit == "g" && (waste || remember(f.name) { !f.recipe && f.hasWaste() })) {
        var asked by remember { mutableStateOf(false) }
        val percent = remember { FocusRequester() }
        TextAction({
            waste = !waste
            asked = waste
            if (!waste) p = p.copy(edible = 100.0)
        }) {
            Text(if (waste) "Weighed without bones or peel" else "Weighed with bones or peel?")
        }
        if (waste) {
            Input("Edible %", edible, true, Modifier.fillMaxWidth().focusRequester(percent), enter = Enter.CLOSE) {
                edible = it
            }
            StartTyping(percent, asked)
            Hint("How much of the weight you eat. Only that part is counted.")
        }
    }
    if (
        p.unit in
            listOf(
                "small apple",
                "medium apple",
                "large apple",
                "small banana",
                "medium banana",
                "large banana",
                "nut",
            )
    )
        Hint("Estimated edible weight · " + (cur.gramsOf(f)?.shown() ?: "—") + " g")
    val n = runCatching { cur.of(f) }.getOrNull()
    if (n != null) {
        Column {
            Liner {
                Text(
                    kcalText(n.kcal) + " · " + grams(n.knownProtein) + " protein",
                    Modifier.weight(1f),
                    fontWeight = FontWeight.SemiBold,
                )
                TextAction({ showNutrients = !showNutrients }, edge = Edge.END) {
                    Text(if (showNutrients) "Hide nutrients" else "All nutrients")
                }
            }
            Fold(showNutrients) {
                NutrientList(n.text(), Modifier.padding(top = 9.dp).semantics { testTag = "Nutrients" }, calories = false)
            }
        }
    } else Hint("Check amount and edible %")
    Hint(f.note)
    PageAction(action, n != null) {
        keyboard?.hide()
        submit(cur)
    }
}

/** Puts the word for a recipe right above its amount, in line with the food's name and calories. */
@Composable
fun MarkedPortion(f: Food, chip: @Composable () -> Unit) {
    if (!f.recipe) chip()
    else
        Column(horizontalAlignment = Alignment.End) {
            RecipeMark(f, Modifier.padding(end = 10.dp))
            // Only the chip's text takes up space. Its touch area reaches over the word and below the row.
            Box(Modifier.overhang(Edge.END, 0.dp, 12.dp)) { chip() }
        }
}

@Composable
fun FoodSearchRow(
    f: Food,
    p: Portion,
    choose: () -> Unit,
    add: () -> Unit,
    selected: Boolean = false,
    related: Boolean = false,
    /** Whether the plus selects the food, and can be felt. Otherwise it leads on, like any button. */
    selects: Boolean = true,
    /** What a long press on the row does: it opens the food itself to change it. */
    edit: (() -> Unit)? = null,
) {
    val haptics = LocalHaptics.current
    val touch =
        if (edit == null) Modifier.clickable(onClick = choose)
        else
            Modifier.combinedClickable(
                onLongClickLabel = "Edit",
                onLongClick = {
                    haptics.play(Feel.HELD)
                    edit()
                },
                hapticFeedbackEnabled = false,
                onClick = choose,
            )
    // The whole row opens the food. The amount and the plus lie on top of it.
    BoxWithConstraints(Modifier.fillMaxWidth().then(touch).padding(LocalRowRoom.current)) {
        val compact =
            maxWidth < 278.dp ||
                LocalDensity.current.fontScale > 1.25f ||
                p.shortLabel().length > 17
        @Composable
        fun Identity(modifier: Modifier = Modifier) {
            Column(modifier) {
                FoodName(f)
                val n = p.of(f)
                Hint(
                    kcalText(n.kcal) +
                        if (related) " · Related match" else ""
                )
            }
        }
        @Composable
        fun AddButton() {
            val interaction = remember { MutableInteractionSource() }
            IconButton(
                {
                    add()
                    if (selects) haptics.play(if (selected) Feel.OFF else Feel.ON)
                },
                Modifier.overhang(Edge.END, 17.dp).pressMotion(interaction),
                interactionSource = interaction,
            ) {
                Icon(
                    if (selected) Icons.Default.Check else Icons.Default.Add,
                    (if (selected) "Deselect " else "Add ") + f.name,
                    Modifier.size(21.dp),
                    tint = if (selected) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (compact) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Liner {
                    Artwork(f)
                    Identity(Modifier.weight(1f))
                    RecipeMark(f)
                }
                Liner {
                    Spacer(Modifier.weight(1f))
                    PortionChip(p, f, muted = true, click = choose)
                    AddButton()
                }
            }
        } else {
            Liner {
                Artwork(f)
                Identity(Modifier.weight(1f))
                MarkedPortion(f) { PortionChip(p, f, muted = true, click = choose) }
                AddButton()
            }
        }
    }
}
