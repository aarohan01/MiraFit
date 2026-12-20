package dev.mirafit

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

// Every value means quantity of that unit for the existing nutrition reference.
fun Food.withPortions(): Food {
    val g = units["g"]
    val ml = units["ml"] ?: if (key == "oil") units["tbsp"]?.times(15) else null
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
        "oil" ->
            if (units["tbsp"] != null) {
                extra["tsp"] = units.getValue("tbsp") * 3
                extra["ml"] = units.getValue("tbsp") * 15
            }
    }
    if (!recipe && ml != null) {
        extra["cup"] = ml / 240
        extra["tbsp"] = ml / 15
        extra["tsp"] = ml / 5
    }
    return copy(
        units = LinkedHashMap(units).apply { extra.forEach { (k, v) -> putIfAbsent(k, v) } }
    )
}

fun Portion.convert(f: Food, to: String): Portion {
    val n = amount / f.units.getValue(unit) * edible / 100.0
    return copy(amount = n * f.units.getValue(to), unit = to, edible = 100.0)
}

fun Portion.gramsOf(f: Food): Double? =
    f.units["g"]?.let { amount / f.units.getValue(unit) * edible / 100.0 * it }

fun Diary.estimatedWeight(parts: List<Portion>): Double? {
    val weights = parts.map { it.gramsOf(food(it.food)) }
    return if (weights.isEmpty() || weights.any { it == null }) null
    else weights.filterNotNull().sum()
}

fun Diary.suggestedPortion(f: Food, category: Int? = null): Portion =
    log.asReversed()
        .firstOrNull {
            it.portion.food == f.key &&
                (category == null || it.category == category) &&
                it.portion.unit in f.units
        }
        ?.portion ?: f.standard()

fun precise(v: Double) = String.format(Locale.US, "%.8f", v).trimEnd('0').trimEnd('.')

fun displayUnit(u: String) = if (u == "batch") "whole recipe" else u

fun Portion.shortLabel() =
    amount.f() + " " + displayUnit(unit) + if (edible < 100) " edible" else ""

