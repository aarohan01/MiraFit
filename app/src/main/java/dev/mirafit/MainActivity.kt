package dev.mirafit

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.*
import kotlinx.coroutines.*

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { MiraTheme { Tracker() } }
    }
}

@Composable
fun Heading(t: String) =
    Text(t, fontWeight = FontWeight.Bold, fontSize = 22.sp, letterSpacing = (-0.6).sp)

@Composable
fun Hint(t: String) =
    Text(
        t,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 14.sp,
        lineHeight = 18.sp,
    )

@Composable
fun Panel(modifier: Modifier = Modifier, body: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
            content = body,
        )
    }
}

@Composable
fun Liner(body: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = body,
    )
}

@Composable
fun Action(text: String, enabled: Boolean = true, click: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Button(
        click,
        Modifier.fillMaxWidth().heightIn(min = 48.dp).pressMotion(interaction),
        enabled = enabled,
        shape = ControlShape,
        interactionSource = interaction,
    ) {
        Text(text)
    }
}

@Composable
fun Input(
    label: String,
    s: String,
    num: Boolean = false,
    m: Modifier = Modifier.fillMaxWidth(),
    secret: Boolean = false,
    textStyle: androidx.compose.ui.text.TextStyle = LocalTextStyle.current,
    update: (String) -> Unit,
) {
    OutlinedTextField(
        s,
        { update(it.take(120)) },
        m,
        label = { Text(label) },
        textStyle = textStyle,
        singleLine = true,
        shape = RoundedCornerShape(10.dp),
        keyboardOptions =
            KeyboardOptions(
                keyboardType =
                    if (num) KeyboardType.Decimal
                    else if (secret) KeyboardType.Password else KeyboardType.Text
            ),
        visualTransformation =
            if (secret) PasswordVisualTransformation() else VisualTransformation.None,
    )
}

// Compact, wrapping chips instead of an invisible horizontally scrolling row.
// Text is measured at the current font scale, so larger accessibility text wraps.
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Chips(labels: List<String>, sel: Int, flat: Boolean = false, action: (Int) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().semantics { testTag = "chip group" }) {
        val availableWidth = maxWidth
        val density = LocalDensity.current
        val measure = rememberTextMeasurer()
        val style = LocalTextStyle.current.copy(fontSize = 13.sp)
        val widths =
            labels.map {
                with(density) { measure.measure(it, style, maxLines = 1).size.width.toDp() } + 22.dp
            }
        val total = widths.fold(0.dp) { a, w -> a + w } + (labels.size - 1).coerceAtLeast(0) * 6.dp
        // Keep four compact filters on one line when possible. At narrower widths a
        // balanced two-by-two arrangement avoids an orphaned final chip.
        val columns =
            if (total <= maxWidth) labels.size.coerceAtLeast(1)
            else if (labels.size == 4) 2 else labels.size.coerceAtLeast(1)
        FlowRow(
            Modifier.fillMaxWidth().selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            maxItemsInEachRow = columns,
        ) {
            labels.forEachIndexed { i, label ->
                val interaction = remember { MutableInteractionSource() }
                val active = i == sel
                Surface(
                    modifier =
                        Modifier.widthIn(max = availableWidth)
                            .then(if (flat) Modifier.weight(widths[i].value) else Modifier)
                            .heightIn(min = 44.dp)
                            .pressMotion(interaction)
                            .selectable(
                                active,
                                interactionSource = interaction,
                                indication = androidx.compose.foundation.LocalIndication.current,
                                role = Role.Tab,
                                onClick = { action(i) },
                            ),
                    color =
                        if (flat) Color.Transparent
                        else if (active) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surface,
                    contentColor =
                        if (flat && active) MaterialTheme.colorScheme.primary
                        else if (active) MaterialTheme.colorScheme.onPrimaryContainer
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    shape = ControlShape,
                    border =
                        if (active || flat) null
                        else BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                ) {
                    Box(Modifier.heightIn(min = 44.dp), contentAlignment = Alignment.Center) {
                        Text(
                            label,
                            Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            fontWeight =
                                if (flat && active) FontWeight.SemiBold else FontWeight.Normal,
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center,
                            lineHeight = 17.sp,
                        )
                        if (flat && active)
                            Spacer(
                                Modifier.align(Alignment.BottomCenter)
                                    .width(22.dp)
                                    .height(2.5.dp)
                                    .background(MaterialTheme.colorScheme.primary, CircleShape)
                            )
                    }
                }
            }
        }
    }
}

