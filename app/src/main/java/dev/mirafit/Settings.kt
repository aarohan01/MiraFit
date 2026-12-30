package dev.mirafit

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.*

/** The pages behind the lines of Settings. The names are their titles too. */
internal const val GOALS = "Goals"
internal const val PLAN = "Weight goal"
internal const val MEALS = "Meals"
internal const val HEALTH = "Health Connect"
internal const val APPEARANCE = "Appearance"
internal const val DISPLAY = "Diary and Reports"
internal const val BACKUP = "Backup"
internal const val MIRA = "Mira requests"
internal const val PRIVACY = "Privacy"
internal const val VERSION = "Version"

/** How long typing pauses before a value that can't be saved is marked, and how long the mark stays after leaving it. */
private const val PAUSE = 700L
private const val MARKED = 1500L

/**
 * A field that saves what is typed by itself, once that is done: on Enter, with a tap elsewhere, when the keyboard is
 * closed, and when the page or the app is left. [tidy] gives the text the way it is saved, or null for something that
 * can't be saved. That stays only while the cursor is in the field, then the [saved] text comes back.
 */
@Composable
internal fun SavedInput(
    label: String,
    saved: String,
    tidy: (String) -> String?,
    num: Boolean = false,
    m: Modifier = Modifier.fillMaxWidth(),
    look: FieldLook = FieldLook.LABELED,
    textStyle: TextStyle = LocalTextStyle.current,
    unit: String = "",
    enter: Enter = Enter.NEXT,
    typing: (String) -> Unit = {},
    save: (String) -> Unit,
) {
    val sign = LocalSaveSign.current
    var text by remember { mutableStateOf(saved) }
    // Typed since the last time it was handed over to be saved.
    var fresh by remember { mutableStateOf(false) }
    // Handed over, and not in the diary yet.
    var handed by remember { mutableStateOf<String?>(null) }
    var glows by remember { mutableIntStateOf(0) }
    var wrong by remember { mutableStateOf(false) }
    var refusals by remember { mutableIntStateOf(0) }
    // Without a sign when MiraFit goes to the background, where nobody would see it.
    val settle by rememberUpdatedState { quiet: Boolean ->
        val next = tidy(text)
        if (fresh && (next != null || !quiet)) {
            fresh = false
            if (next == null) {
                wrong = true
                refusals++
                sign.refuse(left = true)
            } else if (next == saved) {
                if (!quiet) {
                    glows++
                    sign.arrived(true)
                }
            } else {
                if (!quiet) {
                    handed = next
                    sign.expect()
                }
                save(next)
            }
        }
    }
    val me = remember { Typing { settle(false) } }
    LaunchedEffect(saved) {
        if (handed == saved) glows++
        handed = null
        // A value from elsewhere, such as a restored backup, replaces the text. The field's own value leaves it as typed.
        if (!fresh && tidy(text) != saved) text = saved
    }
    LaunchedEffect(text) {
        delay(PAUSE)
        if (fresh && tidy(text) == null) {
            wrong = true
            sign.refuse(left = false)
        }
    }
    LaunchedEffect(refusals) {
        if (refusals == 0) return@LaunchedEffect
        delay(MARKED)
        wrong = false
    }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { settle(true) }
    DisposableEffect(Unit) {
        onDispose {
            settle(false)
            if (sign.typing === me) sign.typing = null
        }
    }
    Input(
        label,
        text,
        num,
        m.onGloballyPositioned { me.place = it }.onFocusChanged {
            if (it.hasFocus) {
                sign.typing = me
                return@onFocusChanged
            }
            if (sign.typing === me) sign.typing = null
            settle(false)
            text = tidy(text) ?: saved
            typing(text)
        },
        textStyle = textStyle,
        enter = enter,
        look = look,
        unit = unit,
        wrong = wrong,
        glow = rememberGlow(glows),
    ) {
        text = it
        fresh = true
        wrong = false
        sign.forgetRefusal()
        typing(it)
    }
}

/** "today", "yesterday", or the date. */
internal fun LocalDate.recent(today: LocalDate): String =
    when (this) {
        today -> "today"
        today.minusDays(1) -> "yesterday"
        else -> shown()
    }

internal fun LocalDateTime.clock(): String = format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))

