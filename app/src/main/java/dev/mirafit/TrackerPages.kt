package dev.mirafit

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.ZonedDateTime

/** What the plus adds in Kitchen. */
@Composable
internal fun NewInKitchen(place: AppPlace) =
    AskSheet("Add to Kitchen", place::dismiss) {
        Action("New recipe") { place.newRecipe() }
        SecondAction("New ingredient") { place.newIngredient() }
        SecondAction("Scan package") {
            place.dismiss()
            place.open(SCAN_PAGE)
        }
    }

/** Where logged foods are moved or copied to. */
@Composable
internal fun Destination(diary: OpenDiary, place: AppPlace, transfer: EntryTransfer, today: LocalDate) {
    val d = diary.d
    val (entries, duplicate) = transfer
    EntryDestination(d, entries, duplicate, !diary.keeper.busy, today, place::dismiss) { day, category ->
        val updated = d.transferEntries(entries, day, category, duplicate)
        diary.save(updated, undoMessage = foods(entries.size, if (duplicate) "copied" else "moved"), felt = true) {
            place.picks = emptySet()
            place.dismiss()
        }
    }
}

@Composable
internal fun ThemeSheet(close: () -> Unit) =
    Sheet(
        "Themes",
        close,
        footer = { Box(Modifier.padding(top = 6.dp, bottom = 9.dp)) { Action("Done", click = close) } },
    ) {
        ThemeGrid()
    }

@Composable
internal fun AddFood(diary: OpenDiary, place: AppPlace, today: LocalDate, guards: Guards) {
    fun record(next: Diary, day: LocalDate, message: String?) =
        diary.save(next, undoMessage = message, felt = true) {
            place.tab = Tabs.DIARY
            place.close()
            place.selectDate(day)
            place.dismiss()
        }
    val adding = place.adding
    key(adding.time) {
        AddSheet(
            diary.d, place.date, today, adding.meal, adding.start, adding.food, place::dismiss, diary::keepIngredient,
            repeated = { next, day -> record(next, day, "Yesterday’s meals added") },
            guard = guards.addFood,
            ingredientGuard = guards.ingredient,
        ) { next, day ->
            record(next, day, null)
        }
    }
}

@Composable
internal fun RecipeForm(diary: OpenDiary, place: AppPlace, guards: Guards) {
    val d = diary.d
    val replace = place.form.replace
    val base = place.food
    fun edit(original: Food, version: Food, after: (Diary) -> Unit) {
        // A food of the lists or of a scan is not in the diary before it is used.
        val from = if (d.foods.any { it.key == original.key }) d else d.copy(foods = d.foods + original)
        val next = from.editIngredient(original, version)
        // The recipe goes on with what was saved here, so there is no Undo behind its back.
        diary.save(next, felt = true) {
            base?.let { next.latest(it.key) }?.let(place::recipeIsNow)
            after(next)
        }
    }
    RecipeEditor(d, base, replace, diary.keeper::leave, diary::keepIngredient, ::edit, guards.ingredient, place.form.draft) { items, f, after ->
        val from = place.form.from
        val offer = from?.let { keys ->
            Offer("Replace in diary", foods(d.log.count { it.key in keys }, "replaced")) { now ->
                now.foods.firstOrNull { it.key == f.key }?.let { now.replacedWith(it, keys) }
            }
        }
        diary.save(d.include(items, f.parts).reviseForFuture(if (replace) base else null, f), felt = true, offer = offer) {
            if (from != null) {
                // Back to the day that the foods are on.
                place.forgetBehind()
                after()
                return@save
            }
            // An edited recipe is still where it was in Kitchen. A new one is the first of its list.
            if (!replace) place.kitchen.open(0)
            place.tab = Tabs.KITCHEN
            place.forgetBehind()
            after()
        }
    }
}

/** The scan from Kitchen. What it finds is opened there, or filled in as a new ingredient. */
@Composable
internal fun KitchenScan(d: Diary, place: AppPlace) =
    ScanPage(
        d, place::close,
        fill = {
            place.close()
            place.newIngredient(it)
        },
        view = {
            place.close()
            place.open(FOOD_PAGE, it)
        },
    )

