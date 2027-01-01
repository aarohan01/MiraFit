package dev.mirafit

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.flow.first

/** The side of its row that a control lines up with. */
enum class Edge {
    START,
    END,
}

/**
 * Lets [inset] of a control's empty space hang over the side of its row, so that what is drawn, not
 * the larger touch area, lines up with the text there. [height] does the same above and below.
 */
fun Modifier.overhang(edge: Edge, inset: Dp, height: Dp = 0.dp): Modifier =
    layout { measurable, constraints ->
        val side = inset.roundToPx()
        val above = height.roundToPx()
        val placeable = measurable.measure(constraints.offset(horizontal = side))
        layout(
            (placeable.width - side).coerceAtLeast(0),
            (placeable.height - 2 * above).coerceAtLeast(0),
        ) {
            placeable.placeRelative(if (edge == Edge.START) -side else 0, -above)
        }
    }

internal val textActionPadding = 12.dp

/**
 * A choice in plain words, without a box. The words line up with the text at [edge]. Without an
 * edge the button keeps its own padding, as in a dialog or between two arrows.
 */
@Composable
fun TextAction(
    click: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    edge: Edge? = Edge.START,
    padding: PaddingValues = PaddingValues(horizontal = textActionPadding, vertical = 8.dp),
    content: @Composable RowScope.() -> Unit,
) {
    TextButton(
        click,
        if (edge == null) modifier else modifier.overhang(edge, textActionPadding),
        enabled = enabled,
        shape = ControlShape,
        contentPadding = padding,
        content = content,
    )
}

/** Where a page keeps its main button, below everything that scrolls. */
@Stable
internal class PageFoot {
    var button by mutableStateOf<(@Composable () -> Unit)?>(null)

    /** The button, if what is on the page has one. */
    @Composable
    fun Show(modifier: Modifier = Modifier) {
        button?.let { Box(modifier.fillMaxWidth().padding(top = 6.dp, bottom = 9.dp)) { it() } }
    }
}

internal val LocalPageFoot = staticCompositionLocalOf<PageFoot?> { null }

/** The one main button of a page. It stays at the bottom of the screen, or stands right here on a page without a foot. */
@Composable
internal fun PageAction(text: String, enabled: Boolean = true, click: () -> Unit) {
    val foot = LocalPageFoot.current ?: return Action(text, enabled, click)
    val name by rememberUpdatedState(text)
    val on by rememberUpdatedState(enabled)
    val run by rememberUpdatedState(click)
    DisposableEffect(foot) {
        val button = @Composable { Action(name, on) { run() } }
        foot.button = button
        onDispose { if (foot.button === button) foot.button = null }
    }
}

/** An answer at the bottom of a dialog. */
@Composable
fun DialogAction(click: () -> Unit, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) =
    TextAction(click, enabled = enabled, edge = null, content = content)

/** An icon button at the side of a row. [margin] is the empty space inside the icon itself. */
@Composable
fun EdgeIcon(
    click: () -> Unit,
    edge: Edge,
    margin: Dp,
    enabled: Boolean = true,
    height: Dp = 0.dp,
    content: @Composable () -> Unit,
) = IconButton(click, Modifier.overhang(edge, 12.dp + margin, height), enabled = enabled, content = content)

/** One of a few buttons side by side in a bar at the bottom of the screen. Each has an icon with its [text] below. */
@Composable
internal fun RowScope.BarAction(icon: Int, text: String, removes: Boolean = false, click: () -> Unit) {
    val ink = if (removes) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    val interaction = remember { MutableInteractionSource() }
    Column(
        Modifier.weight(1f)
            .pressMotion(interaction)
            .clip(ControlShape)
            .clickable(interaction, LocalIndication.current, role = Role.Button, onClick = click)
            .heightIn(min = 48.dp)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Glyph(icon, tint = ink)
        Text(
            text,
            color = ink,
            fontSize = TextSize.TINY,
            lineHeight = TextSize.TINY_LINE,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
        )
    }
}