@Composable
fun DateStrip(day: LocalDate, move: (LocalDate) -> Unit) {
    Liner {
        IconButton({ move(day.minusDays(1)) }) {
            Icon(Icons.Default.KeyboardArrowLeft, "Previous day")
        }
        TextButton({ move(LocalDate.now()) }, Modifier.weight(1f)) {
            Text(
                (if (day == LocalDate.now()) "Today  ·  " else "") +
                    day.format(DateTimeFormatter.ofPattern("EEE, MMM d")),
                fontWeight = FontWeight.Bold,
            )
        }
        IconButton({ move(day.plusDays(1)) }) { Icon(Icons.Default.KeyboardArrowRight, "Next day") }
    }
}

fun Nutrition.summary() =
    "${kcal.roundToInt()} kcal  ·  Protein ${grams(knownProtein)}\nCarbohydrates ${grams(knownCarbs)}  ·  Fat ${grams(knownFat)}\nFiber ${grams(fiber)}"

fun Portion.label() =
    amount.f() + " " + unit + if (edible < 100) " • " + edible.f() + "% edible" else ""

fun <T> Set<T>.toggle(x: T) = if (x in this) this - x else this + x

private data class DiaryUndo(
    val before: Diary,
    val tab: Int,
    val date: LocalDate,
    val message: String,
)

private data class EntryTransfer(val entry: Entry, val duplicate: Boolean)