@Composable
fun PortionChip(p: Portion, f: Food, click: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Surface(
        Modifier.clip(RoundedCornerShape(14.dp))
            .pressMotion(interaction)
            .clickable(
                interactionSource = interaction,
                indication = LocalIndication.current,
                onClick = click,
            )
            .semantics { contentDescription = "Change " + f.name }
            .heightIn(min = 44.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        shape = RoundedCornerShape(14.dp),
    ) {
        Row(
            Modifier.padding(start = 10.dp, end = 5.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                p.shortLabel(),
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Icon(
                Icons.Default.KeyboardArrowDown,
                null,
                Modifier.size(17.dp),
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
    }
}

private fun wheelAmounts(unit: String, exact: Double): List<Double> {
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

private fun wheelAmountLabel(amount: Double): String =
    when (amount) {
        0.125 -> "⅛"
        0.25 -> "¼"
        1.0 / 3 -> "⅓"
        0.5 -> "½"
        2.0 / 3 -> "⅔"
        0.75 -> "¾"
        else ->
            if (amount < 0.001) precise(amount)
            else String.format(Locale.US, "%.3f", amount).trimEnd('0').trimEnd('.')
    }

@Composable
private fun <T> PortionWheel(
    choices: List<T>,
    current: T,
    label: String,
    modifier: Modifier = Modifier,
    format: (T) -> String,
    onCenterTap: (() -> Unit)? = null,
    onChoose: (T) -> Unit,
) {
    key(choices) {
        val state = rememberLazyListState(choices.indexOf(current).coerceAtLeast(0))
        val snap = rememberSnapFlingBehavior(state)
        val scope = rememberCoroutineScope()
        val choose by rememberUpdatedState(onChoose)
        val centered by remember {
            derivedStateOf {
                val layout = state.layoutInfo
                val middle = (layout.viewportStartOffset + layout.viewportEndOffset) / 2
                layout.visibleItemsInfo.minByOrNull { abs(it.offset + it.size / 2 - middle) }?.index
            }
        }
        LaunchedEffect(state) {
            snapshotFlow { if (state.isScrollInProgress) null else centered }
                .filterNotNull()
                .collect { choose(choices[it]) }
        }
        val rowHeight = 44.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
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
                                    scope.launch { state.animateScrollToItem(index) }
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

@Composable
fun PortionEditor(f: Food, original: Portion?, action: String, submit: (Portion) -> Unit) {
    var p by remember(f.key, original) { mutableStateOf(original ?: f.standard()) }
    var exact by remember(f.key, original) { mutableDoubleStateOf(p.amount) }
    var qty by remember(f.key, original) { mutableStateOf(precise(p.amount)) }
    var editAmount by remember(f.key, original) { mutableStateOf(false) }
    var waste by remember(f.key, original) { mutableStateOf(p.edible < 100) }
    var edible by remember(f.key, original) { mutableStateOf(precise(p.edible)) }
    var showNutrients by remember(f.key, original) { mutableStateOf(false) }
    val cur =
        p.copy(
            amount =
                if (editAmount && qty != precise(p.amount)) qty.toDoubleOrNull() ?: 0.0
                else p.amount,
            edible = if (p.unit == "g" && waste) edible.toDoubleOrNull() ?: 0.0 else p.edible,
        )
    val request = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    fun finishAmount() {
        if (!cur.amount.positive()) return
        exact = cur.amount
        p = p.copy(amount = cur.amount)
        editAmount = false
        keyboard?.hide()
    }
    FoodName(f, size = 20)
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (editAmount) {
            Column(Modifier.weight(1f)) {
                Input(
                    "Amount (" + p.unit + ")",
                    qty,
                    true,
                    Modifier.fillMaxWidth().focusRequester(request),
                ) {
                    qty = it
                }
                TextButton(::finishAmount, enabled = cur.amount.positive()) { Text("Done") }
                LaunchedEffect(Unit) {
                    request.requestFocus()
                    keyboard?.show()
                }
            }
        } else {
            PortionWheel(
                wheelAmounts(p.unit, exact),
                p.amount,
                "Amount",
                Modifier.weight(1f),
                format = ::wheelAmountLabel,
                onCenterTap = {
                    qty = precise(p.amount)
                    editAmount = true
                },
                onChoose = { if (p.amount != it) p = p.copy(amount = it) },
            )
        }
        PortionWheel(
            f.units.keys.toList(),
            p.unit,
            "Unit",
            Modifier.weight(1f),
            format = { if (it == "ml") "mL" else displayUnit(it) },
        ) { unit ->
            if (unit != p.unit) {
                val validAmount = cur.amount.positive()
                val validEdible = cur.edible > 0 && cur.edible <= 100
                val basis = if (validAmount && validEdible) cur else p
                val converted = basis.convert(f, unit)
                p = converted
                exact = converted.amount
                if (validAmount) qty = precise(converted.amount)
                edible = "100"
                waste = false
            }
        }
    }
    if (p.unit == "g") {
        TextButton({
            waste = !waste
            if (!waste) p = p.copy(edible = 100.0)
        }) {
            Text("Bones & waste")
        }
        if (waste) Input("Edible %", edible, true) { edible = it }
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
        Hint("Estimated edible weight · " + (cur.gramsOf(f)?.f() ?: "—") + " g")
    val n = runCatching { cur.of(f) }.getOrNull()
    if (n != null) {
        Liner {
            Text(
                n.kcal.roundToInt().toString() + " kcal · " + grams(n.knownProtein) + " protein",
                Modifier.weight(1f),
                fontWeight = FontWeight.SemiBold,
            )
            TextButton({ showNutrients = !showNutrients }) {
                Text(if (showNutrients) "Hide nutrients" else "All nutrients")
            }
        }
        if (showNutrients) Nutrients(n, "This portion")
    } else Hint("Check amount and edible %")
    Hint(f.note)
    Action(action, n != null) {
        keyboard?.hide()
        submit(cur)
    }
}

@Composable
fun PortionDialog(
    f: Food,
    p: Portion,
    action: String,
    onClose: () -> Unit,
    remove: (() -> Unit)? = null,
    submit: (Portion) -> Unit,
) {
    Dialog(onDismissRequest = onClose) {
        Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surface) {
            Column(
                Modifier.heightIn(max = 620.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PortionEditor(f, p, action, submit)
                if (remove != null)
                    TextButton(remove) {
                        Text("Remove ingredient", color = MaterialTheme.colorScheme.error)
                    }
                TextButton(onClose) { Text("Cancel") }
            }
        }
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
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val compact =
            maxWidth < 278.dp ||
                LocalDensity.current.fontScale > 1.25f ||
                p.shortLabel().length > 17
        @Composable
        fun Identity(modifier: Modifier = Modifier) {
            Column(modifier.clickable(onClick = choose)) {
                FoodName(f)
                val n = p.of(f)
                Hint(
                    n.kcal.roundToInt().toString() +
                        " kcal" +
                        if (related) " · Related match" else ""
                )
            }
        }
        @Composable
        fun AddButton() {
            val interaction = remember { MutableInteractionSource() }
            IconButton(add, Modifier.pressMotion(interaction), interactionSource = interaction) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color =
                        if (selected) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.primaryContainer,
                ) {
                    Icon(
                        if (selected) Icons.Default.Check else Icons.Default.Add,
                        (if (selected) "Deselect " else "Add ") + f.name,
                        Modifier.padding(6.dp).size(20.dp),
                        tint =
                            if (selected) MaterialTheme.colorScheme.onPrimary
                            else MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
        }
        if (compact) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Liner {
                    Artwork(f, 38)
                    Identity(Modifier.weight(1f))
                }
                Liner {
                    Spacer(Modifier.weight(1f))
                    PortionChip(p, f, choose)
                    AddButton()
                }
            }
        } else {
            Liner {
                Artwork(f, 38)
                Identity(Modifier.weight(1f))
                PortionChip(p, f, choose)
                AddButton()
            }
        }
    }
}