/** One step back or forward, at the left or right side of a row. */
@Composable
fun StepIcon(
    forward: Boolean,
    label: String,
    enabled: Boolean = true,
    edge: Edge? = if (forward) Edge.END else Edge.START,
    height: Dp = 0.dp,
    click: () -> Unit,
) {
    IconButton(
        click,
        Modifier.overhang(edge ?: Edge.START, if (edge == null) 0.dp else 20.dp, height),
        enabled = enabled,
    ) {
        Arrow(if (forward) Way.RIGHT else Way.LEFT, label)
    }
}

/**
 * Keeps a list or page that comes back at the end where it was left. Its first frame is still as tall as the page
 * before it, which has no tabs, and that pulls the end up by the height of the tabs, or to the top when all of it fits.
 */
@Composable
fun KeepPlace(scroll: ScrollState) {
    val left = remember(scroll) { scroll.value }
    LaunchedEffect(scroll) {
        withFrameNanos {}
        if (scroll.value < left) scroll.dispatchRawDelta((left - scroll.value).toFloat())
    }
}

/** The title of a screen, at the same height and size everywhere, with an arrow back or its own controls. */
@Composable
fun PageHeader(
    title: String,
    back: (() -> Unit)? = null,
    backLabel: String = "Back",
    enabled: Boolean = true,
    note: String? = null,
    controls: @Composable RowScope.() -> Unit = {},
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (back != null) {
            EdgeIcon(back, Edge.START, 4.dp, enabled) { Glyph(R.drawable.ic_arrowleft, backLabel, PAGE_ICON) }
            Spacer(Modifier.width(4.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                title,
                fontSize = TextSize.PAGE,
                lineHeight = TextSize.PAGE_LINE,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-.7).sp,
            )
            note?.let { Hint(it) }
        }
        controls()
    }
}

/** Two buttons side by side, equally wide, and equally high when large text wraps in one of them. */
@Composable
fun ButtonPair(first: @Composable () -> Unit, second: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Max),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.weight(1f).fillMaxHeight(), propagateMinConstraints = true) { first() }
        Box(Modifier.weight(1f).fillMaxHeight(), propagateMinConstraints = true) { second() }
    }
}

/** Lines a control up with the box of the field beside it, which starts below half of its label. */
fun Modifier.besideField(): Modifier =
    layout { measurable, constraints ->
        val label = 8.sp.roundToPx()
        val placeable = measurable.measure(constraints.offset(vertical = -label))
        layout(placeable.width, placeable.height + label) { placeable.placeRelative(0, label) }
    }

/** The name of one group of choices inside a card. */
@Composable
fun Subheading(t: String) =
    Text(t, Modifier.findable(t), fontWeight = FontWeight.Bold, fontSize = TextSize.NORMAL, lineHeight = TextSize.NORMAL_LINE)

/** The one main button of a card or screen. */
@Composable
fun Action(text: String, enabled: Boolean = true, click: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Button(
        click,
        Modifier.fillMaxWidth().heightIn(min = 48.dp).pressMotion(interaction),
        enabled = enabled,
        shape = ControlShape,
        contentPadding = actionPadding,
        interactionSource = interaction,
    ) {
        Text(text, textAlign = TextAlign.Center)
    }
}

