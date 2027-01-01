package dev.mirafit

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

/** The recipe as it is filled in: a new one, or the changes to a saved one. It starts from [first]. */
@Stable
private class RecipeFields(first: RecipeDraft) {
    var name by mutableStateOf(first.name)
    var details by mutableStateOf(first.details.orEmpty())
    var others by mutableStateOf(first.others.orEmpty())

    /** Details and other names are extras. They are in sight as soon as one of them says something. */
    var more by mutableStateOf(details.isNotBlank() || others.isNotBlank())

    // Recipes used to be split into servings. A saved recipe keeps its own, for the meals logged with it.
    private val count = first.count
    var icon by mutableStateOf(first.icon)
    var weight by mutableStateOf(first.weight)
    var parts by mutableStateOf(first.parts)
        private set

    /** Foods of a catalog or a scan that are not in the diary before the recipe is saved. */
    private var staged by mutableStateOf(first.foods)
    val notice = RemovalNotice()

    fun draft() = RecipeDraft(name, count, weight, parts, foods(), icon, details, others)

    fun foods(): List<Food> = staged

    /** [d] with the foods that it doesn't have yet. */
    fun foodsWith(d: Diary): Diary = d.copy(foods = d.foods + staged.filter { s -> d.foods.none { it.key == s.key } })

    /** Keeps [f] for later when [d] doesn't have it, and adds it. A recipe can't be a part of its own [base]. */
    fun add(d: Diary, base: Food?, f: Food, p: Portion) {
        if (d.foods.none { it.key == f.key }) staged = staged.filter { it.key != f.key } + f
        if (parts.none { it.food == f.key } && f.key != base?.key) parts = parts + p
    }

    fun change(i: Int, p: Portion) {
        parts = parts.toMutableList().apply { set(i, p) }
    }

    fun remove(i: Int) {
        val p = parts.getOrNull(i) ?: return
        parts = parts.filterIndexed { j, _ -> j != i }
        notice.show("Ingredient removed") {
            if (parts.none { it.food == p.food })
                parts = parts.toMutableList().apply { add(i.coerceAtMost(size), p) }
        }
    }

    fun remove(p: Portion) = remove(parts.indexOf(p))

    /** Goes on with the ingredients as they are now in [d], after one of them was changed. */
    fun refresh(d: Diary) {
        parts = parts.map(d::latest)
        staged = staged.filter { f -> d.foods.none { it.key == f.key } }
    }

    /** What it all adds up to, with the foods of [d]. [base] is the recipe that this one started from. */
    fun sum(d: Diary, base: Food?): RecipeSum {
        val estimated = runCatching { d.estimatedWeight(parts) }.getOrNull()
        val mass = if (weight.isBlank()) estimated else weight.toDoubleOrNull()?.takeIf { it.positive() }
        val unit = base?.units?.keys?.first() ?: "serving"
        val food =
            runCatching {
                    require(parts.isNotEmpty() && name.isNotBlank() && (weight.isBlank() || mass != null))
                    d.recipe(recipeName(name, details), parts, count.toDoubleOrNull()?.takeIf { it.positive() } ?: 1.0, unit, mass)
                        .copy(icon = icon, otherNames = otherNames(others, name))
                        .let { if (weight.isBlank() && mass != null) it.withEstimatedNote() else it }
                }
                .getOrNull()
        return RecipeSum(estimated, mass, runCatching { parts.map { d.calc(it) }.total() }.getOrNull(), food)
    }
}

/** The weight that follows from the ingredients, the weight that counts, the nutrition, and the recipe once it can be saved. */
private class RecipeSum(val estimated: Double?, val mass: Double?, val total: Nutrition?, val food: Food?)

/** The amount of an ingredient while it is being set. A new one has no place in the list yet, so its [index] is -1. */
private class Quantity(val index: Int, val food: Food, val portion: Portion)

/** What the editor shows: the amount of an ingredient, a step to a new one, the search, or without them the recipe. */
private data class RecipePage(
    val searching: Boolean,
    val quantity: Quantity? = null,
    val step: NewIngredient.Step? = null,
)

