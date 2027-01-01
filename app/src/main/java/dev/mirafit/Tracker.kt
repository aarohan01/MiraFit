package dev.mirafit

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
    val haptics = LocalHaptics.current
    val keeper = remember { DiaryKeeper(c, scope, place, elsewhere) { haptics.play(Feel.DONE) } }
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
    val d = diary.d
    val keeper = diary.keeper
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        place.sumOpen = false
        // The screen stands still from here on, so what was typed last can't wait for it.
        keeper.saveChanges()
        keeper.keepSecondCopy()
    }
    keeper.repairs?.let { RepairDialog(it, keeper::closeRepairs) }
    // Kept here so opening another page or tab does not drop the readings.
    val health = rememberHealthPages()
    LaunchedEffect(health, d.sources) { health.use(d.sources) }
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
    LaunchedEffect(today, place.over, place.page, place.picks.isEmpty()) { place.newDay(today) }
    LaunchedEffect(d.foods) {
        val kitchen = place.kitchen
        if (kitchen.picks.isNotEmpty())
            kitchen.picks = d.foods.mapNotNull { f -> f.key.takeIf { it in kitchen.picks && !f.deleted && !f.catalogOnly } }.toSet()
    }
    // A selected food can be taken out from elsewhere, such as with Undo on a widget.
    LaunchedEffect(d.log) {
        if (place.picks.isNotEmpty()) place.picks = d.log.mapNotNull { e -> e.key.takeIf { it in place.picks } }.toSet()
    }
    val snackbars = remember { SnackbarHostState() }
    OfferUndo(diary, place, snackbars)
    LaunchedEffect(keeper.busy, keeper.changes) { keeper.saveChanges() }
    val sign = remember { SaveSign() }
    ShowSaves(sign, d, settled = !keeper.busy && keeper.changes.isEmpty())
    val news = health.planNews(d, now)
    AdjustPlan(d, news, today, keeper::change)
    val setup = rememberHealthSetup(d, keeper.busy) { next, after -> diary.save(next, undo = true, after = after) }
    if ((place.page == "" || place.page == HEALTH) && place.over == null)
        HealthSetupDialogs(setup, d.health, offer = place.page == "" && place.tab == Tabs.DIARY) { change ->
            diary.save(d.copy(health = change.apply(d.health)), undo = true) { setup.undone() }
        }

    // A bar with Undo belongs to the last change, so this one waits until it is gone.
    KeepOwnCount(d, now, health, free = { keeper.undo == null }, keeper::change)
    if (place.page == "" && place.tab == Tabs.DIARY && place.over == null && setup.asksForDetails(d, today))
        DetailsQuestion(d, today, setup::detailsAnswered) { typed ->
            setup.detailsAnswered()
            keeper.change { it.copy(body = (it.body ?: Body()).copy(cm = typed.cm, born = typed.born, sex = typed.sex)) }
        }

    val guards = remember { Guards() }
    guards.page.Question(
        when {
            place.page == HEALTH -> "The readings have not been saved."
            else -> "The changes have not been saved."
        }
    )
    LaunchedEffect(asked) {
        val tap = asked ?: return@LaunchedEffect
        answered()
        guards.leaveAll { place.show(tap, d, clock()) }
    }
    place.deleting.takeIf { it.isNotEmpty() }?.let { going ->
        DeleteFoodDialog(d, going, { place.deleting = emptyList() }) {
            diary.save(
                going.fold(d) { now, f -> now.trashFood(f.key, today) },
                undoMessage = if (going.size == 1) null else foods(going.size, "deleted"),
            ) {
                place.unpick()
                place.close()
            }
        }
    }
    Passing(place.over.takeIf { it == Over.NEW_IN_KITCHEN }) { NewInKitchen(place) }
    Passing(place.transfer.takeIf { place.over == Over.DESTINATION }) { Destination(diary, place, it, today) }
    if (place.over == Over.CALENDAR)
        DayCalendar(place.date, today, place::dismiss) { place.selectDate(it, slide = true) }

    val guard = if (place.over == Over.ADD_FOOD) guards.addFood else guards.page
    BackSwipes(
        place::screen,
        // The question about unsaved text comes first, so nothing shows through before it.
        { place.below.takeIf { !guard.filled } },
        // The first way back from selected foods is to let go of them.
        on = place.below != null && place.kitchen.picks.isEmpty(),
        back = {
            when {
                place.over?.whole == true -> guard.leave(place::dismiss)
                place.page != "" -> guard.leave(keeper::leave)
                else -> place.tab = Tabs.DIARY
            }
        },
    ) { screen ->
        when (screen.over) {
            Over.THEMES -> ThemeSheet(place::dismiss)
            Over.ADD_FOOD -> AddFood(diary, place, today, guards)
            else ->
                CompositionLocalProvider(LocalSaveSign provides sign) {
                    OpenScreen(diary, place, screen, now, health, setup, news, guards, snackbars) { meal, start, food ->
                        place.add(d, clock().hour, meal, start, food)
                    }
                }
        }
    }
}

