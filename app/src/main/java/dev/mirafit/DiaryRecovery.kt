package dev.mirafit

import android.content.Context
import android.util.AtomicFile
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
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
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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

internal fun validLocalHealth(raw: String?): Map<String, Reading> {
    if (raw == null) return emptyMap()
    return runCatching {
            val health = JsonParser.parseString(raw).asJsonObject.get("health")
            val type = object : TypeToken<Map<String, Reading>>() {}.type
            // Keep every reading that is still valid instead of dropping all of them
            // because of one bad entry.
            Gson().fromJson<Map<String, Reading>>(health, type).orEmpty().filter { entry ->
                runCatching { validateHealthHistory(mapOf(entry.key to entry.value)) }.isSuccess
            }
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

@Composable
internal fun RecoveryExportButton(
    pass: String,
    label: String,
    enabled: Boolean = true,
    snapshot: () -> String,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var waiting by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf("") }
    val export =
        rememberLauncherForActivityResult(CreateDocument("application/octet-stream")) { uri ->
            if (uri == null) {
                waiting = false
                return@rememberLauncherForActivityResult
            }
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        val payload = encryptedRecoveryCopy(snapshot(), pass)
                        checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).use {
                            it.write(payload)
                        }
                    }
                    result = "Encrypted recovery copy saved."
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    result = "Couldn’t save the recovery copy. Check the destination."
                } finally {
                    waiting = false
                }
            }
        }
    OutlinedButton(
        {
            waiting = true
            export.launch("MiraFit-recovery-" + java.time.LocalDate.now() + ".mfr")
        },
        enabled = enabled && pass.length >= 10 && !waiting,
        shape = ControlShape,
    ) {
        Text(label)
    }
    if (result.isNotBlank()) Hint(result)
}

@Composable
internal fun DiaryRecovery(raw: String?, retry: () -> Unit, recovered: (Diary) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pass by remember { mutableStateOf("") }
    var info by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<Diary?>(null) }
    val choose =
        rememberLauncherForActivityResult(OpenDocument()) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            scope.launch {
                busy = true
                info = "Checking backup…"
                preview = null
                try {
                    preview =
                        withContext(Dispatchers.IO) {
                            val bytes =
                                checkNotNull(context.contentResolver.openInputStream(uri)).use {
                                    it.readBytes()
                                }
                            recoverDiaryBackup(bytes, pass, validLocalHealth(raw))
                        }
                    info = "Backup verified."
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    info = "Couldn’t open this backup. Check the file and passphrase."
                } finally {
                    busy = false
                }
            }
        }
    Column(
        Modifier.fillMaxSize()
            .safeDrawingPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Panel {
            Heading("Diary recovery")
            Hint("MiraFit couldn’t open your diary. The saved data is still on this device.")
            TextButton(retry, enabled = !busy) { Text("Retry opening diary") }
            Input("Passphrase · 10+ characters", pass, secret = true) {
                pass = it
                preview = null
            }
            if (raw != null) {
                Hint(
                    "Export an encrypted copy of your original snapshot before restoring if you want to keep it off this device."
                )
                RecoveryExportButton(pass, "Export recovery copy", !busy) { raw }
            } else {
                Hint("Export is unavailable because MiraFit couldn’t read the local snapshot.")
            }
            OutlinedButton(
                { choose.launch(arrayOf("*/*")) },
                enabled = pass.length >= 10 && !busy,
                shape = ControlShape,
            ) {
                Text("Choose backup")
            }
            if (info.isNotBlank()) Hint(info)
        }
    }
    preview?.let { diary ->
        AlertDialog(
            onDismissRequest = { preview = null },
            title = { Text("Restore this diary?") },
            text = {
                Text(
                    "Restore " +
                        diary.log.size +
                        " entries and " +
                        diary.foods.size +
                        " foods and recipes. MiraFit keeps a recovery copy of the previous snapshot when it can read it."
                )
            },
            confirmButton = {
                TextButton({
                    preview = null
                    busy = true
                    scope.launch {
                        try {
                            val restored =
                                withContext(Dispatchers.IO) {
                                    installRecoveredDiary(LocalDb.open(context), diary) {
                                        keepRecoverySnapshot(recoverySnapshotFile(context), it)
                                    }
                                }
                            runCatching { scheduleBackup(context) }
                            recovered(restored)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            info = "Couldn’t restore the diary. The existing snapshot was kept."
                        } finally {
                            busy = false
                        }
                    }
                }) {
                    Text("Restore diary")
                }
            },
            dismissButton = { TextButton({ preview = null }) { Text("Cancel") } },
        )
    }
}
