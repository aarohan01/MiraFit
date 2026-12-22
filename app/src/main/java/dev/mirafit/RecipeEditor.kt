package dev.mirafit

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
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
import kotlin.math.roundToInt

data class RecipeDraft(
    val name: String,
    val count: String,
    val weight: String,
    val parts: List<Portion>,
    val foods: List<Food>,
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
            shape = RoundedCornerShape(10.dp),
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
    val resetName = base?.let { if (replace) it.name else it.name + " copy" } ?: ""
    var name by remember(k) { mutableStateOf(initial?.name ?: resetName) }
    var count by
        remember(k) { mutableStateOf(initial?.count ?: base?.units?.values?.first()?.f() ?: "1") }
    var weight by
        remember(k) { mutableStateOf(initial?.weight ?: base?.units?.get("g")?.f() ?: "") }
    var parts by remember(k) { mutableStateOf(initial?.parts ?: base?.parts.orEmpty()) }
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
    var nested by remember { mutableIntStateOf(0) }
    var editing by remember { mutableStateOf<Pair<Food, Portion>?>(null) }
    var editIndex by remember { mutableIntStateOf(-1) }
    var discard by remember { mutableStateOf(false) }
    var showYield by remember { mutableStateOf(false) }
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
    val draft = RecipeDraft(name, count, weight, parts, staged.values.toList())
    LaunchedEffect(draft) { writeDraft(c, k, draft) }
    BackHandler(nested != 0 || editing != null || search) {
        if (editing != null) editing = null else if (nested != 0) nested = 0 else endSearch()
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
    if (nested != 0) {
        Column(
            Modifier.fillMaxSize().enterMotion("ingredient"),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Liner {
                IconButton({ nested = 0 }) {
                    Icon(Icons.Default.ArrowBack, "Cancel new ingredient")
                }
                Heading("New ingredient")
            }
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FoodEditor(null, nested == 2, original.foods) { f ->
                    persist(f) {
                        add(f, f.standard())
                        nested = 0
                        endSearch()
                    }
                }
            }
        }
        return
    }
    val estimated = runCatching { d.estimatedWeight(parts) }.getOrNull()
    val servings = count.toDoubleOrNull()
    val ready =
        runCatching {
                require(parts.isNotEmpty() && name.isNotBlank() && servings != null)
                val mass = if (weight.isBlank()) estimated else weight.toDouble()
                d.recipe(name, parts, servings!!, "serving", mass).let {
                    if (weight.isBlank() && mass != null)
                        it.copy(note = "Saved recipe · estimated ingredient weight")
                    else it
                }
            }
            .getOrNull()
    val per =
        runCatching {
                parts.map { d.calc(it) }.total() *
                    (1.0 / (servings?.takeIf { it.positive() } ?: 1.0))
            }
            .getOrNull()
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
    if (showYield)
        AlertDialog(
            onDismissRequest = { showYield = false },
            title = { Text("Servings & weight") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Input("Number of servings", count, true) { count = it }
                    Input("Finished edible grams (optional)", weight, true) { weight = it }
                    if (estimated != null)
                        Hint(
                            "Estimated ingredient weight: " +
                                estimated.f() +
                                " g. Actual cooked weight can differ."
                        )
                }
            },
            confirmButton = { TextButton({ showYield = false }) { Text("Done") } },
        )
    if (showMacros && per != null)
        AlertDialog(
            onDismissRequest = { showMacros = false },
            title = { Text("All nutrients") },
            text = { Nutrients(per, "Per serving") },
            confirmButton = { TextButton({ showMacros = false }) { Text("Done") } },
        )
    val excluded = parts.map { it.food }.toSet() + listOfNotNull(base?.key)
    val groups = sharedFoodSearch(d.foods, if (search) query else "", excluded)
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
                    true,
                    scan = { nested = 2 },
                )
                TextButton({ endSearch() }) { Text("Done") }
            }
        else
            Liner {
                IconButton(close) { Icon(Icons.Default.ArrowBack, "Back") }
                Text("Build recipe", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.weight(1f))
                TextButton({ discard = true }) { Text("Discard") }
            }
        key(search) {
            val scroll = rememberScrollState()
            LaunchedEffect(query) { if (search) scroll.scrollTo(0) }
            Column(
                Modifier.weight(1f).verticalScroll(scroll),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (search && query.isNotBlank()) {
                    GroupedFoodResults(
                        groups,
                        query,
                        "No new matches. Try another name or scan a label.",
                    ) { f, _ ->
                        val p = d.suggestedPortion(f)
                        FoodSearchRow(
                            f,
                            p,
                            {
                                editIndex = -1
                                editing = f to p
                            },
                            { add(f, p) },
                            related = SearchRow(f).related(tokens(query)),
                        )
                    }
                }
                val countLabel =
                    if (parts.size == 1) "1 ingredient" else parts.size.toString() + " ingredients"
                if (search) {
                    TextButton({ nested = 1 }) { Text("New ingredient") }
                    if (query.isNotBlank()) {
                        Hint(countLabel)
                        return@Column
                    }
                    if (name.isNotBlank()) Hint("Adding to " + name)
                } else {
                    Input(
                        "Name",
                        name,
                        textStyle =
                            MaterialTheme.typography.headlineSmall.copy(
                                fontWeight = FontWeight.Bold
                            ),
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
                    Hint(countLabel)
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
                                            else {
                                                editIndex = i
                                                editing = f to p
                                            }
                                        }
                                    ) {
                                        FoodName(f)
                                        Hint(
                                            (if (f.recipe) "Recipe · " else "") +
                                                d.calc(p).kcal.roundToInt() +
                                                " kcal"
                                        )
                                        if (f.recipe)
                                            Hint(
                                                if (expanded[f.key] == true) "Hide ingredients"
                                                else "View ingredients"
                                            )
                                    }
                                    PortionChip(p, f) {
                                        editIndex = i
                                        editing = f to p
                                    }
                                }
                            }
                        }
                        if (f.recipe && expanded[f.key] == true)
                            Breakdown(d, f, p.amount / f.units.getValue(p.unit) * p.edible / 100)
                    }
                }
                Panel {
                    Liner {
                        Column(Modifier.weight(1f).clickable { showYield = true }) {
                            Text("Servings & weight", fontWeight = FontWeight.Bold)
                            Hint(
                                count +
                                    (if (servings == 1.0) " serving · " else " servings · ") +
                                    if (weight.isNotBlank()) weight + " g finished"
                                    else
                                        estimated?.let { it.f() + " g estimated" }
                                            ?: "Weight optional"
                            )
                        }
                        IconButton({ showYield = true }) {
                            Icon(Icons.Default.KeyboardArrowRight, "Change yield")
                        }
                    }
                }
            }
        }
        notice.Host()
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
                            .clickable { search = true }
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Default.Search, null)
                        Spacer(Modifier.width(10.dp))
                        Text("Add ingredient")
                    }
                    IconButton({ nested = 2 }) { Glyph(R.drawable.ic_scan, "Scan label", 22) }
                }
            }
            if (per != null)
                Liner {
                    Column(Modifier.weight(1f)) {
                        Hint(if (servings == 1.0) "Recipe total" else "Per serving")
                        Text(
                            per.kcal.roundToInt().toString() + " kcal",
                            fontSize = 23.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            grams(per.knownProtein) + " protein",
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                        )
                        TextButton({ showMacros = true }) { Text("All nutrients") }
                    }
                }
            Action("Save recipe", ready != null) {
                submit(staged.values.toList(), ready!!) {
                    clearDraft(c, k)
                    close()
                }
            }
        }
    }
}
