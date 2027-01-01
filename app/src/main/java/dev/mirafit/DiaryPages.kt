package dev.mirafit

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.TargetedFlingBehavior
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull

// The calendar button offers dates from 1900, so every one of them has a page.
private val firstDay = LocalDate.of(1900, 1, 1)
private val weekday = DateTimeFormatter.ofPattern("EEE")
private val month = DateTimeFormatter.ofPattern("MMM")

internal fun dayPage(day: LocalDate): Int =
    (day.toEpochDay() - firstDay.toEpochDay()).toInt().coerceAtLeast(0)

/**
 * The Diary's days as pages, ending today. A later date chosen elsewhere sits right after today, so
 * one swipe back from it returns to today.
 */
@OptIn(ExperimentalFoundationApi::class)
@Stable
internal class DiaryDays(initial: LocalDate, today: LocalDate) {
    /** An animation to a chosen day. [standIn] is the page that shows [from] while it slides out. */
    private class Move(val from: LocalDate, val standIn: Int?)

    var today by mutableStateOf(today)
    private var later by mutableStateOf(initial.takeIf { it > today })
    private var move by mutableStateOf<Move?>(null)
    private var swiped: LocalDate? = initial

    val lastPage: Int
        get() = dayPage(today)
    val pager = PagerState(page(initial)) { lastPage + if (later != null) 2 else 1 }

    fun page(day: LocalDate): Int = minOf(dayPage(day), dayPage(today) + 1)

    fun day(page: Int): LocalDate {
        move?.let { if (page == it.standIn) return it.from }
        return later?.takeIf { page > lastPage } ?: firstDay.plusDays(page.toLong())
    }

    /** The day under a finger that drags along the week strip. */
    var picked by mutableStateOf<LocalDate?>(null)
    val picking by derivedStateOf { picked != null }

    /** Reports the day on screen. Days passed on the way to a chosen day are left out. */
    suspend fun follow(select: (LocalDate) -> Unit) {
        snapshotFlow { if (move == null) day(pager.currentPage) else null }
            .filterNotNull()
            .collect {
                // A day that open() just reached is already selected, or a newer one is.
                if (it == swiped) return@collect
                swiped = it
                select(it)
            }
    }

    /** Opens a [day] that was chosen outside the pager. A distant day still slides in as one page. */
    suspend fun open(day: LocalDate, slide: Boolean) {
        if (day == swiped) return
        swiped = null
        if (day > today) later = day
        val to = page(day)
        val fromPage = pager.currentPage
        val neighbor = if (fromPage < to) to - 1 else to + 1
        val standIn = neighbor.takeIf { slide && fromPage != to && it != fromPage }
        val current = Move(day(fromPage), standIn)
        move = current
        try {
            if (slide) {
                if (standIn != null) pager.scrollToPage(standIn)
                pager.animateScrollToPage(to, animationSpec = tween(SLIDE, easing = FastOutSlowInEasing))
            } else pager.scrollToPage(to)
            if (move === current) swiped = day
        } finally {
            // A newer choice may already have taken over.
            if (move === current) move = null
        }
    }

    fun settled() {
        if (move == null && pager.settledPage <= lastPage && pager.currentPage <= lastPage) later = null
    }
}

/** The pages of days or periods in view, for the space around them that turns them too. */
@OptIn(ExperimentalFoundationApi::class)
@Stable
internal class SidePages {
    var pager by mutableStateOf<PagerState?>(null)
        private set

    /** Tells that [pager] is in view for now. */
    @Composable
    fun Hold(pager: PagerState?) {
        DisposableEffect(pager) {
            this@SidePages.pager = pager
            onDispose { if (this@SidePages.pager === pager) this@SidePages.pager = null }
        }
    }
}

internal val LocalSidePages = staticCompositionLocalOf<SidePages?> { null }

