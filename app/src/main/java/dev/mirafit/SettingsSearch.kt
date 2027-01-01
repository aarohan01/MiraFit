package dev.mirafit

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

// The search finds a setting by its name, by other words for it (settings-words.tsv), and by words that are close in
// meaning (settings-meaning.tsv, worked out beforehand by tools/settings-search/meaning.py). All of it is on the phone.

/** The lines that are called differently in the results than on their page. */
internal const val AUTOMATIC = "Automatic backups"
internal const val WHERE = "Where"
internal const val LIGHT_OR_DARK = "Light or dark"

/** Something that the search can open: a [page] of Settings, or the [line] on it. [under] says where that is. */
internal data class SettingPlace(
    val title: String,
    val page: String,
    val icon: Int,
    val under: String,
    val line: String? = title,
    /** The name in settings-words.tsv. */
    val known: String = title,
)

/** Everything in Settings that has a name, in the order of the pages, as it is for this diary. */
internal fun settingPlaces(d: Diary, today: LocalDate, automaticBackups: Boolean): List<SettingPlace> = buildList {
    fun page(name: String, icon: Int, group: String, vararg lines: String) {
        add(SettingPlace(name, name, icon, group, null))
        lines.forEach { add(SettingPlace(it, name, icon, name)) }
    }
    page(GOALS, R.drawable.ic_target, "Tracking", "Calorie goal")
    val plan = d.planFor(today)
    /** What belongs to the weight goal is on its page, or starts with the choice By weight. */
    fun weight(title: String, line: String? = title, known: String = title) =
        if (plan.goal == null) add(SettingPlace(title, PLAN, R.drawable.ic_target, "$GOALS, $PLAN", line, known))
        else add(SettingPlace(title, GOALS, R.drawable.ic_target, "$GOALS, By weight", "Calorie goal", known))
    if (plan.goal == null) add(SettingPlace(PLAN, PLAN, R.drawable.ic_target, GOALS, null)) else weight(PLAN)
    if (plan.goal != null || plan.direction != Direction.KEEP) {
        weight("Target weight")
        weight("Reach it by")
        weight(if (plan.direction == Direction.GAIN) "Extra a day" else "Deficit a day", known = "Deficit a day")
        if (plan.goal == null && d.weightGoal != null) weight(OFF_THE_PLAN)
    }
    for (name in listOf("Steps", "Sleep", "Macros follow the calories", "Protein", "Carbs", "Fat", "Fiber", "What the colors mean"))
        add(SettingPlace(name, GOALS, R.drawable.ic_target, GOALS))
    add(SettingPlace(RESTING, RESTING, R.drawable.ic_target, GOALS, null))
    for (name in listOf("Height", "Birth date", "Body fat")) add(SettingPlace(name, RESTING, R.drawable.ic_target, "$GOALS, $RESTING"))
    add(SettingPlace(BURNED, BURNED, R.drawable.ic_target, "$GOALS, $RESTING", null))
    add(SettingPlace("Add a workout", BURNED, R.drawable.ic_target, "$GOALS, $BURNED"))
    page(MEALS, R.drawable.ic_utensils, "Tracking", *d.categories.toTypedArray())
    page(HEALTH, R.drawable.ic_health, "Tracking", "Connection")
    add(SettingPlace("Manage permissions", HEALTH, R.drawable.ic_health, HEALTH, "Connection"))
    for (name in listOf("Manual entries", SAVE_READINGS, LOAD_READINGS)) add(SettingPlace(name, HEALTH, R.drawable.ic_health, HEALTH))
    for (name in sourcePages.keys) add(SettingPlace(name, name, R.drawable.ic_health, HEALTH, null))
    page(APPEARANCE, R.drawable.ic_palette, "App", LIGHT_OR_DARK, "Dark themes")
    fun themes(choices: List<Int>) = choices.forEach { add(SettingPlace(palettes[it].name, APPEARANCE, R.drawable.ic_palette, APPEARANCE)) }
    themes(darkThemes)
    add(SettingPlace("Light themes", APPEARANCE, R.drawable.ic_palette, APPEARANCE))
    themes(lightThemes)
    for (name in listOf("Corners", "Motion", "Vibration", "Choose photo from"))
        add(SettingPlace(name, APPEARANCE, R.drawable.ic_palette, APPEARANCE))
    page(DISPLAY, R.drawable.ic_notebooktext, "App", "Activity in the Diary", "Week strip", "Dates in Reports")
    page(BACKUP, R.drawable.ic_cloud, "Your data", AUTOMATIC)
    add(SettingPlace("Where backups go", BACKUP, R.drawable.ic_cloud, BACKUP, if (automaticBackups) WHERE else AUTOMATIC))
    for (name in listOf(SAVE_FILE, RESTORE, SPREADSHEET, ALL_DATA)) add(SettingPlace(name, BACKUP, R.drawable.ic_cloud, BACKUP))
    page(TRASH, R.drawable.ic_trash, "Your data")
    page(MIRA, R.drawable.ic_inbox, "Your data", OPEN_INBOX, OPEN_REQUEST, PASTE_REQUEST, SYNC_SHEETS)
    page(PRIVACY, R.drawable.ic_shield, "About", *privacy.map { it.first }.toTypedArray())
    page(VERSION, R.drawable.ic_info, "About")
}

