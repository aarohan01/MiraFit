package dev.mirafit

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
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

/** How far the pages of a [Sheet] are scrolled. Kept apart from it, because a swipe back shows two pages at once. */
@Stable
class SheetScroll {
    private val states = mutableMapOf<String, ScrollState>()

    /** What the page was last at the top for. */
    internal var key: Any? = null

    internal fun of(title: String) = states.getOrPut(title) { ScrollState(0) }
}

/** Full-height, flat navigation page rather than a floating rounded modal. The way back belongs to what opens it. */
@Composable
fun Sheet(
    title: String,
    close: () -> Unit,
    footer: @Composable () -> Unit = {},
    header: @Composable () -> Unit = {},
    scrollKey: Any? = null,
    scrolls: SheetScroll = remember { SheetScroll() },
    innerPage: Boolean = false,
    /** What lies over the page that this sheet began with, or null. It comes and goes like a page of a tab. */
    inner: Any? = null,
    whole: (@Composable ColumnScope.() -> Unit)? = null,
    body: @Composable ColumnScope.() -> Unit,
) {
    val scroll = scrolls.of(title)
    LaunchedEffect(scrollKey) {
        if (scrolls.key != scrollKey) scroll.scrollTo(0)
        scrolls.key = scrollKey
    }
    val way = rememberWay(inner, if (inner == null) 0 else 1, From.WHOLE)
    Column(
        Modifier.fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 16.dp)
            .enterMotion(inner to title, way)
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
        val foot = remember { PageFoot() }
        CompositionLocalProvider(LocalPageFoot provides foot) {
            Column(
                Modifier.weight(1f)
                    .verticalScroll(scroll)
                    .padding(top = 10.dp, bottom = 14.dp)
                    .semantics { testTag = "page content" },
                verticalArrangement = Arrangement.spacedBy(10.dp),
                content = body,
            )
        }
        foot.Show()
        footer()
    }
}