internal fun Diary.mealsText(): String {
    val shown = categories.indices.count { it !in hidden }
    val away = categories.size - shown
    return (if (shown == 1) "1 meal" else "$shown meals") + if (away > 0) ", $away hidden" else ""
}

internal fun Diary.displayText(): String =
    when (healthLayout) {
        DiaryHealthLayout.OFF -> "No Activity, "
        DiaryHealthLayout.GRID -> "Activity as a grid, "
        DiaryHealthLayout.COMPACT -> "Activity in a row, "
    } + reportDateStyle.label.lowercase() + " dates"

internal fun trashText(count: Int): String =
    if (count == 0) "Empty" else itemCount(count) + ", kept for $TRASH_DAYS days"

/** What the Backup line says, and whether it needs attention. */
internal fun BackupState.line(today: LocalDate): Pair<String, Boolean> =
    when {
        !automatic -> "Automatic backups are off" to true
        failed -> "The last backup failed" to true
        last == null -> "Waiting for the first backup" to false
        else -> "Backed up " + last.recent(today) to false
    }

/** The same, with what the diary itself knows: how much of it is missing from the last copy, and where the copies are. */
internal fun Diary.backupLine(state: BackupState, today: LocalDate): Pair<String, Boolean> {
    val line = state.line(today)
    return if (line.second) line else backupTrouble(state, today)?.let { it.text(state) to true } ?: line
}

internal fun healthText(access: HealthAccess, synced: LocalDateTime?, today: LocalDate): String {
    if (synced == null || !access.available || access.granted.isEmpty()) return access.label
    val time = if (synced.toLocalDate() == today) synced.clock() else synced.toLocalDate().recent(today)
    return access.label + ", synced " + time
}

/** The Settings tab: the search, and one line for each page, with how it stands now. */
@Composable
internal fun Settings(
    d: Diary,
    today: LocalDate,
    backup: BackupState,
    health: HealthAccess,
    synced: LocalDateTime?,
    place: AppPlace,
) {
    InlineSearch(place.settingsSearch, { place.settingsSearch = it }, label = "Search settings")
    if (place.settingsSearch.isBlank()) SettingsList(d, today, backup, health, synced) { place.open(it) }
    else
        SettingResults(remember(d, today, backup.automatic) { settingPlaces(d, today, backup.automatic) }, place.settingsSearch) {
            place.open(it.page, sought = it.line)
        }
}

@Composable
private fun SettingsList(
    d: Diary,
    today: LocalDate,
    backup: BackupState,
    health: HealthAccess,
    synced: LocalDateTime?,
    open: (String) -> Unit,
) {
    val c = LocalContext.current
    val look = LocalLook.current
    val palette = palettes[look.selected]
    GroupTitle("Tracking")
    ListCard(inset = BesideIcon) {
        add {
            SettingRow(GOALS, d.goalsText(today), R.drawable.ic_target) {
                open(GOALS)
            }
        }
        add { SettingRow(MEALS, d.mealsText(), R.drawable.ic_utensils) { open(MEALS) } }
        add { SettingRow(HEALTH, healthText(health, synced, today), R.drawable.ic_health) { open(HEALTH) } }
    }
    GroupTitle("App")
    ListCard(inset = BesideIcon) {
        add {
            SettingRow(
                APPEARANCE,
                palette.name + if (look.mode == FOLLOW_PHONE) ", follows the phone" else "",
                R.drawable.ic_palette,
                picture = {
                    ThemeThumbnail(palette)
                    Spacer(Modifier.width(12.dp))
                },
            ) {
                open(APPEARANCE)
            }
        }
        add { SettingRow(DISPLAY, d.displayText(), R.drawable.ic_notebooktext) { open(DISPLAY) } }
    }
    GroupTitle("Your data")
    ListCard(inset = BesideIcon) {
        add {
            val (state, warning) = d.backupLine(backup, today)
            SettingRow(BACKUP, state, R.drawable.ic_cloud, warning = warning) { open(BACKUP) }
        }
        add { SettingRow(TRASH, trashText(d.trashCount), R.drawable.ic_trash) { open(TRASH) } }
        if (BuildConfig.DEBUG) add { AgentPreviewSetting(open) }
        add { SettingRow(MIRA, "Meals sent to you by Mira", R.drawable.ic_inbox) { open(MIRA) } }
    }
    GroupTitle("About")
    ListCard(inset = BesideIcon) {
        add { SettingRow(PRIVACY, "What stays on this phone, and what can leave it", R.drawable.ic_shield) { open(PRIVACY) } }
        add {
            SettingRow(VERSION, remember { installedVersion(c, c.packageName) }, R.drawable.ic_info) { open(VERSION) }
        }
    }
}

