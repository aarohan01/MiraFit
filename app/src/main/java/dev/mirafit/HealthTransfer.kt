package dev.mirafit

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import com.google.gson.Gson
import java.security.SecureRandom
import java.time.LocalDate
import javax.crypto.Cipher

fun healthFile(d: Diary, pass: String): ByteArray {
    val salt = ByteArray(16)
    val iv = ByteArray(12)
    SecureRandom().apply {
        nextBytes(salt)
        nextBytes(iv)
    }
    val cipher = cipher(pass, salt, iv, Cipher.ENCRYPT_MODE)
    cipher.updateAAD("MFH1".toByteArray())
    return "MFH1".toByteArray() + salt + iv + cipher.doFinal(Gson().toJson(d.health).toByteArray())
}

fun readHealthFile(bytes: ByteArray, pass: String): Map<String, Reading> {
    require(bytes.size > 48 && bytes.copyOfRange(0, 4).decodeToString() == "MFH1")
    val c = cipher(pass, bytes.copyOfRange(4, 20), bytes.copyOfRange(20, 32), Cipher.DECRYPT_MODE)
    c.updateAAD(bytes.copyOfRange(0, 4))
    val type = object : com.google.gson.reflect.TypeToken<Map<String, Reading>>() {}.type
    return Gson()
        .fromJson<Map<String, Reading>>(
            c.doFinal(bytes, 32, bytes.size - 32).decodeToString(),
            type,
        )
        .also { map ->
            map.forEach { (day, r) ->
                LocalDate.parse(day)
                require(
                    listOfNotNull(r.kg, r.steps, r.active, r.burn).all {
                        it.isFinite() && it in 0.0..1e7
                    } && (r.kg ?: 1.0) > 0 && (r.steps ?: 0.0) % 1.0 == 0.0
                )
            }
        }
}

private const val SAVE_READINGS = "Save readings to a file"
private const val LOAD_READINGS = "Load readings from a file"

/** Moves only the readings to another phone, in a file of their own. A backup of the diary has them too. */
@Composable
internal fun HealthTransfer(d: Diary, save: (Diary) -> Unit) {
    var asking by remember { mutableStateOf(false) }
    var told by remember { mutableStateOf<Told?>(null) }
    var file by remember { mutableStateOf<Uri?>(null) }
    var found by remember { mutableStateOf<Map<String, Reading>?>(null) }
    val saver = rememberFileSaver { told = it }
    val open = rememberLauncherForActivityResult(OpenDocument()) { file = it }

    ListCard(inset = BesideIcon) {
        add {
            TaskRow(
                SAVE_READINGS,
                if (d.health.isEmpty()) "There are no readings yet" else "To move them to another phone, encrypted",
                R.drawable.ic_filedown, told,
                d.health.isNotEmpty(),
            ) {
                asking = true
            }
        }
        add {
            TaskRow(LOAD_READINGS, "Adds only the days you don’t have", R.drawable.ic_restore, told) {
                told = null
                open.launch(arrayOf("*/*"))
            }
        }
    }
    if (asking)
        AskSheet(SAVE_READINGS, { asking = false }) {
            PassphraseForm(Passphrase.NEW) { pass ->
                Action("Choose where to save", pass != null) {
                    asking = false
                    saver.save(SAVE_READINGS, "Health-" + LocalDate.now() + ".mfh") { healthFile(d, pass!!) }
                }
            }
        }
    file?.let { uri ->
        OpenWithPassphrase(LOAD_READINGS, uri, ::readHealthFile, { file = null }) { readings ->
            val new = readings.filterKeys { it !in d.health }
            if (new.isEmpty()) told = Told(LOAD_READINGS, "You already have every day in this file")
            else found = new
        }
    }
    found?.let { days ->
        AlertDialog(
            onDismissRequest = { found = null },
            title = { Text("Add these readings?") },
            text = {
                Text(
                    (if (days.size == 1) "1 day is added." else "${days.size} days are added.") +
                        " Days that you already have stay as they are."
                )
            },
            confirmButton = {
                DialogAction({
                    save(d.copy(health = days + d.health))
                    found = null
                }) {
                    Text("Add")
                }
            },
            dismissButton = { DialogAction({ found = null }) { Text("Cancel") } },
        )
    }
}
