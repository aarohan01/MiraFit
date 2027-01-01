package dev.mirafit

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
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

    /** Whether another list was opened from elsewhere, which starts at its top. */
    fun elsewhere() = listOf(section, search, usda) != listed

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

    internal companion object {
        const val PAGE = 40
    }
}

/** The heart and the menu. */
@Composable
private fun KitchenActions(
    d: Diary,
    f: Food,
    change: ((Diary) -> Diary) -> Unit,
    edit: (Food, Boolean) -> Unit,
    delete: (Food) -> Unit,
) {
    val favorite = f.key in d.favorites
    val c = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        // Its touch area reaches over the gap before it, and stops where the one of the dots begins.
        IconButton({ change { it.copy(favorites = it.favorites.toggle(f.key)) } }, Modifier.overhang(Edge.START, 8.dp, 5.dp).size(40.dp)) {
            Glyph(
                if (favorite) R.drawable.ic_heartfilled else R.drawable.ic_heart,
                "Favorite " + f.name,
                ROW_ICON,
                if (favorite) c.primary else c.onSurfaceVariant,
            )
        }
        FoodMenu(f.name, "Edit" to { edit(f, false) }, "Copy" to { edit(f, true) }) { delete(f) }
    }
}

/** The saved recipes and ingredients. [delete] asks first, however it was reached. */
@Composable
fun Kitchen(
    d: Diary,
    change: ((Diary) -> Diary) -> Unit,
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
    Column(Modifier.fillMaxSize().padding(top = 8.dp)) {
        Fold(!keyboardVisible) {
            Chips(
                listOf("Recipes", "Foods", "Favorites", "USDA search"),
                if (global) -1 else section,
                flat = true,
                action = place::open,
            )
            Spacer(Modifier.height(10.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (section == 3) {
                Lookup(d, place, change, view)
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
                                    KitchenActions(d, f, change, edit, delete)
                                }
                            }
                        } else {
                            CatalogSearchRow(f, { view(f) }) { SaveCatalogFood(d, f, change) }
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
                val arrives = rememberArrivals()
                results.take(place.limit).chunked(KitchenPlace.PAGE).forEachIndexed { page, foods ->
                    key(page) {
                        Fold(true, opened = page == 0 || remember { !arrives() }) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                foods.forEach { f -> key(f.key) { KitchenRow(d, f, section != 0, view, change, edit, delete) } }
                            }
                        }
                    }
                }
                if (results.size > place.limit) TextAction(place::more) { Text("Show more") }
            }
            if (notice.showing) notice.Host()
        }
    }
}

/** A saved food. All of its card opens it, except the heart and the dots on top. [marked] tells recipes from ingredients. */
@Composable
private fun KitchenRow(
    d: Diary,
    f: Food,
    marked: Boolean,
    view: (Food) -> Unit,
    change: ((Diary) -> Diary) -> Unit,
    edit: (Food, Boolean) -> Unit,
    delete: (Food) -> Unit,
) =
    SwipeRow(remove = { delete(f) }, asks = true) {
        val p = f.shownPortion()
        val n = p.of(f)
        FoodRow(
            f,
            p.label() + " · " + kcalText(n.kcal) + " · " + grams(n.protein) + " protein",
            Modifier.clip(CardShape).clickable { view(f) }.padding(horizontal = 16.dp, vertical = 9.dp),
            // The list of recipes says it already.
            marked,
        ) {
            KitchenActions(d, f, change, edit, delete)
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
        Heading("Not saved yet")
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
                        FoodName(child)
                        Hint(
                            child.offered(e.portion).label() +
                                " · " +
                                (e.share * 100).roundToInt() +
                                "% of calories"
                        )
                    }
                    Text(kcalText(e.kcal), fontSize = TextSize.SMALL)
                    if (child.recipe)
                        Unfolds(expanded, (if (expanded) "Collapse " else "Expand ") + child.name)
                }
                Box(
                    Modifier.padding(top = 7.dp)
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(BarShape)
                        .background(MaterialTheme.colorScheme.track)
                ) {
                    Box(
                        Modifier.fillMaxHeight()
                            .fillMaxWidth(e.share.toFloat().coerceIn(0f, 1f))
                            .background(intakeColor(Intake.OPEN))
                    )
                }
            }
            Fold(expanded, Modifier.padding(start = if (depth < 3) 12.dp else 0.dp)) {
                Breakdown(d, child, e.scale, depth + 1)
            }
        }
    }
}

/**
 * [icon] saves a new icon for this food. It is null for foods that were never saved, and [remove] is null for foods
 * that are not in the Kitchen.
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
) {
    val p = f.shownPortion()
    val label = p.shownLabel(f)
    val n = p.of(f)
    val choosePicture = icon?.let { rememberIconSheet(f.icon, remember(f.name, f.recipe) { foodIcon(f) }, it) }
    Liner {
        if (choosePicture == null) Artwork(f, 75)
        else Box(Modifier.changesPicture(choosePicture)) { Artwork(f, 75) }
        Box(Modifier.weight(1f)) { FoodName(f, title = true) }
    }
    Panel {
        Liner {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Hint(
                    "Nutrition for " + label +
                        (p.gramsOf(f)?.takeIf { p.unit != "g" && !label.endsWith(")") }?.let {
                            // The weight of a unit with nutrition of its own is worked out from calories.
                            if (f.servings == null) " · " + it.shown() + " g" else " · about " + whole(it) + " g"
                        } ?: "")
                )
                Text(kcalText(n.kcal), style = figure)
            }
            // A recipe is edited at its ingredients. Foods that are not in Kitchen can only be copied.
            if (!f.recipe && remove != null) TextAction({ edit(false) }, edge = Edge.END) { Text("Edit") }
        }
        OtherNames(f)
        NutrientList(n.text(), calories = false)
    }
    PageAction("Log portion", click = log)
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
        // Foods that are not in Kitchen can only be copied.
        FoodUnits(f, if (remove == null) null else ({ edit(false) }))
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
                Removes(if (f.recipe) "Delete recipe" else "Delete ingredient")
            }
    }
}