/** How a day or a period comes to rest after a swipe. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun pageFling(pager: PagerState): TargetedFlingBehavior =
    if (moves()) PagerDefaults.flingBehavior(pager, snapPositionalThreshold = .3f)
    else PagerDefaults.flingBehavior(pager, snapAnimationSpec = snap(), snapPositionalThreshold = .3f)

/** Turns the pages of [pager] with a finger here, just as on the pages themselves. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Modifier.turns(pager: PagerState?): Modifier =
    if (pager == null) this
    else scrollable(pager, Orientation.Horizontal, reverseDirection = true, flingBehavior = pageFling(pager))

/** The week strip and the day pages. They scroll sideways separately and share the selected day. While [still], the page can't be swiped. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DiaryPages(
    d: Diary,
    date: LocalDate,
    today: LocalDate,
    slide: Boolean,
    select: (day: LocalDate, slide: Boolean) -> Unit,
    goal: @Composable (day: LocalDate) -> DayGoals,
    still: Boolean = false,
    page: @Composable (day: LocalDate, settled: Boolean) -> Unit,
) {
    val days = remember { DiaryDays(date, today) }
    val animated = moves()
    val choose by rememberUpdatedState(select)
    SideEffect { days.today = today }
    LaunchedEffect(date) { days.open(date, slide && animated) }
    val haptics = LocalHaptics.current
    LaunchedEffect(days) {
        days.follow {
            haptics.play(Feel.TURN)
            choose(it, true)
        }
    }
    LaunchedEffect(days.pager.settledPage) { days.settled() }
    LocalSidePages.current?.Hold(days.pager.takeIf { !still })
    if (d.hideDiaryWeek != true) Week(d, date, today, days, animated, goal, select)
    HorizontalPager(
        days.pager,
        Modifier.fillMaxWidth()
            .semantics { testTag = "Diary day navigation" }
            // A swipe across a row must not count as a tap on it, so it is taken here and does nothing.
            .draggable(rememberDraggableState {}, Orientation.Horizontal, enabled = still),
        pageSpacing = 16.dp,
        verticalAlignment = Alignment.Top,
        flingBehavior = pageFling(days.pager),
        userScrollEnabled = !still,
    ) { index ->
        val day = days.day(index)
        key(day) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                page(day, days.pager.settledPage == index && !days.picking)
            }
        }
    }
}

// Longer than the start of a swipe and shorter than a usual long press.
private const val HOLD_MILLIS = 250L

/**
 * Where a touch starts picking days, or null when it scrolls the strip. A drag from the selected day
 * picks at once. From another day a short hold comes first, so a plain swipe still scrolls.
 */
