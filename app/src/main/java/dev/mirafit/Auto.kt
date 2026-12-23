package dev.mirafit

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.security.keystore.*
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.work.*
import com.google.android.gms.auth.api.identity.*
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Tasks
import com.google.gson.Gson
import com.google.gson.JsonParser
import java.net.*
import java.security.KeyStore
import java.security.MessageDigest
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit
import javax.crypto.*
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.*

data class Checkpoint(val day: String, val uri: String)

fun retained(history: List<Checkpoint>): Set<Checkpoint> {
    val latest = history.asReversed().distinctBy { it.day }
    return (latest.take(14) + latest.distinctBy { it.day.take(7) }.take(6)).toSet()
}

private const val alias = "MiraFitAutoV1"

private fun secret(create: Boolean): SecretKey {
    val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    (store.getKey(alias, null) as? SecretKey)?.let {
        return it
    }
    require(create)
    return KeyGenerator.getInstance("AES", "AndroidKeyStore")
        .apply {
            init(
                KeyGenParameterSpec.Builder(
                        alias,
                        KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                    )
                    .setBlockModes("GCM")
                    .setEncryptionPaddings("NoPadding")
                    .setKeySize(256)
                    .build()
            )
        }
        .generateKey()
}

private fun seal(pass: String): String {
    require(pass.length >= 10)
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE, secret(true))
    return Base64.encodeToString(cipher.iv + cipher.doFinal(pass.toByteArray()), Base64.NO_WRAP)
}

private fun unlock(value: String): String {
    val bytes = Base64.decode(value, Base64.NO_WRAP)
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.DECRYPT_MODE, secret(false), GCMParameterSpec(128, bytes, 0, 12))
    return cipher.doFinal(bytes, 12, bytes.size - 12).decodeToString()
}

private fun Context.prefs() = getSharedPreferences("AutoBackup", Context.MODE_PRIVATE)

private const val BACKUP_FAILED = "Backup failed"

/** Whether backups run by themselves, whether the last one failed, and the day of the last good one. */
internal fun automaticBackup(c: Context): BackupState {
    val p = c.prefs()
    val last = p.getString("last", null)?.take(10)
    return BackupState(
        automatic = p.contains("dest"),
        failed = p.getString("status", "").orEmpty().startsWith(BACKUP_FAILED),
        last = last?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
    )
}

private val lock = Mutex()

fun scheduleBackup(c: Context, now: Boolean = false) {
    val prefs = c.prefs()
    if (!prefs.contains("dest")) return
    val w = WorkManager.getInstance(c)
    val limits =
        Constraints.Builder()
            .apply {
                if (prefs.getString("dest", "") == "drive")
                    setRequiredNetworkType(NetworkType.CONNECTED)
            }
            .build()
    w.enqueueUniquePeriodicWork(
        "daily",
        ExistingPeriodicWorkPolicy.KEEP,
        PeriodicWorkRequestBuilder<DiaryWorker>(12, TimeUnit.HOURS)
            .setConstraints(limits)
            .setInitialDelay(12, TimeUnit.HOURS)
            .build(),
    )
    w.enqueueUniqueWork(
        if (now) "manual" else "changed",
        ExistingWorkPolicy.REPLACE,
        OneTimeWorkRequestBuilder<DiaryWorker>()
            .setInputData(workDataOf("force" to now))
            .setConstraints(limits)
            .setInitialDelay(if (now) 0L else 90L, TimeUnit.SECONDS)
            .build(),
    )
}

fun verifyCopy(original: ByteArray, readBack: ByteArray) {
    check(original.contentEquals(readBack)) { "Incomplete copy" }
}

interface BackupStore {
    fun write(name: String, bytes: ByteArray): String

    fun read(ref: String, limit: Int): ByteArray

    fun drop(ref: String)
}

fun safeWrite(store: BackupStore, name: String, bytes: ByteArray): String {
    val ref = store.write(name, bytes)
    verifyCopy(bytes, store.read(ref, bytes.size + 1))
    return ref
}

private class Folder(c: Context, private val tree: Uri) : BackupStore {
    val files = c.contentResolver

    override fun write(name: String, bytes: ByteArray): String {
        val root =
            DocumentsContract.buildDocumentUriUsingTree(
                tree,
                DocumentsContract.getTreeDocumentId(tree),
            )
        val ref =
            checkNotNull(
                DocumentsContract.createDocument(files, root, "application/octet-stream", name)
            )
        checkNotNull(files.openOutputStream(ref, "wt")).use { it.write(bytes) }
        return ref.toString()
    }

