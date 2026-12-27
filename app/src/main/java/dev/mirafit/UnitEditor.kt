package dev.mirafit

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*

/** Points to the field that a tap on Save found empty. Every tap is a new one, so the cursor goes there again. */
internal class Ask(val missing: Missing)

/** A card whose lines go from one side to the other. */
@Composable
private fun LineCard(title: String, body: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = CardShape, color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(top = 14.dp, bottom = 4.dp)) {
            Box(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 4.dp)) { Heading(title) }
            body()
        }
    }
}

/** What an amount holds, and which units come with it. */
@Composable
private fun UnitFacts(form: ServingForm, n: Nutrition?) {
    if (n != null) Hint(kcalText(n.kcal) + " · " + (n.knownProtein?.let { grams(it) + " protein" } ?: "protein unknown"))
    val others = unitsLike(form.unit)
    if (others.isNotEmpty()) Hint("Also in " + listed(others.map(::displayUnit)))
}

/** One line of the list. A tap anywhere on it does what the words at its [end] say. */
@Composable
private fun UnitLine(
    title: String,
    tapLabel: String,
    fresh: Boolean,
    tap: (() -> Unit)?,
    end: @Composable () -> Unit,
    facts: @Composable () -> Unit,
) {
    val still = LocalMotion.current.now == Motion.OFF
    val glow = remember { Animatable(if (fresh && !still) 1f else 0f) }
    LaunchedEffect(glow) { if (glow.value > 0) glow.animateTo(0f, tween(1600)) }
    val color = MaterialTheme.colorScheme.primaryContainer
    Row(
        Modifier.fillMaxWidth()
            .drawBehind { if (glow.value > 0) drawRect(color, alpha = glow.value) }
            .then(if (tap == null) Modifier else Modifier.clickable(onClickLabel = tapLabel, role = Role.Button, onClick = tap))
            .heightIn(min = 64.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Bold, fontSize = TextSize.NORMAL, lineHeight = TextSize.NORMAL_LINE)
            facts()
        }
        end()
    }
}

@Composable
private fun LineWord(text: String, strong: Boolean = false) =
    Text(
        text,
        color = MaterialTheme.colorScheme.primary,
        fontSize = TextSize.SMALL,
        fontWeight = if (strong) FontWeight.Bold else FontWeight.Medium,
        fontFamily = if (strong) dm else dmMedium,
    )

/**
 * The units of an ingredient that is filled in. Every line is one kind of unit, and the open one has its nutrition
 * in place. [asked] is what a tap on Save found missing, [read] the unit that a label was read for, and [remove]
 * takes the open unit away.
 */
@Composable
internal fun UnitsCard(forms: ServingForms, asked: Ask?, read: ServingForm?, remove: () -> Unit) {
    // Only a unit that was just added starts with the cursor in it.
    var added by remember { mutableStateOf<ServingForm?>(null) }
    LineCard("Units and nutrition") {
        forms.rows.forEachIndexed { i, row ->
            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            val form = row.form
            key(form?.place ?: row.kind?.name ?: "own") {
                when (row.state) {
                    RowState.OPEN -> UnitEditor(forms, form!!, asked, form === added, form === read || form.captured, remove)
                    RowState.ADD ->
                        UnitLine(
                            row.kind?.title ?: "Your own",
                            "Add",
                            false,
                            {
                                forms.start(row.kind)
                                added = forms.open
                            },
                            { LineWord("Add") },
                        ) {
                            Hint(row.kind?.examples ?: "slice, scoop, bottle")
                        }
                    RowState.WAITING ->
                        UnitLine(form!!.label, "Open", false, { forms.resume(form) }, { LineWord("Open") }) {
                            Text(
                                if (form.captured) "From the label, not saved yet" else "Not saved yet",
                                color = intakeColor(Intake.APPROACHING),
                                fontSize = TextSize.SMALL,
                                lineHeight = TextSize.SMALL_LINE,
                            )
                        }
                    RowState.SAVED ->
                        // A line that was just saved is a new one, so that its color fades every time.
                        key(form) {
                            UnitLine(
                                form!!.label,
                                "Change",
                                form === forms.latest,
                                { forms.change(form) },
                                {
                                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.Check, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                                        LineWord("Saved", strong = true)
                                    }
                                },
                            ) {
                                UnitFacts(form, forms.nutrition(form))
                            }
                        }
                }
            }
        }
    }
}

private val fieldNames = listOf("Calories (kcal)", "Protein (g)", "Carbs (g)", "Fat (g)", "Fiber (g, optional)")

/** Fiber comes right after the carbs, which it is a part of. */
private val fieldOrder = listOf(0, 1, 2, 4, 3)

