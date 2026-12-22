package dev.mirafit

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.google.gson.Gson

data class RecipeDraft(
    val name: String,
    val count: String,
    val weight: String,
    val parts: List<Portion>,
    val foods: List<Food>,
    val icon: String? = null,
)

fun draftKey(base: Food?, replace: Boolean) =
    (base?.key ?: "new") + if (base != null && !replace) "-copy" else ""

fun draftPrefs(c: Context) = c.getSharedPreferences("recipe-drafts", Context.MODE_PRIVATE)

fun readDraft(c: Context, key: String, d: Diary): RecipeDraft? =
    runCatching {
            val draft =
                Gson().fromJson(draftPrefs(c).getString(key, null), RecipeDraft::class.java)
                    ?: return null
            val included = d.include(draft.foods, draft.parts)
            draft.parts.forEach { included.calc(it) }
            draft
        }
        .getOrNull()

fun writeDraft(c: Context, key: String, draft: RecipeDraft) {
    draftPrefs(c).edit().putString(key, Gson().toJson(draft)).apply()
}

fun clearDraft(c: Context, key: String) {
    draftPrefs(c).edit().remove(key).apply()
}

/**
 * What the builder starts from: the saved recipe, a copy of it, or an empty one. An estimated weight
 * stays blank, so it follows the ingredients.
 */
private fun startingDraft(base: Food?, replace: Boolean) =
    RecipeDraft(
        base?.let { if (replace) it.name else it.name + " copy" }.orEmpty(),
        base?.units?.values?.first()?.f() ?: "1",
        base?.takeIf { !it.weightIsEstimated }?.units?.get("g")?.f().orEmpty(),
        base?.parts.orEmpty(),
        emptyList(),
        base?.icon,
    )

private fun RecipeDraft.differsFrom(start: RecipeDraft) =
    name != start.name || weight != start.weight || parts != start.parts || icon != start.icon

/** Recipe changes that were left without saving. [base] is null for a new recipe. */
data class UnsavedRecipe(val base: Food?, val replace: Boolean, val draft: RecipeDraft)

fun unsavedRecipes(c: Context, d: Diary): List<UnsavedRecipe> =
    draftPrefs(c).all.keys.sorted().mapNotNull { key ->
        val replace = !key.endsWith("-copy")
        val base =
            if (key == "new") null
            else d.foods.firstOrNull { it.key == key.removeSuffix("-copy") && !it.deleted } ?: return@mapNotNull null
        readDraft(c, key, d)
            ?.takeIf { it.differsFrom(startingDraft(base, replace)) }
            ?.let { UnsavedRecipe(base, replace && base != null, it) }
    }

