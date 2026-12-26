package dev.mirafit

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*

/** Where the words start in a card whose lines begin with an icon. */
internal val BesideIcon = 52.dp

/** The name above a group of cards. */
@Composable
internal fun GroupTitle(t: String) =
    Box(Modifier.padding(top = 8.dp).semantics(mergeDescendants = true) { heading() }) { Subheading(t) }

/** A remark about the card above it, in line with the words of that card. */
@Composable
internal fun CardNote(t: String) = Box(Modifier.padding(horizontal = 16.dp)) { Hint(t) }

/** A card with one thing on each line. The thin lines between them start at [inset], where the words start. */
@Composable
internal fun ListCard(
    modifier: Modifier = Modifier,
    inset: Dp = 16.dp,
    lines: MutableList<@Composable () -> Unit>.() -> Unit,
) {
    Surface(modifier.fillMaxWidth(), shape = CardShape, color = MaterialTheme.colorScheme.surface) {
        Column {
            buildList(lines).forEachIndexed { i, line ->
                if (i > 0) HorizontalDivider(Modifier.padding(start = inset, end = 16.dp))
                line()
            }
        }
    }
}

/** A name with a line below it that says how it stands. */
@Composable
private fun RowScope.Words(title: String, note: String?, warning: Boolean = false) {
    Column(Modifier.weight(1f)) {
        Text(title, fontSize = 16.sp, lineHeight = 21.sp)
        if (note != null)
            Text(
                note,
                fontSize = 14.sp,
                lineHeight = 18.sp,
                color =
                    if (warning) intakeColor(Intake.APPROACHING) else MaterialTheme.colorScheme.onSurfaceVariant,
            )
    }
}

