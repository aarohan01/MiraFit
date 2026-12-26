package dev.mirafit

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.*

/** Full-height, flat navigation page rather than a floating rounded modal. */
@Composable
fun Sheet(
    title: String,
    close: () -> Unit,
    footer: @Composable () -> Unit = {},
    header: @Composable () -> Unit = {},
    scrollKey: Any? = null,
    innerPage: Boolean = false,
    whole: (@Composable ColumnScope.() -> Unit)? = null,
    body: @Composable ColumnScope.() -> Unit,
) {
    val scrollStates = remember { mutableMapOf<String, ScrollState>() }
    val scroll = scrollStates.getOrPut(title) { ScrollState(0) }
    LaunchedEffect(scrollKey) { scroll.scrollTo(0) }
    // Android Back first dismisses the IME, then navigates to the parent.
    androidx.activity.compose.BackHandler(onBack = close)
    Column(
        Modifier.fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 16.dp)
            .semantics { testTag = "full screen page" }
    ) {
        Spacer(Modifier.height(9.dp))
        // A page with a header and a button of its own.
        if (whole != null) {
            whole()
            return@Column
        }
        PageHeader(title, if (innerPage) close else null, "Back to foods") {
            if (!innerPage) EdgeIcon(close, Edge.END, 5.dp) { Icon(Icons.Default.Close, "Close") }
        }
        header()
        Column(
            Modifier.weight(1f)
                .enterMotion(title)
                .verticalScroll(scroll)
                .padding(top = 10.dp, bottom = 14.dp)
                .semantics { testTag = "page content" },
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = body,
        )
        footer()
    }
}

@Composable
fun MealChoice(d: Diary, cat: Int, select: (Int) -> Unit, modifier: Modifier = Modifier) {
    val visible = d.categories.indices.filter { it !in d.hidden }
    var show by remember { mutableStateOf(false) }
    Box(modifier) {
        FilledTonalButton({ show = true }, Modifier.heightIn(min = 48.dp), shape = ControlShape) {
            Text(d.categories[cat], Modifier.weight(1f, fill = false))
            Icon(Icons.Default.ArrowDropDown, "Meal category")
        }
        DropdownMenu(expanded = show, onDismissRequest = { show = false }) {
            visible.forEach { j ->
                DropdownMenuItem(
                    text = { Text(d.categories[j]) },
                    onClick = {
                        show = false
                        select(j)
                    },
                )
            }
        }
    }
}

/** What the lists of foods show while nothing is searched, in the order of [Diary.suggestions]. */
private val foodLists = listOf("Frequent", "Recent", "Recipes", "Favorites")

@Composable
private fun SuggestedFoods(foods: List<Food>, list: Any, row: @Composable (Food) -> Unit) {
    var limit by remember(list) { mutableIntStateOf(30) }
    if (foods.isEmpty()) return
    Panel {
        foods.take(limit).forEachIndexed { i, f ->
            if (i > 0) HorizontalDivider()
            key(f.key) { row(f) }
        }
    }
    if (foods.size > limit) TextAction({ limit += 30 }) { Text("Show more") }
}

/** Chooses another food for a meal in the Diary, with the same lists and search as Add food. */
@Composable
fun ReplaceFood(d: Diary, category: Int, current: Food, choose: (Food) -> Unit) {
    var find by remember { mutableStateOf("") }
    var kind by remember { mutableIntStateOf(0) }
    @Composable
    fun Row(f: Food, related: Boolean = false) =
        FoodSearchRow(f, d.suggestedPortion(f, category), { choose(f) }, { choose(f) }, related = related)
    Hint("Instead of " + parseTitle(current.name).main)
    InlineSearch(find, { find = it }, Modifier.fillMaxWidth())
    val groups = sharedFoodSearch(d.foods, find)
    if (find.isNotBlank())
        GroupedFoodResults(groups, find) { f, _ -> Row(f, SearchRow(f).related(tokens(find))) }
    else {
        Chips(foodLists, kind, flat = true) { kind = it }
        val foods = remember(d, category, kind) { d.suggestions(category, "", kind).filter { it.key != current.key } }
        SuggestedFoods(foods, kind) { Row(it) }
    }
}