/** The search for ingredients. It stays as it was left while another page covers it. */
@Stable
private class IngredientSearch {
    var open by mutableStateOf(false)
        private set

    var query by mutableStateOf("")
    var kind by mutableIntStateOf(0)

    /** Opening the search shows the keyboard. Coming back to it from another page does not. */
    var typing by mutableStateOf(false)
        private set

    fun start() {
        typing = true
        open = true
    }

    fun cover() {
        typing = false
    }

    fun end() {
        open = false
        query = ""
    }

    companion object {
        private class Kept(val open: Boolean, val query: String, val kind: Int)

        val saver =
            keptAs<IngredientSearch, Kept>(Kept::class.java, { Kept(it.open, it.query, it.kind) }) { kept ->
                IngredientSearch().apply {
                    open = kept.open
                    query = kept.query
                    kind = kept.kind
                }
            }
    }
}

/**
 * Builds a recipe, changes the saved [base] with [replace], or starts from a copy of it. Everything that is filled in is
 * kept as a draft until it is saved. [persist] saves a new ingredient, [edit] the changes to one, and [submit] the recipe
 * with the foods it needs. The draft can wait under a key of its own, [draftAt].
 */
@Composable
fun RecipeEditor(
    original: Diary,
    base: Food?,
    replace: Boolean,
    close: () -> Unit,
    persist: (Food, () -> Unit) -> Unit,
    edit: (Food, Food, (Diary) -> Unit) -> Unit = { _, _, _ -> },
    guard: LeaveGuard = remember { LeaveGuard() },
    draftAt: String? = null,
    submit: (Collection<Food>, Food, () -> Unit) -> Unit,
) {
    val c = LocalContext.current
    val k = remember(base?.key, replace, draftAt) { draftAt ?: draftKey(base, replace) }
    val formerKeys = remember(k) { formerDraftKeys(base, replace) }
    val start = remember(k) { startingDraft(base, replace) }
    val recipe = remember(k) {
        RecipeFields((listOf(k) + formerKeys).firstNotNullOfOrNull { readDraft(c, it, original) } ?: start)
    }
    val parts = recipe.parts
    val d = recipe.foodsWith(original)
    val search = rememberSaveable(saver = IngredientSearch.saver) { IngredientSearch() }
    val ingredient = rememberSaveable(saver = NewIngredient.saver) { NewIngredient() }
    var quantity by rememberSaveable(saver = keptOrNull(Quantity::class.java)) { mutableStateOf(null) }
    var discard by remember { mutableStateOf(false) }
    var weigh by remember { mutableStateOf(false) }
    var nutrients by remember { mutableStateOf(false) }
    // The recipes in the list whose ingredients are in sight.
    val expanded = remember { mutableStateMapOf<String, Boolean>() }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    fun stopTyping() {
        keyboard?.hide()
        focus.clearFocus(force = true)
    }
    fun endSearch() {
        stopTyping()
        search.end()
    }
    fun openQuantity(index: Int, f: Food, p: Portion) {
        search.cover()
        quantity = Quantity(index, f, f.offered(p))
    }
    fun editIngredient(f: Food) {
        stopTyping()
        search.cover()
        ingredient.edit(f)
    }
    fun scan() {
        search.cover()
        ingredient.scan()
    }
    fun newIngredient() {
        search.cover()
        ingredient.fillIn()
    }
    fun add(f: Food, p: Portion) = recipe.add(original, base, f, p)
    // A new recipe starts with its name, and Enter moves on to the ingredients.
    val nameField = remember(k) { FocusRequester() }
    StartTyping(nameField, base == null && recipe.name.isBlank())
    recipe.notice.Watch()
    val draft = recipe.draft()
    val unsaved = draft.differsFrom(start)
    LaunchedEffect(draft) {
        if (unsaved) writeDraft(c, k, draft) else clearDraft(c, k)
        formerKeys.forEach { clearDraft(c, it) }
    }
    guard.Question(
        if (ingredient.step == NewIngredient.Step.EDIT) "The changes have not been saved."
        else "The new ingredient has not been saved."
    )
    if (discard)
        DiscardDraft("Your saved ingredients are kept. Only unsaved recipe changes are discarded.", { discard = false }) {
            clearDraft(c, k)
            close()
        }
    val excluded = base?.let { if (replace) original.dependents(it.key) else setOf(it.key) }.orEmpty()
    val groups = sharedFoodSearch(d.foods, if (search.open) search.query else "", excluded)
    // Both start at their top whenever the search opens or closes.
    val scroll = remember(search.open) { ScrollState(0) }
    val found = remember(search.open) { ScrollState(0) }
    LaunchedEffect(search.query) { if (search.open) found.scrollTo(0) }
    val sum = recipe.sum(d, base)
    if (weigh) TotalWeight(recipe, sum.estimated) { weigh = false }
    if (nutrients && sum.total != null) AllNutrients(d, parts, sum.mass) { nutrients = false }
    BackSwipes(
        { RecipePage(search.open, quantity, ingredient.step) },
        {
            when {
                // A changed ingredient leads back to its amount, when it was opened from there.
                ingredient.step != null -> RecipePage(search.open, quantity).takeIf { !guard.filled }
                quantity != null -> RecipePage(search.open)
                search.open -> RecipePage(false)
                else -> null
            }
        },
        on = quantity != null || ingredient.step != null || search.open,
        back = {
            if (ingredient.step != null) guard.leave(ingredient::close)
            else if (quantity != null) quantity = null
            else endSearch()
        },
    ) { page ->
        val searching = page.searching
        // The recipe itself comes with its page. What lies over it comes and goes like a page of its own.
        val inner = page.step ?: if (page.quantity != null) "quantity" else "search".takeIf { searching }
        val way =
            rememberWay(inner, if (inner == null) 0 else if (inner == "search") 1 else if (inner == NewIngredient.Step.EDIT) 3 else 2, null)
        if (page.step == NewIngredient.Step.EDIT)
            Column(Modifier.fillMaxSize().enterMotion("edit", way)) {
                val editing = ingredient.editing ?: return@Column
                FoodEditor(editing, { guard.leave(ingredient::close) }, existing = original.foods, guard = guard, replace = true) { f ->
                    edit(editing, f) { now ->
                        recipe.refresh(now)
                        quantity = quantity?.let { q ->
                            val food = now.latest(q.food.key) ?: q.food
                            val p = q.portion.copy(food = food.key)
                            Quantity(q.index, food, if (p.unit in food.units) p else food.start())
                        }
                        ingredient.close()
                        stopTyping()
                    }
                }
            }
        else if (page.quantity != null)
            QuantityPage(page.quantity, recipe, way, ::add, { p ->
                quantity = Quantity(page.quantity.index, page.quantity.food, p)
                editIngredient(page.quantity.food)
            }) {
                quantity = null
            }
        else if (page.step == NewIngredient.Step.SCAN)
            Column(Modifier.fillMaxSize().enterMotion("scan", way)) {
                ScanPage(
                    d, ingredient::close,
                    fill = { ingredient.fillIn(it) },
                    action = "Add ingredient",
                    chosen = { f -> parts.firstOrNull { it.food == f.key }?.let(f::offered) ?: f.firstPortion() },
                ) { f, p ->
                    val i = recipe.parts.indexOfFirst { it.food == f.key }
                    if (i < 0) add(f, p) else recipe.change(i, p)
                    ingredient.close()
                    search.query = ""
                }
            }
        else if (page.step == NewIngredient.Step.FORM) {
            val scanned = ingredient.scanned
            Column(Modifier.fillMaxSize().enterMotion("ingredient", way)) {
                FoodEditor(
                    scanned?.food, { guard.leave(ingredient::close) }, scanned?.label == true, original.foods, guard,
                    backLabel = "Cancel new ingredient", scanned = scanned,
                ) { f ->
                    persist(f) {
                        add(f, f.start())
                        ingredient.close()
                        // The recipe or the search shows the new ingredient, whichever was open.
                        stopTyping()
                        search.query = ""
                    }
                }
            }
        } else
            Column(
                Modifier.fillMaxSize().padding(bottom = 8.dp).enterMotion(searching, way),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (searching)
                    Liner {
                        InlineSearch(
                            search.query,
                            { search.query = it },
                            Modifier.weight(1f),
                            "Add ingredient",
                            search.typing,
                            scan = ::scan,
                        )
                        Box(Modifier.besideField()) { TextAction({ endSearch() }, edge = Edge.END) { Text("Done") } }
                    }
                else
                    PageHeader("Build recipe", close, note = if (unsaved) "Draft, not saved yet" else null) {
                        TextAction({ discard = true }, edge = Edge.END) {
                            Removes("Discard")
                        }
                    }
                key(searching) {
                    Column(
                        Modifier.weight(1f).verticalScroll(if (searching) found else scroll),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (searching)
                            IngredientPicker(
                                d,
                                groups,
                                search.query,
                                parts,
                                excluded,
                                search.kind,
                                { search.kind = it },
                                ::openQuantity,
                                ::add,
                                ::editIngredient,
                                { recipe.remove(it) },
                                ::newIngredient,
                                ::scan,
                            )
                        else {
                            RecipeName(recipe, nameField, search::start)
                            RecipeIngredients(recipe, d, expanded, ::openQuantity)
                            RecipeWeight(recipe, start, sum.estimated) { weigh = true }
                        }
                    }
                }
                recipe.notice.Host()
                if (searching) {
                    if (parts.isNotEmpty() && sum.total != null) PickedSoFar(parts, sum.total, search)
                } else {
                    AddIngredientBar(search::start, ::scan)
                    if (sum.total != null) TotalLine(parts, sum.total, sum.mass) { nutrients = true }
                    if (sum.food == null) StillNeeded(recipe)
                    Action("Save recipe", sum.food != null) {
                        submit(recipe.foods(), sum.food!!) {
                            clearDraft(c, k)
                            close()
                        }
                    }
                }
            }
    }
}

