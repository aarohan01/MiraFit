package dev.mirafit

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import java.time.LocalDate
import kotlinx.coroutines.*

/** The first card of the Backup page: whether the diary is safe, and since when. */
internal data class BackupStatus(
    val title: String,
    val note: String,
    /** Nothing needs attention. */
    val good: Boolean = false,
    /** The newest copy is where it should be. */
    val done: Boolean = false,
)

/** [saved] is the day of the newest copy, made by hand or automatically. [trouble] is what the Diary warns about. */
internal fun backupStatus(
    auto: AutoBackup?,
    saved: LocalDate?,
    today: LocalDate,
    trouble: BackupTrouble? = null,
): BackupStatus {
    val last = if (saved == null) "There is no copy of your diary yet." else "The last copy is from ${saved.recent(today)}."
    val here = "If the phone is lost, so are they. Save a backup file to Google Drive or another place now and then."
    if (auto == null)
        return BackupStatus("Not backing up", if (trouble == BackupTrouble.ONLY_HERE) "$last The copies are only on this phone. $here" else last)
    if (auto.failed) {
        val check =
            auto.reason
                ?: if (auto.drive) "Check the connection and Google access." else "Check that ${auto.place} can still be used."
        return BackupStatus("The last backup failed", "$check $last")
    }
    if (trouble == BackupTrouble.NOT_STARTED || trouble == BackupTrouble.BEHIND)
        return BackupStatus(
            if (trouble == BackupTrouble.BEHIND) "Backups have stopped" else "No backup yet",
            "Nothing has reached ${auto.place} lately. $last Try Back up now, or choose another place.",
        )
    val done = auto.last.takeIf { !auto.waiting } ?: return BackupStatus("Waiting to back up", "To ${auto.place}", good = true)
    val day = done.toLocalDate().recent(today).replaceFirstChar { it.uppercase() }
    if (trouble == BackupTrouble.ONLY_HERE)
        return BackupStatus("Only on this phone", "$day, ${done.clock()}, to ${auto.place}. The copies are on this phone. $here")
    return BackupStatus(
        "Backed up",
        "$day, ${done.clock()}, to ${auto.place}" + if (auto.leftovers) ". Some older copies could not be removed." else "",
        good = true,
        done = true,
    )
}

/** What a diary from a file holds, before it takes the place of the one in use. */
internal fun Diary.contents(): String {
    fun count(n: Int, one: String, more: String) = if (n == 1) "1 $one" else "$n $more"
    val last = log.maxOfOrNull { it.date }?.let { ", up to " + LocalDate.parse(it).shown() }.orEmpty()
    return count(log.size, "entry", "entries") + last + ", and " + count(foods.count { !it.deleted && !it.catalogOnly }, "food or recipe", "foods and recipes")
}

/** A diary that can take the place of the one in use. */
internal class Restorable(
    val diary: Diary,
    val photos: Map<String, ByteArray> = emptyMap(),
    val repairs: Repairs = Repairs(),
    val unknown: Set<String> = emptySet(),
) {
    constructor(copy: OpenedDiary) : this(copy.diary, repairs = copy.repairs)

    /** The readings in [health] stay, and the backup fills the gaps in them. */
    constructor(
        backup: OpenedBackup,
        health: Map<String, Reading>,
    ) : this(backup.diary.copy(health = health.filledFrom(backup.diary.health)), backup.photos, backup.repairs, backup.unknown)

    /** Puts its photos on this phone, once it is about to be used. One that can't be saved doesn't keep the diary away. */
    suspend fun keepPhotos(c: Context) {
        withContext(Dispatchers.IO) { runCatching { FoodPhotos.restore(c, photos) } }
    }
}

/** Asks before [next] takes the place of the diary in use. [before] says what becomes of that one. */
@Composable
internal fun RestoreQuestion(
    next: Restorable,
    title: String,
    action: String,
    before: String,
    close: () -> Unit,
    restore: () -> Unit,
) =
    AlertDialog(
        onDismissRequest = close,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (next.unknown.isNotEmpty())
                    Problem(
                        "This diary was saved by a newer MiraFit, and parts of it are unknown to this version. " +
                            "They would be lost. Update MiraFit first to keep them."
                    )
                Text("The other diary has ${next.diary.contents()}. $before".trim())
                if (next.repairs.any) {
                    Text("Parts of it were damaged.")
                    RepairText(next.repairs)
                }
            }
        },
        confirmButton = {
            DialogAction({
                close()
                restore()
            }) {
                Text(if (next.unknown.isEmpty()) action else "$action anyway")
            }
        },
        dismissButton = { DialogAction(close) { Text("Cancel") } },
    )

