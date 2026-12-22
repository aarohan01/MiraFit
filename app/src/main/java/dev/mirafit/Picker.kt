package dev.mirafit

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import java.time.LocalDate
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
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (innerPage) {
                IconButton(close, Modifier.size(48.dp)) {
                    Icon(Icons.Default.ArrowBack, "Back to foods")
                }
                Spacer(Modifier.width(4.dp))
            }
            Box(Modifier.weight(1f)) { Heading(title) }
            if (!innerPage) IconButton(close) { Icon(Icons.Default.Close, "Close") }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Spacer(Modifier.height(12.dp))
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

@Composable
fun AddSheet(
    original: Diary,
    date: LocalDate,
    initial: Int,
    quickStart: Boolean,
    close: () -> Unit,
    persist: (Food, () -> Unit) -> Unit,
    repeated: (Diary) -> Unit,
    done: (Diary) -> Unit,
) {
    var category by remember { mutableIntStateOf(initial) }
    var quick by remember { mutableStateOf(quickStart) }
    var label by remember { mutableStateOf("") }
    var calories by remember { mutableStateOf("") }
    var protein by remember { mutableStateOf("") }
    var find by remember { mutableStateOf("") }
    var kind by remember { mutableIntStateOf(0) }
    var nested by remember { mutableIntStateOf(0) }
    val selected = remember { mutableStateMapOf<String, Portion>() }
    val extras = remember { mutableStateMapOf<String, Food>() }
    var editing by remember { mutableStateOf<Pair<Food, Portion>?>(null) }
    val notice = remember { RemovalNotice() }
    notice.Watch()
    fun remove(f: Food) {
        val p = selected.remove(f.key) ?: return
        notice.show("Food removed") { if (f.key !in selected) selected[f.key] = p }
    }
    val parts = selected.values.toList()
    val d = original.include(extras.values, parts)
    val total = runCatching { parts.map { d.calc(it) }.total() }.getOrNull()
    val current = d.log.filter { it.date == date.toString() }.map { it.n }.total()
    val priorMeals = d.log.filter { it.date == date.minusDays(1).toString() }
    val prev = priorMeals.filter { it.category == category }
    var repeatAll by remember { mutableStateOf(false) }
    if (repeatAll) RepeatMealsDialog(original, date, null, { repeatAll = false }, repeated)
    val energy = calories.toDoubleOrNull()
    val pro = protein.toDoubleOrNull()
    val valid =
        energy?.positive() == true && (protein.isBlank() || pro != null && pro in 0.0..100000.0)
    fun select(f: Food, p: Portion) {
        if (original.foods.none { it.key == f.key }) extras[f.key] = f
        selected[f.key] = p
    }
    val keyboardVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val guard = remember { LeaveGuard() }
    guard.Watch(
        parts.isNotEmpty() || listOf(label, calories, protein).any { it.isNotBlank() }
    )
    guard.Question(
        if (parts.isEmpty()) "What you typed in Quick add has not been logged."
        else "The selected foods have not been logged."
    )
    val ingredientGuard = remember { LeaveGuard() }
    ingredientGuard.Question("The new ingredient has not been saved.")
    Sheet(
        if (editing != null) "Set quantity"
        else if (nested != 0) "New ingredient" else if (quick) "Quick add" else "Add food",
        if (editing != null) {
            { editing = null }
        } else if (nested != 0) {
            { ingredientGuard.leave { nested = 0 } }
        } else {
            { guard.leave(close) }
        },
        scrollKey = find,
        innerPage = editing != null || nested != 0,
        footer = {
            if (nested == 0 && editing == null) notice.Host()
            if (nested == 0 && editing == null && (!keyboardVisible || quick || parts.isNotEmpty()))
                Column(
                    Modifier.padding(top = 6.dp, bottom = 9.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (nested == 0 && editing == null)
                        if (quick)
                            Action("Add to diary", valid) {
                                done(d.quick(date, category, label, energy!!, pro))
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
                                TextButton({ find = "" }) { Text("Review selected foods") }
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
                                done(d.addMeal(date, category, parts))
                            }
                            // Keep the selected calories visible beside the action even for one
                            // item.
                        }
                }
        },
        header = {
            if (nested == 0 && editing == null) {
                if (!keyboardVisible || quick) {
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val compact =
                            maxWidth < 310.dp ||
                                LocalDensity.current.fontScale > 1.2f ||
                                d.categories[category].length > 18
                        if (compact) {
                            Column {
                                Liner {
                                    MealChoice(d, category, { category = it }, Modifier.weight(1f))
                                    Hint(date.format(DateTimeFormatter.ofPattern("MMM d")))
                                }
                                if (parts.isEmpty())
                                    TextButton({ quick = !quick }) {
                                        Text(if (quick) "Foods" else "Quick add")
                                    }
                            }
                        } else {
                            Liner {
                                MealChoice(d, category, { category = it }, Modifier.weight(1f))
                                Hint(date.format(DateTimeFormatter.ofPattern("MMM d")))
                                if (parts.isEmpty())
                                    TextButton({ quick = !quick }) {
                                        Text(if (quick) "Foods" else "Quick add")
                                    }
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                if (!quick)
                    InlineSearch(
                        find,
                        { find = it },
                        Modifier.fillMaxWidth(),
                        "Search foods and recipes",
                        scan = { nested = 2 },
                    )
            }
        },
    ) {
        editing?.let { (f, p) ->
            PortionEditor(f, p, if (f.key in selected) "Apply amount" else "Select food") { q ->
                select(f, q)
                editing = null
            }
            if (f.key in selected)
                TextButton({
                    remove(f)
                    editing = null
                }) {
                    Text("Remove food")
                }
            TextButton({ editing = null }) { Text("Cancel") }
            return@Sheet
        }
        if (nested != 0) {
            FoodEditor(null, nested == 2, original.foods, ingredientGuard, original.skipPhotoOffer != true) { f ->
                persist(f) {
                    select(f, f.standard())
                    nested = 0
                }
            }
            return@Sheet
        }
        if (quick) {
            if (priorMeals.isNotEmpty()) {
                TextButton({ repeatAll = true }) { Text("Repeat all of yesterday’s meals") }
            }
            Input("Description", label) { label = it }
            Input("Calories", calories, true) { calories = it }
            Input("Protein in grams (optional)", protein, true) { protein = it }
            Hint("The day’s totals count what you enter here and mark the other nutrients as unknown.")
        } else {
            val groups = sharedFoodSearch(d.foods, find)
            val local = remember(d, category, kind) { d.suggestions(category, "", kind) }
            if (prev.isNotEmpty() && parts.isEmpty() && find.isBlank())
                TextButton({ repeated(d.repeat(date, category)) }) {
                    Text("Repeat yesterday’s meal · " + itemCount(prev.size))
                }
            if (find.isBlank())
                Chips(listOf("Frequent", "Recent", "Recipes", "Favorites"), kind, flat = true) {
                    kind = it
                }
            var limit by remember(category, find, kind) { mutableIntStateOf(30) }
            if (find.isNotBlank() && groups.empty && !groups.loading) {
                Liner {
                    TextButton({ nested = 1 }) { Text("New ingredient") }
                    TextButton({ nested = 2 }) { Text("Scan label") }
                }
            }
            if (parts.isNotEmpty() && find.isBlank()) {
                Panel {
                    Heading("Selected foods")
                    parts.forEachIndexed { i, p ->
                        if (i > 0) HorizontalDivider()
                        val f = d.food(p.food)
                        key(f.key) {
                            SwipeRow(remove = { remove(f) }) {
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
                val available = local.filter { it.key !in selected }
                if (available.isNotEmpty())
                    Panel {
                        available.take(limit).forEachIndexed { i, f ->
                            if (i > 0) HorizontalDivider()
                            val p = d.suggestedPortion(f, category)
                            FoodSearchRow(f, p, { editing = f to p }, { select(f, p) })
                        }
                    }
                if (available.size > limit) TextButton({ limit += 30 }) { Text("Show more") }
            }
            if (parts.isNotEmpty() && total != null) {
                Nutrients(parts.map { d.calc(it) }.text(), "Selected nutrition")
                val left = d.goal - current.kcal - total.kcal
                Hint(kcalText(abs(left)) + if (left < 0) " over" else " left")
            }
        }
    }
}
