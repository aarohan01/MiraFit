package dev.mirafit

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.google.gson.Gson
import com.google.gson.JsonParser
import com.google.gson.reflect.TypeToken
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun validLocalHealth(raw: String?): Map<String, Reading> {
    if (raw == null) return emptyMap()
    return runCatching {
            val health = JsonParser.parseString(raw).asJsonObject.get("health")
            val type = object : TypeToken<Map<String, Reading>>() {}.type
            Gson()
                .fromJson<Map<String, Reading>>(health, type)
                .orEmpty()
                .also(::validateHealthHistory)
        }
        .getOrDefault(emptyMap())
}

internal fun installRecoveredDiary(database: LocalDb, diary: Diary, keep: (String) -> Unit): Diary {
    val recovered = diary.catalogUpdate().validate()
    database.runInTransaction {
        val storage = database.snapshots()
        // Archive the previous bytes first. A failed archive leaves the original rows in place.
        storage.get()?.let { keep(it.json) }
        storage.save(Snapshot(json = encode(recovered)))
    }
    return recovered
}

private const val EXPORT = "Export recovery copy"
private const val CHOOSE = "Choose backup"

/** What opens instead of the diary when it can't be read. [trouble] says why, and holds the diary if it is there. */
@Composable
internal fun DiaryRecovery(trouble: Throwable, retry: () -> Unit, recovered: (Diary) -> Unit) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    val raw = (trouble as? UnreadableDiary)?.raw
    var told by remember { mutableStateOf<Told?>(null) }
    var problem by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var file by remember { mutableStateOf<Uri?>(null) }
    var found by remember { mutableStateOf<Restorable?>(null) }
    val copies by produceState(emptyList<DiaryCopy>()) { value = withContext(Dispatchers.IO) { diaryCopies(c) } }
    val saver = rememberFileSaver { told = it }
    val open = rememberLauncherForActivityResult(OpenDocument()) { file = it }
    Column(
        Modifier.fillMaxSize()
            .safeDrawingPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Panel {
            Heading("Diary recovery")
            Hint(
                if (trouble is DiaryGone) "Your saved diary is no longer on this phone. Open a copy or a backup to go on."
                else "MiraFit couldn’t open your diary. Its file is damaged, but nothing was deleted. Open a copy or a backup to go on."
            )
            if (problem.isNotEmpty()) Problem(problem)
            TextAction(retry, enabled = !busy) { Text("Retry opening diary") }
        }
        if (copies.isNotEmpty()) {
            GroupTitle(COPIES)
            CopyList(copies, !busy) { copy ->
                scope.launch {
                    problem = ""
                    found = withContext(Dispatchers.IO) { runCatching { Restorable(openDiary(copy.json())) }.getOrNull() }
                    if (found == null) problem = "That copy can’t be opened. Try another one, or a backup."
                }
            }
        }
        GroupTitle("Files")
        ListCard(inset = BesideIcon) {
            add {
                TaskRow(CHOOSE, "Shows what’s in it first", R.drawable.ic_restore, told, !busy) {
                    told = null
                    open.launch(arrayOf("*/*"))
                }
            }
            if (raw != null)
                add {
                    TaskRow(EXPORT, "Your diary as it is now, encrypted", R.drawable.ic_filedown, told, !busy) {
                        exporting = true
                    }
                }
        }
    }
    Passing(raw.takeIf { exporting }) { raw ->
        AskSheet(EXPORT, { exporting = false }) {
            PassphraseForm(Passphrase.NEW) { pass ->
                Action("Choose where to save", pass != null) {
                    exporting = false
                    saver.save(EXPORT, "MiraFit-recovery-" + LocalDate.now() + ".mfr") {
                        encryptedRecoveryCopy(raw, pass!!, FoodPhotos.read(c, raw))
                    }
                }
            }
        }
    }
    Passing(file) { uri ->
        OpenWithPassphrase(
            CHOOSE,
            uri,
            { bytes, pass ->
                val here = raw ?: diaryCopies(c, CopyKind.SECOND).firstOrNull()?.let { runCatching { it.json() }.getOrNull() }
                Restorable(openBackup(bytes, pass), validLocalHealth(here))
            },
            { file = null },
        ) {
            found = it
        }
    }
    found?.let { next ->
        val before = if (trouble is DiaryGone) "" else "The one that can’t be opened stays on this phone."
        RestoreQuestion(next, "Restore this diary?", "Restore diary", before, { found = null }) {
            busy = true
            problem = ""
            scope.launch {
                try {
                    next.keepPhotos(c)
                    val diary = DiaryStore.recover(c, next.diary)
                    runCatching { scheduleBackup(c) }
                    recovered(diary)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    problem = "Couldn’t restore the diary. What was saved is still there."
                } finally {
                    busy = false
                }
            }
        }
    }
}
