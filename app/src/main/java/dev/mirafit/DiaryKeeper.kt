package dev.mirafit

import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.*
import java.time.LocalDate
import kotlinx.coroutines.*

/** The pages where a change can be undone from the bar at the bottom. The tabs themselves have no name. */
private val undoPages = setOf("", HEALTH, TRASH, LATER, BACKUP, MIRA)

/** On these pages, only what is told about can be undone. The rest says "Saved". */
private val toldPages = setOf(PLAN, MEALS, BURNED, GOALS) + sourcePages.keys

/**
 * The last change, while it can be undone. That is only offered where it was made. An [aside] is about no change to the
 * diary, and has a button of its own.
 */
internal data class DiaryUndo(val before: Diary, val spot: Spot, val message: String, val offer: Offer? = null, val aside: Aside? = null)

/**
 * What can be done next with what was just saved, in place of Undo: the [label] of the button, what it changes, and what
 * the bar [says] then. [change] gives null when it is too late for it.
 */
internal class Offer(val label: String, val says: String, val change: (Diary) -> Diary?)

/** A change that waits for the one before it. With a [message], the bar with Undo tells about it. */
internal class Waiting(val message: String?, val change: (Diary) -> Diary)

/** What changed in Kitchen, for the bar with Undo. */
internal fun kitchenMessage(before: Diary, after: Diary): String {
    fun count(d: Diary, recipe: Boolean) =
        d.foods.count { it.recipe == recipe && !it.deleted && !it.catalogOnly }
    val recipes = count(after, true) - count(before, true)
    return when {
        recipes < 0 -> "Recipe deleted"
        recipes > 0 || after.foods.any { f -> f.recipe && before.foods.none { it.key == f.key } } ->
            "Recipe saved"
        count(after, false) > count(before, false) -> "Ingredient saved"
        count(after, false) < count(before, false) -> "Ingredient deleted"
        else -> "Kitchen updated"
    }
}

/** Says that an ingredient was edited, and in how many recipes. */
internal fun editMessage(before: Diary, after: Diary): String {
    val known = before.foods.map { it.key }.toSet()
    val recipes = after.foods.count { it.recipe && !it.deleted && it.key !in known }
    return when (recipes) {
        0 -> "Ingredient saved"
        1 -> "Ingredient and 1 recipe updated"
        else -> "Ingredient and $recipes recipes updated"
    }
}

/** What the bar with Undo says about a change that brought no words of its own, or null when it needs none. */
private fun changeMessage(before: Diary, after: Diary): String? =
    when {
        after.applied != before.applied -> "Request applied"
        after.log.size < before.log.size -> "Food deleted"
        after.log == before.log && after.foods != before.foods -> kitchenMessage(before, after)
        after.health != before.health -> "Readings saved"
        else -> null
    }

/**
 * The diary as the screen shows it, and the ways to change it. A change to one that is no longer the latest is refused,
 * so that nothing saved in the meantime gets lost.
 */
@Stable
internal class OpenDiary(val d: Diary, val keeper: DiaryKeeper) {
    /**
     * Saves [changed] in place of this diary. With [undo] it takes something back, and that can't be undone again. Once a
     * change that was asked for with a button is saved, it can be [felt]. An [offer] takes the place of Undo.
     */
    fun save(
        changed: Diary,
        undo: Boolean = false,
        undoMessage: String? = null,
        keepCopy: Boolean = false,
        felt: Boolean = false,
        offer: Offer? = null,
        after: () -> Unit = {},
    ) = keeper.save(this, changed, undo, undoMessage, keepCopy, felt, offer, after)

    fun commit(changed: Diary) = save(changed.catalogUpdate())

    /** The same for what a person typed and saved. */
    fun record(changed: Diary) = save(changed.catalogUpdate(), felt = true)

    /** The next one can be swiped away while this one is still being saved, so they wait for each other. */
    fun trashEntry(entry: Entry, today: LocalDate) =
        keeper.change { d -> if (d.log.any { it.key == entry.key }) d.trashEntry(entry, today) else d }

    /** Puts a new ingredient in Kitchen. One that is there already only takes over the barcode. */
    fun keepIngredient(f: Food, after: () -> Unit) {
        val saved = d.foods.firstOrNull { it.key == f.key }
        if (saved == null) save(d.copy(foods = d.foods + f), felt = true, after = after)
        else if (saved.barcode == f.barcode) after()
        else save(d.copy(foods = d.foods.map { if (it.key == f.key) it.copy(barcode = f.barcode) else it }), after = after)
    }
}

