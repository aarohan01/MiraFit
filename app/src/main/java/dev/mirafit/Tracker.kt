package dev.mirafit

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LifecycleResumeEffect
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.*

/** The whole app: reads the diary, and shows it once it is there. */
@Composable
internal fun Tracker(
    /** What a tap on a widget wants to see. */
    asked: WidgetTap.Open? = null,
    answered: () -> Unit = {},
    clock: () -> ZonedDateTime = { ZonedDateTime.now() },
) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    val elsewhere by DiaryStore.elsewhere.collectAsState()
    val place = rememberSaveable(saver = AppPlace.saver { clock().toLocalDate() }) { AppPlace(clock().toLocalDate()) }
    val keeper = remember { DiaryKeeper(c, scope, place, elsewhere) }
    LaunchedEffect(keeper.attempt, elsewhere) { keeper.read(elsewhere) { clock().toLocalDate() } }
    LaunchedEffect(keeper.open != null) { keeper.open?.let { keeper.tidyFiles(it.d) } }
    val diary = keeper.open
    val trouble = keeper.trouble
    if (diary != null) OpenTracker(diary, place, asked, answered, clock)
    else if (trouble != null) DiaryRecovery(trouble, keeper::tryAgain, keeper::recovered)
    else
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Opening MiraFit…")
        }
}

/** The questions before something that was filled in but not saved is dropped, one for each place where that happens. */
@Stable
internal class Guards {
    val page = LeaveGuard()
    val addFood = LeaveGuard()

    /** For a new ingredient that is filled in from Add food or from a recipe. */
    val ingredient = LeaveGuard()

    /** Asks about everything that is still unsaved, one after the other. */
    fun leaveAll(action: () -> Unit) = ingredient.leave { addFood.leave { page.leave(action) } }
}

/** The clock of the screen, which moves on every minute. A new number of [resumes] reads it again at once. */
@Composable
private fun rememberMinute(clock: () -> ZonedDateTime, resumes: Int): State<ZonedDateTime> =
    produceState(clock(), resumes) {
        while (isActive) {
            value = clock()
            delay(60_000L - value.toInstant().toEpochMilli() % 60_000L)
        }
    }

