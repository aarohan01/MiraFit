package dev.mirafit

import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.*
import java.time.LocalDate
import java.time.ZonedDateTime

/** The tabs at the bottom, by the place they have there. The plus between them is no tab. */
internal object Tabs {
    const val DIARY = 0
    const val KITCHEN = 1
    const val REPORTS = 2
    const val SETTINGS = 4

    val names = mapOf(DIARY to "Diary", KITCHEN to "Kitchen", REPORTS to "Reports", SETTINGS to "Settings")
}

// The pages that Settings doesn't lead to. The name of a page is also its title, unless it has a header of its own.
internal const val EDIT_ENTRY = "Edit entry"
internal const val REPLACE_FOOD = "Replace food"
internal const val RECIPE_PAGE = "Recipe"
internal const val FOOD_PAGE = "Food"
internal const val RECIPE_FORM = "Build recipe"
internal const val FOOD_FORM = "Food label"
internal const val SCAN_PAGE = "Scan"

/** What can lie over a tab or page. */
internal enum class Over(val whole: Boolean = false) {
    NEW_IN_KITCHEN,
    DESTINATION,

    /** These two fill the screen, so what lies below them is not drawn. */
    THEMES(true),
    ADD_FOOD(true),
    CALENDAR,
}

/** Where the app is, to see whether it is still there later. A tab without a page over it has an empty [page]. */
internal data class Spot(val tab: Int, val page: String, val date: LocalDate)

/** A page that lies under the one in view, and the food it shows. */
private data class PageBelow(val page: String, val food: Food?)

/** What fills the screen: a [tab], a [page] over it with the [food] that it is about, or what lies [over] both. */
internal data class Screen(val tab: Int, val page: String = "", val food: Food? = null, val over: Over? = null)

/** Logged foods of one day on their way to another day or meal. */
internal data class EntryTransfer(val entries: List<Entry>, val duplicate: Boolean)

/** How Add food opens. The number of the [time] tells one from the next, because each starts anew. */
internal data class Adding(val meal: Int = 0, val start: AddStart = AddStart.FOODS, val food: Food? = null, val time: Int = 0)

/**
 * How the page of an ingredient or a recipe opens. With [replace] it edits the saved one. What is filled in waits at
 * [draft], or else under the key of the food. A recipe can be made [from] logged foods, by their keys.
 */
internal data class FoodForm(
    val replace: Boolean = false,
    val scan: Boolean = false,
    val scanned: Scanned? = null,
    val draft: String? = null,
    val from: Set<String>? = null,
)

/**
 * Where the app is: the tab, the pages over it, what lies over those, and the day of the Diary. Every tab stays as it
 * was left while the app is open.
 */
@Stable
internal class AppPlace(today: LocalDate) {
    private var shownTab by mutableIntStateOf(Tabs.DIARY)
    var tab: Int
        get() = shownTab
        set(next) {
            if (next != shownTab) {
                came = From.BELOW
                unpick()
            }
            shownTab = next
        }

    /** Where the page in view came from. */
    var came by mutableStateOf(From.BELOW)
        private set

    var page by mutableStateOf("")
        private set

    /** The food that the page is about. */
    var food by mutableStateOf<Food?>(null)
        private set

    /** The line that the search in Settings opened this page for. */
    var sought by mutableStateOf<String?>(null)
        private set

    /** What is typed into the search of Settings. */
    var settingsSearch by mutableStateOf("")

    private var behind by mutableStateOf(emptyList<PageBelow>())
    var over by mutableStateOf<Over?>(null)
    var date by mutableStateOf(today)
        private set

    /** Whether the Diary slides to the day, as after a swipe. */
    var slides by mutableStateOf(false)
        private set

    /** The sum behind the daily goal stays open from day to day, and is closed when MiraFit is opened again. */
    var sumOpen by mutableStateOf(false)

    /** The keys of the foods that are selected in the Diary. Leaving the day ends that. */
    var picks by mutableStateOf(emptySet<String>())

    private var openedDay by mutableStateOf(today)

    val spot
        get() = Spot(tab, page, date)

    val screen
        get() = Screen(tab, page, food, over?.takeIf { it.whole })