@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun Tracker() {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    var data by remember { mutableStateOf<Diary?>(null) }
    var pendingUndo by remember { mutableStateOf<DiaryUndo?>(null) }
    val snackbars = remember { SnackbarHostState() }
    var busy by remember { mutableStateOf(false) }
    var loadFailed by remember { mutableStateOf(false) }
    var unreadableSnapshot by remember { mutableStateOf<String?>(null) }
    var loadAttempt by remember { mutableIntStateOf(0) }
    fun say(t: String) {
        c.mainExecutor.execute { Toast.makeText(c, t, Toast.LENGTH_LONG).show() }
    }
    LaunchedEffect(loadAttempt) {
        var raw: String? = null
        try {
            // The diary replaces the whole screen, so it is set on the main thread. Tests can resume elsewhere.
            withContext(Dispatchers.Main.immediate) {
                raw = withContext(Dispatchers.IO) { LocalDb.open(c).snapshots().get()?.json }
                data = withContext(Dispatchers.IO) { (raw?.let(::decode) ?: seed()).catalogUpdate() }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            unreadableSnapshot = raw
            loadFailed = true
        }
    }
    val d =
        data
            ?: run {
                if (loadFailed)
                    DiaryRecovery(
                        unreadableSnapshot,
                        retry = {
                            loadFailed = false
                            unreadableSnapshot = null
                            loadAttempt++
                        },
                        recovered = {
                            unreadableSnapshot = null
                            loadFailed = false
                            data = it
                        },
                    )
                else
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("Opening MiraFit…")
                    }
                return
            }
    var tab by remember { mutableIntStateOf(0) }
    var reportsFromActivity by remember { mutableStateOf(false) }
    var kitchenSection by remember { mutableIntStateOf(0) }
    var reportSection by remember(tab) { mutableIntStateOf(0) }
    var page by remember { mutableStateOf("") }
    var date by remember { mutableStateOf(LocalDate.now()) }
    var diarySlides by remember { mutableStateOf(false) }
    fun selectDate(day: LocalDate, slide: Boolean = false) {
        if (day == date) return
        diarySlides = slide
        date = day
    }
    // Kept here so opening another page or tab does not drop the readings.
    val diaryHealth = rememberHealthPages()
    val now by produceState(ZonedDateTime.now()) {
        while (isActive) {
            value = ZonedDateTime.now()
            delay(60_000L - value.toInstant().toEpochMilli() % 60_000L)
        }
    }
    var cat by remember { mutableIntStateOf(0) }
    var chosen by remember { mutableStateOf<Food?>(null) }
    var edit by remember { mutableStateOf<Entry?>(null) }
    var sheet by remember { mutableStateOf("") }
    var transfer by remember { mutableStateOf<EntryTransfer?>(null) }
    fun save(
        next: Diary,
        undo: Boolean = false,
        undoMessage: String? = null,
        after: () -> Unit = {},
    ) {
        if (busy || data !== d) {
            say("Diary changed. Please try again.")
            return
        }
        val originTab = tab
        val originDate = date
        val originPage = page
        val originSheet = sheet
        pendingUndo = null
        busy = true
        scope.launch(Dispatchers.Main.immediate) {
            try {
                withContext(Dispatchers.IO) {
                    LocalDb.open(c).snapshots().save(Snapshot(json = encode(next.validate())))
                }
                runCatching { scheduleBackup(c) }
                val stillInOrigin =
                    tab == originTab && date == originDate && page == originPage && sheet == originSheet
                data = next
                after()
                val message = when {
                    undo -> null
                    undoMessage != null -> undoMessage
                    next.applied != d.applied -> "Request applied"
                    next.log.size < d.log.size -> "Food deleted"
                    next.log == d.log && next.foods != d.foods -> "Kitchen updated"
                    next.health != d.health -> "Readings saved"
                    else -> null
                }
                pendingUndo = if (message != null && stillInOrigin && page.isEmpty() && sheet.isEmpty())
                    DiaryUndo(d, tab, date, message) else null
            } catch (e: Exception) {
                say("Could not save. " + (e.message ?: "Verify values."))
            } finally {
                busy = false
            }
        }
    }
    val applyUndo by rememberUpdatedState<(Diary) -> Unit> { save(it, undo = true) }
    LaunchedEffect(pendingUndo, tab, date, page, sheet) {
        val notice = pendingUndo ?: return@LaunchedEffect
        if (notice.tab != tab || notice.date != date || page.isNotEmpty() || sheet.isNotEmpty()) {
            pendingUndo = null
            return@LaunchedEffect
        }
        val result = snackbars.showSnackbar(
            message = notice.message,
            actionLabel = "Undo",
            withDismissAction = true,
            duration = SnackbarDuration.Long,
        )
        if (pendingUndo === notice) {
            pendingUndo = null
            if (result == SnackbarResult.ActionPerformed) applyUndo(notice.before)
        }
    }
    val commit: (Diary) -> Unit = { save(it.catalogUpdate()) }
    val healthSetup = rememberHealthSetup(d, busy) { next, after -> save(next, undo = true, after = after) }
    if (page == "" && sheet == "")
        HealthSetupDialogs(healthSetup, d.health, offer = tab == 0) { change ->
            save(d.copy(health = change.apply(d.health)), undo = true) { healthSetup.undone() }
        }
    fun persistIngredient(f: Food, after: () -> Unit) {
        if (d.foods.any { it.key == f.key }) after()
        else save(d.copy(foods = d.foods + f)) { after() }
    }
    var replacing by remember { mutableStateOf(false) }
    var initialPortion by remember { mutableStateOf<Portion?>(null) }
    val close = {
        page = ""
        Unit
    }
    BackHandler(page != "" || tab != 0) { if (page == "") tab = 0 else close() }
    val tabs = listOf("Diary", "Kitchen", "Reports", "Health", "Settings")

    fun firstMeal(): Int {
        val hour = java.time.LocalTime.now().hour
        val suggested =
            when {
                hour < 10 -> 0
                hour < 12 -> 1
                hour < 16 -> 2
                hour < 18 -> 3
                hour < 22 -> 4
                else -> 5
            }
        return suggested.takeIf { it in d.categories.indices && it !in d.hidden }
            ?: d.categories.indices.first { it !in d.hidden }
    }
    fun add(i: Int = firstMeal(), quick: Boolean = false) {
        cat = if (i in d.hidden) firstMeal() else i
        sheet = if (quick) "quick" else "add"
    }
    val dismiss = {
        sheet = ""
        transfer = null
        Unit
    }
    var scanning by remember { mutableStateOf(false) }
    fun createFood(recipe: Boolean, scan: Boolean = false) {
        sheet = ""
        chosen = null
        replacing = false
        scanning = scan
        page = if (recipe) "Build recipe" else "Food label"
    }
    when (sheet) {
        "kitchen" ->
            ModalBottomSheet(
                onDismissRequest = dismiss,
                containerColor = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp),
            ) {
                Column(
                    Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Heading("Add to Kitchen")
                    Action("New recipe") { createFood(true) }
                    OutlinedButton(
                        { createFood(false) },
                        Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        shape = ControlShape,
                    ) {
                        Text("New ingredient")
                    }
                    OutlinedButton(
                        { createFood(false, true) },
                        Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        shape = ControlShape,
                    ) {
                        Text("Scan nutrition label")
                    }
                }
            }
        "reading" -> {
            Sheet("Manual readings", dismiss) {
                HealthPanel(d, date, { next -> save(next) { dismiss() } }, true)
            }
            return
        }
        "sleep" -> {
            val leave = {
                // Refresh sleep may have found a newer reading than the Diary holds.
                diaryHealth.resume()
                dismiss()
            }
            Sheet("Sleep", leave) {
                DiarySleepPage(d, date, { leave(); healthSetup.connect() }) { next -> save(next) { leave() } }
            }
            return
        }
        "entry destination" -> {
            val action = checkNotNull(transfer)
            Sheet(if (action.duplicate) "Copy to" else "Move to", dismiss) {
                EntryDestination(d, action.entry, action.duplicate) { day, category ->
                    val updated = d.transferEntry(action.entry, day, category, action.duplicate)
                    save(updated, undoMessage = if (action.duplicate) "Food copied" else "Food moved") {
                        dismiss()
                    }
                }
            }
            return
        }
        "themes" -> {
            Sheet("Themes", dismiss, footer = { Action("Done", click = dismiss) }) { ThemeGrid() }
            return
        }
        "quick",
        "add" -> {
            AddSheet(d, date, cat, sheet == "quick", dismiss, ::persistIngredient) { next ->
                save(next) {
                    tab = 0
                    dismiss()
                }
            }
            return
        }
        "date" -> {
            val calendar =
                rememberDatePickerState(
                    initialSelectedDateMillis = date.toEpochDay() * 86_400_000L,
                    initialDisplayedMonthMillis = date.toEpochDay() * 86_400_000L,
                    selectableDates = object : SelectableDates {
                        override fun isSelectableDate(utcTimeMillis: Long): Boolean =
                            Math.floorDiv(utcTimeMillis, 86_400_000L) <= now.toLocalDate().toEpochDay()
                        override fun isSelectableYear(year: Int): Boolean = year <= now.year
                    },
                )
            DatePickerDialog(
                onDismissRequest = dismiss,
                confirmButton = {
                    TextButton({
                        calendar.selectedDateMillis?.let {
                            selectDate(LocalDate.ofEpochDay(it / 86400000L))
                        }
                        dismiss()
                    }) {
                        Text("Select")
                    }
                },
                dismissButton = {
                    TextButton({
                        selectDate(LocalDate.now())
                        dismiss()
                    }) {
                        Text("Today")
                    }
                },
            ) {
                DatePicker(calendar)
            }
        }
    }
    val keyboardVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    Scaffold(
        bottomBar = {
            Column {
                SnackbarHost(snackbars, Modifier.imePadding())
                if (page == "" && !keyboardVisible)
                    BottomTabs(
                        tab,
                        {
                            if (tab != 2 && it == 2) reportsFromActivity = false
                            tab = it
                        },
                        {
                            if (tab == 1) sheet = "kitchen"
                            else if (tab == 3) sheet = "reading" else add()
                        },
                    )
                // The tabs clear the phone's navigation bar themselves. Without them the page must.
                else
                    Spacer(
                        Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars.exclude(WindowInsets.ime))
                    )
            }
        }
    ) { pad ->
        Column(
            Modifier.fillMaxSize()
                .padding(pad)
                .consumeWindowInsets(pad)
                .imePadding()
                .semantics { testTag = "tracker viewport" }
                .padding(horizontal = 16.dp)
                .enterMotion(tab to page)
        ) {
            Spacer(Modifier.height(9.dp))
            if (page == "Build recipe") {
                RecipeEditor(d, chosen, replacing, close, ::persistIngredient) { items, f, after ->
                    save(
                        d.include(items, f.parts)
                            .reviseForFuture(if (replacing) chosen else null, f)
                    ) {
                        tab = 1
                        kitchenSection = 0
                        after()
                        say("Saved " + f.name)
                    }
                }
            } else {
                val diary = page == "" && tab == 0
                val reports = page == "" && tab == 2
                @Composable
                fun DiaryControls() {
                    if (diary) {
                        TextButton(
                            { sheet = "date" },
                            contentPadding = PaddingValues(horizontal = 6.dp),
                        ) {
                            Glyph(R.drawable.ic_calendardays, "Select date", 16)
                            Text(" " + date.format(DateTimeFormatter.ofPattern("MMM d")))
                        }
                        IconButton({ sheet = "themes" }, Modifier.size(40.dp)) {
                            Box(
                                Modifier.size(22.dp)
                                    .background(MaterialTheme.colorScheme.primary, CircleShape)
                                    .semantics { contentDescription = "Change theme" },
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    Modifier.size(14.dp)
                                        .background(
                                            MaterialTheme.colorScheme.background,
                                            CircleShape,
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Box(
                                        Modifier.size(7.dp)
                                            .background(
                                                MaterialTheme.colorScheme.primary,
                                                CircleShape,
                                            )
                                    )
                                }
                            }
                        }
                    }
                }
                if (!(page == "" && tab == 1 && keyboardVisible))
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val compact =
                            (diary || reports) &&
                                (maxWidth < 300.dp ||
                                    LocalDensity.current.fontScale > 1.2f)
                        Column {
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (page != "")
                                    IconButton(close, enabled = !busy) {
                                        Icon(Icons.Default.ArrowBack, "Back")
                                    }
                                val title =
                                    if (page != "") page
                                    else if (diary)
                                        when (date) {
                                            now.toLocalDate() -> "Today"
                                            now.toLocalDate().minusDays(1) -> "Yesterday"
                                            else -> "Diary"
                                        }
                                    else tabs[tab]
                                Text(
                                    title,
                                    Modifier.weight(1f),
                                    fontSize = 24.sp,
                                    lineHeight = 27.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = (-.7).sp,
                                )
                                if (busy) CircularProgressIndicator(Modifier.size(20.dp))
                                if (!compact) DiaryControls()
                                if (reports && !compact)
                                    Box(Modifier.widthIn(max = 180.dp)) {
                                        ReportSections(reportSection) { reportSection = it }
                                    }
                            }
                            if (compact && reports) ReportSections(reportSection) { reportSection = it }
                            else if (compact)
                                Liner {
                                    DiaryControls()
                                    Spacer(Modifier.weight(1f))
                                }
                        }
                    }
                if (page == "" && tab == 1) {
                    Kitchen(
                        d,
                        commit,
                        { f ->
                            chosen = f
                            page = if (f.recipe) "Recipe" else "Food"
                        },
                        { scan -> createFood(false, scan) },
                        { recipe, copy ->
                            chosen = recipe
                            replacing = !copy
                            page = "Build recipe"
                        },
                        kitchenSection,
                        keyboardVisible,
                    )
                } else
                    key(page, tab) {
                        val scroll = rememberScrollState()
                        Column(
                            Modifier.fillMaxSize()
                                .then(
                                    // The day pages take their own swipes. This covers the space below a short day.
                                    if (diary) Modifier.horizontalSwipe(date) { right ->
                                        val today = now.toLocalDate()
                                        val day = date.plusDays(if (right) -1 else 1)
                                        if (right || date < today) selectDate(minOf(day, today), slide = true)
                                    }
                                    else Modifier
                                )
                                .verticalScroll(scroll)
                                .padding(vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            when (page) {
                                "Add to diary",
                                "Edit entry" ->
                                    LogForm(
                                        d,
                                        date,
                                        cat,
                                        chosen,
                                        initialPortion,
                                        edit,
                                        { selectedFood, p, k, day ->
                                            save(
                                                d.include(listOf(selectedFood), listOf(p))
                                                    .put(
                                                        day.toString(),
                                                        k,
                                                        p,
                                                        edit?.key ?: id(),
                                                    )
                                            ) {
                                                selectDate(day)
                                                tab = 0
                                                close()
                                            }
                                        },
                                    )
                                "Food label" ->
                                    FoodEditor(chosen, scanning && chosen == null, d.foods) { f ->
                                        persistIngredient(f) {
                                            tab = 1
                                            kitchenSection = 1
                                            close()
                                            say("Saved " + f.name)
                                        }
                                    }
                                "Recipe",
                                "Food" -> {
                                    val f = chosen!!
                                    Detail(
                                        d,
                                        f,
                                        { p ->
                                            initialPortion = p
                                            edit = null
                                            cat = firstMeal()
                                            page = "Add to diary"
                                        },
                                        { copy ->
                                            replacing = !copy
                                            page = if (f.recipe) "Build recipe" else "Food label"
                                        },
                                        { save(d.deleteRecipe(f.key)) { close() } },
                                    )
                                }
                                else ->
                                    when (tab) {
                                        0 -> DiaryPages(d, date, now.toLocalDate(), diarySlides, ::selectDate) { day, settled ->
                                            Daily(
                                                d,
                                                day,
                                                now,
                                                diaryHealth,
                                                settled,
                                                commit,
                                                { add(quick = true) },
                                                { tab = 3 },
                                                {
                                                    reportsFromActivity = true
                                                    tab = 2
                                                },
                                                { entry -> save(d.copy(log = d.log - entry)) },
                                                { entry, duplicate ->
                                                    transfer = EntryTransfer(entry, duplicate)
                                                    sheet = "entry destination"
                                                },
                                                healthSetup,
                                            ) { k, e ->
                                                if (e == null) add(k)
                                                else {
                                                    cat = k
                                                    edit = e
                                                    initialPortion = null
                                                    chosen = d.food(e.portion.food)
                                                    page = "Edit entry"
                                                }
                                            }
                                        }
                                        2 -> Reports(d, date, now.toLocalDate(), commit, { tab = 3 }, scroll,
                                            reportSection, reportsFromActivity)
                                        3 -> {
                                            DateStrip(date) { selectDate(it) }
                                            DayReadings(d, date, now, diaryHealth) { sheet = "sleep" }
                                            HealthConnection(d.health, healthSetup)
                                            key(date) { HealthPanel(d, date, commit) }
                                        }
                                        4 -> Settings(d, commit) { tab = 3 }
                                    }
                            }
                            Spacer(Modifier.height(24.dp))
                        }
                    }
            }
        }
    }
}