/** Words of a question that say nothing about which setting is meant. */
private val fillers =
    ("a an the to of in on off for from with my me i is it do does how what where which can and or this that when make " +
            "change changing set setting settings turn switch choose edit stop start option options app mirafit phone")
        .split(' ').toSet()

private val gaps = Regex("[^\\p{L}\\p{M}\\p{Nd}'’]+")

/** The words of a search as they were typed, without fillers unless there is nothing else. */
internal fun searchTerms(query: String): List<String> {
    val all = query.lowercase(Locale.US).split(gaps).map { it.replace("'", "").replace("’", "") }.filter { it.isNotEmpty() }
    return all.filterNot { it in fillers }.ifEmpty { all }
}

/** The words of a name the way they are compared, so that "themes" finds "theme". */
private fun compared(text: String): List<String> =
    withoutAccents(text).lowercase(Locale.US).split(gaps).map(::simple).filter { it.isNotEmpty() }

private fun simple(word: String): String {
    val plain = withoutAccents(word).replace("'", "").replace("’", "")
    return if (plain.length > 3 && !plain.endsWith("ss")) plain.removeSuffix("s") else plain
}

/** What the search found: settings with the typed words in their [named] name or description, and [similar] ones. */
internal data class SettingHits(val named: List<SettingPlace> = emptyList(), val similar: List<SettingPlace> = emptyList())

/** Other words for the settings, and how close further words are to them. */
internal class SettingWords(words: Sequence<String>, meaning: Sequence<String>) {
    private val others = words.associate { it.substringBefore('\t') to compared(it.substringAfter('\t')) }
    private val close = mutableMapOf<String, Map<String, Float>>()

    init {
        var titles = emptyList<String>()
        for (line in meaning) {
            val parts = line.split('\t')
            if (titles.isEmpty()) titles = parts
            else
                close[parts[0]] = parts[1].split(' ').associate { hit ->
                    titles[hit.substringBefore(':').toInt()] to hit.substringAfter(':').toInt() / 100f
                }
        }
    }

    /** The settings that have words of their own here. */
    val titles
        get() = others.keys

    /** A setting that was searched for, with its words. */
    private inner class Row(val place: SettingPlace) {
        val title = compared(place.title)
        val more = others[place.known].orEmpty()
        val page = compared(place.under)

        fun titled(term: String) = title.any { it.startsWith(term) }

        /** One or two letters begin too many words, so there only the title counts, or the whole word. */
        fun has(term: String) = titled(term) || more.any { if (term.length < 3) it == term else it.startsWith(term) }
    }