/** A tab with the bar below it, or a page over a tab. */
@Composable
private fun OpenScreen(
    diary: OpenDiary,
    place: AppPlace,
    screen: Screen,
    now: ZonedDateTime,
    health: HealthPages,
    setup: HealthSetup,
    news: PlanNews?,
    guards: Guards,
    snackbars: SnackbarHostState,
    add: (Int?, AddStart, Food?) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val d = diary.d
    val keeper = diary.keeper
    val today = now.toLocalDate()
    val leavePage = { guards.page.leave(diary.keeper::leave) }
    val keyboard by keyboardShown()
    val moves = moves()
    Scaffold(
        Modifier.endsTyping(LocalSaveSign.current),
        bottomBar = {
            val c = LocalContext.current
            val picked = if (screen.page == "" && screen.tab == Tabs.DIARY) d.log.filter { it.key in place.picks } else emptyList()
            val stored = if (screen.page == "" && screen.tab == Tabs.KITCHEN) d.foods.filter { it.key in place.kitchen.picks } else emptyList()
            if (picked.isNotEmpty())
                DiaryBar(
                    picked,
                    { place.picks = emptySet() },
                    { copy -> place.move(picked, copy) },
                    {
                        val keys = place.picks
                        place.picks = emptySet()
                        keeper.tell(foods(picked.size, "deleted")) { it.trashEntries(keys, today) }
                    },
                ) {
                    place.makeRecipe(c, d, picked)
                }
            else if (stored.isNotEmpty())
                KitchenBar(
                    d, stored, place::unpick,
                    like = { on ->
                        val keys = stored.map { it.key }.toSet()
                        place.unpick()
                        keeper.tell(foods(keys.size, if (on) "added to favorites" else "taken out of favorites")) {
                            it.copy(favorites = if (on) it.favorites + keys else it.favorites - keys)
                        }
                    },
                ) {
                    place.deleting = stored
                }
            else BottomBar(
                place,
                screen,
                toTop = { tab -> scope.launch { place.scrollOf(tab)?.toTop(moves) } },
                add = { add(null, AddStart.FOODS, null) },
            )
        }
    ) { pad ->
        // The keyboard lies over the tabs, and the page ends above whichever is higher.
        val room = Modifier.padding(pad).consumeWindowInsets(pad).imePadding()
        Box(Modifier.fillMaxSize()) {
            Column(
                room.fillMaxSize()
                    .semantics { testTag = "tracker viewport" }
                    .padding(horizontal = 16.dp)
                    .enterMotion(screen.tab to screen.page, place.came)
            ) {
                Spacer(Modifier.height(9.dp))
                when (screen.page) {
                    // These have a header of their own.
                    RECIPE_FORM -> RecipeForm(diary, place, guards)
                    SCAN_PAGE -> KitchenScan(d, place)
                    FOOD_FORM -> IngredientForm(diary, place, guards, leavePage)
                    else -> {
                        val kitchen = screen.page == "" && screen.tab == Tabs.KITCHEN
                        val settings = screen.page == "" && screen.tab == Tabs.SETTINGS
                        // While someone types a search in Kitchen or Settings, the title makes room for the results.
                        Fold(!((kitchen || settings) && keyboard)) {
                            TrackerHeader(place, screen, today, keeper.busy, if (screen.page == "") null else leavePage)
                        }
                        if (kitchen) KitchenTab(diary, place, keyboard)
                        else
                            ScrollingPage(place, screen) { scroll ->
                                when {
                                    screen.page != "" ->
                                        // The page below, seen in a swipe back, is not the one that was opened.
                                        CompositionLocalProvider(LocalSought provides place.sought.takeIf { !LocalBehind.current }) {
                                            OpenedPage(diary, place, screen, now, health, setup, guards, add)
                                        }
                                    screen.tab == Tabs.DIARY -> DiaryTab(diary, place, now, health, setup, news, add)
                                    screen.tab == Tabs.REPORTS -> ReportsTab(diary, place, now, scroll)
                                    else ->
                                        Settings(d, today, keeper.backup, setup.access, health.syncedAt(today), place,
                                            health.activeDay(d, today)?.apps?.keys.orEmpty())
                                }
                            }
                    }
                }
            }
            // It lies over the page, which keeps its size.
            if (!LocalBehind.current) SnackbarHost(snackbars, Modifier.align(Alignment.BottomCenter).then(room))
        }
    }
}

