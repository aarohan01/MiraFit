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
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.LifecycleResumeEffect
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
        shape = CardShape,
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
                                    .background(MaterialTheme.colorScheme.primary, BarShape)
                            )
                    }
                }
            }
        }
    }
}

/** Steps through days, or picks one from the calendar behind the date. [last] is the latest one that can be chosen. */
@Composable
fun DateStrip(day: LocalDate, last: LocalDate? = null, move: (LocalDate) -> Unit) {
    var calendar by remember { mutableStateOf(false) }
    Liner {
        StepIcon(false, "Previous day") { move(day.minusDays(1)) }
        TextAction({ calendar = true }, Modifier.weight(1f), edge = null) {
            Text(day.named(), fontWeight = FontWeight.Bold)
        }
        StepIcon(true, "Next day", last == null || day < last) { move(day.plusDays(1)) }
    }
    if (calendar) DayCalendar(day, last, { calendar = false }, move)
}

/** The calendar behind every single date. [last] is the latest day that can be chosen. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DayCalendar(day: LocalDate, last: LocalDate? = null, close: () -> Unit, choose: (LocalDate) -> Unit) {
    val picker =
        rememberDatePickerState(
            initialSelectedDateMillis = day.toEpochDay() * DAY_MS,
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long): Boolean =
                    last == null || Math.floorDiv(utcTimeMillis, DAY_MS) <= last.toEpochDay()
                override fun isSelectableYear(year: Int): Boolean = last == null || year <= last.year
            },
        )
    fun pick(chosen: LocalDate) {
        choose(chosen)
        close()
    }
    DatePickerDialog(
        onDismissRequest = close,
        confirmButton = {
            val chosen = picker.selectedDateMillis?.let { LocalDate.ofEpochDay(Math.floorDiv(it, DAY_MS)) }
            DialogAction({ pick(chosen!!) }, enabled = chosen != null) { Text("Select") }
        },
        dismissButton = { DialogAction({ pick(LocalDate.now()) }) { Text("Today") } },
    ) {
        DatePicker(picker)
    }
}

fun Portion.label() =
    amount.shown() + " " + displayUnit(unit) + if (edible < 100) " • " + edible.f() + "% edible" else ""

fun <T> Set<T>.toggle(x: T) = if (x in this) this - x else this + x

private data class DiaryUndo(
    val before: Diary,
    val tab: Int,
    val date: LocalDate,
    val message: String,
)

/** What changed in Kitchen, for the bar with Undo. */
internal fun kitchenMessage(before: Diary, after: Diary): String {
    fun count(d: Diary, recipe: Boolean) =
        d.foods.count { it.recipe == recipe && !it.deleted && !it.catalogOnly }
    val recipes = count(after, true) - count(before, true)
    return when {
        recipes < 0 -> "Recipe deleted"
        recipes > 0 || after.foods.any { f -> f.recipe && before.foods.none { it.key == f.key } } ->
            "Recipe saved"
        count(after, false) > count(before, false) -> "Ingredient saved"
        count(after, false) < count(before, false) -> "Ingredient deleted"
        else -> "Kitchen updated"
    }
}

private data class EntryTransfer(val entry: Entry, val duplicate: Boolean)

