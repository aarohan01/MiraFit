package dev.mirafit

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.provider.DocumentsContract
import android.security.keystore.*
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts.*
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

private fun SharedPreferences.day(name: String): LocalDate? =
    getString(name, null)?.take(10)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

/** The day of the last automatic copy that is not on this phone. */
internal fun lastAway(c: Context): LocalDate? {
    val p = c.prefs()
    if (p.contains("away")) return p.day("away")
    // Up to 0.6.16 only the place itself tells it.
    val dest = p.getString("dest", null) ?: return null
    return if (dest != "drive" && staysOnPhone(Uri.parse(dest))) null else p.day("last")
}

/** Whether backups run by themselves, whether the last one failed, and the day of the last good one. */
internal fun automaticBackup(c: Context): BackupState {
    val p = c.prefs()
    return BackupState(
        automatic = p.contains("dest"),
        failed = p.getString("status", "").orEmpty().startsWith(BACKUP_FAILED),
        last = p.day("last"),
        since = p.day("since"),
    )
}

private val lock = Mutex()

/** Gives back the access to folders that automatic backups no longer use. [keep] is the one in use. */
internal fun giveBackFolders(c: Context, keep: String? = null) {
    val files = c.contentResolver
    files.persistedUriPermissions.filter { it.uri.toString() != keep }.forEach {
        val held =
            (if (it.isReadPermission) Intent.FLAG_GRANT_READ_URI_PERMISSION else 0) or
                (if (it.isWritePermission) Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0)
        // The folder can be gone. That must not stop the others.
        runCatching { files.releasePersistableUriPermission(it.uri, held) }
    }
}

fun scheduleBackup(c: Context, now: Boolean = false) {
    val prefs = c.prefs()
    if (!prefs.contains("dest")) {
        // Up to 0.6.17 the access stayed after automatic backups were turned off. A folder that is being chosen right
        // now holds the lock.
        if (lock.tryLock())
            try {
                if (!prefs.contains("dest")) giveBackFolders(c)
            } finally {
                lock.unlock()
            }
        return
    }
    // Backups that were turned on before 0.6.17 count from now, so that one that never comes is noticed.
    if (!prefs.contains("since")) prefs.edit().putString("since", LocalDate.now().toString()).apply()
    val w = WorkManager.getInstance(c)
    val limits =
        Constraints.Builder()
            .apply {
                if (prefs.getString("dest", "") == "drive")
                    setRequiredNetworkType(NetworkType.CONNECTED)
            }
            .build()
    // Only Google Drive needs the internet, so another place changes what the daily backup waits for.
    val place = if (prefs.getString("dest", "") == "drive") "drive" else "folder"
    val same = prefs.getString("daily", null) == place
    if (!same) prefs.edit().putString("daily", place).apply()
    w.enqueueUniquePeriodicWork(
        "daily",
        if (same) ExistingPeriodicWorkPolicy.KEEP else ExistingPeriodicWorkPolicy.UPDATE,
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
    try {
        verifyCopy(bytes, store.read(ref, bytes.size + 1))
    } catch (e: Exception) {
        // A copy that may be broken must not lie among the good ones.
        runCatching { store.drop(ref) }
        throw e
    }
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
        try {
            checkNotNull(files.openOutputStream(ref, "wt")).use { it.write(bytes) }
        } catch (e: Exception) {
            runCatching { drop(ref.toString()) }
            throw e
        }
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

/** What goes wrong at Google in [block] is told in words that Settings can show. */
private inline fun <T> google(block: () -> T): T =
    try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        throw GoogleTrouble(googleProblem(e))
    }

private class Drive(c: Context) : BackupStore {
    // Without a token Google wants to ask again, which only a page can do.
    val token = google {
        Tasks.await(Identity.getAuthorizationClient(c).authorize(driveAuth), 45, TimeUnit.SECONDS).accessToken
            ?: throw GoogleTrouble(SIGN_IN_AGAIN)
    }

    fun call(
        path: String,
        data: ByteArray? = null,
        mime: String = "application/json",
        limit: Int = 65536,
        patch: Boolean = false,
    ): ByteArray = google {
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
            h.refuseUnlessGood()
            h.inputStream.use { it.readNBytes(limit) }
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
                        DiaryStore.open(c)
                            ?: run {
                                prefs
                                    .edit()
                                    .putString("status", "Waiting for your first saved change")
                                    .apply()
                                return@withLock Result.success()
                            }
                    val hash = encode(diary).toByteArray().digest()
                    if (
                        !inputData.getBoolean("force", false) && prefs.getString("hash", "") == hash
                    )
                        return@withLock Result.success()
                    val pass = unlock(prefs.getString("pass", "")!!)
                    val bytes = provenBackup(diary, pass, FoodPhotos.read(c, encode(diary)))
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
                            .apply {
                                val here = dest != "drive" && staysOnPhone(Uri.parse(dest))
                                putString("away", if (here) lastAway(c)?.toString().orEmpty() else time.toLocalDate().toString())
                            }
                            .remove("reason")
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
                    prefs.edit().putString("status", BACKUP_FAILED).putString("reason", (e as? GoogleTrouble)?.message).apply()
                    if (runAttemptCount < 3) Result.retry() else Result.failure()
                }
            }
        }
}