    /** The screen that the way back leads to, or null when it leads out of MiraFit. */
    val below: Screen?
        get() = when {
            over?.whole == true -> Screen(tab, page, food)
            page != "" -> behind.lastOrNull().let { Screen(tab, it?.page.orEmpty(), it?.food) }
            tab != Tabs.DIARY -> Screen(Tabs.DIARY)
            else -> null
        }

    val kitchen = KitchenPlace()
    val reports = ReportPlace()
    private val scrolls = mutableMapOf<Any, ScrollState>()
    private val fills = mutableMapOf<LocalDate, MutableMap<String, Float>>()

    /** How full the bars of a [day] were when they were last in view. */
    fun fills(day: LocalDate): MutableMap<String, Float> = fills.getOrPut(day) { mutableMapOf() }

    /** The logged food that is being changed. */
    var entry by mutableStateOf<Entry?>(null)
        private set

    var transfer by mutableStateOf<EntryTransfer?>(null)
        private set

    var adding by mutableStateOf(Adding())
        private set

    var form by mutableStateOf(FoodForm())
        private set

    /** Whether the page changes an ingredient that is saved already. */
    val editsIngredient
        get() = page == FOOD_FORM && form.replace && food != null

    /** The foods that are about to go from Kitchen, once that is confirmed. */
    var deleting by mutableStateOf(emptyList<Food>())

    /** Ends selecting, in the Diary and in Kitchen. */
    fun unpick() {
        picks = emptySet()
        kitchen.picks = emptySet()
    }

    fun open(next: String, food: Food? = null, sought: String? = null) {
        unpick()
        behind = behind + PageBelow(page, this.food)
        came = From.DEEPER
        page = next
        this.food = food
        this.sought = sought
        scrolls.remove(next)
    }

    /** One page back, to the one that this page was opened from. */
    fun back() {
        val last = behind.lastOrNull()
        behind = behind.dropLast(1)
        sought = null
        came = From.BACK
        page = last?.page.orEmpty()
        food = last?.food
    }

    /** All the way back to the tab. */
    fun close() {
        behind = emptyList()
        sought = null
        if (page != "") came = From.BACK
        page = ""
        food = null
    }

    /** From the list of other foods back to the logged one, with [food] in its place. */
    fun replaceWith(food: Food) {
        back()
        this.food = food
    }

    /** Back then leads to the tab, whatever this page was opened from. */
    fun forgetBehind() {
        behind = emptyList()
    }

    fun dismiss() {
        if (over?.whole == true) came = From.UNDER
        over = null
        transfer = null
    }

    fun selectDate(day: LocalDate, slide: Boolean = false) {
        if (day == date) return
        slides = slide
        date = day
        picks = emptySet()
    }

    /** A Diary left open on today moves on at midnight, so new food is logged on the right day. */
    fun newDay(today: LocalDate) {
        if (today == openedDay || over != null || page.isNotEmpty() || picks.isNotEmpty()) return
        if (date == openedDay) selectDate(today)
        openedDay = today
    }

    /** How far the page of the [screen] is scrolled, or the tab without one. */
    fun scroll(screen: Screen): ScrollState =
        scrolls.getOrPut(if (screen.page == "") "" to screen.tab else screen.page) { ScrollState(0) }

    /** How far [tab] was scrolled when it was last in view. */
    fun scrollOf(tab: Int): ScrollState? = if (tab == Tabs.KITCHEN) kitchen.scroll else scrolls["" to tab]

    /** Opens the tab at its top instead of where it was left. */
    fun openAtTop(tab: Int) {
        scrolls.remove("" to tab)
        this.tab = tab
    }

    fun openReports(choose: ReportPlace.() -> Unit) {
        reports.choose()
        openAtTop(Tabs.REPORTS)
    }

    /** Opens Add food for [meal], or for the one that fits the [hour] when that is hidden or not given. */
    fun add(d: Diary, hour: Int, meal: Int? = null, start: AddStart = AddStart.FOODS, food: Food? = null) {
        val shown = meal?.takeIf { it in d.categories.indices && it !in d.hidden }
        adding = Adding(shown ?: d.mealAt(hour), start, food, adding.time + 1)
        over = Over.ADD_FOOD
        picks = emptySet()
    }