@Composable
internal fun IngredientForm(diary: OpenDiary, place: AppPlace, guards: Guards, leave: () -> Unit) {
    val d = diary.d
    val keeper = diary.keeper
    val base = place.food
    val editing = place.editsIngredient
    val c = LocalContext.current
    val draft = place.form.draft ?: draftKey(base, editing)
    FoodEditor(
        base, leave, place.form.scan && base == null, d.foods, guards.page, replace = editing, busy = keeper.busy,
        scanned = place.form.scanned, draftAt = draft,
    ) { f ->
        if (editing) {
            val next = d.editIngredient(base!!, f)
            diary.save(next, undoMessage = editMessage(d, next), felt = true) {
                clearIngredient(c, draft)
                place.close()
            }
        } else {
            if (d.foods.any { it.key == f.key }) keeper.say("Already in your Kitchen")
            diary.keepIngredient(f) {
                clearIngredient(c, draft)
                place.tab = Tabs.KITCHEN
                place.kitchen.open(1)
                place.close()
            }
        }
    }
}

@Composable
internal fun KitchenTab(diary: OpenDiary, place: AppPlace, keyboardVisible: Boolean) {
    val kitchen = place.kitchen
    if (!remember { kitchen.elsewhere() }) KeepPlace(kitchen.scroll)
    Kitchen(
        diary.d,
        diary.keeper::change,
        { f -> place.open(if (f.recipe) RECIPE_PAGE else FOOD_PAGE, f) },
        { scan -> if (scan) place.open(SCAN_PAGE) else place.newIngredient() },
        place::editFood,
        { f -> place.deleting = listOf(f) },
        kitchen,
        keyboardVisible,
        diary.keeper::say,
        place::continueDraft,
        place::continueDraft,
    )
}

@Composable
internal fun ReportsTab(diary: OpenDiary, place: AppPlace, now: ZonedDateTime, scroll: ScrollState) =
    Reports(
        diary.d, now, diary::record, diary.keeper::change, diary.keeper::tell, { place.open(HEALTH) }, { place.open(GOALS) },
        { day ->
            place.selectDate(day)
            place.openAtTop(Tabs.DIARY)
        },
        scroll, place.reports,
    )

/** The sliding days of the Diary. [add] opens Add food for a meal. */
@Composable
internal fun DiaryTab(
    diary: OpenDiary,
    place: AppPlace,
    now: ZonedDateTime,
    health: HealthPages,
    setup: HealthSetup,
    news: PlanNews?,
    add: (Int?, AddStart, Food?) -> Unit,
) {
    val d = diary.d
    val today = now.toLocalDate()
    val picks = Picks(place.picks) { place.picks = it }
    DiaryPages(d, place.date, today, place.slides, place::selectDate, { day -> health.goals(d, day, now) }, picks.on) { day, settled ->
        CompositionLocalProvider(LocalFills provides place.fills(day)) {
            Daily(
                d,
                day,
                now,
                health,
                settled,
                { diary.save(it, undoMessage = "Yesterday’s meals added", felt = true) },
                { diary.save(it) },
                { add(null, AddStart.QUICK, null) },
                { place.open(HEALTH) },
                { place.openReports { openWeek(day, today) } },
                { diary.trashEntry(it, today) },
                { entry, copy -> place.move(listOf(entry), copy) },
                setup,
                place.sumOpen,
                { place.sumOpen = !place.sumOpen },
                note = { DiaryNotes(diary, place, today, news) },
                picks = picks,
                openAbout = { place.open(ABOUT_ME) },
            ) { meal, entry ->
                if (entry == null) add(meal, AddStart.FOODS, null) else place.editEntry(entry, d.food(entry.portion.food))
            }
        }
    }
}

/** The quiet lines on top of today: food logged for later days, a backup that is overdue, and news about the weight goal. */
@Composable
private fun DiaryNotes(diary: OpenDiary, place: AppPlace, today: LocalDate, news: PlanNews?) {
    val d = diary.d
    val keeper = diary.keeper
    val later = remember(d, today) { d.laterEntries(today).size }
    if (later > 0) LaterLine(later) { place.open(LATER) }
    val risk = d.backupTrouble(keeper.backup, today)
    if (risk != null) d.backupReminder(keeper.backup, today)?.let { text ->
        BackupLine(text, risk.quietDays, { place.open(BACKUP) }) { keeper.quietBackupLine(risk, today) }
    }
    if (news != null) PlanLine(d, news, today, { place.openReports { openWeight(true) } }, keeper::change)
}