/** What Settings shows of the automatic backups while they are on. */
internal data class AutoBackup(
    /** "Google Drive", or the name of the folder. */
    val place: String,
    val drive: Boolean,
    val failed: Boolean = false,
    val waiting: Boolean = false,
    /** Why the last one failed, when Google said so. */
    val reason: String? = null,
    /** Copies that are old enough to go could not be removed. */
    val leftovers: Boolean = false,
    val last: LocalDateTime? = null,
)

/** The automatic backups as they stand, or null while they are off. */
internal fun autoBackup(c: Context): AutoBackup? {
    val p = c.prefs()
    val dest = p.getString("dest", null) ?: return null
    val status = p.getString("status", "").orEmpty()
    return AutoBackup(
        place = if (dest == "drive") "Google Drive" else folderName(Uri.parse(dest)),
        drive = dest == "drive",
        failed = status.startsWith(BACKUP_FAILED),
        reason = p.getString("reason", null),
        waiting = status.startsWith("Waiting"),
        leftovers = "older copies" in status,
        last = p.getString("last", null)?.let {
            runCatching { LocalDateTime.parse(it.replace(' ', 'T')) }.getOrNull()
        },
    )
}

/** "MiraFit folder" for the folder "primary:Documents/MiraFit". Some places give no name that can be read. */
internal fun folderName(tree: Uri): String {
    val path = runCatching { DocumentsContract.getTreeDocumentId(tree) }.getOrNull().orEmpty()
    val name = path.substringAfterLast(':').substringAfterLast('/')
    return if (':' in path && name.isNotBlank()) "$name folder" else "Your folder"
}

