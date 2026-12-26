package dev.mirafit

import android.content.Intent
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LifecycleResumeEffect
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.*
import kotlinx.coroutines.*

class MainActivity : ComponentActivity() {
    private var asked by mutableStateOf<WidgetTap.Open?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        loadCorners(this)
        // An app that comes back, for example after a rotation, gets the same intent again.
        if (savedInstanceState == null) asked = intent.widgetTap()
        setContent { MiraTheme { Tracker(asked = asked, answered = { asked = null }) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        asked = intent.widgetTap() ?: asked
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
    if (calendar) DayCalendar(day, last, { calendar = false }, choose = move)
}

/** The calendar behind every single date. Only days from [first] to [last] can be chosen. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DayCalendar(
    day: LocalDate,
    last: LocalDate? = null,
    close: () -> Unit,
    first: LocalDate? = null,
    choose: (LocalDate) -> Unit,
) {
    fun fits(chosen: LocalDate) = (first == null || chosen >= first) && (last == null || chosen <= last)
    val picker =
        rememberDatePickerState(
            initialSelectedDateMillis = day.toEpochDay() * DAY_MS,
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long): Boolean =
                    fits(LocalDate.ofEpochDay(Math.floorDiv(utcTimeMillis, DAY_MS)))
                override fun isSelectableYear(year: Int): Boolean =
                    (first == null || year >= first.year) && (last == null || year <= last.year)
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
        dismissButton = { if (fits(LocalDate.now())) DialogAction({ pick(LocalDate.now()) }) { Text("Today") } },
    ) {
        DatePicker(picker)
    }
}

fun Portion.label() =
    amount.shown() + " " + displayUnit(unit) + if (edible < 100) " • " + edible.f() + "% edible" else ""

fun <T> Set<T>.toggle(x: T) = if (x in this) this - x else this + x

/** The pages where a change can be undone from the bar at the bottom. The tabs themselves have no name. */
private val undoPages = setOf("", HEALTH, TRASH, LATER, BACKUP, MIRA)

private data class DiaryUndo(
    val before: Diary,
    val tab: Int,
    val page: String,
    val date: LocalDate,
    val message: String,
)

/** A page that lies under the one in view, and the food it shows. */
private data class Place(val page: String, val food: Food?)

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

/** Says that an ingredient was edited, and in how many recipes. */
internal fun editMessage(before: Diary, after: Diary): String {
    val known = before.foods.map { it.key }.toSet()
    val recipes = after.foods.count { it.recipe && !it.deleted && it.key !in known }
    return when (recipes) {
        0 -> "Ingredient saved"
        1 -> "Ingredient and 1 recipe updated"
        else -> "Ingredient and $recipes recipes updated"
    }
}

private data class EntryTransfer(val entry: Entry, val duplicate: Boolean)

@Composable
@OptIn(ExperimentalMaterial3Api::class)
internal fun Tracker(
    /** What a tap on a widget wants to see. */
    asked: WidgetTap.Open? = null,
    answered: () -> Unit = {},
    clock: () -> ZonedDateTime = { ZonedDateTime.now() },
) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    var data by remember { mutableStateOf<Diary?>(null) }
    var pendingUndo by remember { mutableStateOf<DiaryUndo?>(null) }
    val snackbars = remember { SnackbarHostState() }
    var busy by remember { mutableStateOf(false) }
    var trouble by remember { mutableStateOf<Throwable?>(null) }
    var repairs by remember { mutableStateOf<Repairs?>(null) }
    var loadAttempt by remember { mutableIntStateOf(0) }
    var backup by remember { mutableStateOf(BackupState()) }
    fun say(t: String) {
        c.mainExecutor.execute { Toast.makeText(c, t, Toast.LENGTH_LONG).show() }
    }
    val elsewhere by DiaryStore.elsewhere.collectAsState()
    var seen by remember { mutableIntStateOf(elsewhere) }
    LaunchedEffect(loadAttempt, elsewhere) {
        val version = elsewhere
        try {
            // The diary replaces the whole screen, so it is set on the main thread. Tests can resume elsewhere.
            withContext(Dispatchers.Main.immediate) {
                // Read before the Diary opens, so the line about it doesn't push the day down later.
                backup = withContext(Dispatchers.IO) { backupState(c) }
                data = withContext(Dispatchers.IO) { (DiaryStore.open(c) ?: seed()).catalogUpdate().tidyTrash(clock().toLocalDate(), draftFoods(c)) }
                // An Undo from before would take back what a widget logged.
                if (seen != version) pendingUndo = null
                seen = version
                // The widgets could not read the diary either.
                if (loadAttempt > 0) Widgets.changed(c)
                repairs = withContext(Dispatchers.IO) { notedRepairs(c) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            trouble = e
        }
    }
    LaunchedEffect(data != null) {
        val opened = data ?: return@LaunchedEffect
        withContext(Dispatchers.IO) {
            runCatching {
                tidyCopies(c)
                // A damaged diary file can name photos that nothing else does.
                if (damagedFiles(c).listFiles().isNullOrEmpty()) {
                    val drafts = draftPrefs(c).all.values.map { it.toString() }
                    FoodPhotos.clean(c, drafts + encode(opened) + diaryCopies(c).map { it.json() })
                }
            }
            runCatching { DiaryStore.keepSecondCopy(c) }
        }
    }
    val d =
        data
            ?: run {
                val problem = trouble
                if (problem != null)
                    DiaryRecovery(
                        problem,
                        retry = {
                            trouble = null
                            loadAttempt++
                        },
                        recovered = {
                            trouble = null
                            data = it
                            Widgets.changed(c)
                        },
                    )
                else
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("Opening MiraFit…")
                    }
                return
            }
    var tab by remember { mutableIntStateOf(0) }
    // Every tab stays as it was left while the app is open.
    val kitchen = remember { KitchenPlace() }
    val reports = remember { ReportPlace() }
    val scrolls = remember { mutableMapOf<Any, ScrollState>() }
    var page by remember { mutableStateOf("") }
    var behind by remember { mutableStateOf(emptyList<Place>()) }
    var date by remember { mutableStateOf(clock().toLocalDate()) }
    var diarySlides by remember { mutableStateOf(false) }
    // The sum behind the daily goal stays open from day to day, and is closed when MiraFit is opened again.
    var sumOpen by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        sumOpen = false
        scope.launch { runCatching { DiaryStore.keepSecondCopy(c) } }
    }
    repairs?.let {
        RepairDialog(it) {
            forgetRepairs(c)
            repairs = null
        }
    }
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
        // The widgets take over what was read while the app was open.
        onPauseOrDispose { Widgets.changed(c) }
    }
    val now by produceState(clock(), resumes) {
        while (isActive) {
            value = clock()
            delay(60_000L - value.toInstant().toEpochMilli() % 60_000L)
        }
    }
    LoadGoals(d, date, now, diaryHealth)
    LaunchedEffect(resumes, now.toLocalDate()) { Widgets.refresh(c, open = true) }
    // The backup itself runs in the background, so its state is read again now and then.
    LaunchedEffect(resumes, tab, page) { backup = withContext(Dispatchers.IO) { backupState(c) } }
    var cat by remember { mutableIntStateOf(0) }
    var chosen by remember { mutableStateOf<Food?>(null) }
    var edit by remember { mutableStateOf<Entry?>(null) }
    var logging by remember { mutableStateOf<Food?>(null) }
    fun open(next: String, food: Food? = null) {
        behind = behind + Place(page, chosen)
        page = next
        chosen = food
        scrolls.remove(next)
    }
    /** One page back, to the one that this page was opened from. */
    fun back() {
        val last = behind.lastOrNull()
        behind = behind.dropLast(1)
        page = last?.page.orEmpty()
        chosen = last?.food
    }
    /** All the way back to the tab. */
    fun close() {
        behind = emptyList()
        page = ""
        chosen = null
    }
    var sheet by remember { mutableStateOf("") }
    var adding by remember { mutableStateOf(AddStart.FOODS) }
    // Every time Add food opens, it starts anew.
    var adds by remember { mutableIntStateOf(0) }
    var transfer by remember { mutableStateOf<EntryTransfer?>(null) }
    fun move(entry: Entry, duplicate: Boolean) {
        transfer = EntryTransfer(entry, duplicate)
        sheet = "entry destination"
    }
    // A Diary left open on today moves on at midnight, so new food is logged on the right day.
    var openedDay by remember { mutableStateOf(date) }
    val currentDay = now.toLocalDate()
    LaunchedEffect(currentDay, sheet, page) {
        if (currentDay == openedDay || sheet.isNotEmpty() || page.isNotEmpty()) return@LaunchedEffect
        if (date == openedDay) selectDate(currentDay)
        openedDay = currentDay
    }
    fun save(
        changed: Diary,
        undo: Boolean = false,
        undoMessage: String? = null,
        keepCopy: Boolean = false,
        after: () -> Unit = {},
    ) {
        if (busy || data !== d) {
            say("Diary changed. Please try again.")
            return
        }
        val next = changed.endBrokenFasts()
        val originTab = tab
        val originDate = date
        val originPage = page
        val originSheet = sheet
        pendingUndo = null
        busy = true
        val version = seen
        scope.launch(Dispatchers.Main.immediate) {
            try {
                if (keepCopy) withContext(Dispatchers.IO) { keepReplaced(c, encode(d)) }
                DiaryStore.save(c, next, version)
                runCatching { scheduleBackup(c) }
                Widgets.changed(c)
                val stillInOrigin =
                    tab == originTab && date == originDate && page == originPage && sheet == originSheet
                // A widget can have changed it again since, and then that is what was read.
                val latest = seen == version
                if (latest) data = next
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
                pendingUndo =
                    if (message != null && latest && stillInOrigin && page in undoPages && sheet.isEmpty())
                        DiaryUndo(d, tab, page, date, message)
                    else null
            } catch (e: Exception) {
                say("Could not save. " + (e.message ?: "Verify values."))
            } finally {
                busy = false
            }
        }
    }
    fun removeEntry(entry: Entry) = save(d.trashEntry(entry, now.toLocalDate()))
    val applyUndo by rememberUpdatedState<(Diary) -> Unit> { save(it, undo = true) }
    LaunchedEffect(pendingUndo, tab, date, page, sheet) {
        val notice = pendingUndo ?: return@LaunchedEffect
        if (notice.tab != tab || notice.date != date || notice.page != page || sheet.isNotEmpty()) {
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
    val change: ((Diary) -> Diary) -> Unit = { changes = changes + it }
    val planNews = diaryHealth.planNews(d, now)
    AdjustPlan(d, planNews, now.toLocalDate(), change)
    val healthSetup = rememberHealthSetup(d, busy) { next, after -> save(next, undo = true, after = after) }
    if ((page == "" || page == HEALTH) && sheet == "")
        HealthSetupDialogs(healthSetup, d.health, offer = page == "" && tab == 0) { change ->
            save(d.copy(health = change.apply(d.health)), undo = true) { healthSetup.undone() }
        }
    fun persistIngredient(f: Food, after: () -> Unit) {
        val saved = d.foods.firstOrNull { it.key == f.key }
        if (saved == null) save(d.copy(foods = d.foods + f)) { after() }
        else if (saved.barcode == f.barcode) after()
        else save(d.copy(foods = d.foods.map { if (it.key == f.key) it.copy(barcode = f.barcode) else it })) { after() }
    }
    var replacing by remember { mutableStateOf(false) }
    val editing = page == "Food label" && replacing && chosen != null
    val guard = remember { LeaveGuard() }
    // For Add food, and for a new ingredient that is filled in there or in a recipe.
    val sheetGuard = remember { LeaveGuard() }
    val formGuard = remember { LeaveGuard() }
    guard.Question(
        when {
            editing -> "The changes have not been saved."
            else -> "The new ingredient has not been saved."
        }
    )
    val leavePage = { guard.leave(::back) }
    BackHandler(page != "" || tab != 0) { if (page == "") tab = 0 else leavePage() }
    val tabs = mapOf(0 to "Diary", 1 to "Kitchen", 2 to "Reports", 4 to "Settings")

    fun firstMeal(): Int = d.mealAt(clock().hour)
    fun add(i: Int = firstMeal(), start: AddStart = AddStart.FOODS) {
        cat = if (i in d.categories.indices && i !in d.hidden) i else firstMeal()
        logging = null
        adding = start
        adds++
        sheet = "add"
    }
    val dismiss = {
        sheet = ""
        transfer = null
        Unit
    }
    // What is still unsaved is asked about first, one after the other.
    LaunchedEffect(asked) {
        val tap = asked ?: return@LaunchedEffect
        answered()
        formGuard.leave {
            sheetGuard.leave {
                guard.leave {
                    dismiss()
                    close()
                    val today = clock().toLocalDate()
                    val report: (() -> Unit)? = when (tap.place) {
                        Shortcut.ACTIVITY -> { -> reports.openWeek(today, today) }
                        Shortcut.WEEK -> reports::openCalories
                        Shortcut.WEIGHT -> { -> reports.openWeight(d.activeWeightGoal(today) != null) }
                        else -> null
                    }
                    if (report != null) {
                        report()
                        scrolls.remove("" to 2)
                        tab = 2
                    } else {
                        tab = 0
                        selectDate(today)
                        tap.place.start?.let { add(tap.meal ?: firstMeal(), it) }
                    }
                }
            }
        }
    }
    var deleting by remember { mutableStateOf<Food?>(null) }
    deleting?.let { f ->
        DeleteFoodDialog(d, f, { deleting = null }) { save(d.trashFood(f.key, now.toLocalDate()), after = ::close) }
    }
    var scanning by remember { mutableStateOf(false) }
    // What a scan brought along for a new ingredient.
    var scanned by remember { mutableStateOf<Scanned?>(null) }
    fun createFood(recipe: Boolean, scan: Boolean = false) {
        sheet = ""
        replacing = false
        scanned = null
        scanning = scan
        open(if (recipe) "Build recipe" else "Food label")
    }
    fun editFood(f: Food, copy: Boolean) {
        replacing = !copy
        scanning = false
        scanned = null
        open(if (f.recipe) "Build recipe" else "Food label", f)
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
                    SecondAction("Scan package") {
                        sheet = ""
                        open("Scan")
                    }
                }
            }
        "entry destination" -> {
            val action = checkNotNull(transfer)
            EntryDestination(d, action.entry, action.duplicate, !busy, now.toLocalDate(), dismiss) { day, category ->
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
        "add" -> {
            fun record(next: Diary, day: LocalDate, message: String?) =
                save(next, undoMessage = message) {
                    tab = 0
                    close()
                    selectDate(day)
                    dismiss()
                }
            key(adds) {
                AddSheet(
                    d, date, now.toLocalDate(), cat, adding, logging, dismiss, ::persistIngredient,
                    repeated = { next, day -> record(next, day, "Yesterday’s meals added") },
                    guard = sheetGuard,
                    ingredientGuard = formGuard,
                ) { next, day ->
                    record(next, day, null)
                }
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
                            // A tap on the tab in view goes to its top.
                            if (it == tab)
                                scope.launch { (if (it == 1) kitchen.scroll else scrolls["" to it])?.animateScrollTo(0) }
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
                RecipeEditor(d, chosen, replacing, ::back, ::persistIngredient, formGuard) { items, f, after ->
                    save(
                        d.include(items, f.parts)
                            .reviseForFuture(if (replacing) chosen else null, f)
                    ) {
                        // An edited recipe is still where it was in Kitchen. A new one is the first of its list.
                        if (!replacing) kitchen.open(0)
                        tab = 1
                        behind = emptyList()
                        after()
                    }
                }
            } else if (page == "Scan") {
                ScanPage(
                    d, ::close,
                    fill = {
                        close()
                        createFood(false, it.label)
                        scanned = it
                        chosen = it.food
                    },
                    view = {
                        close()
                        open("Food", it)
                    },
                )
            } else if (page == "Food label") {
                FoodEditor(
                    chosen, leavePage, scanning && chosen == null, d.foods, guard, replace = editing, busy = busy,
                    scanned = scanned,
                ) { f ->
                    if (editing) {
                        val next = d.editIngredient(chosen!!, f)
                        save(next, undoMessage = editMessage(d, next), after = ::close)
                    } else {
                        if (d.foods.any { it.key == f.key }) say("Already in your Kitchen")
                        persistIngredient(f) {
                            tab = 1
                            kitchen.open(1)
                            close()
                        }
                    }
                }
            } else {
                val diary = page == "" && tab == 0
                val charts = page == "" && tab == 2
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
                            (diary || charts) &&
                                (maxWidth < 300.dp ||
                                    LocalDensity.current.fontScale > 1.2f)
                        Column {
                            val title =
                                if (page != "") page
                                else if (diary)
                                    when (date) {
                                        now.toLocalDate() -> "Today"
                                        now.toLocalDate().minusDays(1) -> "Yesterday"
                                        else -> "Diary"
                                    }
                                else tabs.getValue(tab)
                            PageHeader(title, if (page == "") null else leavePage, enabled = !busy) {
                                if (busy) CircularProgressIndicator(Modifier.size(20.dp))
                                if (!compact) DiaryControls(false)
                                if (page == "" && tab == 1)
                                    EdgeIcon({ open(TRASH) }, Edge.END, 4.dp) { Glyph(R.drawable.ic_trash, "Trash") }
                                if (charts && !compact)
                                    Box(Modifier.widthIn(max = 236.dp)) {
                                        ReportSections(reports.section) { reports.section = it }
                                    }
                            }
                            if (compact && charts) ReportSections(reports.section) { reports.section = it }
                            else if (compact)
                                Liner {
                                    DiaryControls(true)
                                    Spacer(Modifier.weight(1f))
                                }
                        }
                    }
                if (page == "" && tab == 1) {
                    if (!remember { kitchen.elsewhere() }) KeepPlace(kitchen.scroll)
                    Kitchen(
                        d,
                        commit,
                        { f -> open(if (f.recipe) "Recipe" else "Food", f) },
                        { scan -> if (scan) open("Scan") else createFood(false) },
                        ::editFood,
                        { f -> deleting = f },
                        kitchen,
                        keyboardVisible,
                    ) { draft ->
                        replacing = draft.replace
                        open("Build recipe", draft.base)
                    }
                } else
                    key(page, tab) {
                        val scroll = remember { scrolls.getOrPut(if (page == "") "" to tab else page) { ScrollState(0) } }
                        KeepPlace(scroll)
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
                                "Edit entry" -> {
                                    val entry = edit!!
                                    val f = chosen!!
                                    val portion =
                                        entry.portion.takeIf { it.food == f.key }
                                            ?: d.suggestedPortion(f, entry.category)
                                    EntryForm(d, entry, f, portion, { open("Replace food", f) }) { food, p ->
                                        save(
                                            d.include(listOf(food), listOf(p))
                                                .put(entry.date, entry.category, p, entry.key),
                                            after = ::close,
                                        )
                                    }
                                }
                                "Replace food" ->
                                    ReplaceFood(d, edit!!.category, chosen!!) { f ->
                                        back()
                                        chosen = f
                                    }
                                "Recipe",
                                "Food" -> {
                                    // Changing the icon updates the saved food behind this page.
                                    val saved = d.foods.firstOrNull { it.key == chosen!!.key }
                                    val f = saved ?: chosen!!
                                    Detail(
                                        d,
                                        f,
                                        {
                                            guard.leave {
                                                add()
                                                logging = f
                                            }
                                        },
                                        { copy -> guard.leave { editFood(f, copy) } },
                                        if (saved == null || saved.catalogOnly || saved.deleted) null
                                        else ({ deleting = f }),
                                        if (saved == null) null else ({ icon -> save(d.withIcon(f.key, icon)) }),
                                    )
                                }
                                HEALTH -> {
                                    HealthConnection(d.health, healthSetup, diaryHealth)
                                    ManualReadings(d, date, now.toLocalDate(), commit)
                                    HealthTransfer(d, commit)
                                }
                                GOALS -> GoalsPage(d, now, diaryHealth, { open(it) }, change)
                                PLAN -> PlanPage(d, now, diaryHealth, { open(it) }, change)
                                MEALS -> MealsPage(d, change)
                                APPEARANCE -> AppearancePage()
                                DISPLAY -> DisplayPage(d, change)
                                BACKUP ->
                                    BackupPage(d) {
                                        save(
                                            it.catalogUpdate().tidyTrash(now.toLocalDate(), draftFoods(c)),
                                            undoMessage = "Backup restored",
                                            keepCopy = true,
                                        )
                                    }
                                MIRA -> MiraPage(d, commit)
                                PRIVACY -> PrivacyPage()
                                VERSION -> Versions()
                                TRASH ->
                                    TrashPage(
                                        d,
                                        now.toLocalDate(),
                                        { save(d.restore(it), undoMessage = d.restoredMessage(it, now.toLocalDate())) },
                                    ) { keys ->
                                        save(d.deleteForGood(keys, draftFoods(c)), undo = true)
                                    }
                                LATER -> LaterDays(d, now.toLocalDate(), { move(it, false) }, ::removeEntry)
                                else ->
                                    when (tab) {
                                        0 -> DiaryPages(
                                            d, date, now.toLocalDate(), diarySlides, ::selectDate,
                                            { day -> diaryHealth.goals(d, day, now) },
                                        ) { day, settled ->
                                            Daily(
                                                d,
                                                day,
                                                now,
                                                diaryHealth,
                                                settled,
                                                { save(it, undoMessage = "Yesterday’s meals added") },
                                                { save(it) },
                                                { add(start = AddStart.QUICK) },
                                                { open(HEALTH) },
                                                {
                                                    reports.openWeek(day, now.toLocalDate())
                                                    scrolls.remove("" to 2)
                                                    tab = 2
                                                },
                                                ::removeEntry,
                                                ::move,
                                                healthSetup,
                                                sumOpen,
                                                { sumOpen = !sumOpen },
                                                note = {
                                                    val today = now.toLocalDate()
                                                    val later = remember(d, today) { d.laterEntries(today).size }
                                                    if (later > 0) LaterLine(later) { open(LATER) }
                                                    val risk = d.backupTrouble(backup, today)
                                                    if (risk != null) d.backupReminder(backup, today)?.let { text ->
                                                        BackupLine(
                                                            text,
                                                            risk.quietDays,
                                                            { open(BACKUP) },
                                                        ) {
                                                            quietBackupReminder(c, risk, today)
                                                            backup = backupState(c)
                                                        }
                                                    }
                                                    planNews?.let { news ->
                                                        PlanLine(
                                                            d,
                                                            news,
                                                            today,
                                                            {
                                                                reports.openWeight(true)
                                                                scrolls.remove("" to 2)
                                                                tab = 2
                                                            },
                                                            change,
                                                        )
                                                    }
                                                },
                                            ) { k, e ->
                                                if (e == null) add(k)
                                                else {
                                                    cat = k
                                                    edit = e
                                                    open("Edit entry", d.food(e.portion.food))
                                                }
                                            }
                                        }
                                        2 -> Reports(d, now, commit, change, { open(HEALTH) }, { open(GOALS) }, { day ->
                                            selectDate(day)
                                            scrolls.remove("" to 0)
                                            tab = 0
                                        }, scroll, reports)
                                        4 -> Settings(
                                            d,
                                            now.toLocalDate(),
                                            backup,
                                            healthSetup.access,
                                            diaryHealth.syncedAt(now.toLocalDate()),
                                            { open(it) },
                                        )
                                    }
                            }
                            Spacer(Modifier.height(24.dp))
                        }
                    }
            }
        }
    }
}
