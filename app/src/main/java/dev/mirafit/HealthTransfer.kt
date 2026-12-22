package dev.mirafit

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.google.gson.Gson
import java.security.SecureRandom
import java.time.LocalDate
import javax.crypto.Cipher
import kotlinx.coroutines.*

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

@Composable
fun HealthTransfer(d: Diary, pass: String, save: (Diary) -> Unit) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    var info by remember { mutableStateOf("") }
    var preview by remember(d) { mutableStateOf<Map<String, Reading>?>(null) }
    val out =
        rememberLauncherForActivityResult(CreateDocument("application/octet-stream")) { uri ->
            if (uri != null)
                scope.launch {
                    info =
                        runCatching {
                                withContext(Dispatchers.IO) {
                                    val bytes = healthFile(d, pass)
                                    checkNotNull(c.contentResolver.openOutputStream(uri, "wt"))
                                        .use { it.write(bytes) }
                                }
                                "Health file saved"
                            }
                            .getOrDefault("Could not save health file")
                }
        }
    val load =
        rememberLauncherForActivityResult(OpenDocument()) { uri ->
            if (uri != null)
                scope.launch {
                    preview = null
                    info =
                        runCatching {
                                preview =
                                    withContext(Dispatchers.IO) {
                                        checkNotNull(c.contentResolver.openInputStream(uri))
                                            .use { readHealthFile(it.readNBytes(8000000), pass) }
                                            .filterKeys { it !in d.health }
                                    }
                                "Existing days will stay unchanged."
                            }
                            .getOrDefault("Check the health file and passphrase.")
                }
        }
    Panel {
        Heading("Move health readings")
        Hint("Optional, separate encrypted file. Enter a passphrase above. Choose private storage.")
        OutlinedButton(
            { out.launch("Health-" + LocalDate.now() + ".mfh") },
            enabled = pass.length >= 10 && d.health.isNotEmpty(),
            shape = ControlShape,
        ) {
            Text("Export health only")
        }
        TextButton({ load.launch(arrayOf("*/*")) }, enabled = pass.length >= 10) {
            Text("Check health file")
        }
        if (info.isNotEmpty()) Hint(info)
        preview?.let { rows ->
            Action("Import ${rows.size} missing days", rows.isNotEmpty()) {
                save(d.copy(health = d.health + rows))
                preview = null
                info = ""
            }
        }
    }
}

@Composable
fun InboxLink(set: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val c = LocalContext.current
    var error by remember { mutableStateOf("") }
    val pick =
        rememberLauncherForActivityResult(OpenDocument()) { uri ->
            if (uri != null)
                scope.launch {
                    set("")
                    try {
                        val text =
                            withContext(Dispatchers.IO) {
                                checkNotNull(c.contentResolver.openInputStream(uri))
                                    .use { it.readNBytes(96001).decodeToString() }
                                    .also { request(it) }
                            }
                        set(text)
                        error = ""
                    } catch (e: Exception) {
                        error = "Choose a Mira request JSON file."
                    }
                }
        }
    Hint(
        "Optional private inbox. Export JSON below and upload it there to share meals with Mira. Download a request and review it here."
    )
    OutlinedButton({
        runCatching {
                c.startActivity(
                    Intent(
                        Intent.ACTION_VIEW,
                        Uri.parse("https://mirafit-meals-inbox.chatnobodys.chatgpt.site"),
                    )
                )
            }
            .onFailure { error = "Open the inbox link in your browser." }
    }, shape = ControlShape) {
        Text("Open Mira inbox")
    }
    TextButton({ pick.launch(arrayOf("*/*")) }) { Text("Open request file") }
    if (error.isNotBlank()) Hint(error)
}