/** Turns automatic backups on, gives them another place, and turns them off. */
@Stable
internal class AutoSetup(private val c: Context, private val scope: CoroutineScope) {
    private val prefs = c.prefs()
    private val changed =
        SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> now = autoBackup(c) }
    private var pass: String? = null
    /** What waits for Google's yes. */
    private var allowed: () -> Unit = { start("drive") }
    var askForFolder: () -> Unit = {}
    var askGoogle: (IntentSenderRequest) -> Unit = {}

    var now by mutableStateOf(autoBackup(c))
        private set
    var working by mutableStateOf(false)
        private set
    var problem by mutableStateOf("")
        private set

    /** Backups run in the background, so what is shown follows them. */
    fun follow(): () -> Unit {
        now = autoBackup(c)
        prefs.registerOnSharedPreferenceChangeListener(changed)
        return { prefs.unregisterOnSharedPreferenceChangeListener(changed) }
    }

    fun forget() {
        problem = ""
    }

    /** Copies are locked with [pass], or without one, with the passphrase that is in use already. */
    fun useFolder(pass: String?) {
        this.pass = pass
        problem = ""
        askForFolder()
    }

    fun folderChosen(uri: Uri?) {
        if (uri != null) start(uri.toString())
    }

    fun useDrive(pass: String?) {
        this.pass = pass
        askGoogleFirst { start("drive") }
    }

    private fun askGoogleFirst(then: () -> Unit) {
        problem = ""
        allowed = then
        Identity.getAuthorizationClient(c)
            .authorize(driveAuth)
            .addOnSuccessListener {
                if (it.hasResolution()) askGoogle(IntentSenderRequest.Builder(it.pendingIntent!!).build())
                else if (it.accessToken != null) then()
                else problem = NO_ACCESS
            }
            .addOnFailureListener { problem = googleProblem(it) }
    }

    /** [answer] is null when the page of Google was closed. */
    fun googleAnswered(answer: Intent?) {
        googleAnswer(c, answer).onSuccess { allowed() }.onFailure { problem = googleProblem(it) }
    }

    fun backUpNow() {
        prefs.edit().putString("status", "Waiting").apply()
        scheduleBackup(c, true)
    }

    /** Google can want to be asked again, so a backup to Google Drive that failed goes past it first. */
    fun tryAgain() {
        if (now?.drive == true) askGoogleFirst(::backUpNow) else backUpNow()
    }

    private fun start(dest: String) = change {
        val sealed = pass?.let(::seal) ?: checkNotNull(prefs.getString("pass", null))
        if (dest != "drive")
            c.contentResolver.takePersistableUriPermission(
                Uri.parse(dest),
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        // The list of copies belongs to the place before. They stay there, so the day of the last one still counts.
        val last = prefs.getString("last", null)
        val away = lastAway(c)?.toString().orEmpty()
        check(
            prefs.edit()
                .clear()
                .putString("pass", sealed)
                .putString("dest", dest)
                .putString("status", "Waiting")
                .putString("last", last)
                .putString("away", away)
                .putString("since", LocalDate.now().toString())
                .commit()
        )
        giveBackFolders(c, keep = dest)
        scheduleBackup(c, true)
    }

    /** The copies that were made stay where they are, and MiraFit can no longer open their folder. */
    fun turnOff() = change {
        val w = WorkManager.getInstance(c)
        listOf("manual", "daily", "changed").forEach { w.cancelUniqueWork(it) }
        // So that the reminder still knows of them.
        val away = lastAway(c)
        automaticBackup(c).last?.let { noteBackupSaved(c, here = away != it, day = it) }
        away?.let { noteBackupSaved(c, day = it) }
        check(prefs.edit().clear().commit())
        giveBackFolders(c)
        KeyStore.getInstance("AndroidKeyStore").apply {
            load(null)
            deleteEntry(alias)
        }
    }

    private fun change(steps: () -> Unit) {
        working = true
        problem = ""
        scope.launch {
            try {
                withContext(Dispatchers.IO) { lock.withLock { steps() } }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                problem = "That did not work. Check the place you chose and try again."
            } finally {
                now = autoBackup(c)
                working = false
                pass = null
            }
        }
    }
}

@Composable
internal fun rememberAutoSetup(): AutoSetup {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    val setup = remember { AutoSetup(c, scope) }
    val folder = rememberLauncherForActivityResult(OpenDocumentTree(), setup::folderChosen)
    val consent = rememberLauncherForActivityResult(StartIntentSenderForResult()) { setup.googleAnswered(it.data) }
    SideEffect {
        setup.askForFolder = { folder.launch(null) }
        setup.askGoogle = consent::launch
    }
    DisposableEffect(setup) {
        val stop = setup.follow()
        onDispose(stop)
    }
    return setup
}