    fun editEntry(entry: Entry, food: Food) {
        this.entry = entry
        open(EDIT_ENTRY, food)
    }

    fun move(entries: List<Entry>, duplicate: Boolean) {
        transfer = EntryTransfer(entries, duplicate)
        over = Over.DESTINATION
    }

    /** Opens an empty recipe, or the one that waits at [draft]. */
    fun newRecipe(draft: String = newDraftKey(), from: Set<String>? = null) = openForm(RECIPE_FORM, null, FoodForm(draft = draft, from = from))

    fun newIngredient(scanned: Scanned? = null) =
        openForm(FOOD_FORM, scanned?.food, FoodForm(scan = scanned?.label == true, scanned = scanned, draft = newDraftKey()))

    /** Opens the saved [food] to edit it, or a copy of it. */
    fun editFood(food: Food, copy: Boolean) = openForm(if (food.recipe) RECIPE_FORM else FOOD_FORM, food, FoodForm(replace = !copy))

    /** The recipe on the form was saved again under another key, because one of its ingredients was changed there. */
    fun recipeIsNow(food: Food) {
        if (page == RECIPE_FORM) this.food = food
    }

    /** Goes on with a recipe that was left without saving. */
    fun continueDraft(draft: UnsavedRecipe) = openForm(RECIPE_FORM, draft.base, FoodForm(replace = draft.replace, draft = draft.key))

    /** The same for an ingredient. */
    fun continueDraft(left: UnsavedIngredient) =
        openForm(FOOD_FORM, left.base, FoodForm(replace = left.draft.replace, scanned = left.draft.scanned, draft = left.key))

    private fun openForm(page: String, food: Food?, form: FoodForm) {
        over = null
        this.form = form
        open(page, food)
    }

    /** Goes to what a tap on a widget asks for. */
    fun show(tap: WidgetTap.Open, d: Diary, now: ZonedDateTime) {
        dismiss()
        close()
        unpick()
        val today = now.toLocalDate()
        when (tap.place) {
            Shortcut.ACTIVITY -> openReports { openWeek(today, today) }
            Shortcut.WEEK -> openReports { openCalories() }
            Shortcut.WEIGHT -> openReports { openWeight(d.activeWeightGoal(today) != null) }
            else -> {
                tab = Tabs.DIARY
                selectDate(today)
                tap.place.start?.let { add(d, now.hour, tap.meal, it) }
            }
        }
    }

    internal companion object {
        /** Everything but the choices in Kitchen and Reports, and how far the pages were scrolled. */
        private class Kept(
            val tab: Int,
            val page: String,
            val food: Food?,
            val behind: List<PageBelow>,
            val over: Over?,
            val date: String,
            val openedDay: String,
            val entry: Entry?,
            val transfer: EntryTransfer?,
            val adding: Adding,
            val form: FoodForm,
            val picks: Set<String>,
        )

        /** What each page and what lies over it can't be shown without. */
        private val AppPlace.whole: Boolean
            get() = shows(page, food) && behind.all { shows(it.page, it.food) } && (over != Over.DESTINATION || transfer != null)

        private fun AppPlace.shows(page: String, food: Food?) =
            when (page) {
                EDIT_ENTRY, REPLACE_FOOD -> entry != null && food != null
                RECIPE_PAGE, FOOD_PAGE -> food != null
                else -> true
            }

        /** Lets Android keep the place. When nothing was open, MiraFit starts on [today] on the next day. */
        fun saver(today: () -> LocalDate) =
            keptAs<AppPlace, Kept>(
                Kept::class.java,
                { Kept(it.tab, it.page, it.food, it.behind, it.over, "${it.date}", "${it.openedDay}", it.entry, it.transfer, it.adding, it.form, it.picks) },
            ) { kept ->
                AppPlace(LocalDate.parse(kept.openedDay)).apply {
                    tab = kept.tab
                    page = kept.page
                    food = kept.food
                    behind = kept.behind
                    over = kept.over
                    date = LocalDate.parse(kept.date)
                    entry = kept.entry
                    transfer = kept.transfer
                    adding = kept.adding
                    form = kept.form
                    picks = kept.picks
                }.takeIf { it.whole && (it.openedDay == today() || it.page != "" || it.over != null) }
            }
    }
}
