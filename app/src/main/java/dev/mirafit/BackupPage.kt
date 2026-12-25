package dev.mirafit

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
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

/** [saved] is the day of the newest copy, made by hand or automatically. */
internal fun backupStatus(auto: AutoBackup?, saved: LocalDate?, today: LocalDate): BackupStatus {
    val last = if (saved == null) "There is no copy of your diary yet." else "The last copy is from ${saved.recent(today)}."
    if (auto == null) return BackupStatus("Not backing up", last)
    if (auto.failed) {
        val check =
            auto.reason
                ?: if (auto.drive) "Check the connection and Google access." else "Check that ${auto.place} can still be used."
        return BackupStatus("The last backup failed", "$check $last")
    }
    val done = auto.last.takeIf { !auto.waiting } ?: return BackupStatus("Waiting to back up", "To ${auto.place}", good = true)
    val day = done.toLocalDate().recent(today).replaceFirstChar { it.uppercase() }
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

private enum class BackupSheet {
    SAVE,
    TURN_ON,
    PLACE,
    SAVE_PREVIOUS,
}

private const val SAVE_FILE = "Save a backup file"
private const val RESTORE = "Restore from a backup"
private const val UNDO_RESTORE = "Undo the last restore"
private const val SAVE_PREVIOUS = "Save the replaced diary"
private const val SPREADSHEET = "Export for a spreadsheet"
private const val ALL_DATA = "Export all data"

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
    var preview by remember { mutableStateOf<Diary?>(null) }
    var file by remember { mutableStateOf<Uri?>(null) }
    var saves by remember { mutableIntStateOf(0) }
    val saver = rememberFileSaver { told = it }
    val open = rememberLauncherForActivityResult(OpenDocument()) { file = it }
    // A restore keeps the diary it replaces.
    val previous = remember(d) { recoverySnapshotFile(c).takeIf { it.baseFile.isFile } }
    val before =
        previous?.let {
            Instant.ofEpochMilli(it.baseFile.lastModified()).atZone(ZoneId.systemDefault()).toLocalDate().recent(today)
        }

    Panel {
        val state = remember(on, saves) { backupStatus(on, backupState(c).last, today) }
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
                SwitchRow("Automatic backups", "After changes, and twice a day", true, enabled = !auto.working) {
                    auto.turnOff()
                }
            }
            add { SettingRow("Where", on.place, enabled = !auto.working) { sheet = BackupSheet.PLACE } }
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
                    scope.launch {
                        val copy =
                            withContext(Dispatchers.IO) {
                                runCatching { decode(previous.openRead().bufferedReader().use { it.readText() }) }.getOrNull()
                            }
                        if (copy == null) told = Told(UNDO_RESTORE, "It can’t be opened here. Save it to a file instead.", true)
                        else preview = copy
                    }
                }
            }
            add {
                TaskRow(SAVE_PREVIOUS, "Your diary from $before, encrypted", R.drawable.ic_filedown, told) {
                    sheet = BackupSheet.SAVE_PREVIOUS
                }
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
                    encode(d.copy(health = emptyMap(), complete = d.reportableDays(today))).toByteArray()
                }
            }
        }
    }
    CardNote(
        "Backups hold your diary, foods, photos and Trash. Health readings have their own file, in Health Connect. " +
            "Automatic backups keep the last 14 days with changes, and one a month for 6 months."
    )

    when (sheet) {
        null -> {}
        BackupSheet.SAVE ->
            AskSheet(SAVE_FILE, { sheet = null }) {
                PassphraseForm(Passphrase.NEW) { pass ->
                    Action("Choose where to save", pass != null) {
                        sheet = null
                        saver.save(SAVE_FILE, "MiraFit-" + System.currentTimeMillis() + ".mfit", {
                            noteBackupSaved(c)
                            saves++
                        }) {
                            backup(d, pass!!, FoodPhotos.read(c, encode(d)))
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
                            val raw = previous!!.openRead().bufferedReader().use { it.readText() }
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
    file?.let { uri ->
        OpenWithPassphrase(
            RESTORE,
            uri,
            { bytes, pass -> restore(bytes, pass, d) { photos -> FoodPhotos.restore(c, photos) } },
            { file = null },
        ) {
            preview = it
        }
    }
    preview?.let { v ->
        AlertDialog(
            onDismissRequest = { preview = null },
            title = { Text("Replace diary?") },
            text = {
                Text(
                    "The other diary has ${v.contents()}. Your current one stays on this phone, " +
                        "and $UNDO_RESTORE brings it back."
                )
            },
            confirmButton = {
                DialogAction({
                    replaceDiary(v)
                    preview = null
                    told = null
                }) {
                    Text("Replace diary")
                }
            },
            dismissButton = { DialogAction({ preview = null }) { Text("Cancel") } },
        )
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
