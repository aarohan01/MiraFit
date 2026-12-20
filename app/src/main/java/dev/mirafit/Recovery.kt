package dev.mirafit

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
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.coroutines.*

// Health readings are not part of meal backups. Keep any that can still be read from
// the stored diary so a restore does not lose them.
fun salvageHealth(raw: String?): Map<String, Reading> =
    runCatching {
            val parsed = Gson().fromJson(raw ?: return emptyMap(), Diary::class.java)
            parsed.health.filter { (day, r) ->
                runCatching { LocalDate.parse(day) }.isSuccess &&
                    listOfNotNull(r.kg, r.steps, r.active, r.burn).all {
                        it.isFinite() && it >= 0
                    }
            }
        }
        .getOrDefault(emptyMap())

// Shown instead of the app when the saved diary cannot be opened. Nothing is changed
// unless the user chooses to restore a backup, and the unreadable data is kept first.
@Composable
fun Recovery(stored: String?, problem: String, retry: () -> Unit, restored: (Diary) -> Unit) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    var pass by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var preview by remember { mutableStateOf<Diary?>(null) }
    var working by remember { mutableStateOf(false) }
    val export =
        rememberLauncherForActivityResult(CreateDocument("application/json")) { uri ->
            if (uri != null && stored != null)
                scope.launch {
                    status =
                        try {
                            withContext(Dispatchers.IO) {
                                checkNotNull(c.contentResolver.openOutputStream(uri, "wt")).use {
                                    it.write(stored.toByteArray())
                                }
                            }
                            "Saved a copy of the stored data."
                        } catch (e: Exception) {
                            "Could not save the copy. Try another location."
                        }
                }
        }
    val load =
        rememberLauncherForActivityResult(OpenDocument()) { uri ->
            if (uri != null)
                scope.launch {
                    preview = null
                    status = "Checking backup…"
                    status =
                        try {
                            preview =
                                withContext(Dispatchers.IO) {
                                    val bytes =
                                        checkNotNull(c.contentResolver.openInputStream(uri)).use {
                                            it.readBytes()
                                        }
                                    restore(
                                        bytes,
                                        pass,
                                        Diary(foods = emptyList(), health = salvageHealth(stored)),
                                    )
                                }
                            "Backup verified."
                        } catch (e: Exception) {
                            "Unable to read that backup. Check the file and passphrase."
                        }
                }
        }
    Column(
        Modifier.fillMaxSize()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Heading("Your diary couldn’t be opened")
        Text("MiraFit found saved data but couldn’t read it. Nothing has been changed or deleted.")
        Hint("Details: $problem")
        Panel {
            Heading("1 · Keep a copy")
            Hint("Save the stored data as a file before trying anything else.")
            Action("Save a copy of the stored data", stored != null && !working) {
                export.launch("mirafit-unreadable-${LocalDate.now()}.json")
            }
        }
        Panel {
            Heading("2 · Restore a backup")
            Hint(
                "Choose an encrypted .mfit backup. Health readings saved on this phone are kept where they can still be read."
            )
            Input("Backup passphrase", pass, secret = true) { pass = it }
            OutlinedButton(
                { load.launch(arrayOf("*/*")) },
                Modifier.fillMaxWidth().heightIn(min = 48.dp),
                enabled = pass.length >= 10 && !working,
                shape = ControlShape,
            ) {
                Text("Choose backup file")
            }
        }
        if (status.isNotBlank()) Text(status)
        TextButton(retry, enabled = !working) { Text("Try opening again") }
    }
    preview?.let { v ->
        AlertDialog(
            onDismissRequest = { preview = null },
            title = { Text("Replace with backup?") },
            text = {
                Text(
                    "Restore ${v.log.size} entries and ${v.foods.size} foods and recipes. A copy of the unreadable data is kept on this phone."
                )
            },
            confirmButton = {
                TextButton({
                    preview = null
                    working = true
                    scope.launch {
                        try {
                            val next =
                                withContext(Dispatchers.IO) {
                                    if (stored != null) {
                                        val stamp =
                                            LocalDateTime.now().withNano(0).toString().replace(':', '-')
                                        File(c.filesDir, "recovery")
                                            .apply { mkdirs() }
                                            .resolve("unreadable-$stamp.json")
                                            .writeText(stored)
                                    }
                                    val fresh = v.catalogUpdate().validate()
                                    LocalDb.open(c).snapshots().save(Snapshot(json = encode(fresh)))
                                    fresh
                                }
                            restored(next)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            status = "Restore failed. Your stored data is unchanged."
                        } finally {
                            working = false
                        }
                    }
                }) {
                    Text("Replace diary")
                }
            },
            dismissButton = { TextButton({ preview = null }) { Text("Cancel") } },
        )
    }
}