/** The app with its diary open. What runs in the background comes first, then what lies over the page, then the page. */
@Composable
private fun OpenTracker(
    diary: OpenDiary,
    place: AppPlace,
    asked: WidgetTap.Open?,
    answered: () -> Unit,
    clock: () -> ZonedDateTime,
) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    val d = diary.d
    val keeper = diary.keeper
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        place.sumOpen = false
        keeper.keepSecondCopy()
    }
    keeper.repairs?.let { RepairDialog(it, keeper::closeRepairs) }
    // Kept here so opening another page or tab does not drop the readings.
    val health = rememberHealthPages()
    // The minute timer stands still while the phone sleeps, so coming back reads the clock again.
    var resumes by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumes++
        // The widgets take over what was read while the app was open.
        onPauseOrDispose { Widgets.changed(c) }
    }
    val now by rememberMinute(clock, resumes)
    val today = now.toLocalDate()
    LoadGoals(d, place.date, now, health)
    LaunchedEffect(resumes, today) { Widgets.refresh(c, open = true) }
    LaunchedEffect(resumes, place.tab, place.page) { keeper.readBackup() }
    LaunchedEffect(today, place.over, place.page) { place.newDay(today) }
    val snackbars = remember { SnackbarHostState() }
    OfferUndo(diary, place, snackbars)
    LaunchedEffect(keeper.busy, keeper.changes) { keeper.saveChanges() }
    val news = health.planNews(d, now)
    AdjustPlan(d, news, today, keeper::change)
    val setup = rememberHealthSetup(d, keeper.busy) { next, after -> diary.save(next, undo = true, after = after) }
    if ((place.page == "" || place.page == HEALTH) && place.over == null)
        HealthSetupDialogs(setup, d.health, offer = place.page == "" && place.tab == Tabs.DIARY) { change ->
            diary.save(d.copy(health = change.apply(d.health)), undo = true) { setup.undone() }
        }

    val guards = remember { Guards() }
    guards.page.Question(
        if (place.editsIngredient) "The changes have not been saved." else "The new ingredient has not been saved."
    )
    val leavePage = { guards.page.leave(place::back) }
    BackHandler(place.page != "" || place.tab != Tabs.DIARY) {
        if (place.page == "") place.tab = Tabs.DIARY else leavePage()
    }
    LaunchedEffect(asked) {
        val tap = asked ?: return@LaunchedEffect
        answered()
        guards.leaveAll { place.show(tap, d, clock()) }
    }
    place.deleting?.let { f ->
        DeleteFoodDialog(d, f, { place.deleting = null }) { diary.save(d.trashFood(f.key, today), after = place::close) }
    }
    when (place.over) {
        Over.NEW_IN_KITCHEN -> NewInKitchen(place)
        Over.DESTINATION -> Destination(diary, place, today)
        Over.CALENDAR -> DayCalendar(place.date, today, place::dismiss) { place.selectDate(it) }
        // These two fill the screen, so the page below them is not drawn.
        Over.THEMES -> {
            ThemeSheet(place::dismiss)
            return
        }
        Over.ADD_FOOD -> {
            AddFood(diary, place, today, guards)
            return
        }
        null -> {}
    }

    val add: (Int?, AddStart, Food?) -> Unit = { meal, start, food -> place.add(d, clock().hour, meal, start, food) }
    val keyboardVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    Scaffold(
        bottomBar = {
            BottomBar(
                place, snackbars, keyboardVisible,
                toTop = { tab -> scope.launch { place.scrollOf(tab)?.animateScrollTo(0) } },
                add = { add(null, AddStart.FOODS, null) },
            )
        }
    ) { pad ->
        Column(
            Modifier.fillMaxSize()
                .padding(pad)
                .consumeWindowInsets(pad)
                .imePadding()
                .semantics { testTag = "tracker viewport" }
                .padding(horizontal = 16.dp)
                .enterMotion(place.tab to place.page)
        ) {
            Spacer(Modifier.height(9.dp))
            when (place.page) {
                // These have a header of their own.
                RECIPE_FORM -> RecipeForm(diary, place, guards)
                SCAN_PAGE -> KitchenScan(d, place)
                FOOD_FORM -> IngredientForm(diary, place, guards, leavePage)
                else -> {
                    val kitchen = place.page == "" && place.tab == Tabs.KITCHEN
                    if (!(kitchen && keyboardVisible))
                        TrackerHeader(place, today, keeper.busy, if (place.page == "") null else leavePage)
                    if (kitchen) KitchenTab(diary, place, keyboardVisible)
                    else
                        ScrollingPage(place, today) { scroll ->
                            when {
                                place.page != "" -> OpenedPage(diary, place, now, health, setup, guards, add)
                                place.tab == Tabs.DIARY -> DiaryTab(diary, place, now, health, setup, news, add)
                                place.tab == Tabs.REPORTS -> ReportsTab(diary, place, now, scroll)
                                else ->
                                    Settings(d, today, keeper.backup, setup.access, health.syncedAt(today), { place.open(it) })
                            }
                        }
                }
            }
        }
    }
}

/** Shows the bar with Undo for the last change, for as long as the page where it was made stays in view. */
@Composable
private fun OfferUndo(diary: OpenDiary, place: AppPlace, snackbars: SnackbarHostState) {
    val keeper = diary.keeper
    val latest by rememberUpdatedState(diary)
    LaunchedEffect(keeper.undo, place.spot, place.over) {
        val notice = keeper.undo ?: return@LaunchedEffect
        if (notice.spot != place.spot || place.over != null) {
            keeper.undo = null
            return@LaunchedEffect
        }
        val result = snackbars.showSnackbar(
            message = notice.message,
            actionLabel = "Undo",
            withDismissAction = true,
            duration = SnackbarDuration.Long,
        )
        if (keeper.undo === notice) {
            keeper.undo = null
            if (result == SnackbarResult.ActionPerformed) latest.save(notice.before, undo = true)
        }
    }
}

/** The tabs with the plus. While someone types they make room for the page. */
@Composable
private fun BottomBar(place: AppPlace, snackbars: SnackbarHostState, keyboardVisible: Boolean, toTop: (Int) -> Unit, add: () -> Unit) {
    Column {
        SnackbarHost(snackbars, Modifier.imePadding())
        if (place.page == "" && !keyboardVisible)
            BottomTabs(
                place.tab,
                {
                    // A tap on the tab in view goes to its top.
                    if (it == place.tab) toTop(it)
                    place.tab = it
                },
                {
                    if (place.tab == Tabs.KITCHEN) place.over = Over.NEW_IN_KITCHEN else add()
                },
            )
        // The tabs clear the phone's navigation bar themselves. Without them the page must.
        else
            Spacer(
                Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars.exclude(WindowInsets.ime))
            )
    }
}