    fun search(places: List<SettingPlace>, query: String): SettingHits {
        val typed = searchTerms(query)
        if (typed.isEmpty()) return SettingHits()
        val terms = typed.map(::simple)
        val rows = places.map(::Row)
        val whole = terms.joinToString(" ")
        val named =
            rows.filter { row -> terms.any(row::has) && terms.all { term -> row.has(term) || row.page.any { it.startsWith(term) } } }
                .sortedBy { row ->
                    when {
                        row.title.joinToString(" ").startsWith(whole) -> 0
                        terms.all(row::titled) -> 1
                        terms.any(row::titled) -> 2
                        else -> 3
                    }
                }
                .map { it.place }
        // A word that has to do with no setting at all doesn't count against the others.
        val telling = typed.indices.filter { i -> typed[i] in close || rows.any { it.has(terms[i]) } }
        val scores =
            rows.filter { it.place !in named && it.place.known in others }
                .map { row ->
                    row.place to telling.map { i ->
                        if (row.has(terms[i])) 1.0 else close[typed[i]]?.get(row.place.known)?.toDouble() ?: 0.0
                    }.average()
                }
                .filter { it.second >= if (named.isEmpty()) CLOSE else CLOSER }
                .sortedByDescending { it.second }
        val best = scores.firstOrNull()?.second ?: 0.0
        return SettingHits(named, scores.filter { it.second >= best * BESIDE }.take(MOST_SIMILAR).map { it.first })
    }

    companion object {
        private const val CLOSE = .5

        /** Beside settings with the word itself, only what is really close is worth a line. */
        private const val CLOSER = .6
        private const val BESIDE = .8
        private const val MOST_SIMILAR = 5

        @Volatile
        var read: SettingWords? = null
            private set

        fun of(c: Context): SettingWords =
            read ?: c.assets.open("settings-words.tsv").bufferedReader().useLines { words ->
                c.assets.open("settings-meaning.tsv").bufferedReader().useLines { meaning -> SettingWords(words, meaning) }
            }.also { read = it }
    }
}

/** What the search in Settings found for [query]. */
@Composable
internal fun SettingResults(places: List<SettingPlace>, query: String, open: (SettingPlace) -> Unit) {
    val c = LocalContext.current.applicationContext
    val words by produceState(SettingWords.read) { if (value == null) value = withContext(Dispatchers.IO) { SettingWords.of(c) } }
    val found = words ?: return
    val hits = remember(found, places, query) { found.search(places, query) }
    if (hits.named.isEmpty() && hits.similar.isEmpty()) Hint("No matching settings")
    Results(hits.named, open)
    if (hits.similar.isNotEmpty()) {
        GroupTitle("Similar")
        Results(hits.similar, open)
    }
}

@Composable
private fun Results(places: List<SettingPlace>, open: (SettingPlace) -> Unit) {
    if (places.isNotEmpty())
        ListCard(inset = BesideIcon) { places.forEach { add { SettingRow(it.title, it.under, it.icon) { open(it) } } } }
}

/** The line that was searched for, on the page that the search opened. */
internal val LocalSought = compositionLocalOf<String?> { null }

/** The page needs a moment to come in before it can scroll to a line. */
private const val COMES_IN = 250L

/** Lets the search in Settings find what is called [name]: the page scrolls to it, and it lights up for a moment. */
@Composable
internal fun Modifier.findable(name: String): Modifier {
    if (LocalSought.current != name) return this
    val here = remember { BringIntoViewRequester() }
    val around = with(LocalDensity.current) { 160.dp.toPx() }
    val color = MaterialTheme.colorScheme.primary
    var size by remember { mutableStateOf(IntSize.Zero) }
    var times by remember { mutableIntStateOf(0) }
    val glow = rememberGlow(times, FOUND_STAYS)
    LaunchedEffect(name) {
        delay(COMES_IN)
        // With some room above and below, so that it doesn't end up at the edge of the screen.
        here.bringIntoView(Rect(0f, -around, size.width.toFloat(), size.height + around))
        times++
    }
    return onSizeChanged { size = it }.bringIntoViewRequester(here).drawWithContent {
        drawContent()
        drawGlow(glow(), color)
    }
}