/** Reads the diary, saves every change to it, and remembers the last one for Undo. */
@Stable
internal class DiaryKeeper(
    private val c: Context,
    private val scope: CoroutineScope,
    private val place: AppPlace,
    /** The number of changes made by widgets that the open diary holds, from [DiaryStore.elsewhere]. */
    private var seen: Int,
    /** Lets the person feel that something was saved. */
    private val feel: () -> Unit,
) {
    /** The diary, or null while it is not read yet, or can't be. */
    var open by mutableStateOf<OpenDiary?>(null)
        private set

    var trouble by mutableStateOf<Throwable?>(null)
        private set

    /** How often the diary was tried again after some [trouble]. */
    var attempt by mutableIntStateOf(0)
        private set

    var repairs by mutableStateOf<Repairs?>(null)
        private set

    var backup by mutableStateOf(BackupState())
        private set

    var busy by mutableStateOf(false)
        private set

    var undo by mutableStateOf<DiaryUndo?>(null)

    /** Settings, hearts and swipes follow each other quickly, so a change waits for the one before it instead of being refused. */
    var changes by mutableStateOf(emptyList<Waiting>())
        private set

    fun say(t: String) {
        c.mainExecutor.execute { Toast.makeText(c, t, Toast.LENGTH_LONG).show() }
    }

    private fun show(d: Diary) {
        if (d != open?.d) open = OpenDiary(d, this)
    }

    /** Reads the diary, which holds every change by a widget up to [version]. */
    suspend fun read(version: Int, today: () -> LocalDate) {
        try {
            // The diary replaces the whole screen, so it is set on the main thread. Tests can resume elsewhere.
            withContext(Dispatchers.Main.immediate) {
                // Read before the Diary opens, so the line about it doesn't push the day down later.
                readBackup()
                // The same goes for the last readings, or the goal and Activity would fill in later.
                HealthPages.of(c).restore()
                show(withContext(Dispatchers.IO) { (DiaryStore.open(c) ?: seed()).catalogUpdate(c).tidyTrash(today(), draftFoods(c)) })
                // An Undo from before would take back what a widget logged.
                if (seen != version) undo = null
                seen = version
                // The widgets could not read the diary either.
                if (attempt > 0) Widgets.changed(c)
                repairs = withContext(Dispatchers.IO) { notedRepairs(c) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            trouble = e
        }
    }

    fun tryAgain() {
        trouble = null
        attempt++
    }

    fun recovered(d: Diary) {
        trouble = null
        show(d)
        Widgets.changed(c)
    }

    /** Clears out what the diary no longer needs, once it is open. */
    suspend fun tidyFiles(d: Diary) {
        withContext(Dispatchers.IO) {
            runCatching {
                tidyCopies(c)
                // A damaged diary file can name photos that nothing else does.
                if (damagedFiles(c).listFiles().isNullOrEmpty()) {
                    val drafts = (draftPrefs(c).all.values + ingredientDrafts(c).all.values).map { it.toString() }
                    FoodPhotos.clean(c, drafts + encode(d) + diaryCopies(c).map { it.json() })
                }
            }
            runCatching { DiaryStore.keepSecondCopy(c) }
        }
    }

    fun keepSecondCopy() {
        scope.launch { runCatching { DiaryStore.keepSecondCopy(c) } }
    }

    fun closeRepairs() {
        forgetRepairs(c)
        repairs = null
    }

    /** The backup itself runs in the background, so its state is read again now and then. */
    suspend fun readBackup() {
        backup = withContext(Dispatchers.IO) { backupState(c) }
    }

    fun quietBackupLine(risk: BackupTrouble, today: LocalDate) {
        quietBackupReminder(c, risk, today)
        backup = backupState(c)
    }

    fun change(change: (Diary) -> Diary) {
        changes = changes + Waiting(null, change)
    }

    /** The same for a change that would go unseen: the bar says [message], and can take it back. */
    fun tell(message: String, change: (Diary) -> Diary) {
        changes = changes + Waiting(message, change)
    }

    /** Goes back one page, and says that what was filled in there is kept. */
    fun leave() {
        val kept = place.leavesBehind(c)
        place.back()
        kept?.let(::say)
    }

    /** Says something about what isn't saved, in the place of what the bar said before. */
    fun say(aside: Aside) {
        open?.let { undo = DiaryUndo(it.d, place.spot, aside.says, aside = aside) }
    }

    /**
     * Saves the waiting changes together, once nothing else is being saved. One with a message is saved alone, so that
     * Undo takes back nothing else.
     */
    fun saveChanges() {
        val diary = open ?: return
        if (busy || changes.isEmpty()) return
        val now = changes.takeWhile { it.message == null }.ifEmpty { changes.take(1) }
        val message = now.first().message
        changes = changes.drop(now.size)
        val next = now.fold(diary.d) { d, waiting -> waiting.change(d) }
        if (next != diary.d) diary.save(next.catalogUpdate(), undoMessage = message, felt = message != null)
    }

    fun save(
        from: OpenDiary,
        changed: Diary,
        undoing: Boolean,
        undoMessage: String?,
        keepCopy: Boolean,
        felt: Boolean,
        offer: Offer?,
        after: () -> Unit,
    ) {
        if (busy || open !== from) {
            say("Diary changed. Please try again.")
            return
        }
        val next = changed.endBrokenFasts()
        val spot = place.spot
        val over = place.over
        undo = null
        busy = true
        val version = seen
        scope.launch(Dispatchers.Main.immediate) {
            try {
                if (keepCopy) withContext(Dispatchers.IO) { keepReplaced(c, encode(from.d)) }
                DiaryStore.save(c, next, version)
                runCatching { scheduleBackup(c) }
                // The widgets remember the place of a meal for a minute, and it can be another one now.
                if (next.categories.size != from.d.categories.size) Widgets.forgetAdded(c)
                Widgets.changed(c)
                val stillThere = place.spot == spot && place.over == over
                // A widget can have changed it again since, and then that is what was read.
                val latest = seen == version
                if (latest) show(next)
                after()
                if (felt) feel()
                val message = if (undoing) null else undoMessage ?: changeMessage(from.d, next)
                val offered = place.page in undoPages || undoMessage != null && place.page in toldPages
                undo =
                    if (message != null && latest && stillThere && offered && place.over == null)
                        DiaryUndo(from.d, place.spot, message, offer)
                    else null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                say("Could not save. " + (e.message ?: "Verify values."))
            } finally {
                busy = false
            }
        }
    }
}