/** Every page over a tab that scrolls as a whole. */
@Composable
internal fun OpenedPage(
    diary: OpenDiary,
    place: AppPlace,
    screen: Screen,
    now: ZonedDateTime,
    health: HealthPages,
    setup: HealthSetup,
    guards: Guards,
    add: (Int?, AddStart, Food?) -> Unit,
) {
    val c = LocalContext.current
    val d = diary.d
    val change = diary.keeper::change
    val setting = saidBy(change)
    val today = now.toLocalDate()
    when (screen.page) {
        EDIT_ENTRY -> {
            val entry = place.entry!!
            val f = screen.food!!
            val portion = entry.portion.takeIf { it.food == f.key } ?: d.suggestedPortion(f, entry.category)
            EntryForm(d, entry, f, portion, guards.page, { place.open(REPLACE_FOOD, f) }) { food, p ->
                val next = d.include(listOf(food), listOf(p)).put(entry.date, entry.category, p, entry.key)
                diary.save(
                    next,
                    undoMessage = if (next.log == d.log) null else "Food changed",
                    felt = true,
                    after = place::close,
                )
            }
        }
        REPLACE_FOOD -> ReplaceFood(d, place.entry!!.category, screen.food!!, place::replaceWith)
        RECIPE_PAGE,
        FOOD_PAGE -> {
            // Changing the icon updates the saved food behind this page.
            val opened = screen.food!!
            val saved = d.foods.firstOrNull { it.key == opened.key }
            val f = saved ?: opened
            Detail(
                d,
                f,
                { guards.page.leave { add(null, AddStart.FOODS, f) } },
                { copy -> guards.page.leave { place.editFood(f, copy) } },
                if (saved == null || saved.catalogOnly || saved.deleted) null else ({ place.deleting = listOf(f) }),
                if (saved == null) null else ({ icon -> change { it.withIcon(f.key, icon) } }),
            )
        }
        HEALTH -> {
            SourcesCard(d, today, health) { page -> guards.page.leave { place.open(page) } }
            HealthConnection(d.health, setup, health)
            ManualReadings(d, place.date, today, guards.page, diary::record)
            HealthTransfer(d, diary::commit)
        }
        GOALS -> GoalsPage(d, now, health, { place.open(it) }, diary.keeper::tell, setting)
        ACTIVITY -> ActivityPage(d, now, health) { place.open(it) }
        ABOUT_ME -> AboutPage(d, now, health, setup.access, { place.open(it) }, setting)
        RESTING -> RestingPage(d, now, health, { place.open(it) }, setting)
        BURNED -> BurnedPage(d, place.date, now, health, { place.open(it) }, diary.keeper::tell)
        in sourcePages -> SourcePage(d, sourcePages.getValue(screen.page), now, health, diary.keeper::tell, setting)
        PLAN -> PlanPage(d, now, health, { place.open(it) }, diary.keeper::tell, setting)
        MEALS -> MealsPage(d, diary.keeper::tell, change, setting)
        APPEARANCE -> AppearancePage()
        DISPLAY -> DisplayPage(d, setting)
        BACKUP ->
            BackupPage(d) {
                diary.save(
                    it.catalogUpdate(c).tidyTrash(today, draftFoods(c)),
                    undoMessage = "Backup restored",
                    keepCopy = true,
                )
            }
        MIRA -> MiraPage(d, diary::record)
        PRIVACY -> PrivacyPage()
        VERSION -> Versions()
        TRASH ->
            TrashPage(
                d,
                today,
                { diary.save(d.restore(it), undoMessage = d.restoredMessage(it, today)) },
            ) { keys ->
                diary.save(d.deleteForGood(keys, draftFoods(c)), undo = true)
            }
        LATER -> LaterDays(d, today, { place.move(listOf(it), false) }, { diary.trashEntry(it, today) })
    }
}