/** A number that nobody typed, as exact as the lists show it. [field] is its place in [ServingForm.fields]. */
internal fun workedOut(field: Int, value: Double): String = if (field == 0) whole(value) else grams(value).removeSuffix(" g")

/** The nutrition of the open unit, in its place in the list. */
@Composable
private fun UnitEditor(
    forms: ServingForms,
    form: ServingForm,
    asked: Ask?,
    typing: Boolean,
    read: Boolean,
    remove: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val source = forms.source(form)
    val n = forms.nutrition(form)
    val values = values(n)
    val follows = forms.follows(form)
    // The orange edge goes as soon as the field is filled in.
    val missing = asked?.missing?.takeIf { forms.missing()?.field == it.field }
    var panel by remember(form) { mutableStateOf(false) }
    var more by rememberSaveable(form.place) { mutableStateOf(false) }
    val name = remember(form) { FocusRequester() }
    val cells = remember(form) { List(fieldNames.size) { FocusRequester() } }
    val place = remember(form) { BringIntoViewRequester() }
    LaunchedEffect(form, read) { place.bringIntoView() }
    LaunchedEffect(asked) {
        when (val field = asked?.missing?.field) {
            null, Missing.NONE -> {}
            Missing.NAME -> if (form.own) name.requestFocus()
            Missing.AMOUNT -> panel = true
            else -> if (field < MAIN_FIELDS) cells.getOrNull(field)?.requestFocus() else more = true
        }
    }
    StartTyping(if (form.own) name else cells[0], typing)
    val large = LocalDensity.current.fontScale > 1.2f
    Column(
        Modifier.fillMaxWidth()
            .bringIntoViewRequester(place)
            .padding(start = 16.dp, end = 16.dp, bottom = 14.dp)
            .semantics { testTag = "unit editor" }
    ) {
        if (form.own)
            Input(
                "Name of your unit, e.g. slice",
                form.name,
                m = Modifier.fillMaxWidth().padding(top = 6.dp).focusRequester(name),
                look = FieldLook.LINE,
                wrong = missing?.field == Missing.NAME,
                update = form::rename,
            )
        if (large) Text("Nutrition for", Modifier.padding(top = 14.dp), color = c.onSurfaceVariant)
        Row(Modifier.fillMaxWidth().padding(top = if (large) 6.dp else 12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!large) Text("Nutrition for", Modifier.padding(end = 10.dp), color = c.onSurfaceVariant)
            // The amount takes what its text needs, and the rest keeps Cancel at the edge of the card.
            Box(Modifier.weight(1f)) {
                val interaction = remember { MutableInteractionSource() }
                Row(
                    Modifier.pressMotion(interaction)
                        .clip(ControlShape)
                        .background(c.primaryContainer)
                        .clickable(
                            interaction,
                            LocalIndication.current,
                            onClickLabel = if (panel) "Close the amount" else "Change the amount",
                            role = Role.Button,
                        ) {
                            panel = !panel
                        }
                        .heightIn(min = 48.dp)
                        .padding(start = 14.dp, end = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        form.label,
                        Modifier.weight(1f, fill = false),
                        color = c.onPrimaryContainer,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Icon(
                        if (panel) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                        null,
                        Modifier.size(20.dp),
                        tint = c.onPrimaryContainer,
                    )
                }
            }
            TextAction(forms::cancel, edge = Edge.END) { Text(if (form.captured) "Leave out" else "Cancel") }
        }
        if (forms.upcoming.isNotEmpty())
            Column(Modifier.padding(top = 8.dp)) { Hint("The label also names " + listed(forms.upcoming.map { it.label }) + ", which come" + (if (forms.upcoming.size == 1) "s" else "") + " next.") }
        Fold(panel) { AmountPanel(form, missing?.field == Missing.AMOUNT, asked) }
        Spacer(Modifier.height(6.dp))
        fieldOrder.forEachIndexed { line, i ->
            if (line > 0) HorizontalDivider(color = c.outlineVariant)
            // Only the calories of a further unit are needed, so they alone look like a field.
            val worked = form.fields[i].isBlank() && source != null
            NutrientField(
                fieldNames[i],
                form.fields[i],
                values[i].takeIf { form.fields[i].isBlank() }?.let { workedOut(i, it) } ?: if (worked && i > 0) "–" else "",
                look = if (worked && (i > 0 || follows)) FieldLook.QUIET else FieldLook.CELL,
                optional = i == 4 && source == null,
                wrong = missing?.field == i,
                last = if (source == null) line == fieldOrder.lastIndex else i == 0 || line == fieldOrder.lastIndex,
                cells[i],
            ) {
                form.write(i, it)
            }
        }
        HorizontalDivider(color = c.outlineVariant)
        MoreFields(form, n, source, missing?.field, asked, more) { more = !more }
        val hints =
            listOfNotNull(
                "Read from the label. Check the amount and every number before you save.".takeIf { read },
                source?.takeUnless { form.captured }?.let {
                    if (follows) "All of this is worked out from " + it.label + " until you tap a number and type."
                    else "Only calories are needed. The rest is worked out from " + it.label + " until you tap it and type."
                },
            )
        if (hints.isNotEmpty())
            Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { hints.forEach { Hint(it) } }
        // A label for 55 g often names the cookie or the cup that weighs that much.
        if (source != null && forms.changing == null && form.fields.all { it.isBlank() } && !(source.amount == startAmount(source.unit) && startAmount(source.unit) == 100.0))
            TextAction(forms::copyFirst) { Text("Same serving as " + source.label + "? Copy its numbers") }
        if (forms.changing != null) TextAction(remove) { Text("Remove", color = c.error) }
    }
}

/** One nutrient with its cell at the right. The whole line leads to the cell. */
@Composable
private fun NutrientField(
    label: String,
    value: String,
    hint: String,
    look: FieldLook,
    optional: Boolean,
    wrong: Boolean,
    last: Boolean,
    cell: FocusRequester,
    part: Boolean = label == fieldNames[4],
    unit: String = if (label == fieldNames[0]) "kcal" else "g",
    /** What a tap on the unit does: it changes between an amount and a percentage of the daily value. */
    turn: (() -> Unit)? = null,
    update: (String) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val calories = label == fieldNames[0]
    val scale = LocalDensity.current.fontScale.coerceIn(1f, 1.5f)
    Row(
        Modifier.fillMaxWidth()
            .pointerInput(cell) { detectTapGestures { cell.requestFocus() } }
            .heightIn(min = if (calories) 66.dp else 50.dp)
            .padding(start = if (part) 16.dp else 0.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                if (label == fieldNames[4]) "of which fiber" else label.substringBefore(" ("),
                fontSize = TextSize.NORMAL,
                fontFamily = if (calories) dmMedium else null,
            )
            if (optional) Hint("optional")
        }
        Box(contentAlignment = Alignment.CenterEnd) {
            Input(
                label,
                value,
                num = true,
                // With large text on a narrow screen the cell leaves room for the name.
                m =
                    Modifier.width(minOf((if (calories) 148.dp else 108.dp) * scale, (LocalConfiguration.current.screenWidthDp.dp - 64.dp) * (if (calories) .62f else .5f)))
                        .heightIn(min = if (calories) 54.dp else 44.dp)
                        .focusRequester(cell),
                textStyle =
                    if (calories) TextStyle(fontSize = TextSize.LARGE, lineHeight = TextSize.LARGE_LINE, letterSpacing = (-1).sp, fontWeight = FontWeight.Bold)
                    else TextStyle(fontSize = TextSize.NORMAL, fontWeight = FontWeight.Bold),
                enter = if (last) Enter.CLOSE else Enter.NEXT,
                look = look,
                hint = hint,
                unit = unit,
                turns = turn != null,
                wrong = wrong,
                update = update,
            )
            if (turn != null)
                Box(
                    Modifier.size(48.dp, 44.dp)
                        .clip(ControlShape)
                        .clickable(role = Role.Button, onClick = turn)
                        .semantics { contentDescription = "$label in $unit. Change the unit" }
                )
        }
    }
}