/** The page behind Meals: their icons and names, and which ones the Diary shows. [tell] offers Undo for a change. */
@Composable
internal fun MealsPage(d: Diary, tell: (String, (Diary) -> Diary) -> Unit, change: ((Diary) -> Diary) -> Unit) {
    // The meals whose sheets are open. Once a meal is deleted, a place can belong to another one.
    var icon by rememberSaveable(d.categories.size) { mutableStateOf<Int?>(null) }
    var leaving by rememberSaveable(d.categories.size) { mutableStateOf<Int?>(null) }
    /** Deletes a meal of the diary as it is [seen] now. One with food first asks where that goes. */
    fun delete(seen: Diary, meal: Int, to: Int? = null) {
        if (to == null && seen.log.any { it.category == meal }) {
            leaving = meal
            return
        }
        val name = seen.categories[meal]
        tell(if (to == null) "$name deleted" else "$name deleted, food moved to " + seen.categories[to]) { now ->
            val place = now.placeOf(meal, seen) ?: return@tell now
            // A widget can log food at the same moment. It goes the same way as food in Trash.
            if (to == null) now.deleteMeal(place) else now.placeOf(to, seen)?.let { now.deleteMeal(place, it) } ?: now
        }
    }
    // Beside the picture of the meal, 38 dp wide.
    ListCard(inset = 66.dp) {
        d.categories.forEachIndexed { i, name ->
            add {
                // Each row holds what is typed and swiped in it. When a meal goes, the ones behind it have new places.
                key(if (i < BUILT_IN_MEALS) i else i to d.categories.size) {
                    val row = @Composable {
                        MealRow(d, i, name, { icon = i }) { edit -> change { now -> now.placeOf(i, d)?.let { edit(now, it) } ?: now } }
                    }
                    if (d.canDeleteMeal(i))
                        CompositionLocalProvider(LocalRowRoom provides PaddingValues(horizontal = 16.dp)) {
                            SwipeRow({ delete(d, i) }, asks = d.log.any { it.category == i }) { row() }
                        }
                    else row()
                }
            }
        }
        add { NewMeal(d) { name -> change { if (it.canNameMeal(name)) it.copy(categories = it.categories + name) else it } } }
    }
    CardNote(
        "Tap an icon or a name to change it. A meal that is switched off leaves the Diary, and its foods stay saved." +
            if (d.categories.size > BUILT_IN_MEALS) " Swipe a meal you added to the left to delete it." else ""
    )
    // While a sheet slides away, it still shows the meal that was just deleted.
    val last = remember { arrayOf(d) }
    if (icon != null || leaving != null) last[0] = d
    val shown = last[0]
    Passing(icon) { meal ->
        fun deleted() {
            icon = null
            delete(shown, meal)
        }
        MealLookSheet(shown, meal, { icon = null }, ::deleted, change)
    }
    Passing(leaving) { meal ->
        MoveMealSheet(shown, meal, { leaving = null }) { to ->
            leaving = null
            delete(shown, meal, to)
        }
    }
}

private val mealRow = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 5.dp, bottom = 5.dp)

