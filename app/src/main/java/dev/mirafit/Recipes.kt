package dev.mirafit

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlin.math.*

/** Where Kitchen was left. Coming back from a food's page or another tab finds it like that again. */
@Stable
class KitchenPlace {
    var section by mutableIntStateOf(0)
        private set

    var search by mutableStateOf("")
    var usda by mutableStateOf("")
    var limit by mutableIntStateOf(PAGE)
        private set

    val scroll = ScrollState(0)

    /** The list that [scroll] belongs to. */
    private var listed: Any = listOf(0, "", "")

    fun open(next: Int) {
        section = next
        search = ""
    }

    fun more() {
        limit += PAGE
    }

    /** Another list starts at its top. */
    @Composable
    fun Watch() {
        LaunchedEffect(section, search, usda) {
            val list = listOf(section, search, usda)
            if (list == listed) return@LaunchedEffect
            listed = list
            limit = PAGE
            scroll.scrollTo(0)
        }
    }

    private companion object {
        const val PAGE = 40
    }
}

/** The three dots of a food in Kitchen, with the same choices for recipes and ingredients. */
@Composable
private fun FoodActions(recipe: Food, edit: (Food, Boolean) -> Unit, delete: () -> Unit) {
    var expanded by remember(recipe.key) { mutableStateOf(false) }
    Box {
        IconButton({ expanded = true }, Modifier.size(36.dp, 44.dp)) {
            Icon(Icons.Default.MoreVert, "Actions for " + recipe.name, Modifier.size(20.dp))
        }
        DropdownMenu(expanded, { expanded = false }) {
            DropdownMenuItem({ Text("Edit") }, { expanded = false; edit(recipe, false) })
            DropdownMenuItem({ Text("Copy") }, { expanded = false; edit(recipe, true) })
            DropdownMenuItem({ Text("Delete", color = MaterialTheme.colorScheme.error) }, { expanded = false; delete() })
        }
    }
}

/** The heart and the menu. */
@Composable
private fun KitchenActions(
    d: Diary,
    f: Food,
    save: (Diary) -> Unit,
    edit: (Food, Boolean) -> Unit,
    delete: (Food) -> Unit,
    modifier: Modifier = Modifier,
) {
    val favorite = f.key in d.favorites
    val c = MaterialTheme.colorScheme
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        IconButton({ save(d.copy(favorites = d.favorites.toggle(f.key))) }, Modifier.size(40.dp)) {
            Icon(
                if (favorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                "Favorite " + f.name,
                Modifier.size(19.dp),
                if (favorite) c.primary else c.onSurfaceVariant,
            )
        }
        FoodActions(f, edit) { delete(f) }
    }
}

