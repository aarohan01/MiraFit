package dev.mirafit

import android.content.Context
import android.util.AtomicFile
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import java.io.File
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The line on the Backup page that lists the copies which MiraFit keeps by itself. */
internal const val COPIES = "Copies on this phone"

/** How long a diary that was replaced can come back. The last one stays for longer. */
internal const val COPY_DAYS = 30

private const val DAY = 86_400_000L
private const val HOUR = 3_600_000L

/** Why a copy was kept, with the start of the names of its files. */
internal enum class CopyKind(val title: String, val file: String) {
    REPLACED("Before a restore", "previous-diary"),
    REPAIRED("Before a repair", "damaged-entries"),
    SECOND("Second copy", "second-copy"),
}

/** A copy of the diary in the private files of MiraFit, for when the diary itself is replaced or damaged. */
internal data class DiaryCopy(val kind: CopyKind, val file: File) {
    val at: LocalDateTime
        get() = Instant.ofEpochMilli(file.lastModified()).atZone(ZoneId.systemDefault()).toLocalDateTime()

    fun json(): String = AtomicFile(file).readFully().decodeToString()
}

/** The place of the diary that was replaced last. 0.6.16 and earlier kept only this one. */
internal fun recoverySnapshotFile(context: Context): AtomicFile =
    AtomicFile(File(context.noBackupFilesDir, "previous-diary-recovery.json"))

internal fun keepRecoverySnapshot(file: AtomicFile, json: String) {
    val bytes = json.toByteArray()
    val output = file.startWrite()
    try {
        output.write(bytes)
        output.fd.sync()
    } catch (e: Exception) {
        file.failWrite(output)
        throw e
    }
    file.finishWrite(output)
    // AtomicFile reports some finalization errors only in the system log.
    check(file.readFully().contentEquals(bytes)) { "Could not verify the previous diary copy" }
}

/** The copies of this [kind], newest first. */
internal fun diaryCopies(c: Context, kind: CopyKind): List<DiaryCopy> {
    val last = recoverySnapshotFile(c).baseFile
    return c.noBackupFilesDir.listFiles().orEmpty()
        .filter { it.isFile && it.name.startsWith(kind.file) && it.name.endsWith(".json") }
        .sortedWith(compareByDescending<File> { it.lastModified() }.thenBy { it != last }.thenByDescending { it.name })
        .map { DiaryCopy(kind, it) }
}

internal fun diaryCopies(c: Context): List<DiaryCopy> =
    CopyKind.entries.flatMap { diaryCopies(c, it) }.sortedByDescending { it.file.lastModified() }

/** A name for a copy that no other one has. */
private fun freeFile(c: Context, kind: CopyKind, time: Long): File =
    generateSequence(time) { it + 1 }.map { File(c.noBackupFilesDir, "${kind.file}-$it.json") }.first { !it.exists() }

/** Keeps the diary that a restore is about to replace, beside the ones that were replaced before. */
internal fun keepReplaced(c: Context, json: String) {
    val last = recoverySnapshotFile(c)
    val file = last.baseFile
    if (file.isFile) {
        val time = file.lastModified()
        if (last.readFully().decodeToString() == json) {
            // Going back and forth between two diaries doesn't fill the list.
            file.setLastModified(System.currentTimeMillis())
            return
        }
        val older = freeFile(c, CopyKind.REPLACED, time)
        file.takePlaceOf(older)
        older.setLastModified(time)
    }
    keepRecoverySnapshot(last, json)
    diaryCopies(c, CopyKind.REPLACED)
        .filter { it.file != file && runCatching { it.json() }.getOrNull() == json }
        .forEach { it.file.delete() }
}

/** Keeps the diary as it was before broken parts of it were repaired. */
internal fun keepBeforeRepair(c: Context, json: String) =
    keepRecoverySnapshot(AtomicFile(freeFile(c, CopyKind.REPAIRED, System.currentTimeMillis())), json)

private fun secondCopy(c: Context) = AtomicFile(File(c.noBackupFilesDir, CopyKind.SECOND.file + ".json"))

internal fun hasSecondCopy(c: Context): Boolean = secondCopy(c).baseFile.isFile

/** Writes the second copy of the diary again when it is more than an hour old. [json] must be a diary that opens. */
internal fun keepSecondCopy(c: Context, json: String, now: Long = System.currentTimeMillis()) {
    val file = secondCopy(c)
    if (file.baseFile.isFile && now - file.baseFile.lastModified() in 0 until HOUR) return
    decode(json)
    keepRecoverySnapshot(file, json)
}

/** Where diary files go that can't be read. */
internal fun damagedFiles(c: Context) = File(c.noBackupFilesDir, "damaged-diary")

/** Lets go of copies that are old enough. The second copy and the diary that was replaced last stay. */
internal fun tidyCopies(c: Context, now: Long = System.currentTimeMillis()) {
    val old = now - COPY_DAYS * DAY
    (diaryCopies(c, CopyKind.REPLACED).drop(1) + diaryCopies(c, CopyKind.REPAIRED))
        .filter { it.file.lastModified() < old }
        .forEach { it.file.delete() }
    damagedFiles(c).listFiles().orEmpty().filter { it.lastModified() < old }.forEach { it.deleteRecursively() }
}

/** The copies as lines of a list. A tap opens one, or gives null when it can't be opened. */
@Composable
internal fun CopyList(copies: List<DiaryCopy>, enabled: Boolean = true, choose: (DiaryCopy) -> Unit) =
    ListCard(inset = BesideIcon) {
        copies.forEach { copy ->
            add {
                key(copy) {
                    val holds by produceState("", copy) {
                        value = withContext(Dispatchers.IO) {
                            runCatching { openDiary(copy.json()).diary.contents() }.getOrDefault("Can’t be opened here")
                        }
                    }
                    SettingRow(
                        copy.kind.title,
                        listOf(copy.at.shown(), holds).filter { it.isNotEmpty() }.joinToString("\n"),
                        R.drawable.ic_history,
                        enabled,
                    ) {
                        choose(copy)
                    }
                }
            }
        }
    }