    override fun read(ref: String, limit: Int) =
        checkNotNull(files.openInputStream(Uri.parse(ref))).use { it.readNBytes(limit) }

    override fun drop(ref: String) {
        check(DocumentsContract.deleteDocument(files, Uri.parse(ref)))
    }
}

private val driveAuth
    get() =
        AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope("https://www.googleapis.com/auth/drive.file")))
            .build()

private class Drive(c: Context) : BackupStore {
    val token =
        checkNotNull(
            Tasks.await(
                    Identity.getAuthorizationClient(c).authorize(driveAuth),
                    45,
                    TimeUnit.SECONDS,
                )
                .accessToken
        )

    fun call(
        path: String,
        data: ByteArray? = null,
        mime: String = "application/json",
        limit: Int = 65536,
        patch: Boolean = false,
    ): ByteArray {
        val h = URL("https://www.googleapis.com/" + path).openConnection() as HttpURLConnection
        try {
            h.instanceFollowRedirects = false
            h.connectTimeout = 15000
            h.readTimeout = 35000
            h.setRequestProperty("Authorization", "Bearer " + token)
            if (data != null) {
                h.requestMethod = if (patch) "PATCH" else "POST"
                h.setRequestProperty("Content-Type", mime)
                h.doOutput = true
                h.outputStream.use { it.write(data) }
            }
            check(h.responseCode in 200..299)
            return h.inputStream.use { it.readNBytes(limit) }
        } finally {
            h.disconnect()
        }
    }

    override fun write(name: String, bytes: ByteArray): String {
        val b = id()
        val header =
            "--$b\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n" +
                Gson().toJson(mapOf("name" to name)) +
                "\r\n--$b\r\nContent-Type: application/octet-stream\r\n\r\n"
        val content = header.toByteArray() + bytes + "\r\n--$b--\r\n".toByteArray()
        return JsonParser.parseString(
                call(
                        "upload/drive/v3/files?uploadType=multipart&fields=id",
                        content,
                        "multipart/related; boundary=$b",
                    )
                    .decodeToString()
            )
            .asJsonObject
            .get("id")
            .asString
            .also { require(it.matches(Regex("[A-Za-z0-9_-]+"))) }
    }

    override fun read(ref: String, limit: Int) =
        call("drive/v3/files/$ref?alt=media", limit = limit)

    override fun drop(ref: String) {
        call(
            "drive/v3/files/$ref",
            Gson().toJson(mapOf("trashed" to true)).toByteArray(),
            patch = true,
        )
    }
}

private fun ByteArray.digest() =
    Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(this), Base64.NO_WRAP)

class DiaryWorker(val c: Context, params: WorkerParameters) : CoroutineWorker(c, params) {
    override suspend fun doWork(): Result =
        withContext(Dispatchers.IO) {
            lock.withLock {
                val prefs = c.prefs()
                val dest = prefs.getString("dest", null) ?: return@withLock Result.success()
                try {
                    val diary =
                        LocalDb.open(c).snapshots().get()?.let { decode(it.json) }
                            ?: run {
                                prefs
                                    .edit()
                                    .putString("status", "Waiting for your first saved change")
                                    .apply()
                                return@withLock Result.success()
                            }
                    val hash = encode(diary.copy(health = emptyMap())).toByteArray().digest()
                    if (
                        !inputData.getBoolean("force", false) && prefs.getString("hash", "") == hash
                    )
                        return@withLock Result.success()
                    val pass = unlock(prefs.getString("pass", "")!!)
                    val bytes = backup(diary, pass, FoodPhotos.read(c, encode(diary)))
                    val store = if (dest == "drive") Drive(c) else Folder(c, Uri.parse(dest))
                    val time = LocalDateTime.now().withNano(0)
                    val ref = safeWrite(store, "MiraFit-${time.toLocalDate()}-${id()}.mfit", bytes)
                    ensureActive()
                    val history =
                        Gson()
                            .fromJson(
                                prefs.getString("history", "[]"),
                                Array<Checkpoint>::class.java,
                            )
                            .toList() + Checkpoint(time.toLocalDate().toString(), ref)
                    check(
                        prefs
                            .edit()
                            .putString("history", Gson().toJson(history))
                            .putString("hash", hash)
                            .putString("last", time.toString().replace('T', ' '))
                            .putString("status", "Verified")
                            .commit()
                    )
                    val keep = retained(history)
                    val remaining =
                        history.filter {
                            it in keep || runCatching { store.drop(it.uri) }.isFailure
                        }
                    prefs
                        .edit()
                        .putString("history", Gson().toJson(remaining))
                        .putString(
                            "status",
                            if (remaining.size > keep.size)
                                "Verified · some older copies could not be removed"
                            else "Verified",
                        )
                        .apply()
                    Result.success()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    prefs
                        .edit()
                        .putString(
                            "status",
                            "$BACKUP_FAILED · check storage, Google access or re-enable backups. Earlier copies kept.",
                        )
                        .apply()
                    if (runAttemptCount < 3) Result.retry() else Result.failure()
                }
            }
        }
}