/** The saved recipes and ingredients. [delete] asks first, however it was reached. */
@Composable
fun Kitchen(
    d: Diary,
    save: (Diary) -> Unit,
    view: (Food) -> Unit,
    create: (Boolean) -> Unit,
    edit: (Food, Boolean) -> Unit,
    delete: (Food) -> Unit,
    place: KitchenPlace,
    keyboardVisible: Boolean = false,
    continueDraft: (UnsavedRecipe) -> Unit = {},
) {
    val section = place.section
    val search = place.search
    place.Watch()
    val global = search.isNotBlank() && section != 3
    val notice = remember { RemovalNotice() }
    notice.Watch()
    Column(
        Modifier.fillMaxSize().padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (!keyboardVisible)
            Chips(
                listOf("Recipes", "Foods", "Favorites", "USDA search"),
                if (global) -1 else section,
                flat = true,
                action = place::open,
            )
        if (section == 3) {
            Lookup(d, place, save, view)
            return@Column
        }
        InlineSearch(search, { place.search = it }, label = "Search your kitchen")
        Column(
            Modifier.weight(1f)
                .fillMaxWidth()
                .verticalScroll(place.scroll)
                .semantics { testTag = "kitchen results" }
                .padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (global) {
                val groups = sharedFoodSearch(d.foods, search)
                GroupedFoodResults(groups, search) { f, saved ->
                    if (saved) {
                        SwipeRow(remove = { delete(f) }, asks = true) {
                            CatalogSearchRow(f, { view(f) }) {
                                KitchenActions(d, f, save, edit, delete, Modifier.overhang(Edge.END, 16.dp))
                            }
                        }
                    } else {
                        CatalogSearchRow(f, { view(f) }) { SaveCatalogFood(d, f, save) }
                    }
                }
                TextAction({ create(true) }) { Text("Scan a missing ingredient") }
                return@Column
            }
            val results =
                remember(d, section, search) {
                    d.foods
                        .asReversed()
                        .filter {
                            !it.deleted &&
                                (global ||
                                    when (section) {
                                        0 -> it.recipe
                                        1 -> !it.recipe && !it.catalogOnly
                                        else -> it.key in d.favorites
                                    })
                        }
                        .matched(search)
                }
            if (section == 0) UnsavedRecipes(d, notice, continueDraft)
            if (results.isEmpty()) Hint("No matching items")
            results.take(place.limit).forEach { f ->
                key(f.key) {
                    SwipeRow(remove = { delete(f) }, asks = true) {
                        Row(
                            // The dots have empty space of their own at the end.
                            Modifier.padding(start = 16.dp, top = 9.dp, bottom = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                Modifier.weight(1f).clickable { view(f) },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Artwork(f)
                                val p = f.standard()
                                val n = p.of(f)
                                Column(Modifier.weight(1f)) {
                                    FoodName(f)
                                    Text(
                                        p.label() +
                                            " · " +
                                            (if (f.recipe) ""
                                            else kcalText(n.kcal) + " · ") +
                                            grams(n.protein) +
                                            " protein",
                                        fontSize = 13.sp,
                                        lineHeight = 17.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (f.recipe)
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(
                                            whole(n.kcal),
                                            fontWeight = FontWeight.Bold,
                                        )
                                        Hint("kcal")
                                    }
                            }
                            // The same gap on both sides of the heart.
                            if (f.recipe) Spacer(Modifier.width(14.dp))
                            KitchenActions(d, f, save, edit, delete)
                        }
                    }
                }
            }
            if (results.size > place.limit) TextAction(place::more) { Text("Show more") }
        }
        if (notice.showing) notice.Host()
    }
}

/** Recipes that were changed and left without saving, so they are not lost from sight. */
@Composable
private fun UnsavedRecipes(d: Diary, notice: RemovalNotice, open: (UnsavedRecipe) -> Unit) {
    val c = LocalContext.current
    var changes by remember { mutableIntStateOf(0) }
    val drafts = remember(d, changes) { unsavedRecipes(c, d) }
    fun remove(item: UnsavedRecipe) {
        clearDraft(c, item.key)
        changes++
        notice.show("Unsaved recipe deleted") {
            writeDraft(c, item.key, item.draft)
            changes++
        }
    }
    if (drafts.isEmpty()) return
    Panel {
        Text("Not saved yet", fontWeight = FontWeight.Bold)
        drafts.forEach { item ->
            key(item.key) {
                val count = item.draft.parts.size
                SwipeRow(remove = { remove(item) }) {
                    Liner {
                        Column(Modifier.weight(1f)) {
                            Text(item.draft.name.ifBlank { "New recipe" })
                            Hint(
                                (if (item.replace) "Changes to a saved recipe" else "New recipe") + " · " +
                                    if (count == 1) "1 ingredient" else "$count ingredients"
                            )
                        }
                        TextAction({ open(item) }, edge = Edge.END) { Text("Continue") }
                    }
                }
            }
        }
    }
}

@Composable
fun Breakdown(d: Diary, f: Food, scale: Double, depth: Int = 0) {
    d.breakdown(f, scale).forEachIndexed { i, e ->
        key(f.key, i) {
            var expanded by remember { mutableStateOf(false) }
            val child = e.food
            Column(
                Modifier.fillMaxWidth()
                    .then(
                        if (child.recipe) Modifier.clickable { expanded = !expanded } else Modifier
                    )
                    .padding(vertical = 6.dp)
            ) {
                Liner {
                    if (depth < 2) Artwork(child)
                    Column(Modifier.weight(1f)) {
                        FoodName(child, size = 14)
                        Hint(
                            child.offered(e.portion).label() +
                                " · " +
                                (e.share * 100).roundToInt() +
                                "% of calories"
                        )
                    }
                    Text(kcalText(e.kcal), fontSize = 13.sp)
                    if (child.recipe)
                        Icon(
                            if (expanded) Icons.Default.KeyboardArrowUp
                            else Icons.Default.KeyboardArrowDown,
                            if (expanded) "Collapse " + child.name else "Expand " + child.name,
                            Modifier.size(18.dp),
                        )
                }
                Box(
                    Modifier.padding(top = 7.dp)
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(BarShape)
                        .background(MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Box(
                        Modifier.fillMaxHeight()
                            .fillMaxWidth(e.share.toFloat().coerceIn(0f, 1f))
                            .background(intakeColor(Intake.OPEN))
                    )
                }
            }
            if (expanded)
                Column(Modifier.padding(start = if (depth < 3) 12.dp else 0.dp)) {
                    Breakdown(d, child, e.scale, depth + 1)
                }
        }
    }
}

/**
 * [icon] saves a new icon for this food, and [change] saves its units. Both are null for foods that were never
 * saved, and [remove] is null for foods that are not in the Kitchen.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Detail(
    d: Diary,
    f: Food,
    log: () -> Unit,
    edit: (Boolean) -> Unit,
    remove: (() -> Unit)?,
    icon: ((String?) -> Unit)? = null,
    guard: LeaveGuard? = null,
    change: ((Food) -> Unit)? = null,
) {
    val p = f.standard()
    val n = p.of(f)
    val choosePicture = icon?.let { rememberIconSheet(f.icon, remember(f.name, f.recipe) { foodIcon(f) }, it) }
    Liner {
        if (choosePicture == null) Artwork(f, 75)
        else Box(Modifier.changesPicture(choosePicture)) { Artwork(f, 75) }
        Box(Modifier.weight(1f)) { FoodName(f, size = 22) }
    }
    Panel {
        Liner {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Hint(
                    "Nutrition for " + p.label() +
                        (p.gramsOf(f)?.takeIf { p.unit != "g" }?.let {
                            // The weight of a unit with nutrition of its own is worked out from calories.
                            if (f.servings == null) " · " + it.shown() + " g" else " · about " + whole(it) + " g"
                        } ?: "")
                )
                Heading(kcalText(n.kcal))
            }
            // A recipe is edited at its ingredients. Foods that are not in Kitchen can only be copied.
            if (!f.recipe && remove != null) TextAction({ edit(false) }, edge = Edge.END) { Text("Edit") }
        }
        val amounts = n.text().amounts.map { (nutrient, amount) -> nutrient.title to amount }
        // Two columns, or one when large text would break them.
        val columns = if (LocalDensity.current.fontScale > 1.2f) 1 else 2
        amounts.chunked(columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                row.forEach { (name, amount) -> Box(Modifier.weight(1f)) { NameAndValue(name, amount) } }
            }
        }
    }
    Action("Log portion", click = log)
    if (f.recipe) {
        Liner {
            Column(Modifier.weight(1f)) {
                Heading("Ingredients")
                Hint(
                    f.units["g"].let { weight ->
                        if (weight == null) "Together " + kcalText(f.n.kcal)
                        else "Makes " + (if (f.weightIsEstimated) "about " + whole(weight) else weight.shown()) +
                            " g · " + kcalText(f.n.kcal)
                    }
                )
            }
            TextAction({ edit(false) }, edge = Edge.END) { Text("Edit") }
        }
        Panel { Breakdown(d, f, 1.0) }
    } else {
        val c = LocalContext.current
        val drafts = remember(d) { unsavedRecipes(c, d).flatMap { it.draft.parts } }
        FoodUnits(
            f,
            { own -> d.uses(f.key, own.unit) || drafts.any { it.food == f.key && sameKind(it.unit, own.unit) } },
            guard,
            change,
        )
        Hint(f.note)
    }
    // Large text moves the last choice to a line of its own, so they all start at the left then.
    val large = LocalDensity.current.fontScale > 1.2f
    FlowRow(Modifier.fillMaxWidth(), if (large) Arrangement.spacedBy(12.dp) else Arrangement.SpaceBetween) {
        TextAction({ edit(true) }) { Text("Copy") }
        if (choosePicture != null)
            TextAction(choosePicture, edge = if (large) Edge.START else null) { Text("Change picture") }
        if (remove != null)
            TextAction(remove, edge = if (large) Edge.START else Edge.END) {
                Text(if (f.recipe) "Delete recipe" else "Delete ingredient", color = MaterialTheme.colorScheme.error)
            }
    }
}