/** The picture and the name, and below them what else can be said about the recipe. Enter ends in [addIngredient]. */
@Composable
private fun RecipeName(recipe: RecipeFields, nameField: FocusRequester, addIngredient: () -> Unit) =
    NameAndExtras(
        "Recipe name",
        recipe.name,
        { recipe.name = it },
        nameField,
        recipe.icon,
        remember(recipe.name) { foodIcon(recipe.name, true) },
        { recipe.icon = it },
        "Add details, other names or a picture",
        recipe.more,
        { recipe.more = true },
        entered = addIngredient,
    ) { first ->
        ExtraLine("Details, e.g. spicy, no sugar", "e.g. spicy, no sugar", recipe.details, first) { recipe.details = it }
        ExtraLine("Other names, e.g. masala chai", "e.g. masala chai", recipe.others, entered = addIngredient) { recipe.others = it }
    }

@Composable
internal fun DiscardDraft(text: String, close: () -> Unit, discard: () -> Unit) =
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Discard draft?") },
        text = { Text(text) },
        confirmButton = {
            DialogAction({
                close()
                discard()
            }) {
                Removes("Discard")
            }
        },
        dismissButton = { DialogAction(close) { Text("Cancel") } },
    )

/** The page for the amount of one ingredient. */
@Composable
private fun QuantityPage(quantity: Quantity, recipe: RecipeFields, way: From?, add: (Food, Portion) -> Unit, edit: (Portion) -> Unit, close: () -> Unit) {
    val index = quantity.index
    Column(
        Modifier.fillMaxSize().enterMotion("quantity", way),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        PageHeader("Set quantity", close, "Cancel quantity")
        val foot = remember { PageFoot() }
        CompositionLocalProvider(LocalPageFoot provides foot) {
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Panel {
                    PortionEditor(
                        quantity.food, quantity.portion, if (index < 0) "Add ingredient" else "Apply amount", open = true,
                        edit = edit.takeIf { !quantity.food.recipe },
                    ) { q ->
                        if (index < 0) add(quantity.food, q) else recipe.change(index, q)
                        close()
                    }
                    if (index >= 0)
                        TextAction({
                            recipe.remove(index)
                            close()
                        }) {
                            Removes("Remove ingredient")
                        }
                    TextAction(close) { Text("Cancel") }
                }
            }
        }
        foot.Show()
    }
}