/** The nutrients of a label beside the main ones, below a line that opens them. */
@Composable
private fun MoreFields(form: ServingForm, n: Nutrition?, source: ServingForm?, wrong: Int?, asked: Ask?, open: Boolean, toggle: () -> Unit) {
    val cells = remember(form) { List(More.entries.size) { FocusRequester() } }
    val values = values(n)
    MoreTitle(open, More.entries.count { x -> listOf(true, false).any { values[x.field(it)] != null || form.fields[x.field(it)].isNotBlank() } }, toggle)
    LaunchedEffect(asked) { asked?.missing?.field?.takeIf { it >= MAIN_FIELDS }?.let { runCatching { cells[More.at(it).ordinal].requestFocus() } } }
    Fold(open) {
        More.entries.forEachIndexed { i, x ->
            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            var chosen by remember(form) { mutableStateOf<Boolean?>(null) }
            val filled = listOf(false, true).firstOrNull { form.fields[x.field(it)].isNotBlank() }
            val percent = filled ?: chosen ?: (n?.moreOf(x)?.percent == true)
            val field = x.field(percent)
            val worked = values[field]?.takeIf { form.fields[field].isBlank() }
            NutrientField(
                x.title,
                form.fields[field],
                worked?.f() ?: if (source != null) "–" else "",
                look = if (source != null && form.fields[field].isBlank()) FieldLook.QUIET else FieldLook.CELL,
                optional = false,
                wrong = wrong == field,
                last = i == More.entries.lastIndex,
                cells[i],
                part = x.part,
                unit = if (percent) "%" else x.unit,
                turn =
                    if (x.daily == null) null
                    else ({
                        chosen = !percent
                        val typed = form.fields[field]
                        form.fields[field] = ""
                        form.fields[x.field(!percent)] = typed
                    }),
            ) {
                form.write(field, it)
            }
        }
        Column(Modifier.padding(top = 10.dp)) { Hint("Fill in what the label says. The rest stays empty. A tap on mg or mcg changes to a percentage of the daily value.") }
    }
}