/** An outlined button as large as [Action], for the choices beside it. One that [removes] something has red words. */
@Composable
fun SecondAction(text: String, enabled: Boolean = true, icon: ImageVector? = null, removes: Boolean = false, click: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    OutlinedButton(
        click,
        Modifier.fillMaxWidth().heightIn(min = 48.dp).pressMotion(interaction),
        enabled = enabled,
        shape = ControlShape,
        contentPadding = actionPadding,
        interactionSource = interaction,
    ) {
        icon?.let {
            Icon(it, null, Modifier.size(19.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, color = if (removes && enabled) MaterialTheme.colorScheme.error else Color.Unspecified, textAlign = TextAlign.Center)
    }
}

private val actionPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)

/** What the keyboard's Enter key does in a field. */
enum class Enter {
    /** Moves the cursor to the next field of the form. */
    NEXT,

    /** Closes the keyboard, in the last field. */
    CLOSE,
}

/** How a field is drawn. */
enum class FieldLook {
    /** A box with its name in the frame. */
    LABELED,

    /** Plain text on the page. The box around it shows while it is typed. */
    IN_PLACE,

    /** Text on a line. Its name stands there while it is empty, or a hint if the name stands beside it. */
    LINE,

    /** A filled box for a number, with its unit behind it. The name stands beside it. */
    CELL,

    /** A [CELL] without the box until it is typed in, for a number that is worked out. */
    QUIET,
}

/** The space between the words and the box of a field without its name in the frame. */
val FieldPadding = 10.dp

private val grouped = Regex("\\s*\\d{1,3}(,\\d{3})+(\\.\\d*)?\\s*")

/**
 * Many keyboards write one and a half as 1,5. The comma turns into a dot in sight of the person. In a number like 1,250
 * that was pasted as a whole, commas only separate thousands. [before] is what was in the field.
 */
internal fun withDot(typed: String, before: String): String =
    when {
        ',' !in typed -> typed
        grouped.matches(typed) && typed.replace(",", "") != before -> typed.replace(",", "")
        typed.count { it == ',' || it == '.' } == 1 -> typed.replace(',', '.')
        else -> typed
    }

/**
 * A field of a form. Enter moves on to the next field, and in the last one, with [Enter.CLOSE], it
 * closes the keyboard. [entered] replaces that. A cursor that arrives by itself stands behind the text,
 * or with [replace], as in numbers, selects it so that typing starts over. A tap still puts it anywhere.
 * Without the cursor, a text that is longer than the field shows its beginning. In a cell, [hint] is the number that
 * counts while it is empty, and [unit] follows the number. A [wrong] field has an orange edge.
 */
@Composable
fun Input(
    label: String,
    s: String,
    num: Boolean = false,
    m: Modifier = Modifier.fillMaxWidth(),
    secret: Boolean = false,
    textStyle: TextStyle = LocalTextStyle.current,
    enter: Enter = Enter.NEXT,
    entered: (() -> Unit)? = null,
    replace: Boolean = num,
    look: FieldLook = FieldLook.LABELED,
    hint: String = "",
    unit: String = "",
    /** Whether a tap on the unit changes it, so it has the color of a button. */
    turns: Boolean = false,
    wrong: Boolean = false,
    glow: () -> Float = { 0f },
    update: (String) -> Unit,
) {
    val focus = LocalFocusManager.current
    var typed by remember { mutableStateOf(TextFieldValue(s)) }
    var focused by remember { mutableStateOf(false) }
    var touched by remember { mutableStateOf(false) }
    val shown = if (typed.text == s) typed else TextFieldValue(s, TextRange(if (focused) s.length else 0))
    val current by rememberUpdatedState(shown)
    val change: (TextFieldValue) -> Unit = { next ->
        val text = (if (num) withDot(next.text, typed.text) else next.text).take(120)
        val changed = text != typed.text || text != s
        // A comma that became a dot leaves the cursor where it is.
        typed =
            if (text == next.text) next
            else TextFieldValue(text, if (text.length == next.text.length) next.selection else TextRange(text.length))
        if (changed) update(text)
    }
    val field =
        m.whileTouched { touched = it }.onFocusChanged {
            // A tap says itself where the cursor goes.
            if (it.isFocused != focused && !(it.isFocused && touched)) {
                val end = if (it.isFocused) current.text.length else 0
                typed = current.copy(selection = TextRange(if (replace) 0 else end, end))
            }
            focused = it.isFocused
        }
    val keyboard =
        KeyboardOptions(
            keyboardType =
                if (num) KeyboardType.Decimal
                else if (secret) KeyboardType.Password else KeyboardType.Text,
            imeAction = if (enter == Enter.NEXT) ImeAction.Next else ImeAction.Done,
        )
    val keys =
        KeyboardActions(
            onNext = { entered?.invoke() ?: defaultKeyboardAction(ImeAction.Next) },
            onDone = { entered?.invoke() ?: focus.clearFocus() },
        )
    if (look != FieldLook.LABELED) {
        val interaction = remember { MutableInteractionSource() }
        if (look == FieldLook.IN_PLACE) InPlaceInput(label, shown, change, field, textStyle, keyboard, keys, wrong, glow, interaction)
        else PlainInput(label, shown, change, field, textStyle, keyboard, keys, look, hint, unit, turns, wrong, glow, focused, interaction)
        return
    }
    var readable by remember { mutableStateOf(!secret) }
    OutlinedTextField(
        shown,
        change,
        field,
        label = { Text(label) },
        textStyle = textStyle,
        singleLine = true,
        shape = ControlShape,
        keyboardOptions = keyboard,
        keyboardActions = keys,
        visualTransformation = if (readable) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon =
            if (!secret) null
            else {
                {
                    IconButton({ readable = !readable }) {
                        Glyph(
                            if (readable) R.drawable.ic_eyeoff else R.drawable.ic_eye,
                            if (readable) "Hide passphrase" else "Show passphrase",
                        )
                    }
                }
            },
    )
}

/** Text that shows a frame while it is typed. Screen readers still hear the [label]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InPlaceInput(
    label: String,
    value: TextFieldValue,
    change: (TextFieldValue) -> Unit,
    modifier: Modifier,
    style: TextStyle,
    keyboard: KeyboardOptions,
    keys: KeyboardActions,
    wrong: Boolean,
    glow: () -> Float,
    interaction: MutableInteractionSource,
) {
    val c = MaterialTheme.colorScheme
    val warning = intakeColor(Intake.APPROACHING)
    val colors =
        OutlinedTextFieldDefaults.colors(
            focusedBorderColor = if (wrong) warning else c.primary,
            unfocusedBorderColor = if (wrong) warning else Color.Transparent,
        )
    val written = LocalTextStyle.current.merge(style)
    BasicTextField(
        value,
        change,
        modifier.defaultMinSize(minHeight = 48.dp)
            .glowing(glow, c.primary)
            .semantics(mergeDescendants = true) { text = AnnotatedString(label) },
        textStyle = written.copy(color = written.color.takeOrElse { c.onSurface }),
        keyboardOptions = keyboard,
        keyboardActions = keys,
        singleLine = true,
        interactionSource = interaction,
        cursorBrush = SolidColor(c.primary),
        decorationBox = { inner ->
            OutlinedTextFieldDefaults.DecorationBox(
                value = value.text,
                innerTextField = inner,
                enabled = true,
                singleLine = true,
                visualTransformation = VisualTransformation.None,
                interactionSource = interaction,
                placeholder = { Text(label, Modifier.clearAndSetSemantics {}, style = written, color = c.primary) },
                colors = colors,
                contentPadding = PaddingValues(horizontal = FieldPadding, vertical = 6.dp),
                container = {
                    OutlinedTextFieldDefaults.Container(
                        enabled = true,
                        isError = false,
                        interactionSource = interaction,
                        colors = colors,
                        shape = ControlShape,
                    )
                },
            )
        },
    )
}

/** Shows 8000 as 8,000, like every other number. What is typed and saved stays without the comma. */
internal object Thousands : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val whole = text.text.takeWhile { it.isDigit() }.length
        // A comma stands before every three digits, except at the beginning.
        val commas = (1 until whole).filter { (whole - it) % 3 == 0 }
        if (commas.isEmpty()) return TransformedText(text, OffsetMapping.Identity)
        val shown = buildString {
            text.text.forEachIndexed { i, digit ->
                if (i in commas) append(',')
                append(digit)
            }
        }
        val places = object : OffsetMapping {
            override fun originalToTransformed(offset: Int) = offset + commas.count { it < offset }

            override fun transformedToOriginal(offset: Int) = offset - shown.take(offset).count { it == ',' }
        }
        return TransformedText(AnnotatedString(shown), places)
    }
}