private suspend fun AwaitPointerEventScope.pickStart(down: PointerInputChange, onSelected: Boolean): Float? {
    var x: Float? = down.position.x
    withTimeoutOrNull(HOLD_MILLIS) {
        while (true) {
            val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }
            val moved = change?.let { it.position - down.position }
            if (change == null || moved == null || !change.pressed || abs(moved.y) >= viewConfiguration.touchSlop) {
                x = null
                break
            }
            if (abs(moved.x) >= viewConfiguration.touchSlop * .8f) {
                x = change.position.x.takeIf { onSelected }
                if (onSelected) change.consume()
                break
            }
        }
    }
    return x
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Week(
    d: Diary,
    date: LocalDate,
    today: LocalDate,
    days: DiaryDays,
    animated: Boolean,
    goal: @Composable (day: LocalDate) -> DayGoals,
    select: (day: LocalDate, slide: Boolean) -> Unit,
) {
    val last = dayPage(today)
    // Opens on the last seven days, or on the week that ends with an older selected day.
    val state = remember {
        LazyListState((if (date >= today.minusDays(6)) last - 6 else dayPage(date) - 6).coerceAtLeast(0))
    }
    val haptics = LocalHaptics.current
    val choose by rememberUpdatedState(select)
    val open by rememberUpdatedState(date)
    var finger by remember { mutableFloatStateOf(0f) }
    var edge by remember { mutableIntStateOf(0) }
    fun dayAt(x: Float): LocalDate? {
        val within = x.coerceIn(0f, (state.layoutInfo.viewportSize.width - 1f).coerceAtLeast(0f))
        return state.layoutInfo.visibleItemsInfo.firstOrNull { within < it.offset + it.size }
            ?.let { firstDay.plusDays(it.index.toLong()) }
    }
    fun pick(x: Float) {
        val day = dayAt(x) ?: return
        if (day == days.picked) return
        days.picked = day
        haptics.play(Feel.STEP)
    }
    FeelScroll(state)
    // The page follows the finger. Days passed faster than a page can open are skipped.
    LaunchedEffect(days) {
        snapshotFlow { days.picked }.collectLatest {
            if (it != null) {
                delay(30)
                choose(it, false)
            }
        }
    }
    // A finger resting at either end keeps the strip moving, slowly at first.
    LaunchedEffect(edge) {
        if (edge == 0) return@LaunchedEffect
        state.scroll(MutatePriority.UserInput) {
            var before = withFrameNanos { it }
            var held = 0f
            do {
                val now = withFrameNanos { it }
                val seconds = ((now - before) / 1e9f).coerceAtMost(.05f)
                before = now
                held += seconds
                val width = state.layoutInfo.visibleItemsInfo.firstOrNull()?.size ?: return@scroll
                val daysPerSecond = minOf(4 + 2 * held, 9f)
                val moved = scrollBy(edge * daysPerSecond * seconds * width)
                pick(finger)
            } while (moved != 0f || seconds == 0f)
        }
    }
    LaunchedEffect(date, today, days.picking) {
        if (days.picking) return@LaunchedEffect
        val items = state.layoutInfo.visibleItemsInfo
        val first = items.firstOrNull() ?: return@LaunchedEffect
        val selected = minOf(dayPage(date), last)
        // The last visible day may lose a few pixels to rounding.
        val shown = items.filter { it.offset >= 0 && it.offset + it.size <= state.layoutInfo.viewportEndOffset + 7 }
        if (shown.any { it.index == selected }) {
            // A drag past the end can stop between two days.
            if (first.offset != 0 && !state.isScrollInProgress) {
                val rest = if (-first.offset < first.size / 2) first.offset else first.offset + first.size
                if (animated) state.animateScrollBy(rest.toFloat(), tween(NORMAL, easing = FastOutSlowInEasing))
                else state.scrollBy(rest.toFloat())
            }
            return@LaunchedEffect
        }
        val start = if (selected <= first.index) selected else selected - 6
        if (animated && abs(start - first.index) <= 31)
            state.animateScrollBy(
                first.offset + (start - first.index) * first.size.toFloat(),
                tween(SLIDE, easing = FastOutSlowInEasing),
            )
        else state.scrollToItem((selected - 6).coerceAtLeast(0))
    }
    // At midnight the new day joins the row when the row is still on the current week.
    LaunchedEffect(today) { if (date >= today.minusDays(6)) state.scrollToItem((last - 6).coerceAtLeast(0)) }
    val eaten = remember(d.log) { d.log.groupingBy { it.date }.fold(0.0) { sum, entry -> sum + entry.n.kcal } }
    val c = MaterialTheme.colorScheme
    LazyRow(
        Modifier.fillMaxWidth()
            .semantics { testTag = "Diary week strip" }
            .pointerInput(days, state) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    // A touch on a moving strip stops it.
                    if (state.isScrollInProgress) return@awaitEachGesture
                    val onSelected = dayAt(down.position.x) == open
                    val start = pickStart(down, onSelected) ?: return@awaitEachGesture
                    try {
                        finger = start
                        pick(finger)
                        while (true) {
                            val change = awaitPointerEvent(PointerEventPass.Initial).changes
                                .onEach { it.consume() }
                                .firstOrNull { it.id == down.id }
                            if (change == null || !change.pressed) break
                            finger = change.position.x
                            pick(finger)
                            val reach = (state.layoutInfo.visibleItemsInfo.firstOrNull()?.size ?: 0) / 2f
                            edge = when {
                                abs(finger - down.position.x) < viewConfiguration.touchSlop -> 0
                                finger < reach -> -1
                                finger > size.width - reach -> 1
                                else -> 0
                            }
                        }
                    } finally {
                        edge = 0
                        days.picked?.let { choose(it, false) }
                        days.picked = null
                    }
                }
            },
        state,
        flingBehavior = rememberSnapFlingBehavior(state, SnapPosition.Start),
    ) {
        items(last + 1) { index ->
            val day = firstDay.plusDays(index.toLong())
            val selected = (days.picked ?: date) == day
            val dayColor = if (selected) c.onPrimaryContainer else c.onBackground
            Column(
                Modifier.fillParentMaxWidth(1f / 7)
                    .clip(ControlShape)
                    .background(if (selected) c.primaryContainer else Color.Transparent)
                    .selectable(selected, role = Role.Tab) { select(day, true) }
                    .semantics { contentDescription = day.toString() }
                    .padding(vertical = 7.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // The first of a month carries its name, so older weeks can be told apart.
                val newMonth = day.dayOfMonth == 1
                Text(
                    day.format(if (newMonth) month else weekday),
                    fontSize = TextSize.TINY,
                    lineHeight = TextSize.TINY_LINE,
                    fontWeight = if (newMonth) FontWeight.Bold else null,
                    color = if (selected) dayColor else if (newMonth) c.primary else c.onSurfaceVariant,
                )
                Text(day.dayOfMonth.toString(), fontWeight = FontWeight.Bold, color = dayColor)
                val v = eaten[day.toString()] ?: 0.0
                val goals = goal(day)
                val progress = fadingColor(intakeColor(goals.level(v, null, day < today), bar = true))
                Box(
                    Modifier.padding(top = 4.dp)
                        .width(22.dp)
                        .height(3.dp)
                        .clip(BarShape)
                        .background(c.track)
                ) {
                    if (v > 0)
                        Box(
                            Modifier.fillMaxHeight()
                                .fillMaxWidth((v / goals.kcal).coerceIn(.04, 1.0).toFloat())
                                .background(progress)
                        )
                }
            }
        }
    }
}