/** What Add food shows first. */
enum class AddStart { FOODS, SEARCH, SCAN, QUICK }

/** Logs foods for a day and a meal. It can open with one food already selected, as from its page in Kitchen. */
@Composable
fun AddSheet(
    original: Diary,
    date: LocalDate,
    today: LocalDate,
    initial: Int,
    first: AddStart,
    start: Food?,
    close: () -> Unit,
    persist: (Food, () -> Unit) -> Unit,
    repeated: (Diary, LocalDate) -> Unit,
    guard: LeaveGuard = remember { LeaveGuard() },
    ingredientGuard: LeaveGuard = remember { LeaveGuard() },
    done: (Diary, LocalDate) -> Unit,
) {
    var category by remember { mutableIntStateOf(initial) }
    var day by remember { mutableStateOf(minOf(date, today)) }
    var calendar by remember { mutableStateOf(false) }
    if (calendar) DayCalendar(day, today, { calendar = false }) { day = it }
    var quick by remember { mutableStateOf(first == AddStart.QUICK) }
    var label by remember { mutableStateOf("") }
    var calories by remember { mutableStateOf("") }
    var protein by remember { mutableStateOf("") }
    var find by remember { mutableStateOf("") }
    var kind by remember { mutableIntStateOf(0) }
    var nested by remember { mutableIntStateOf(if (first == AddStart.SCAN) 2 else 0) }
    // What a barcode brought along for the new ingredient.
    var scanned by remember { mutableStateOf<Scanned?>(null) }
    fun openNew(page: Int) {
        scanned = null
        nested = page
    }
    val opened = remember { start?.let { mapOf(it.key to original.suggestedPortion(it, initial)) }.orEmpty() }
    val selected = remember { mutableStateMapOf<String, Portion>().apply { putAll(opened) } }
    val extras = remember {
        mutableStateMapOf<String, Food>().apply {
            if (start != null && original.foods.none { it.key == start.key }) put(start.key, start)
        }
    }
    var choosing by remember { mutableStateOf(false) }
    if (choosing) ScanChoice({ choosing = false }, { choosing = false; openNew(3) }) { choosing = false; openNew(2) }
    var editing by remember { mutableStateOf<Pair<Food, Portion>?>(null) }
    // Only the first time, not after every page that lies over the search.
    var searchFirst by remember { mutableStateOf(first == AddStart.SEARCH) }
    LaunchedEffect(nested, editing) { if (nested != 0 || editing != null) searchFirst = false }
    val notice = remember { RemovalNotice() }
    notice.Watch()
    fun remove(f: Food) {
        val p = selected.remove(f.key) ?: return
        notice.show("Food removed") { if (f.key !in selected) selected[f.key] = p }
    }
    val parts = selected.values.toList()
    val d = original.include(extras.values, parts)
    val total = runCatching { parts.map { d.calc(it) }.total() }.getOrNull()
    val current = d.log.filter { it.date == day.toString() }.map { it.n }.total()
    val goals = rememberHealthPages().goals(original, day, ZonedDateTime.now())
    val priorMeals = d.log.filter { it.date == day.minusDays(1).toString() }
    val prev = priorMeals.filter { it.category == category }
    var repeatAll by remember { mutableStateOf(false) }
    if (repeatAll) RepeatMealsDialog(original, day, null, { repeatAll = false }) { repeated(it, day) }
    val energy = calories.toDoubleOrNull()
    val pro = protein.toDoubleOrNull()
    val valid =
        energy?.positive() == true && (protein.isBlank() || pro != null && pro in 0.0..100000.0)
    fun select(f: Food, p: Portion) {
        if (original.foods.none { it.key == f.key }) extras[f.key] = f
        selected[f.key] = p
    }
    val keyboardVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    guard.Watch(
        selected.toMap() != opened || listOf(label, calories, protein).any { it.isNotBlank() }
    )
    guard.Question(
        if (listOf(label, calories, protein).any { it.isNotBlank() })
            "What you typed in Quick add has not been logged."
        else "The selected foods have not been logged."
    )
    ingredientGuard.Question("The new ingredient has not been saved.")
    Sheet(
        if (editing != null) "Set quantity" else if (quick) "Quick add" else "Add food",
        if (editing != null) {
            { editing = null }
        } else if (nested != 0) {
            { ingredientGuard.leave { nested = 0 } }
        } else {
            { guard.leave(close) }
        },
        scrollKey = find,
        innerPage = editing != null,
        whole =
            if (nested == 0 || editing != null) null
            else if (nested == 3) ({
                BarcodePage(
                    d, { nested = 0 },
                    fill = {
                        scanned = it
                        nested = if (it.label) 2 else 1
                    },
                    action = "Select food",
                    backLabel = "Back to foods",
                ) { f, p ->
                    select(f, p)
                    find = ""
                    nested = 0
                }
            })
            else ({
                FoodEditor(
                    scanned?.food, { ingredientGuard.leave { nested = 0 } }, nested == 2, original.foods, ingredientGuard,
                    backLabel = "Back to foods", scanned = scanned,
                ) { f ->
                    persist(f) {
                        select(f, f.standard())
                        nested = 0
                    }
                }
            }),
        footer = {
            if (editing == null) notice.Host()
            if (editing == null && (!keyboardVisible || quick || parts.isNotEmpty()))
                Column(
                    Modifier.padding(top = 6.dp, bottom = 9.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (editing == null)
                        if (quick)
                            Action("Add to diary", valid) {
                                done(d.quick(day, category, label, energy!!, pro), day)
                            }
                        else {
                            if (parts.isNotEmpty() && total != null)
                                Liner {
                                    Column(Modifier.weight(1f)) {
                                        Hint(
                                            (if (parts.size == 1) "1 food" else "${parts.size} foods") +
                                                " · " + kcalText(total.kcal)
                                        )
                                    }
                                    Text(
                                        grams(total.knownProtein) + " protein",
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            if (parts.isNotEmpty() && find.isNotBlank()) {
                                TextAction({ find = "" }) { Text("Review selected foods") }
                            }
                            Action(
                                when {
                                    total == null -> "Check portions"
                                    parts.isEmpty() -> "Select foods to log"
                                    parts.size == 1 -> "Log portion"
                                    else ->
                                        "Log ${parts.size} items · " + kcalText(total.kcal)
                                },
                                parts.isNotEmpty() && total != null,
                            ) {
                                done(d.addMeal(day, category, parts), day)
                            }
                            // Keep the selected calories visible beside the action even for one
                            // item.
                        }
                }
        },
        header = {
            if (editing == null) {
                Spacer(Modifier.height(8.dp))
                if (!keyboardVisible || quick) {
                    @Composable
                    fun Day(last: Boolean) =
                        TextAction(
                            { calendar = true },
                            edge = if (last) Edge.END else null,
                            padding = PaddingValues(horizontal = if (last) 12.dp else 8.dp),
                        ) {
                            Text(day.format(DateTimeFormatter.ofPattern("MMM d")))
                        }
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val compact =
                            maxWidth < 310.dp ||
                                LocalDensity.current.fontScale > 1.2f ||
                                d.categories[category].length > 18
                        if (compact) {
                            Column {
                                Liner {
                                    MealChoice(d, category, { category = it }, Modifier.weight(1f))
                                    Day(last = true)
                                }
                                if (parts.isEmpty())
                                    TextAction({ quick = !quick }) {
                                        Text(if (quick) "Foods" else "Quick add")
                                    }
                            }
                        } else {
                            Liner {
                                MealChoice(d, category, { category = it }, Modifier.weight(1f))
                                Day(last = parts.isNotEmpty())
                                if (parts.isEmpty())
                                    TextAction({ quick = !quick }, edge = Edge.END) {
                                        Text(if (quick) "Foods" else "Quick add")
                                    }
                            }
                        }
                    }
                }
                if (!quick) {
                    if (!keyboardVisible) Spacer(Modifier.height(10.dp))
                    InlineSearch(
                        find,
                        { find = it },
                        Modifier.fillMaxWidth(),
                        "Search foods and recipes",
                        focus = searchFirst,
                        scan = { if (scanAsSheet) choosing = true else openNew(2) },
                        barcode = if (scanAsSheet) null else ({ openNew(3) }),
                    )
                }
            }
        },
    ) {
        editing?.let { (f, p) ->
            Panel {
                PortionEditor(f, p, if (f.key in selected) "Apply amount" else "Select food") { q ->
                    select(f, q)
                    editing = null
                }
                if (f.key in selected)
                    TextAction({
                        remove(f)
                        editing = null
                    }) {
                        Text("Remove food", color = MaterialTheme.colorScheme.error)
                    }
                TextAction({ editing = null }) { Text("Cancel") }
            }
            return@Sheet
        }
        if (quick) {
            if (priorMeals.isNotEmpty()) {
                TextAction({ repeatAll = true }) { Text("Repeat all of yesterday’s meals") }
            }
            val field = remember { FocusRequester() }
            Input("Description", label, m = Modifier.fillMaxWidth().focusRequester(field)) { label = it }
            StartTyping(field)
            Input("Calories", calories, true) { calories = it }
            Input("Protein in grams (optional)", protein, true, enter = Enter.CLOSE) { protein = it }
            Hint("The day’s totals count what you enter here and mark the other nutrients as unknown.")
        } else {
            val groups = sharedFoodSearch(d.foods, find)
            val local = remember(d, category, kind) { d.suggestions(category, "", kind) }
            if (prev.isNotEmpty() && parts.isEmpty() && find.isBlank())
                TextAction({ repeated(d.repeat(day, category), day) }) {
                    Text("Repeat yesterday’s meal · " + itemCount(prev.size))
                }
            if (find.isBlank())
                Chips(foodLists, kind, flat = true) { kind = it }
            if (find.isNotBlank() && groups.empty && !groups.loading) {
                Liner {
                    TextAction({ openNew(1) }) { Text("New ingredient") }
                    TextAction({ openNew(2) }) { Text("Scan label") }
                }
            }
            if (parts.isNotEmpty() && find.isBlank()) {
                Panel {
                    Heading("Selected foods")
                    parts.forEachIndexed { i, p ->
                        if (i > 0) HorizontalDivider()
                        val f = d.food(p.food)
                        key(f.key) {
                            SwipeRow({ remove(f) }, "Remove") {
                                FoodSearchRow(f, p, { editing = f to p }, { selected.remove(f.key) }, true)
                            }
                        }
                    }
                }
            }
            if (find.isNotBlank()) {
                GroupedFoodResults(groups, find) { f, _ ->
                    val p = selected[f.key] ?: d.suggestedPortion(f, category)
                    FoodSearchRow(
                        f,
                        p,
                        { editing = f to p },
                        { if (f.key in selected) selected.remove(f.key) else select(f, p) },
                        f.key in selected,
                        SearchRow(f).related(tokens(find)),
                    )
                }
            } else {
                SuggestedFoods(local.filter { it.key !in selected }, category to kind) { f ->
                    val p = d.suggestedPortion(f, category)
                    FoodSearchRow(f, p, { editing = f to p }, { select(f, p) })
                }
            }
            if (parts.isNotEmpty() && total != null) {
                Panel {
                    Nutrients(parts.map { d.calc(it) }.text(), "Selected nutrition", boxed = false)
                    val left = goals.kcal - current.kcal - total.kcal
                    Hint(kcalText(abs(left)) + if (left < 0) " over" else " left")
                }
            }
        }
    }
}