@Composable
private fun TotalWeight(recipe: RecipeFields, estimated: Double?, close: () -> Unit) =
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Total weight") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val field = remember { FocusRequester() }
                Input(
                    "Finished food (g)",
                    recipe.weight,
                    true,
                    Modifier.fillMaxWidth().focusRequester(field),
                    enter = Enter.CLOSE,
                    entered = close,
                ) {
                    recipe.weight = it
                }
                StartTyping(field)
                Hint(
                    if (estimated != null)
                        "The ingredients weigh about " + whole(estimated) +
                            " g together, counting 1 mL as 1 g. Leave this empty to use that. " +
                            "Cooking changes the weight, so weigh the finished food for exact calories."
                    else if (recipe.parts.isEmpty()) "Add ingredients, and MiraFit adds up their weight."
                    else
                        "An ingredient has no weight, so MiraFit can’t add them up. Weigh the finished food to log it in grams. Without a weight you can log a part of the recipe, such as ½."
                )
            }
        },
        confirmButton = { DialogAction(close) { Text("Done") } },
    )

@Composable
private fun AllNutrients(d: Diary, parts: List<Portion>, mass: Double?, close: () -> Unit) =
    AlertDialog(
        onDismissRequest = close,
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
        confirmButton = { DialogAction(close) { Text("Done") } },
    )