/** Where the amount and the unit are chosen that the nutrition is for. Nothing in it moves with a passing finger. */
@Composable
private fun AmountPanel(form: ServingForm, wrong: Boolean, asked: Ask?) {
    val units = UnitKind.of(form.unit)?.units?.takeIf { form.unit in it && !form.own }.orEmpty()
    val parts = form.unit in listOf("cup", "tbsp", "tsp")
    val large = LocalDensity.current.fontScale > 1.2f
    val field = remember { FocusRequester() }
    LaunchedEffect(asked) { if (asked?.missing?.field == Missing.AMOUNT) field.requestFocus() }
    @Composable
    fun Amount(m: Modifier) =
        Input(
            "Amount",
            form.amountText,
            num = true,
            m = m.focusRequester(field),
            textStyle = TextStyle(fontSize = TextSize.NORMAL, fontWeight = FontWeight.Bold),
            enter = Enter.CLOSE,
            look = FieldLook.CELL,
            unit = if (parts && !large) "" else displayUnit(form.unit),
            wrong = wrong,
        ) {
            form.amountText = it
        }
    @Composable
    fun Parts() =
        Choices(measures.map(::wheelNumber), measures.indexOf(form.amount)) { form.set(measures[it]) }
    Column(
        Modifier.fillMaxWidth()
            .padding(top = 10.dp)
            .background(MaterialTheme.colorScheme.background, ControlShape)
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .semantics { testTag = "amount panel" }
    ) {
        if (parts && !large)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Amount(Modifier.width(66.dp))
                Box(Modifier.weight(1f)) { Parts() }
            }
        else {
            Amount(Modifier.fillMaxWidth())
            if (parts) Parts()
        }
        if (units.size > 1) Choices(units.map(::displayUnit), units.indexOf(form.unit)) { form.choose(units[it]) }
    }
}

/** Short choices next to each other, equally wide. */
@Composable
private fun Choices(names: List<String>, selected: Int, choose: (Int) -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth()) {
        names.forEachIndexed { i, name ->
            val on = i == selected
            val interaction = remember { MutableInteractionSource() }
            Box(
                Modifier.weight(1f)
                    .pressMotion(interaction)
                    .clip(ControlShape)
                    .background(if (on) c.primaryContainer else c.background)
                    .selectable(on, interaction, LocalIndication.current, role = Role.RadioButton) { choose(i) }
                    .heightIn(min = 48.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    name,
                    color = if (on) c.onPrimaryContainer else c.onSurfaceVariant,
                    fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                    fontSize = TextSize.NORMAL,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * The units of a food on its page. The nutrition of the first one stands above, and the others open in place.
 * [edit] opens the page where they are changed.
 */
@Composable
internal fun FoodUnits(f: Food, edit: (() -> Unit)?) {
    val forms = remember(f) { ServingForms(f) }
    var open by remember(f.key) { mutableStateOf<String?>(null) }
    LineCard("Units") {
        forms.kept.forEachIndexed { i, form ->
            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            val n = forms.nutrition(form)
            val shown = open == form.unit
            key(form.unit) {
                UnitLine(
                    form.label,
                    if (shown) "Hide nutrients" else "Show nutrients",
                    false,
                    if (i == 0) null else ({ open = form.unit.takeUnless { shown } }),
                    {
                        // The arrow, not the space around it, ends where the text of the card ends.
                        if (i > 0)
                            Icon(
                                if (shown) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                null,
                                Modifier.overhang(Edge.END, 6.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                    },
                ) {
                    UnitFacts(form, n)
                }
                if (i > 0 && n != null)
                    Fold(shown) { NutrientList(n.text(), Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp)) }
            }
        }
        if (edit != null) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Box(Modifier.padding(horizontal = 16.dp)) { TextAction(edit) { Text("Add or change units") } }
        }
    }
}