/** The title, with what belongs beside it. Large text moves that to a line of its own in the Diary and in Reports. */
@Composable
private fun TrackerHeader(place: AppPlace, today: LocalDate, busy: Boolean, leave: (() -> Unit)?) {
    val tab = place.tab.takeIf { place.page == "" }
    val diary = tab == Tabs.DIARY
    val charts = tab == Tabs.REPORTS
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val compact = (diary || charts) && (maxWidth < 300.dp || LocalDensity.current.fontScale > 1.2f)
        Column {
            val title =
                if (tab == null) place.page
                else if (diary)
                    when (place.date) {
                        today -> "Today"
                        today.minusDays(1) -> "Yesterday"
                        else -> "Diary"
                    }
                else Tabs.names.getValue(tab)
            PageHeader(title, leave, enabled = !busy) {
                if (busy) CircularProgressIndicator(Modifier.size(20.dp))
                if (diary && !compact) DiaryControls(place, false)
                if (tab == Tabs.KITCHEN)
                    EdgeIcon({ place.open(TRASH) }, Edge.END, 4.dp) { Glyph(R.drawable.ic_trash, "Trash") }
                if (charts && !compact)
                    Box(Modifier.widthIn(max = 236.dp)) {
                        ReportSections(place.reports.section) { place.reports.section = it }
                    }
            }
            if (compact && charts) ReportSections(place.reports.section) { place.reports.section = it }
            else if (compact)
                Liner {
                    DiaryControls(place, true)
                    Spacer(Modifier.weight(1f))
                }
        }
    }
}

/** The day of the Diary, which opens the calendar, and the themes. */
@Composable
private fun DiaryControls(place: AppPlace, compact: Boolean) {
    TextAction(
        { place.over = Over.CALENDAR },
        // On a line of its own, below the title, it starts where the title starts.
        if (compact) Modifier.overhang(Edge.START, 6.dp) else Modifier,
        edge = null,
        padding = PaddingValues(horizontal = 6.dp),
    ) {
        Glyph(R.drawable.ic_calendardays, "Select date", 16)
        Text(" " + place.date.format(DateTimeFormatter.ofPattern("MMM d")))
    }
    // The circle, not its touch area, ends where the cards below end.
    IconButton({ place.over = Over.THEMES }, Modifier.overhang(Edge.END, 9.dp).size(40.dp)) {
        val c = MaterialTheme.colorScheme
        Ring(22, c.primary, Modifier.semantics { contentDescription = "Change theme" }) {
            Ring(14, c.background) { Ring(7, c.primary) }
        }
    }
}

@Composable
private fun Ring(size: Int, color: Color, modifier: Modifier = Modifier, inside: @Composable () -> Unit = {}) =
    Box(Modifier.size(size.dp).background(color, CircleShape).then(modifier), contentAlignment = Alignment.Center) { inside() }

/** A page that scrolls as a whole. It is still where it was when the way back leads to it. */
@Composable
private fun ScrollingPage(place: AppPlace, today: LocalDate, content: @Composable ColumnScope.(ScrollState) -> Unit) {
    val diary = place.page == "" && place.tab == Tabs.DIARY
    // A swipe can come long after the page was drawn.
    val latest by rememberUpdatedState(today)
    key(place.page, place.tab) {
        val scroll = remember { place.scroll() }
        val foot = remember { PageFoot() }
        KeepPlace(scroll)
        Column(Modifier.fillMaxSize()) {
            CompositionLocalProvider(LocalPageFoot provides foot) {
                Column(
                    Modifier.weight(1f)
                        .fillMaxWidth()
                        .then(
                            // The day pages take their own swipes. This covers the space below a short day.
                            if (diary) Modifier.horizontalSwipe(place.date) { right ->
                                val day = place.date.plusDays(if (right) -1 else 1)
                                if (right || place.date < latest) place.selectDate(minOf(day, latest), slide = true)
                            }
                            else Modifier
                        )
                        .verticalScroll(scroll)
                        .padding(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    content(scroll)
                    Spacer(Modifier.height(24.dp))
                }
            }
            foot.Show()
        }
    }
}