private fun ingredientCount(parts: List<Portion>) =
    if (parts.size == 1) "1 ingredient" else parts.size.toString() + " ingredients"

/** The list of ingredients. A recipe in it can show its own ingredients, as in [expanded]. */
@Composable
private fun RecipeIngredients(
    recipe: RecipeFields,
    d: Diary,
    expanded: MutableMap<String, Boolean>,
    openQuantity: (Int, Food, Portion) -> Unit,
) {
    val parts = recipe.parts
    Liner {
        Box(Modifier.weight(1f)) { Heading("Ingredients") }
        Hint(ingredientCount(parts))
    }
    if (parts.isEmpty()) return Panel { Hint("No ingredients yet") }
    val arrives = rememberArrivals()
    RowCard(parts, { it.food }) { p ->
        val f = d.food(p.food)
        val open = f.recipe && expanded[f.key] == true
        fun change() = openQuantity(parts.indexOf(p), f, p)
        SwipeRow({ recipe.remove(p) }, "Remove", arrives = arrives()) {
            Row(
                Modifier.fillMaxWidth()
                    .clickable { if (f.recipe) expanded[f.key] = !open else change() }
                    .padding(LocalRowRoom.current),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Artwork(f)
                Column(Modifier.weight(1f)) {
                    FoodName(f)
                    Hint(kcalText(d.calc(p).kcal))
                    if (f.recipe) Hint(if (open) "Hide ingredients" else "View ingredients")
                }
                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    RecipeMark(f)
                    PortionChip(f.offered(p), f, click = ::change)
                }
            }
        }
        Fold(open, Modifier.padding(horizontal = 16.dp)) {
            Breakdown(d, f, p.amount / f.units.getValue(p.unit) * p.edible / 100)
            Spacer(Modifier.height(9.dp))
        }
    }
}