/** A field without a frame: text on a line, or a number in a filled cell. Screen readers still hear the [label]. */
@Composable
private fun PlainInput(
    label: String,
    value: TextFieldValue,
    change: (TextFieldValue) -> Unit,
    modifier: Modifier,
    style: TextStyle,
    keyboard: KeyboardOptions,
    keys: KeyboardActions,
    look: FieldLook,
    hint: String,
    unit: String,
    turns: Boolean,
    wrong: Boolean,
    glow: () -> Float,
    focused: Boolean,
    interaction: MutableInteractionSource,
) {
    val c = MaterialTheme.colorScheme
    val warning = intakeColor(Intake.APPROACHING)
    val written = LocalTextStyle.current.merge(style)
    val line = look == FieldLook.LINE
    BasicTextField(
        value,
        change,
        modifier.defaultMinSize(minHeight = if (line) 48.dp else 44.dp).semantics(mergeDescendants = true) {
            text = AnnotatedString(label)
            if (!line && value.text.isEmpty() && hint.isNotEmpty()) stateDescription = "$hint $unit, worked out"
        },
        textStyle =
            written.copy(
                color = written.color.takeOrElse { c.onSurface },
                textAlign = if (line) TextAlign.Start else TextAlign.End,
            ),
        keyboardOptions = keyboard,
        keyboardActions = keys,
        singleLine = true,
        visualTransformation = if (line) VisualTransformation.None else Thousands,
        interactionSource = interaction,
        cursorBrush = SolidColor(c.primary),
        decorationBox = { inner ->
            val edge = if (wrong) warning else c.primary
            val marked = wrong || focused
            if (line)
                Box(
                    Modifier.fillMaxWidth().drawBehind {
                        val width = (if (marked) 2.dp else 1.dp).toPx()
                        val y = size.height - width / 2
                        drawLine(if (marked) edge else c.outline, Offset(0f, y), Offset(size.width, y), width)
                    },
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (value.text.isEmpty())
                        Text(
                            hint.ifEmpty { label },
                            Modifier.clearAndSetSemantics {},
                            style = written,
                            fontWeight = FontWeight.Normal,
                            color = c.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    inner()
                }
            else
                Row(
                    Modifier.background(if (look == FieldLook.QUIET && !focused) Color.Transparent else c.surfaceVariant, ControlShape)
                        .glowing(glow, c.primary)
                        .then(if (marked) Modifier.border(2.dp, edge, ControlShape) else Modifier)
                        .padding(horizontal = FieldPadding),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                        if (value.text.isEmpty() && hint.isNotEmpty())
                            Text(
                                hint,
                                Modifier.clearAndSetSemantics {},
                                style = written,
                                fontWeight = FontWeight.Normal,
                                color = c.onSurfaceVariant,
                                maxLines = 1,
                            )
                        inner()
                    }
                    if (unit.isNotEmpty())
                        Text(unit, Modifier.clearAndSetSemantics {}, fontSize = TextSize.SMALL, color = if (turns) c.primary else c.onSurfaceVariant, maxLines = 1)
                }
        },
    )
}

/** Says when a finger touches this and when it lifts, before and after the control itself hears of it. */
private fun Modifier.whileTouched(change: (Boolean) -> Unit): Modifier =
    pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            change(true)
            try {
                do {
                    val event = awaitPointerEvent(PointerEventPass.Final)
                } while (event.changes.any { it.pressed })
            } finally {
                change(false)
            }
        }
    }

/** Puts the cursor in [field] and opens the keyboard as soon as a form that is all typing appears. */
@Composable
fun StartTyping(field: FocusRequester, start: Boolean = true) {
    val keyboard = LocalSoftwareKeyboardController.current
    val window = LocalWindowInfo.current
    val behind = LocalBehind.current
    LaunchedEffect(field) {
        if (!start || behind) return@LaunchedEffect
        // A dialog's keyboard only opens once its window has the focus.
        snapshotFlow { window.isWindowFocused }.first { it }
        field.requestFocus()
        keyboard?.show()
    }
}