/** Whether the keyboard is open. The screen is only drawn anew when that changes, not while the keyboard moves. */
@Composable
internal fun keyboardShown(): State<Boolean> {
    val keyboard = WindowInsets.ime
    val density = LocalDensity.current
    return remember(keyboard, density) { derivedStateOf { keyboard.getBottom(density) > 0 } }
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
        val offer = notice.offer
        val result = snackbars.showSnackbar(
            message = notice.message,
            actionLabel = notice.aside?.button ?: offer?.label ?: "Undo",
            withDismissAction = true,
            // An offer can't be found anywhere else, so it waits for an answer.
            duration = if (offer == null) SnackbarDuration.Long else SnackbarDuration.Indefinite,
        )
        if (keeper.undo === notice) {
            keeper.undo = null
            if (result != SnackbarResult.ActionPerformed) return@LaunchedEffect
            if (notice.aside != null) notice.aside.act()
            else if (offer == null) latest.save(notice.before, undo = true)
            else
                offer.change(latest.d)?.let { latest.save(it, undoMessage = offer.says, felt = true) }
                    ?: keeper.say("These foods are no longer in the diary")
        }
    }
}

/** The tabs with the plus. */
@Composable
private fun BottomBar(place: AppPlace, screen: Screen, toTop: (Int) -> Unit, add: () -> Unit) {
    if (screen.page == "")
        BottomTabs(
            screen.tab,
            {
                // A tap on the tab in view goes to its top.
                if (it == screen.tab) toTop(it)
                place.tab = it
            },
            {
                if (screen.tab == Tabs.KITCHEN) place.over = Over.NEW_IN_KITCHEN else add()
            },
        )
    // The tabs clear the phone's navigation bar themselves. Without them the page must.
    else Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
}

/** The title, with what belongs beside it. Large text moves that to a line of its own in the Diary and in Reports. */
@Composable
private fun TrackerHeader(place: AppPlace, screen: Screen, today: LocalDate, busy: Boolean, leave: (() -> Unit)?) {
    val tab = screen.tab.takeIf { screen.page == "" }
    val diary = tab == Tabs.DIARY
    val charts = tab == Tabs.REPORTS
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val compact = (diary || charts) && (maxWidth < 300.dp || LocalDensity.current.fontScale > 1.2f)
        Column {
            val title =
                if (tab == null) screen.page
                else if (diary)
                    when (place.date) {
                        today -> "Today"
                        today.minusDays(1) -> "Yesterday"
                        else -> "Diary"
                    }
                else Tabs.names.getValue(tab)
            PageHeader(title, leave, enabled = !busy) {
                Busy(busy)
                // Someone who goes back right after typing sees it there.
                if (tab == null || tab == Tabs.SETTINGS) SavedWord(LocalSaveSign.current)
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
private fun ScrollingPage(place: AppPlace, screen: Screen, content: @Composable ColumnScope.(ScrollState) -> Unit) {
    key(screen.page, screen.tab) {
        val scroll = remember { place.scroll(screen) }
        val foot = remember { PageFoot() }
        val side = remember { SidePages() }
        KeepPlace(scroll)
        Column(Modifier.fillMaxSize()) {
            CompositionLocalProvider(LocalPageFoot provides foot, LocalSidePages provides side) {
                Column(
                    Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).padding(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    content(scroll)
                    // What is left of the screen below a short day or report turns the page too.
                    if (side.pager != null) Spacer(Modifier.fillMaxWidth().weight(1f).turns(side.pager))
                    Spacer(Modifier.height(if (side.pager != null) 14.dp else 24.dp))
                }
            }
            foot.Show()
        }
    }
}