@Composable
private fun MealRow(d: Diary, i: Int, name: String, openIcons: () -> Unit, change: (Diary.(place: Int) -> Diary) -> Unit) {
    var taken by remember { mutableStateOf(false) }
    val on = i !in d.hidden
    Row(Modifier.findable(name).then(mealRow), verticalAlignment = Alignment.CenterVertically) {
        MealBadge(d, i, Modifier.changesMealLook(name, openIcons))
        // The words stand 12 dp from the picture. The box around them shows while they are typed.
        Spacer(Modifier.width(2.dp))
        Column(Modifier.weight(1f)) {
            SavedInput(
                "Meal " + (i + 1),
                name,
                { typed -> typed.trim().takeIf { it == name || d.canNameMeal(it) } },
                look = FieldLook.IN_PLACE,
                textStyle =
                    TextStyle(
                        fontSize = TextSize.NORMAL,
                        color = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                enter = Enter.CLOSE,
                typing = { typed -> taken = typed.trim().let { it != name && it in d.categories } },
            ) { typed ->
                change { withMealName(it, typed) }
            }
            if (taken)
                Box(Modifier.padding(horizontal = FieldPadding)) { Problem("Another meal already has this name.") }
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            on,
            felt { change { withMealToggled(it) } },
            Modifier.semantics { contentDescription = "Show $name in the Diary" },
            // The last meal in sight stays.
            enabled = d.withMealToggled(i) !== d,
        )
    }
}

@Composable
private fun NewMeal(d: Diary, add: (String) -> Unit) {
    val focus = LocalFocusManager.current
    var name by remember { mutableStateOf("") }
    val fits = d.canNameMeal(name.trim())
    fun done() {
        if (fits) {
            add(name.trim())
            name = ""
        }
        focus.clearFocus()
    }
    Row(mealRow, verticalAlignment = Alignment.CenterVertically) {
        val c = MaterialTheme.colorScheme
        Box(Modifier.size(38.dp).background(c.primary.copy(alpha = .11f), ControlShape), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.Add, null, Modifier.size(21.dp), tint = c.primary)
        }
        Spacer(Modifier.width(2.dp))
        Input(
            "Add a meal",
            name,
            m = Modifier.weight(1f),
            textStyle = TextStyle(fontSize = TextSize.NORMAL),
            enter = Enter.CLOSE,
            entered = ::done,
            look = FieldLook.IN_PLACE,
        ) {
            name = it
        }
        if (name.isNotBlank()) TextAction(::done, enabled = fits, edge = Edge.END) { Text("Add") }
    }
}

/** The page behind Appearance. */
@Composable
internal fun AppearancePage() {
    Panel { ThemeGrid() }
    Panel { CornerSettings() }
    Panel { MotionSettings() }
    VibrationSettings()
    PhotoSettings()
}

/** The page behind Diary and Reports: what both of them show. */
@Composable
internal fun DisplayPage(d: Diary, change: ((Diary) -> Diary) -> Unit) {
    Panel {
        Subheading("Activity in the Diary")
        Row(
            Modifier.fillMaxWidth().semantics { testTag = "Diary health layout settings" },
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DiaryHealthLayout.entries.forEach { layout ->
                PictureChoice(
                    layout.label,
                    layout == d.healthLayout,
                    Modifier.weight(1f),
                    choose = { change { it.copy(diaryHealthLayout = layout.name) } },
                ) {
                    LayoutPicture(layout)
                }
            }
        }
    }
    ListCard {
        add {
            SwitchRow(
                "Week strip",
                "The seven days above your diary",
                d.hideDiaryWeek != true,
                Modifier.semantics { testTag = "Diary week strip setting" },
            ) { on ->
                change { it.copy(hideDiaryWeek = !on) }
            }
        }
    }
    Surface(
        Modifier.fillMaxWidth().semantics { testTag = "Report dates setting" },
        shape = CardShape,
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(Modifier.padding(top = 16.dp)) {
            Box(Modifier.padding(horizontal = 16.dp)) { Subheading("Dates in Reports") }
            ReportDates.entries.forEachIndexed { i, dates ->
                if (i > 0) HorizontalDivider(Modifier.padding(start = BesideIcon, end = 16.dp))
                ChoiceRow(dates.label, dates.explanation, dates == d.reportDateStyle) {
                    change { it.copy(reportDates = dates.name) }
                }
            }
        }
    }
}

/** The four readings of Activity as the Diary shows them. */
@Composable
private fun BoxScope.LayoutPicture(layout: DiaryHealthLayout) {
    val rows =
        when (layout) {
            DiaryHealthLayout.OFF -> return
            DiaryHealthLayout.GRID -> List(2) { 2 }
            DiaryHealthLayout.COMPACT -> listOf(4)
        }
    val gray = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .55f)
    Column(
        Modifier.align(Alignment.Center).fillMaxWidth(.9f),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        rows.forEach { count ->
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                repeat(count) { Box(Modifier.weight(1f).height(10.dp).background(gray, BarShape)) }
            }
        }
    }
}