@Composable
fun InlineSearch(
    value: String,
    update: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "Search foods and recipes",
    focus: Boolean = false,
    scan: (() -> Unit)? = null,
) {
    val request = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    BoxWithConstraints(modifier) {
        LaunchedEffect(focus) {
            if (focus) {
                request.requestFocus()
                keyboard?.show()
            }
        }
        val compact =
            maxWidth < 280.dp ||
                (placeholder.length > 18 && maxWidth < 345.dp) ||
                LocalDensity.current.fontScale > 1.2f
        OutlinedTextField(
            value,
            { update(it.take(120)) },
            Modifier.fillMaxWidth().focusRequester(request),
            singleLine = true,
            placeholder = { Text(placeholder, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            label = { Text(placeholder, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            shape = ControlShape,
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
                        IconButton(scan) { Glyph(R.drawable.ic_scan, "Scan label", 22) }
                }
            },
        )
    }
}

@Composable
fun RecipeEditor(
    original: Diary,
    base: Food?,
    replace: Boolean,
    close: () -> Unit,
    persist: (Food, () -> Unit) -> Unit,
    submit: (Collection<Food>, Food, () -> Unit) -> Unit,
) {
    val c = LocalContext.current
    val k = remember(base?.key, replace) { draftKey(base, replace) }
    val initial = remember(k) { readDraft(c, k, original) }
    val start = remember(k) { startingDraft(base, replace) }
    var name by remember(k) { mutableStateOf((initial ?: start).name) }
    // Recipes used to be split into servings. A saved recipe keeps its own, for the meals logged with it.
    val count = (initial ?: start).count
    val unit = base?.units?.keys?.first() ?: "serving"
    var icon by remember(k) { mutableStateOf((initial ?: start).icon) }
    var weight by remember(k) { mutableStateOf((initial ?: start).weight) }
    var parts by remember(k) { mutableStateOf((initial ?: start).parts) }
    val staged =
        remember(k) {
            mutableStateMapOf<String, Food>().apply { initial?.foods?.forEach { put(it.key, it) } }
        }
    val d =
        original.copy(
            foods =
                original.foods +
                    staged.values.filter { s -> original.foods.none { it.key == s.key } }
        )
    var search by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    // Opening the search shows the keyboard. Coming back to it from another page does not.
    var typing by remember { mutableStateOf(false) }
    var kind by remember { mutableIntStateOf(0) }
    var nested by remember { mutableIntStateOf(0) }
    var editing by remember { mutableStateOf<Pair<Food, Portion>?>(null) }
    var editIndex by remember { mutableIntStateOf(-1) }
    var discard by remember { mutableStateOf(false) }
    var showWeight by remember { mutableStateOf(false) }
    var offering by remember { mutableStateOf(false) }
    var showMacros by remember { mutableStateOf(false) }
    val expanded = remember { mutableStateMapOf<String, Boolean>() }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    fun endSearch() {
        keyboard?.hide()
        focus.clearFocus(force = true)
        search = false
        query = ""
    }
    fun openSearch() {
        typing = true
        search = true
    }
    // A new recipe starts with its name, and Enter moves on to the ingredients.
    val nameField = remember { FocusRequester() }
    LaunchedEffect(k) {
        if (base == null && name.isBlank()) {
            nameField.requestFocus()
            keyboard?.show()
        }
    }
    fun openQuantity(index: Int, f: Food, p: Portion) {
        typing = false
        editIndex = index
        editing = f to f.offered(p)
    }
    fun openNew(page: Int) {
        typing = false
        nested = page
    }
    fun add(f: Food, p: Portion) {
        if (original.foods.none { it.key == f.key }) staged[f.key] = f
        if (parts.none { it.food == f.key } && f.key != base?.key) parts = parts + p
    }
    val notice = remember(k) { RemovalNotice() }
    notice.Watch()
    fun remove(i: Int) {
        val p = parts.getOrNull(i) ?: return
        parts = parts.filterIndexed { j, _ -> j != i }
        notice.show("Ingredient removed") {
            if (parts.none { it.food == p.food })
                parts = parts.toMutableList().apply { add(i.coerceAtMost(size), p) }
        }
    }
    val draft = RecipeDraft(name, count, weight, parts, staged.values.toList(), icon)
    val unsaved = draft.differsFrom(start)
    LaunchedEffect(draft) { if (unsaved) writeDraft(c, k, draft) else clearDraft(c, k) }
    val guard = remember { LeaveGuard() }
    guard.Question("The new ingredient has not been saved.")
    BackHandler(nested != 0 || editing != null || search) {
        if (editing != null) editing = null
        else if (nested != 0) guard.leave { nested = 0 }
        else endSearch()
    }
    if (discard)
        AlertDialog(
            onDismissRequest = { discard = false },
            title = { Text("Discard draft?") },
            text = {
                Text("Your saved ingredients are kept. Only unsaved recipe changes are discarded.")
            },
            confirmButton = {
                TextButton({
                    discard = false
                    clearDraft(c, k)
                    close()
                }) {
                    Text("Discard")
                }
            },
            dismissButton = { TextButton({ discard = false }) { Text("Cancel") } },
        )
    val excluded = base?.let { if (replace) original.dependents(it.key) else setOf(it.key) }.orEmpty()
    val groups = sharedFoodSearch(d.foods, if (search) query else "", excluded)
    val scroll = remember(search) { ScrollState(0) }
    LaunchedEffect(query) { if (search) scroll.scrollTo(0) }
    if (nested != 0) {
        Column(
            Modifier.fillMaxSize().enterMotion("ingredient"),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Liner {
                IconButton({ guard.leave { nested = 0 } }) {
                    Icon(Icons.Default.ArrowBack, "Cancel new ingredient")
                }
                Heading("New ingredient")
            }
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FoodEditor(null, nested == 2, original.foods, guard, original.skipPhotoOffer != true) { f ->
                    persist(f) {
                        add(f, f.standard())
                        nested = 0
                        // The recipe or the search shows the new ingredient, whichever was open.
                        keyboard?.hide()
                        focus.clearFocus(force = true)
                        query = ""
                    }
                }
            }
        }
        return
    }
    val estimated = runCatching { d.estimatedWeight(parts) }.getOrNull()
    val mass = if (weight.isBlank()) estimated else weight.toDoubleOrNull()?.takeIf { it.positive() }
    val ready =
        runCatching {
                require(parts.isNotEmpty() && name.isNotBlank() && (weight.isBlank() || mass != null))
                d.recipe(name, parts, count.toDoubleOrNull()?.takeIf { it.positive() } ?: 1.0, unit, mass)
                    .copy(icon = icon)
                    .let { if (weight.isBlank() && mass != null) it.withEstimatedNote() else it }
            }
            .getOrNull()
    val total = runCatching { parts.map { d.calc(it) }.total() }.getOrNull()
    editing?.let { (f, p) ->
        Column(
            Modifier.fillMaxSize().enterMotion("quantity"),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Liner {
                IconButton({ editing = null }) { Icon(Icons.Default.ArrowBack, "Cancel quantity") }
                Heading("Set quantity")
            }
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PortionEditor(f, p, if (editIndex < 0) "Add ingredient" else "Apply amount") { q ->
                    if (editIndex < 0) add(f, q)
                    else parts = parts.toMutableList().apply { set(editIndex, q) }
                    editing = null
                }
                if (editIndex >= 0)
                    TextButton({
                        remove(editIndex)
                        editing = null
                    }) {
                        Text("Remove ingredient", color = MaterialTheme.colorScheme.error)
                    }
                TextButton({ editing = null }) { Text("Cancel") }
            }
        }
        return
    }
    if (showWeight)
        AlertDialog(
            onDismissRequest = { showWeight = false },
            title = { Text("Total weight") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Input("Finished food (g)", weight, true) { weight = it }
                    Hint(
                        if (estimated != null)
                            "The ingredients weigh about " + whole(estimated) +
                                " g together, counting 1 mL as 1 g. Leave this empty to use that. " +
                                "Cooking changes the weight, so weigh the finished food for exact calories."
                        else if (parts.isEmpty()) "Add ingredients, and MiraFit adds up their weight."
                        else
                            "An ingredient has no weight, so MiraFit can’t add them up. Weigh the finished food to log it in grams. Without a weight you can log a part of the recipe, such as ½."
                    )
                }
            },
            confirmButton = { TextButton({ showWeight = false }) { Text("Done") } },
        )
    if (showMacros && total != null)
        AlertDialog(
            onDismissRequest = { showMacros = false },
            title = { Text("All nutrients") },
            text = {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Nutrients(parts.map { d.calc(it) }.text(), "Recipe total")
                    if (mass != null) Nutrients(parts.map { d.calc(it) * (100.0 / mass) }.text(), "Per 100 g")
                }
            },
            confirmButton = { TextButton({ showMacros = false }) { Text("Done") } },
        )
    fun save(photo: String?) =
        submit(staged.values.toList(), ready!!.copy(icon = photo)) {
            clearDraft(c, k)
            close()
        }
    if (offering && ready != null)
        PhotoOffer(null, { offering = false }) { photo ->
            offering = false
            save(photo)
        }
    Column(
        Modifier.fillMaxSize().padding(bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (search)
            Liner {
                InlineSearch(
                    query,
                    { query = it },
                    Modifier.weight(1f),
                    "Add ingredient",
                    typing,
                    scan = { openNew(2) },
                )
                TextButton({ endSearch() }) { Text("Done") }
            }
        else
            Liner {
                IconButton(close) { Icon(Icons.Default.ArrowBack, "Back") }
                Column(Modifier.weight(1f)) {
                    Text("Build recipe", style = MaterialTheme.typography.titleMedium)
                    if (unsaved) Hint("Draft, not saved yet")
                }
                TextButton({ discard = true }) { Text("Discard") }
            }
        key(search) {
            Column(
                Modifier.weight(1f).verticalScroll(scroll),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (search) {
                    IngredientPicker(
                        d,
                        groups,
                        query,
                        parts,
                        excluded,
                        kind,
                        { kind = it },
                        ::openQuantity,
                        ::add,
                        ::remove,
                        ::openNew,
                    )
                    return@Column
                }
                Liner {
                    EditablePicture(icon, remember(name) { foodIcon(name, true) }, 56) { icon = it }
                    Input(
                        "Name",
                        name,
                        m = Modifier.weight(1f).focusRequester(nameField),
                        textStyle =
                            MaterialTheme.typography.headlineSmall.copy(
                                fontWeight = FontWeight.Bold
                            ),
                        next = ::openSearch,
                    ) {
                        name = it
                    }
                }
                Liner {
                    Text(
                        "Ingredients",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.weight(1f))
                    Hint(ingredientCount(parts))
                }
                Panel {
                    if (parts.isEmpty()) Hint("No ingredients yet")
                    parts.forEachIndexed { i, p ->
                        val f = d.food(p.food)
                        if (i > 0) HorizontalDivider()
                        key(i, p.food) {
                            SwipeRow(remove = { remove(i) }) {
                                Liner {
                                    Artwork(f, 42)
                                    Column(
                                        Modifier.weight(1f).clickable {
                                            if (f.recipe) expanded[f.key] = expanded[f.key] != true
                                            else openQuantity(i, f, p)
                                        }
                                    ) {
                                        FoodName(f)
                                        Hint(
                                            (if (f.recipe) "Recipe · " else "") +
                                                kcalText(d.calc(p).kcal)
                                        )
                                        if (f.recipe)
                                            Hint(
                                                if (expanded[f.key] == true) "Hide ingredients"
                                                else "View ingredients"
                                            )
                                    }
                                    PortionChip(f.offered(p), f) { openQuantity(i, f, p) }
                                }
                            }
                        }
                        if (f.recipe && expanded[f.key] == true)
                            Breakdown(d, f, p.amount / f.units.getValue(p.unit) * p.edible / 100)
                    }
                }
                Panel {
                    Liner {
                        Column(Modifier.weight(1f).clickable { showWeight = true }) {
                            Text("Total weight", fontWeight = FontWeight.Bold)
                            Hint(
                                when {
                                    weight.isNotBlank() -> weight + " g"
                                    estimated != null -> "About " + whole(estimated) + " g, from the ingredients"
                                    parts.isEmpty() -> "Added up from the ingredients"
                                    else -> "Weigh the finished food to log it in grams"
                                }
                            )
                            if (weight.isNotBlank() && weight == start.weight && parts != start.parts)
                                Hint("The ingredients changed. Check that this weight is still right.")
                        }
                        IconButton({ showWeight = true }) {
                            Icon(Icons.Default.KeyboardArrowRight, "Change total weight")
                        }
                    }
                }
            }
        }
        notice.Host()
        if (search && parts.isNotEmpty() && total != null)
            Column {
                Liner {
                    Box(Modifier.weight(1f)) {
                        Hint(ingredientCount(parts) + " · " + kcalText(total.kcal))
                    }
                    Text(grams(total.knownProtein) + " protein", fontWeight = FontWeight.Bold)
                }
                if (query.isNotBlank())
                    TextButton({ query = "" }) { Text("Review ingredients") }
            }
        if (!search) {
            Surface(
                modifier =
                    Modifier.fillMaxWidth().semantics { testTag = "recipe add ingredient bar" },
                shape = ControlShape,
                color = MaterialTheme.colorScheme.surface,
            ) {
                Liner {
                    Row(
                        Modifier.weight(1f)
                            .clip(ControlShape)
                            .clickable(onClick = ::openSearch)
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Default.Search, null)
                        Spacer(Modifier.width(10.dp))
                        Text("Add ingredient")
                    }
                    IconButton({ openNew(2) }) { Glyph(R.drawable.ic_scan, "Scan label", 22) }
                }
            }
            if (total != null)
                Liner {
                    Column(Modifier.weight(1f)) {
                        Hint("Recipe total")
                        Text(
                            kcalText(total.kcal),
                            fontSize = 23.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        if (mass != null && parts.isNotEmpty())
                            Hint(kcalText(total.kcal * 100 / mass) + " per 100 g")
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            grams(total.knownProtein) + " protein",
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                        )
                        TextButton({ showMacros = true }) { Text("All nutrients") }
                    }
                }
            if (ready == null) {
                val missing = buildList {
                    if (parts.isEmpty()) add("an ingredient")
                    if (name.isBlank()) add("a name")
                }
                Hint(
                    if (missing.isEmpty()) "Check the total weight."
                    else "Still needed: " + missing.joinToString() + "."
                )
            }
            Action("Save recipe", ready != null) {
                if (original.skipPhotoOffer != true && icon == null && !replace) offering = true else save(icon)
            }
        }
    }
}