@Composable
fun AutoPanel(pass: String) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    val p = remember { c.prefs() }
    var status by remember { mutableStateOf("") }
    var active by remember { mutableStateOf(p.contains("dest")) }
    var problem by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (isActive) {
            active = p.contains("dest")
            val location =
                if (p.getString("dest", "") == "drive") "Google Drive" else "Selected folder"
            status =
                if (active)
                    "$location · ${p.getString("status","Waiting")}\nLast verified · ${p.getString("last","None yet")}"
                else "Off"
            delay(1200)
        }
    }
    fun configure(dest: String?) {
        working = true
        problem = ""
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    lock.withLock {
                        val w = WorkManager.getInstance(c)
                        if (dest == null) {
                            listOf("manual", "daily", "changed").forEach { w.cancelUniqueWork(it) }
                            check(p.edit().clear().commit())
                            KeyStore.getInstance("AndroidKeyStore").apply {
                                load(null)
                                deleteEntry(alias)
                            }
                        } else {
                            val sealed = seal(pass)
                            if (dest != "drive")
                                c.contentResolver.takePersistableUriPermission(
                                    Uri.parse(dest),
                                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                                )
                            check(
                                p.edit()
                                    .clear()
                                    .putString("pass", sealed)
                                    .putString("dest", dest)
                                    .putString("status", "Waiting")
                                    .commit()
                            )
                            scheduleBackup(c, true)
                        }
                    }
                }
                active = p.contains("dest")
            } catch (e: Exception) {
                problem = "Setup failed. Check access and try again."
            } finally {
                working = false
            }
        }
    }
    val folder =
        rememberLauncherForActivityResult(OpenDocumentTree()) { uri ->
            if (uri != null) configure(uri.toString())
        }
    val consent =
        rememberLauncherForActivityResult(StartIntentSenderForResult()) { r ->
            if (
                runCatching {
                        Identity.getAuthorizationClient(c)
                            .getAuthorizationResultFromIntent(r.data)
                            .accessToken
                    }
                    .getOrNull() != null
            )
                configure("drive")
            else problem = "Drive access not granted."
        }
    Panel {
        Heading("Automatic meal backups")
        Hint(
            "Encrypted backups after changes and a twice-daily check. Keep the latest 14 backup days and 6 months. Health stays separate. Save your passphrase somewhere safe."
        )
        Text(status)
        if (active) {
            Action("Back up now", !working) {
                p.edit().putString("status", "Waiting").apply()
                scheduleBackup(c, true)
            }
            TextAction({ configure(null) }, enabled = !working) { Text("Turn off · keep copies") }
        } else {
            Hint(
                "Enter a passphrase above. Android Keystore protects the local copy. Use a dedicated folder or authorize Drive with a registered APK."
            )
            Action("Choose backup folder", pass.length >= 10 && !working) { folder.launch(null) }
            SecondAction("Enable Google Drive backups", pass.length >= 10 && !working) {
                Identity.getAuthorizationClient(c)
                    .authorize(driveAuth)
                    .addOnSuccessListener {
                        if (it.hasResolution())
                            consent.launch(
                                IntentSenderRequest.Builder(it.pendingIntent!!).build()
                            )
                        else if (it.accessToken != null) configure("drive")
                        else problem = "Drive access unavailable."
                    }
                    .addOnFailureListener {
                        problem = "Check Google OAuth registration or choose a folder."
                    }
            }
        }
        if (problem.isNotBlank()) Text(problem)
    }
}