@Composable
private fun Line(modifier: Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier.fillMaxWidth()
            .heightIn(min = 58.dp)
            .padding(horizontal = 16.dp, vertical = 9.dp)
            .alpha(if (enabled) 1f else .5f),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** A line that opens something. [note] says how it stands now, in orange when it needs attention. */
@Composable
internal fun SettingRow(
    title: String,
    note: String? = null,
    icon: Int? = null,
    enabled: Boolean = true,
    warning: Boolean = false,
    picture: @Composable () -> Unit = {},
    open: () -> Unit,
) {
    Line(Modifier.clickable(enabled, role = Role.Button, onClick = open), enabled) {
        if (icon != null) {
            Glyph(icon, size = 22, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(14.dp))
        }
        Words(title, note, warning)
        Spacer(Modifier.width(12.dp))
        picture()
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            null,
            Modifier.overhang(Edge.END, 6.dp).size(20.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** A line that is switched on and off, anywhere on the line. */
@Composable
internal fun SwitchRow(
    title: String,
    note: String,
    on: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    change: (Boolean) -> Unit,
) {
    Line(modifier.toggleable(on, enabled = enabled, role = Role.Switch, onValueChange = change)) {
        Words(title, note)
        Spacer(Modifier.width(12.dp))
        Switch(on, null, enabled = enabled)
    }
}

/** A name with its value or a field for it at the right. */
@Composable
internal fun ValueRow(title: String, note: String? = null, value: @Composable RowScope.() -> Unit) {
    Line(Modifier) {
        Words(title, note)
        Spacer(Modifier.width(12.dp))
        value()
    }
}

/** The same for a wide [value], which stands below the name on a screen that is narrower than [beside]. */
@Composable
internal fun WideValueRow(title: String, note: String?, beside: Dp, value: @Composable RowScope.() -> Unit) =
    BoxWithConstraints {
        if (maxWidth >= beside * LocalDensity.current.fontScale.coerceAtLeast(1f)) ValueRow(title, note, value)
        else
            Column {
                Line(Modifier) { Words(title, note) }
                Line(Modifier) {
                    Spacer(Modifier.weight(1f))
                    value()
                }
            }
    }

/** One of a few answers below each other. */
@Composable
internal fun ChoiceRow(title: String, note: String, on: Boolean, choose: () -> Unit) {
    Line(Modifier.selectable(on, role = Role.RadioButton, onClick = choose)) {
        RadioButton(on, null, Modifier.overhang(Edge.START, 2.dp))
        Spacer(Modifier.width(14.dp))
        Words(title, note)
    }
}

/** One of a few answers that are shown as pictures side by side. [accent] marks the one that is chosen. */
@Composable
internal fun PictureChoice(
    name: String,
    on: Boolean,
    modifier: Modifier,
    background: Color = MaterialTheme.colorScheme.background,
    accent: Color = MaterialTheme.colorScheme.primary,
    onAccent: Color = MaterialTheme.colorScheme.onPrimary,
    choose: () -> Unit,
    picture: @Composable BoxScope.() -> Unit,
) {
    Column(
        modifier.selectable(on, onClick = choose).padding(bottom = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.fillMaxWidth()
                .height(54.dp)
                .background(background, CardShape)
                .border(if (on) 2.dp else 1.dp, if (on) accent else MaterialTheme.colorScheme.outline, CardShape)
                .padding(8.dp)
        ) {
            picture()
            if (on)
                Box(Modifier.align(Alignment.TopEnd).size(17.dp).background(accent, CircleShape)) {
                    Icon(Icons.Default.Check, null, tint = onAccent)
                }
        }
        Text(
            name,
            Modifier.padding(top = 4.dp),
            textAlign = TextAlign.Center,
            fontSize = 13.sp,
            lineHeight = 17.sp,
            fontWeight = FontWeight.Bold,
            color = if (on) MaterialTheme.colorScheme.primary else LocalContentColor.current,
        )
    }
}

/** A card from the bottom of the screen that asks for one thing. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AskSheet(title: String, close: () -> Unit, body: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(
        onDismissRequest = close,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
        shape = BottomSheetShape,
    ) {
        Column(
            Modifier.fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Heading(title)
            body()
        }
    }
}

private const val PASSPHRASE_LENGTH = 10

/** The passphrase of a file that is still to be made, or of one that was made before. */
internal enum class Passphrase(val hint: String) {
    NEW(
        "Choose a passphrase. You need it to restore, and MiraFit can’t find it for you, so keep it somewhere safe."
    ),
    KNOWN("Enter the passphrase you chose when you saved it."),
}

/**
 * Asks for a passphrase, and for a new one twice, because a typing mistake in it would lock the file for good. [buttons]
 * get it once it is long enough and both are the same, and null until then.
 */
@Composable
internal fun PassphraseForm(
    kind: Passphrase,
    problem: String = "",
    buttons: @Composable (pass: String?) -> Unit,
) {
    var pass by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    val twice = kind == Passphrase.NEW
    val field = remember { FocusRequester() }
    Hint(kind.hint)
    Input(
        "Passphrase", pass, m = Modifier.fillMaxWidth().focusRequester(field), secret = true,
        enter = if (twice) Enter.NEXT else Enter.CLOSE,
    ) {
        pass = it
    }
    if (twice) Input("Same passphrase again", again, secret = true, enter = Enter.CLOSE) { again = it }
    StartTyping(field)
    if (problem.isNotEmpty()) Problem(problem)
    else {
        val left = PASSPHRASE_LENGTH - pass.length
        Hint(
            when {
                pass.isEmpty() -> "$PASSPHRASE_LENGTH characters or more"
                left > 1 -> "$left more characters"
                left == 1 -> "1 more character"
                !twice -> "Long enough"
                again.isEmpty() -> "Long enough. Type it once more"
                again != pass -> "The two are not the same"
                else -> "Both are the same"
            }
        )
    }
    buttons(pass.takeIf { it.length >= PASSPHRASE_LENGTH && (!twice || again == it) })
}

/** Something that went wrong and needs attention. */
@Composable
internal fun Problem(t: String) =
    Text(t, fontSize = 14.sp, lineHeight = 18.sp, color = intakeColor(Intake.APPROACHING))

/** What the line with this [title] says after it was tapped, instead of its usual note. */
internal data class Told(val title: String, val text: String, val problem: Boolean = false)

/** A line that does something by itself. After a tap it says how that went, instead of its [note]. */
@Composable
internal fun TaskRow(title: String, note: String, icon: Int, told: Told?, enabled: Boolean = true, tap: () -> Unit) {
    val news = told?.takeIf { it.title == title }
    SettingRow(title, news?.text ?: note, icon, enabled, news?.problem == true, open = tap)
}

private const val READ_TRIES = 4

/** Reads the file at [uri] back and compares it with [bytes]. Some places need a moment before a file can be read. */
private suspend fun checkSaved(c: Context, uri: Uri, bytes: ByteArray): Boolean {
    repeat(READ_TRIES) { i ->
        if (i > 0) delay(700L * i)
        val same = runCatching {
            checkNotNull(c.contentResolver.openInputStream(uri)).use { it.readNBytes(bytes.size + 1) }.contentEquals(bytes)
        }
        if (same.getOrDefault(false)) return true
    }
    return false
}

/** Saves files where the person chooses, and reads them back. The line that was tapped then says how it went. */
@Stable
internal class FileSaver(
    private val c: Context,
    private val scope: CoroutineScope,
    private val tell: (Told) -> Unit,
) {
    private class Waiting(val title: String, val saved: (Uri) -> Unit, val bytes: () -> ByteArray)

    private var waiting: Waiting? = null
    var choosePlace: (String) -> Unit = {}

    fun save(title: String, name: String, saved: (Uri) -> Unit = {}, bytes: () -> ByteArray) {
        waiting = Waiting(title, saved, bytes)
        choosePlace(name)
    }

    fun placeChosen(uri: Uri?) {
        val file = waiting ?: return
        waiting = null
        if (uri == null) return
        // Tests can resume elsewhere, and the page is told on the main thread.
        scope.launch(Dispatchers.Main.immediate) {
            tell(Told(file.title, "Saving…"))
            try {
                val good =
                    withContext(Dispatchers.IO) {
                        val bytes = file.bytes()
                        checkNotNull(c.contentResolver.openOutputStream(uri, "wt")).use { it.write(bytes) }
                        checkSaved(c, uri, bytes)
                    }
                if (good) file.saved(uri)
                tell(
                    if (good) Told(file.title, "Saved and checked")
                    else Told(file.title, "The saved file could not be read back. Save it again, or in another place.", problem = true)
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                tell(Told(file.title, "Could not save. Check the place you chose.", problem = true))
            }
        }
    }
}

@Composable
internal fun rememberFileSaver(tell: (Told) -> Unit): FileSaver {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    val said by rememberUpdatedState(tell)
    val saver = remember { FileSaver(c, scope) { said(it) } }
    val places = rememberLauncherForActivityResult(CreateDocument("application/octet-stream"), saver::placeChosen)
    SideEffect { saver.choosePlace = places::launch }
    return saver
}