/** The total weight, and whether it is still right for the ingredients. [start] is what the recipe looked like before. */
@Composable
private fun RecipeWeight(recipe: RecipeFields, start: RecipeDraft, estimated: Double?, change: () -> Unit) {
    val weight = recipe.weight
    val parts = recipe.parts
    // The whole card changes the weight.
    Panel(Modifier.clip(CardShape).clickable(onClick = change)) {
        Liner {
            Column(Modifier.weight(1f)) {
                Heading("Total weight")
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
            LeadsOn()
        }
    }
}

/** What the recipe holds so far, below the search. */
@Composable
private fun PickedSoFar(parts: List<Portion>, total: Nutrition, search: IngredientSearch) =
    Column {
        Liner {
            Box(Modifier.weight(1f)) {
                Hint(ingredientCount(parts) + " · " + kcalText(total.kcal))
            }
            Text(grams(total.knownProtein) + " protein", fontWeight = FontWeight.Bold)
        }
        if (search.query.isNotBlank())
            TextAction({ search.query = "" }) { Text("Review ingredients") }
    }

@Composable
private fun AddIngredientBar(search: () -> Unit, scan: () -> Unit) =
    Surface(
        modifier = Modifier.fillMaxWidth().semantics { testTag = "recipe add ingredient bar" },
        shape = ControlShape,
        color = MaterialTheme.colorScheme.surface,
    ) {
        Liner {
            Row(
                Modifier.weight(1f)
                    .clip(ControlShape)
                    .clickable(onClick = search)
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Glyph(R.drawable.ic_search, size = 22)
                Spacer(Modifier.width(10.dp))
                Text("Add ingredient")
            }
            IconButton(scan) { Glyph(R.drawable.ic_scan, "Scan package", 22) }
        }
    }

@Composable
private fun TotalLine(parts: List<Portion>, total: Nutrition, mass: Double?, nutrients: () -> Unit) =
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f).alignByBaseline()) {
            Hint("Recipe total")
            Text(kcalText(total.kcal), style = figure)
            if (mass != null && parts.isNotEmpty())
                Hint(kcalText(total.kcal * 100 / mass) + " per 100 g")
        }
        Column(Modifier.alignByBaseline(), horizontalAlignment = Alignment.End) {
            Text(
                grams(total.knownProtein) + " protein",
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold,
            )
            TextAction(nutrients, edge = Edge.END) { Text("All nutrients") }
        }
    }

/** Why the recipe can't be saved yet. */
@Composable
private fun StillNeeded(recipe: RecipeFields) {
    val missing = buildList {
        if (recipe.parts.isEmpty()) add("an ingredient")
        if (recipe.name.isBlank()) add("a name")
    }
    Hint(
        if (missing.isEmpty()) "Check the total weight."
        else "Still needed: " + missing.joinToString() + "."
    )
}

/** What a long press on a row does. A recipe in the list is changed on its own page. */
private fun Food.editor(edit: (Food) -> Unit): (() -> Unit)? = if (recipe) null else ({ edit(this) })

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
    edit: (Food) -> Unit,
    remove: (Portion) -> Unit,
    newIngredient: () -> Unit,
    scan: () -> Unit,
) {
    val arrives = rememberArrivals()
    if (query.isNotBlank()) {
        val nothing = groups.empty && !groups.loading
        if (nothing)
            Liner {
                TextAction(newIngredient) { Text("New ingredient") }
                TextAction(scan) { Text("Scan package") }
            }
        GroupedFoodResults(groups, query) { f, _ ->
            val i = parts.indexOfFirst { it.food == f.key }
            val p = parts.getOrNull(i)?.let(f::offered) ?: f.start()
            FoodSearchRow(
                f,
                p,
                { openQuantity(i, f, p) },
                { if (i >= 0) remove(parts[i]) else add(f, p) },
                i >= 0,
                SearchRow(f).related(tokens(query)),
                edit = f.editor(edit),
            )
        }
        if (!nothing) TextAction(newIngredient) { Text("New ingredient") }
        return
    }
    if (parts.isNotEmpty())
        RowCard(parts, { it.food }, "Ingredients") { p ->
            val f = d.food(p.food)
            SwipeRow({ remove(p) }, "Remove", arrives = arrives()) {
                FoodSearchRow(f, f.offered(p), { openQuantity(parts.indexOf(p), f, p) }, { remove(p) }, true, edit = f.editor(edit))
            }
        }
    Chips(foodLists, kind, flat = true, action = selectKind)
    val foods = remember(d, kind, excluded) { d.suggestions(null, "", kind).filter { it.key !in excluded } }
    SuggestedFoods(foods.filter { f -> parts.none { it.food == f.key } }, kind) { f ->
        val p = f.start()
        FoodSearchRow(f, p, { openQuantity(-1, f, p) }, { add(f, p) }, edit = f.editor(edit))
    }
    TextAction(newIngredient) { Text("New ingredient") }
}