@Composable
fun MealChoice(d: Diary, cat: Int, select: (Int) -> Unit, modifier: Modifier = Modifier) {
    val visible = d.categories.indices.filter { it !in d.hidden }
    var show by remember { mutableStateOf(false) }
    Box(modifier) {
        val interaction = remember { MutableInteractionSource() }
        FilledTonalButton(
            { show = true },
            Modifier.heightIn(min = 48.dp).pressMotion(interaction),
            shape = ControlShape,
            interactionSource = interaction,
        ) {
            Text(d.categories[cat], Modifier.weight(1f, fill = false))
            Icon(Icons.Default.KeyboardArrowDown, "Meal category", Modifier.padding(start = 4.dp).size(20.dp))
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
internal val foodLists = listOf("Frequent", "Recent", "Recipes", "Favorites")

/** One of the [foodLists], which grows on demand. [list] tells which one, so that another starts short again. */
@Composable
internal fun SuggestedFoods(foods: List<Food>, list: Any, row: @Composable (Food) -> Unit) {
    var limit by remember(list) { mutableIntStateOf(30) }
    if (foods.isEmpty()) return
    RowCard(foods, { it.key }, limit = limit, page = 30, row = row)
    if (foods.size > limit) TextAction({ limit += 30 }) { Text("Show more") }
}

/** Chooses another food for a meal in the Diary, with the same lists and search as Add food. */
@Composable
fun ReplaceFood(d: Diary, category: Int, current: Food, choose: (Food) -> Unit) {
    var find by rememberSaveable { mutableStateOf("") }
    var kind by rememberSaveable { mutableIntStateOf(0) }
    @Composable
    fun Row(f: Food, related: Boolean = false) =
        FoodSearchRow(f, d.suggestedPortion(f, category), { choose(f) }, { choose(f) }, related = related, selects = false)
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

/** The foods that are about to be logged, with how much of each. It can start with one, as from its page in Kitchen. */
@Stable
private class SelectedFoods(original: Diary, start: Food?, meal: Int) {
    private var opened = start?.let { mapOf(it.key to original.suggestedPortion(it, meal)) }.orEmpty()

    /** In the order in which they were selected, which is also how they are logged. */
    private var portions by mutableStateOf(opened)

    /** Selected foods that the diary doesn't have yet. */
    private var extras by mutableStateOf(listOfNotNull(start).filter { s -> original.foods.none { it.key == s.key } })
    val notice = RemovalNotice()

    val parts: List<Portion>
        get() = portions.values.toList()

    val changed
        get() = portions != opened

    operator fun contains(f: Food) = f.key in portions

    operator fun get(f: Food): Portion? = portions[f.key]

    fun foodsWith(original: Diary): Diary = original.include(extras, parts)

    fun select(original: Diary, f: Food, p: Portion) {
        if (original.foods.none { it.key == f.key }) extras = extras.filter { it.key != f.key } + f
        portions = portions + (f.key to p)
    }

    fun deselect(f: Food) {
        portions = portions - f.key
    }

    /** Deselects [f] and offers to take that back, because its amount would be lost. */
    fun remove(f: Food) {
        val p = portions[f.key] ?: return
        val place = portions.keys.indexOf(f.key)
        portions = portions - f.key
        notice.show("Food removed") {
            if (f !in this)
                portions = portions.toList().toMutableList().apply { add(place.coerceAtMost(size), f.key to p) }.toMap()
        }
    }

    companion object {
        private class Kept(val opened: List<Portion>, val portions: List<Portion>, val extras: List<Food>)

        fun saver(original: Diary, meal: Int) =
            keptAs<SelectedFoods, Kept>(
                Kept::class.java,
                { Kept(it.opened.values.toList(), it.parts, it.extras) },
            ) { kept ->
                SelectedFoods(original, null, meal).apply {
                    opened = kept.opened.associateBy { it.food }
                    portions = kept.portions.associateBy { it.food }
                    extras = kept.extras
                    // The diary can have changed in between.
                    foodsWith(original).let { d -> parts.forEach { d.calc(it) } }
                }
            }
    }
}

/** What is typed in Quick add. */
@Stable
private class QuickEntry {
    var label by mutableStateOf("")
    var calories by mutableStateOf("")
    var protein by mutableStateOf("")

    val energy
        get() = calories.toDoubleOrNull()

    val proteinGrams
        get() = protein.toDoubleOrNull()

    val valid: Boolean
        get() {
            val grams = proteinGrams
            return energy?.positive() == true && (protein.isBlank() || grams != null && grams in 0.0..100000.0)
        }

    val started
        get() = listOf(label, calories, protein).any { it.isNotBlank() }

    companion object {
        private class Kept(val label: String, val calories: String, val protein: String)

        val saver =
            keptAs<QuickEntry, Kept>(Kept::class.java, { Kept(it.label, it.calories, it.protein) }) { kept ->
                QuickEntry().apply {
                    label = kept.label
                    calories = kept.calories
                    protein = kept.protein
                }
            }
    }
}

/** A food whose amount is being set. */
private class Setting(val food: Food, val portion: Portion)

/** What Add food shows: the amount of a food, a step to a new ingredient, or without both the foods themselves. */
private data class AddPage(val setting: Setting? = null, val step: NewIngredient.Step? = null)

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
    var category by rememberSaveable { mutableIntStateOf(initial) }
    var day by rememberSaveable { mutableStateOf(minOf(date, today)) }
    var calendar by remember { mutableStateOf(false) }
    if (calendar) DayCalendar(day, today, { calendar = false }) { day = it }
    var quick by rememberSaveable { mutableStateOf(first == AddStart.QUICK) }
    val typed = rememberSaveable(saver = QuickEntry.saver) { QuickEntry() }
    var find by rememberSaveable { mutableStateOf("") }
    var kind by rememberSaveable { mutableIntStateOf(0) }
    val ingredient = rememberSaveable(saver = NewIngredient.saver) { NewIngredient(scanning = first == AddStart.SCAN) }
    val selected =
        rememberSaveable(saver = SelectedFoods.saver(original, initial)) { SelectedFoods(original, start, initial) }
    var editing by rememberSaveable(saver = keptOrNull(Setting::class.java)) { mutableStateOf(null) }
    // Only the first time, not after every page that lies over the search.
    var searchFirst by rememberSaveable { mutableStateOf(first == AddStart.SEARCH) }
    LaunchedEffect(ingredient.step, editing) { if (ingredient.step != null || editing != null) searchFirst = false }
    selected.notice.Watch()
    val parts = selected.parts
    val d = selected.foodsWith(original)
    val total = runCatching { parts.map { d.calc(it) }.total() }.getOrNull()
    val current = d.log.filter { it.date == day.toString() }.map { it.n }.total()
    val goals = rememberHealthPages().goals(original, day, ZonedDateTime.now())
    val priorMeals = d.log.filter { it.date == day.minusDays(1).toString() }
    var repeatAll by remember { mutableStateOf(false) }
    if (repeatAll) RepeatMealsDialog(original, day, null, { repeatAll = false }) { repeated(it, day) }
    val keyboardVisible by keyboardShown()
    guard.Watch(selected.changed || typed.started)
    guard.Question(
        if (typed.started) "What you typed in Quick add has not been logged."
        else "The selected foods have not been logged."
    )
    ingredientGuard.Question("The new ingredient has not been saved.")
    val scrolls = remember { SheetScroll() }
    val back: () -> Unit = { if (editing != null) editing = null else ingredientGuard.leave(ingredient::close) }
    BackSwipes(
        { AddPage(editing, ingredient.step) },
        { AddPage().takeIf { (editing != null || ingredient.step != null) && !ingredientGuard.filled } },
        on = editing != null || ingredient.step != null,
        back = back,
    ) { (setting, step) ->
        Sheet(
            if (setting != null) "Set quantity" else if (quick) "Quick add" else "Add food",
            if (setting != null || step != null) back else ({ guard.leave(close) }),
            scrollKey = find,
            scrolls = scrolls,
            innerPage = setting != null,
            inner = if (setting != null) "quantity" else step,
            whole =
                if (step == null || setting != null) null
                else if (step == NewIngredient.Step.SCAN) ({
                    ScanPage(
                        d, ingredient::close,
                        fill = { ingredient.fillIn(it) },
                        action = "Select food",
                        backLabel = "Back to foods",
                        chosen = { selected[it] },
                    ) { f, p ->
                        selected.select(original, f, p)
                        find = ""
                        ingredient.close()
                    }
                })
                else ({
                    val scanned = ingredient.scanned
                    FoodEditor(
                        scanned?.food, { ingredientGuard.leave(ingredient::close) }, scanned?.label == true, original.foods,
                        ingredientGuard, backLabel = "Back to foods", scanned = scanned,
                    ) { f ->
                        persist(f) {
                            selected.select(original, f, f.standard())
                            ingredient.close()
                        }
                    }
                }),
            footer = {
                if (setting == null) {
                    selected.notice.Host()
                    Fold(!keyboardVisible || quick || parts.isNotEmpty()) {
                        Column(
                            Modifier.padding(top = 6.dp, bottom = 9.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (quick)
                                Action("Add to diary", typed.valid) {
                                    done(d.quick(day, category, typed.label, typed.energy!!, typed.proteinGrams), day)
                                }
                            else
                                LogSelected(parts, total, find.isNotBlank(), { find = "" }) {
                                    done(d.addMeal(day, category, parts), day)
                                }
                        }
                    }
                }
            },
            header = {
                if (setting == null) {
                    Spacer(Modifier.height(8.dp))
                    Fold(!keyboardVisible || quick) {
                        MealAndDay(
                            d, category, { category = it }, day, { calendar = true }, quick,
                            if (parts.isEmpty()) ({ quick = !quick }) else null,
                        )
                        if (!quick) Spacer(Modifier.height(10.dp))
                    }
                    if (!quick) {
                        InlineSearch(
                            find,
                            { find = it },
                            Modifier.fillMaxWidth(),
                            "Search foods and recipes",
                            focus = searchFirst,
                            scan = { ingredient.scan() },
                        )
                    }
                }
            },
        ) {
            if (setting != null)
                SelectedPortion(original, setting.food, setting.portion, selected) { editing = null }
            else if (quick)
                QuickAdd(typed, if (priorMeals.isEmpty()) null else ({ repeatAll = true }))
            else {
                val groups = sharedFoodSearch(d.foods, find)
                val local = remember(d, category, kind) { d.suggestions(category, "", kind) }
                val edit = { f: Food, p: Portion -> editing = Setting(f, p) }
                if (find.isNotBlank()) FoundFoods(original, d, category, find, groups, selected, ingredient, edit)
                else {
                    val prev = priorMeals.filter { it.category == category }
                    if (prev.isNotEmpty() && parts.isEmpty())
                        TextAction({ repeated(d.repeat(day, category), day) }) {
                            Text("Repeat yesterday’s meal · " + itemCount(prev.size))
                        }
                    Chips(foodLists, kind, flat = true) { kind = it }
                    if (parts.isNotEmpty()) SelectedList(d, selected, edit)
                    SuggestedFoods(local.filter { it !in selected }, category to kind) { f ->
                        val p = d.suggestedPortion(f, category)
                        FoodSearchRow(f, p, { edit(f, p) }, { selected.select(original, f, p) })
                    }
                }
                if (parts.isNotEmpty() && total != null)
                    Panel {
                        Nutrients(parts.map { d.calc(it) }.text(), "Selected nutrition", boxed = false)
                        val left = goals.kcal - current.kcal - total.kcal
                        Hint(kcalText(abs(left)) + if (left < 0) " over" else " left")
                    }
            }
        }
    }
}

/** The meal and the day that the food is logged for. [switch] changes between Quick add and the lists of foods. */
@Composable
private fun MealAndDay(
    d: Diary,
    category: Int,
    choose: (Int) -> Unit,
    day: LocalDate,
    calendar: () -> Unit,
    quick: Boolean,
    switch: (() -> Unit)?,
) {
    @Composable
    fun Day(last: Boolean) =
        TextAction(
            calendar,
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
                    MealChoice(d, category, choose, Modifier.weight(1f))
                    Day(last = true)
                }
                if (switch != null)
                    TextAction(switch) {
                        Text(if (quick) "Foods" else "Quick add")
                    }
            }
        } else {
            Liner {
                MealChoice(d, category, choose, Modifier.weight(1f))
                Day(last = switch == null)
                if (switch != null)
                    TextAction(switch, edge = Edge.END) {
                        Text(if (quick) "Foods" else "Quick add")
                    }
            }
        }
    }
}

/** What is selected so far, and the button that logs it. While something is searched, [review] leads back to the list. */
@Composable
private fun LogSelected(parts: List<Portion>, total: Nutrition?, searching: Boolean, review: () -> Unit, log: () -> Unit) {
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
    if (parts.isNotEmpty() && searching) {
        TextAction(review) { Text("Review selected foods") }
    }
    Action(
        when {
            total == null -> "Check portions"
            parts.isEmpty() -> "Select foods to log"
            parts.size == 1 -> "Log portion"
            else -> "Log ${parts.size} items · " + kcalText(total.kcal)
        },
        parts.isNotEmpty() && total != null,
        click = log,
    )
}

/** The amount of a food, before or after it is selected. */
@Composable
private fun SelectedPortion(original: Diary, f: Food, p: Portion, selected: SelectedFoods, close: () -> Unit) =
    Panel {
        PortionEditor(f, p, if (f in selected) "Apply amount" else "Select food") { q ->
            selected.select(original, f, q)
            close()
        }
        if (f in selected)
            TextAction({
                selected.remove(f)
                close()
            }) {
                Text("Remove food", color = MaterialTheme.colorScheme.error)
            }
        TextAction(close) { Text("Cancel") }
    }

@Composable
private fun QuickAdd(typed: QuickEntry, repeatAll: (() -> Unit)?) {
    if (repeatAll != null) {
        TextAction(repeatAll) { Text("Repeat all of yesterday’s meals") }
    }
    val field = remember { FocusRequester() }
    Input("Description", typed.label, m = Modifier.fillMaxWidth().focusRequester(field)) { typed.label = it }
    StartTyping(field)
    Input("Calories", typed.calories, true) { typed.calories = it }
    Input("Protein in grams (optional)", typed.protein, true, enter = Enter.CLOSE) { typed.protein = it }
    Hint("The day’s totals count what you enter here and mark the other nutrients as unknown.")
}

/** What the search found. The rows of selected foods show a tick, and a tap on it deselects them. */
@Composable
private fun FoundFoods(
    original: Diary,
    d: Diary,
    category: Int,
    find: String,
    groups: FoodSearchGroups,
    selected: SelectedFoods,
    ingredient: NewIngredient,
    edit: (Food, Portion) -> Unit,
) {
    if (groups.empty && !groups.loading) {
        Liner {
            TextAction({ ingredient.fillIn() }) { Text("New ingredient") }
            TextAction({ ingredient.scan() }) { Text("Scan package") }
        }
    }
    GroupedFoodResults(groups, find) { f, _ ->
        val p = selected[f] ?: d.suggestedPortion(f, category)
        FoodSearchRow(
            f,
            p,
            { edit(f, p) },
            { if (f in selected) selected.deselect(f) else selected.select(original, f, p) },
            f in selected,
            SearchRow(f).related(tokens(find)),
        )
    }
}

@Composable
private fun SelectedList(d: Diary, selected: SelectedFoods, edit: (Food, Portion) -> Unit) {
    val arrives = rememberArrivals()
    RowCard(selected.parts, { it.food }, "Selected foods") { p ->
        val f = d.food(p.food)
        SwipeRow({ selected.remove(f) }, "Remove", arrives = arrives()) {
            FoodSearchRow(f, p, { edit(f, p) }, { selected.deselect(f) }, true)
        }
    }
}