@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun Tracker(clock: () -> ZonedDateTime = { ZonedDateTime.now() }) {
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
    LaunchedEffect(data != null) {
        val opened = data ?: return@LaunchedEffect
        withContext(Dispatchers.IO) {
            runCatching {
                val copy = recoverySnapshotFile(c).takeIf { it.baseFile.isFile }?.readFully()?.decodeToString()
                val drafts = draftPrefs(c).all.values.map { it.toString() }
                FoodPhotos.clean(c, drafts + encode(opened) + listOfNotNull(copy))
            }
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
    var date by remember { mutableStateOf(clock().toLocalDate()) }
    var diarySlides by remember { mutableStateOf(false) }
    fun selectDate(day: LocalDate, slide: Boolean = false) {
        if (day == date) return
        diarySlides = slide
        date = day
    }
    // Kept here so opening another page or tab does not drop the readings.
    val diaryHealth = rememberHealthPages()
    // The minute timer stands still while the phone sleeps, so coming back reads the clock again.
    var resumes by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumes++
        onPauseOrDispose {}
    }
    val now by produceState(clock(), resumes) {
        while (isActive) {
            value = clock()
            delay(60_000L - value.toInstant().toEpochMilli() % 60_000L)
        }
    }
    var cat by remember { mutableIntStateOf(0) }
    var chosen by remember { mutableStateOf<Food?>(null) }
    var edit by remember { mutableStateOf<Entry?>(null) }
    var sheet by remember { mutableStateOf("") }
    var transfer by remember { mutableStateOf<EntryTransfer?>(null) }
    // A Diary left open on today moves on at midnight, so new food is logged on the right day.
    var openedDay by remember { mutableStateOf(date) }
    val currentDay = now.toLocalDate()
    LaunchedEffect(currentDay, sheet, page) {
        if (currentDay == openedDay || sheet.isNotEmpty() || page.isNotEmpty()) return@LaunchedEffect
        if (date == openedDay) selectDate(currentDay)
        openedDay = currentDay
    }
    fun save(
        next: Diary,
        undo: Boolean = false,
        undoMessage: String? = null,
        keepCopy: Boolean = false,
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
                    if (keepCopy) keepRecoverySnapshot(recoverySnapshotFile(c), encode(d))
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
                    next.log == d.log && next.foods != d.foods -> kitchenMessage(d, next)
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
    // Settings save by themselves, so a change waits for the one before it instead of being refused.
    var changes by remember { mutableStateOf(emptyList<(Diary) -> Diary>()) }
    LaunchedEffect(busy, changes) {
        if (busy || changes.isEmpty()) return@LaunchedEffect
        val next = changes.fold(d) { diary, change -> change(diary) }
        changes = emptyList()
        if (next != d) commit(next)
    }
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
    val guard = remember { LeaveGuard() }
    guard.Question(if (page == "Food") "The new unit has not been saved." else "The new ingredient has not been saved.")
    val leavePage = { guard.leave(close) }
    BackHandler(page != "" || tab != 0) { if (page == "") tab = 0 else leavePage() }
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
                shape = BottomSheetShape,
            ) {
                Column(
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Heading("Add to Kitchen")
                    Action("New recipe") { createFood(true) }
                    SecondAction("New ingredient") { createFood(false) }
                    SecondAction("Scan nutrition label") { createFood(false, true) }
                }
            }
        "entry destination" -> {
            val action = checkNotNull(transfer)
            EntryDestination(d, action.entry, action.duplicate, !busy, dismiss) { day, category ->
                val updated = d.transferEntry(action.entry, day, category, action.duplicate)
                save(updated, undoMessage = if (action.duplicate) "Food copied" else "Food moved") { dismiss() }
            }
        }
        "themes" -> {
            Sheet(
                "Themes",
                dismiss,
                footer = { Box(Modifier.padding(top = 6.dp, bottom = 9.dp)) { Action("Done", click = dismiss) } },
            ) {
                ThemeGrid()
            }
            return
        }
        "quick",
        "add" -> {
            fun record(next: Diary, message: String?) =
                save(next, undoMessage = message) {
                    tab = 0
                    dismiss()
                }
            AddSheet(
                d, date, cat, sheet == "quick", dismiss, ::persistIngredient,
                repeated = { record(it, "Yesterday’s meals added") },
            ) { next ->
                record(next, null)
            }
            return
        }
        "date" -> DayCalendar(date, now.toLocalDate(), dismiss) { selectDate(it) }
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
                            if (tab == 1) sheet = "kitchen" else add()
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
                    }
                }
            } else {
                val diary = page == "" && tab == 0
                val reports = page == "" && tab == 2
                @Composable
                fun DiaryControls(compact: Boolean) {
                    if (diary) {
                        TextAction(
                            { sheet = "date" },
                            // On a line of its own, below the title, it starts where the title starts.
                            if (compact) Modifier.overhang(Edge.START, 6.dp) else Modifier,
                            edge = null,
                            padding = PaddingValues(horizontal = 6.dp),
                        ) {
                            Glyph(R.drawable.ic_calendardays, "Select date", 16)
                            Text(" " + date.format(DateTimeFormatter.ofPattern("MMM d")))
                        }
                        // The circle, not its touch area, ends where the cards below end.
                        IconButton({ sheet = "themes" }, Modifier.overhang(Edge.END, 9.dp).size(40.dp)) {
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
                            val title =
                                if (page == "Food label") "New ingredient"
                                else if (page != "") page
                                else if (diary)
                                    when (date) {
                                        now.toLocalDate() -> "Today"
                                        now.toLocalDate().minusDays(1) -> "Yesterday"
                                        else -> "Diary"
                                    }
                                else if (tab == 3) "Health Connect"
                                else tabs[tab]
                            PageHeader(title, if (page == "") null else leavePage, enabled = !busy) {
                                if (busy) CircularProgressIndicator(Modifier.size(20.dp))
                                if (!compact) DiaryControls(false)
                                if (reports && !compact)
                                    Box(Modifier.widthIn(max = 180.dp)) {
                                        ReportSections(reportSection) { reportSection = it }
                                    }
                            }
                            if (compact && reports) ReportSections(reportSection) { reportSection = it }
                            else if (compact)
                                Liner {
                                    DiaryControls(true)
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
                    ) { draft ->
                        chosen = draft.base
                        replacing = draft.replace
                        page = "Build recipe"
                    }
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
                                    FoodEditor(
                                        chosen, scanning && chosen == null, d.foods, guard,
                                    ) { f ->
                                        if (d.foods.any { it.key == f.key }) say("Already in your Kitchen")
                                        persistIngredient(f) {
                                            tab = 1
                                            kitchenSection = 1
                                            close()
                                        }
                                    }
                                "Recipe",
                                "Food" -> {
                                    // Changing the icon updates the saved food behind this page.
                                    val saved = d.foods.firstOrNull { it.key == chosen!!.key }
                                    val f = saved ?: chosen!!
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
                                            chosen = f
                                            replacing = !copy
                                            page = if (f.recipe) "Build recipe" else "Food label"
                                        },
                                        if (saved == null || saved.catalogOnly || saved.deleted) null
                                        else ({ save(d.deleteFromKitchen(f.key)) { close() } }),
                                        if (saved == null) null else ({ icon -> save(d.withIcon(f.key, icon)) }),
                                        guard,
                                        if (saved == null) null
                                        else ({ next -> save(d.copy(foods = d.foods.map { if (it.key == next.key) next else it })) }),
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
                                                { save(it, undoMessage = "Yesterday’s meals added") },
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
                                            HealthConnection(d.health, healthSetup, diaryHealth)
                                            ManualReadings(d, date, now.toLocalDate(), commit)
                                        }
                                        4 -> Settings(
                                            d,
                                            commit,
                                            change = { changes = changes + it },
                                            replaceDiary = {
                                                save(it.catalogUpdate(), undoMessage = "Backup restored", keepCopy = true)
                                            },
                                        ) { tab = 3 }
                                    }
                            }
                            Spacer(Modifier.height(24.dp))
                        }
                    }
            }
        }
    }
}