private enum class BackupSheet {
    SAVE,
    TURN_ON,
    PLACE,
    SAVE_PREVIOUS,
    COPIES,
}

internal const val SAVE_FILE = "Save a backup file"
internal const val RESTORE = "Restore from a backup"
private const val UNDO_RESTORE = "Undo the last restore"
private const val SAVE_PREVIOUS = "Save the replaced diary"
internal const val SPREADSHEET = "Export for a spreadsheet"
internal const val ALL_DATA = "Export all data"

/** The page behind Backup in Settings. The passphrase is asked only by what needs one. */
@Composable
internal fun BackupPage(d: Diary, replaceDiary: (Diary) -> Unit) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    val today = LocalDate.now()
    val auto = rememberAutoSetup()
    val on = auto.now
    var sheet by remember { mutableStateOf<BackupSheet?>(null) }
    var told by remember { mutableStateOf<Told?>(null) }
    var preview by remember { mutableStateOf<Restorable?>(null) }
    var file by remember { mutableStateOf<Uri?>(null) }
    var saves by remember { mutableIntStateOf(0) }
    val saver = rememberFileSaver { told = it }
    val open = rememberLauncherForActivityResult(OpenDocument()) { file = it }
    // A restore keeps the diary it replaces.
    val copies = remember(d) { diaryCopies(c) }
    val previous = remember(copies) { diaryCopies(c, CopyKind.REPLACED).firstOrNull() }
    val before = previous?.at?.toLocalDate()?.recent(today)
    fun show(title: String, copy: DiaryCopy) {
        scope.launch {
            val opened = withContext(Dispatchers.IO) { runCatching { Restorable(openDiary(copy.json())) }.getOrNull() }
            if (opened == null) told = Told(title, "It can’t be opened here. Save it to a file instead.", true)
            else preview = opened
        }
    }

    // Until they are on, the button here is what the search leads to.
    Panel(if (on == null) Modifier.findable(AUTOMATIC) else Modifier) {
        val state =
            remember(d, on, saves) {
                backupState(c).let { backupStatus(on, it.last, today, d.backupTrouble(it, today)) }
            }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Glyph(
                if (state.done) R.drawable.ic_shield else R.drawable.ic_cloud,
                size = 34,
                tint = intakeColor(if (state.good) Intake.OPEN else Intake.APPROACHING),
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Heading(state.title)
                Hint(state.note)
            }
        }
        if (on == null) Action("Turn on automatic backups", !auto.working) { sheet = BackupSheet.TURN_ON }
        else if (on.failed) Action("Try again", !auto.working, auto::tryAgain)
        else Action("Back up now", !auto.working, auto::backUpNow)
        if (auto.problem.isNotEmpty() && auto.problem != on?.reason && sheet == null) Problem(auto.problem)
    }
    if (on != null)
        ListCard {
            add {
                SwitchRow(AUTOMATIC, "After changes, and twice a day", true, enabled = !auto.working) {
                    auto.turnOff()
                }
            }
            add { SettingRow(WHERE, on.place, enabled = !auto.working) { sheet = BackupSheet.PLACE } }
        }
    ListCard(inset = BesideIcon) {
        add {
            TaskRow(SAVE_FILE, "Encrypted with your passphrase", R.drawable.ic_filedown, told) { sheet = BackupSheet.SAVE }
        }
        add {
            TaskRow(RESTORE, "Shows what’s in it first", R.drawable.ic_restore, told) {
                told = null
                open.launch(arrayOf("*/*"))
            }
        }
        if (previous != null) {
            add {
                TaskRow(UNDO_RESTORE, "Back to your diary from $before", R.drawable.ic_history, told) {
                    show(UNDO_RESTORE, previous)
                }
            }
            add {
                TaskRow(SAVE_PREVIOUS, "Your diary from $before, encrypted", R.drawable.ic_filedown, told) {
                    sheet = BackupSheet.SAVE_PREVIOUS
                }
            }
        }
        if (copies.isNotEmpty())
            add {
                TaskRow(
                    COPIES,
                    (if (copies.size == 1) "1 copy" else "${copies.size} copies") + " MiraFit made by itself",
                    R.drawable.ic_shield, told,
                ) {
                    told = null
                    sheet = BackupSheet.COPIES
                }
            }
    }
    ListCard(inset = BesideIcon) {
        add {
            TaskRow(SPREADSHEET, "CSV file, not encrypted", R.drawable.ic_spreadsheet, told) {
                saver.save(SPREADSHEET, "diary.csv") { csv(d).toByteArray() }
            }
        }
        add {
            TaskRow(ALL_DATA, "JSON file, not encrypted", R.drawable.ic_braces, told) {
                saver.save(ALL_DATA, "mirafit.json") {
                    encode(d.forExport(today)).toByteArray()
                }
            }
        }
    }
    CardNote(
        "Backups hold your diary, foods, photos, Trash, and health readings. " +
            "Automatic backups keep the last 14 days with changes, and one a month for 6 months. " +
            "The two exports leave out health readings, Trash, and your weight goal."
    )

    Passing(sheet) { shown ->
        when (shown) {
            BackupSheet.SAVE ->
                AskSheet(SAVE_FILE, { sheet = null }) {
                    PassphraseForm(Passphrase.NEW) { pass ->
                        Action("Choose where to save", pass != null) {
                            sheet = null
                            saver.save(SAVE_FILE, "MiraFit-" + System.currentTimeMillis() + ".mfit", { place ->
                                noteBackupSaved(c, staysOnPhone(place))
                                saves++
                            }) {
                                provenBackup(d, pass!!, FoodPhotos.read(c, encode(d)))
                            }
                        }
                    }
                }
            BackupSheet.SAVE_PREVIOUS ->
                AskSheet(SAVE_PREVIOUS, { sheet = null }) {
                    PassphraseForm(Passphrase.NEW) { pass ->
                        Action("Choose where to save", pass != null) {
                            sheet = null
                            saver.save(SAVE_PREVIOUS, "MiraFit-recovery-$today.mfr") {
                                val raw = previous!!.json()
                                encryptedRecoveryCopy(raw, pass!!, FoodPhotos.read(c, raw))
                            }
                        }
                    }
                }
            BackupSheet.TURN_ON -> {
                LaunchedEffect(on != null) { if (on != null) sheet = null }
                AskSheet("Turn on automatic backups", {
                    sheet = null
                    auto.forget()
                }) {
                    PassphraseForm(Passphrase.NEW, auto.problem) { pass ->
                        Action("Back up to Google Drive", pass != null && !auto.working) { auto.useDrive(pass) }
                        SecondAction("Back up to a folder", pass != null && !auto.working) { auto.useFolder(pass) }
                    }
                }
            }
            BackupSheet.COPIES ->
                AskSheet(COPIES, { sheet = null }) {
                    Hint(
                        "MiraFit keeps a second copy of your diary, and the diary from before each restore or repair for " +
                            "$COPY_DAYS days. They are lost with the phone, so they don’t replace a backup."
                    )
                    CopyList(copies) { copy ->
                        sheet = null
                        show(COPIES, copy)
                    }
                }
            BackupSheet.PLACE ->
                AskSheet("Where to back up", { sheet = null }) {
                    Hint("The passphrase stays the same, and so do the copies that are already there.")
                    Action("Google Drive", on?.drive == false) {
                        sheet = null
                        auto.useDrive(null)
                    }
                    SecondAction(if (on?.drive == false) "Another folder" else "A folder") {
                        sheet = null
                        auto.useFolder(null)
                    }
                }
        }
    }
    Passing(file) { uri ->
        OpenWithPassphrase(
            RESTORE,
            uri,
            { bytes, pass -> Restorable(openBackup(bytes, pass), d.health) },
            { file = null },
        ) {
            preview = it
        }
    }
    preview?.let { next ->
        RestoreQuestion(
            next, "Replace diary?", "Replace diary", "Your current one stays on this phone, and $UNDO_RESTORE brings it back.",
            { preview = null },
        ) {
            told = null
            scope.launch {
                next.keepPhotos(c)
                replaceDiary(next.diary)
            }
        }
    }
}

/** Asks for the passphrase of the file at [uri] until [read] can open it with one. */
@Composable
internal fun <T : Any> OpenWithPassphrase(
    title: String,
    uri: Uri,
    read: (ByteArray, String) -> T,
    close: () -> Unit,
    opened: (T) -> Unit,
) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    var problem by remember(uri) { mutableStateOf("") }
    var busy by remember(uri) { mutableStateOf(false) }
    AskSheet(title, close) {
        PassphraseForm(Passphrase.KNOWN, problem) { pass ->
            Action(if (busy) "Opening…" else "Open the file", pass != null && !busy) {
                scope.launch {
                    busy = true
                    problem = ""
                    try {
                        val content =
                            withContext(Dispatchers.IO) {
                                checkNotNull(c.contentResolver.openInputStream(uri)).use { read(it.readBytes(), pass!!) }
                            }
                        close()
                        opened(content)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: NewerDiary) {
                        problem = e.message.orEmpty()
                    } catch (_: Exception) {
                        problem = "It could not be opened. Check the passphrase, and that this is the right file."
                    } finally {
                        busy = false
                    }
                }
            }
        }
    }
}
