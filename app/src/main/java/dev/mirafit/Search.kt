package dev.mirafit

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first

data class FoodSearchGroups(
    val saved: List<Food>,
    val usda: List<Food>,
    val other: List<Food>,
    val loading: Boolean,
    val dishes: List<Food> = emptyList(),
    // A plain ingredient such as chicken comes before the dishes made with it.
    val dishesFirst: Boolean = false,
) {
    val empty
        get() = saved.isEmpty() && usda.isEmpty() && other.isEmpty() && dishes.isEmpty()
}

// Equivalent visible identities and nutrition only. Different amounts, preparation,
// nutrients and label variants remain individually accessible.
private data class Equivalent(
    val words: List<String>,
    val nutrition: Nutrition,
    val units: Map<String, Double>,
)

fun groupFoodSearch(
    local: List<Food>,
    rankedUsda: List<Food>?,
    query: String,
    excluded: Set<String> = emptySet(),
): FoodSearchGroups {
    if (tokens(query).isEmpty())
        return FoodSearchGroups(emptyList(), emptyList(), emptyList(), false)
    val saved =
        local.filter { !it.deleted && !it.catalogOnly && it.key !in excluded }.matched(query)
    val cached = local.filter { it.catalogOnly }.associateBy { it.key }
    val known = local.filterNot { it.catalogOnly }.map { it.key }.toSet() + excluded
    val remote =
        (rankedUsda.orEmpty().map { cached[it.key] ?: it } + cached.values.toList().matched(query))
            .distinctBy { it.key }
            .filter { it.key !in known && !it.deleted }
    val terms = tokens(query)
    val (dishes, plain) = remote.partition { it.dish }
    val prioritized = plain.partition { SearchRow(it).primary(terms) }
    val unique = mutableSetOf<Equivalent>()
    val direct = mutableListOf<Food>()
    val additional = mutableListOf<Food>()
    prioritized.first.forEach { food ->
        val signature = Equivalent(tokens(food.name).sorted(), food.n, food.units)
        if (unique.add(signature)) direct.add(food) else additional.add(food)
    }
    val dishesFirst = dishes.isNotEmpty() && (direct.isEmpty() || remote.first().dish)
    return FoodSearchGroups(saved, direct, additional + prioritized.second, rankedUsda == null, dishes, dishesFirst)
}

/** The field that every list of foods is searched with. [scan] adds the button for a package. */
@Composable
fun InlineSearch(
    value: String,
    update: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String = "Search foods and recipes",
    focus: Boolean = false,
    scan: (() -> Unit)? = null,
) {
    val request = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val window = LocalWindowInfo.current
    BoxWithConstraints(modifier) {
        LaunchedEffect(focus) {
            if (focus) {
                // After a tap on a widget the app is still coming up.
                snapshotFlow { window.isWindowFocused }.first { it }
                request.requestFocus()
                keyboard?.show()
            }
        }
        val compact =
            maxWidth < 280.dp ||
                (label.length > (if (scan == null) 26 else 18) && maxWidth < 345.dp) ||
                LocalDensity.current.fontScale > 1.2f
        OutlinedTextField(
            value,
            { update(it.take(120)) },
            Modifier.fillMaxWidth().focusRequester(request),
            singleLine = true,
            label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            shape = ControlShape,
            // The results are already there while typing, so Enter only closes the keyboard.
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
            leadingIcon =
                if (compact) null
                else {
                    { Icon(Icons.Default.Search, null) }
                },
            trailingIcon = {
                Row {
                    if (value.isNotEmpty())
                        IconButton({ update("") }) { Icon(Icons.Default.Close, "Clear search") }
                    if (scan != null)
                        IconButton(scan) { Glyph(R.drawable.ic_scan, "Scan package", 22) }
                }
            },
        )
    }
}

@Composable
fun sharedFoodSearch(
    foods: List<Food>,
    query: String,
    excluded: Set<String> = emptySet(),
): FoodSearchGroups {
    val remote = offlineMatches(query, query.isNotBlank())
    return remember(foods, remote, query, excluded) {
        groupFoodSearch(foods, remote, query, excluded)
    }
}

// Identical headings, pagination and relevance across all search workflows.
@Composable
fun GroupedFoodResults(
    groups: FoodSearchGroups,
    query: String,
    emptyText: String = "No matching foods",
    row: @Composable (Food, Boolean) -> Unit,
) {
    if (query.isBlank()) return
    if (groups.empty && !groups.loading) Hint(emptyText)
    CompositionLocalProvider(LocalSearched provides remember(query) { tokens(query) }) {
        key(query) {
            SearchSection("Your kitchen", groups.saved, 12) { row(it, true) }
            if (groups.loading) Hint("Searching USDA…")
            val dishes = @Composable { SearchSection("Indian dishes", groups.dishes, 12) { row(it, false) } }
            if (groups.dishesFirst) dishes()
            SearchSection("USDA foods", groups.usda, 12) { row(it, false) }
            if (!groups.dishesFirst) dishes()
            if (groups.other.isNotEmpty()) {
                var expanded by remember { mutableStateOf(false) }
                if (groups.usda.isEmpty() && groups.saved.isEmpty() && groups.dishes.isEmpty()) {
                    SearchSection("Other USDA matches", groups.other, 12) { row(it, false) }
                } else {
                    Column {
                        TextAction({ expanded = !expanded }) {
                            Text(
                                if (expanded) "Hide other USDA matches"
                                else "Other USDA matches (" + groups.other.size + ")"
                            )
                        }
                        Fold(expanded) {
                            Spacer(Modifier.height(10.dp))
                            SearchSection("Other USDA matches", groups.other, 12) { row(it, false) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchSection(
    title: String,
    foods: List<Food>,
    pageSize: Int,
    row: @Composable (Food) -> Unit,
) {
    if (foods.isEmpty()) return
    var limit by remember(title) { mutableIntStateOf(pageSize) }
    val more = @Composable { TextAction({ limit += pageSize }) { Text("Show more · " + title) } }
    RowCard(foods, { it.key }, title, limit, pageSize, more.takeIf { foods.size > limit }, row)
}

@Composable
fun CatalogSearchRow(f: Food, choose: (() -> Unit)?, action: @Composable () -> Unit) {
    val p = f.shownPortion()
    val n = p.of(f)
    // The whole row opens the food, except what [action] puts on top of it.
    val touch = if (choose != null) Modifier.clickable(onClick = choose) else Modifier
    BoxWithConstraints(Modifier.fillMaxWidth().then(touch).padding(LocalRowRoom.current)) {
        val compact = maxWidth < 270.dp || LocalDensity.current.fontScale > 1.25f
        @Composable
        fun Identity(modifier: Modifier) {
            Column(modifier) {
                FoodName(f)
                Hint(p.shortLabel() + " · " + kcalText(n.kcal))
            }
        }
        if (compact)
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Liner {
                    Artwork(f)
                    Identity(Modifier.weight(1f))
                    RecipeMark(f)
                }
                Liner {
                    Spacer(Modifier.weight(1f))
                    action()
                }
            }
        else
            Liner {
                Artwork(f)
                Identity(Modifier.weight(1f))
                RecipeMark(f)
                action()
            }
    }
}