private fun ingredientCount(parts: List<Portion>) =
    if (parts.size == 1) "1 ingredient" else parts.size.toString() + " ingredients"

/** Finds ingredients the way Add food finds foods. Added ones stay in the list with a tick. */
@Composable
private fun IngredientPicker(
    d: Diary,
    groups: FoodSearchGroups,
    query: String,
    parts: List<Portion>,
    excluded: Set<String>,
    kind: Int,
    selectKind: (Int) -> Unit,
    openQuantity: (Int, Food, Portion) -> Unit,
    add: (Food, Portion) -> Unit,
    remove: (Int) -> Unit,
    openNew: (Int) -> Unit,
) {
    if (query.isNotBlank()) {
        val nothing = groups.empty && !groups.loading
        if (nothing)
            Liner {
                TextButton({ openNew(1) }) { Text("New ingredient") }
                TextButton({ openNew(2) }) { Text("Scan label") }
            }
        GroupedFoodResults(groups, query) { f, _ ->
            val i = parts.indexOfFirst { it.food == f.key }
            val p = parts.getOrNull(i)?.let(f::offered) ?: d.suggestedPortion(f)
            FoodSearchRow(
                f,
                p,
                { openQuantity(i, f, p) },
                { if (i >= 0) remove(i) else add(f, p) },
                i >= 0,
                SearchRow(f).related(tokens(query)),
            )
        }
        if (!nothing) TextButton({ openNew(1) }) { Text("New ingredient") }
        return
    }
    if (parts.isNotEmpty())
        Panel {
            Heading("Ingredients")
            parts.forEachIndexed { i, p ->
                if (i > 0) HorizontalDivider()
                val f = d.food(p.food)
                key(i, p.food) {
                    SwipeRow(remove = { remove(i) }) {
                        FoodSearchRow(f, f.offered(p), { openQuantity(i, f, p) }, { remove(i) }, true)
                    }
                }
            }
        }
    Chips(listOf("Frequent", "Recent", "Recipes", "Favorites"), kind, flat = true, action = selectKind)
    var limit by remember(kind) { mutableIntStateOf(30) }
    val foods = remember(d, kind, excluded) { d.suggestions(null, "", kind).filter { it.key !in excluded } }
    val available = foods.filter { f -> parts.none { it.food == f.key } }
    if (available.isNotEmpty())
        Panel {
            available.take(limit).forEachIndexed { i, f ->
                if (i > 0) HorizontalDivider()
                val p = d.suggestedPortion(f)
                key(f.key) { FoodSearchRow(f, p, { openQuantity(-1, f, p) }, { add(f, p) }) }
            }
        }
    if (available.size > limit) TextButton({ limit += 30 }) { Text("Show more") }
    TextButton({ openNew(1) }) { Text("New ingredient") }
}
