package dev.mirafit

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import com.google.android.gms.auth.api.identity.*
import com.google.android.gms.common.api.Scope
import com.google.gson.*
import java.net.*
import java.time.Instant
import kotlinx.coroutines.*

const val title = "MiraFit - Meal sync"
private const val INBOX = "https://mirafit-meals-inbox.chatnobodys.chatgpt.site"
private const val OPEN_INBOX = "Open the Mira inbox"
private const val OPEN_REQUEST = "Open a request file"
private const val root = "https://sheets.googleapis.com/v4/spreadsheets"

private fun sheets(token: String, path: String, body: Any? = null): JsonObject {
    val h = URL(root + path).openConnection() as HttpURLConnection
    try {
        h.connectTimeout = 12000
        h.readTimeout = 20000
        h.instanceFollowRedirects = false
        h.setRequestProperty("Authorization", "Bearer " + token)
        if (body != null) {
            h.doOutput = true
            h.requestMethod = "POST"
            h.setRequestProperty("Content-Type", "application/json")
            h.outputStream.use { it.write(Gson().toJson(body).toByteArray()) }
        }
        check(h.responseCode in 200..299) { "Sheets returned " + h.responseCode }
        return h.inputStream.bufferedReader().use { JsonParser.parseReader(it).asJsonObject }
    } finally {
        h.disconnect()
    }
}

fun rows(d: Diary): Map<String, List<List<Any>>> {
    val gson = Gson()
    val plan = d.planFor(java.time.LocalDate.now())
    val less = plan.deficit + plan.correction
    return mapOf(
        "Foods" to
            listOf(
                listOf(
                    "ID",
                    "Food",
                    "Reference units",
                    "kcal",
                    "Protein",
                    "Carbs",
                    "Fat",
                    "Fiber",
                    "Ingredients",
                    "Source",
                    "Nutrition for other units",
                )
            ) +
                d.foods
                    .filterNot { it.deleted }
                    .map {
                        listOf(
                            it.key,
                            it.name,
                            gson.toJson(it.units),
                            it.n.kcal,
                            it.n.knownProtein ?: "",
                            it.n.knownCarbs ?: "",
                            it.n.knownFat ?: "",
                            it.n.fiber ?: "",
                            gson.toJson(it.parts),
                            it.note,
                            it.servings?.let { list -> gson.toJson(list) }.orEmpty(),
                        )
                    },
        "Diary" to
            listOf(
                listOf(
                    "ID",
                    "Date",
                    "Meal",
                    "Food ID",
                    "Amount",
                    "Unit",
                    "Edible %",
                    "kcal",
                    "Protein",
                    "Carbs",
                    "Fat",
                    "Fiber",
                )
            ) +
                d.log.map {
                    listOf(
                        it.key,
                        it.date,
                        d.categories[it.category],
                        it.portion.food,
                        it.portion.amount,
                        it.portion.unit,
                        it.portion.edible,
                        it.n.kcal,
                        it.n.knownProtein ?: "",
                        it.n.knownCarbs ?: "",
                        it.n.knownFat ?: "",
                        it.n.fiber ?: "",
                    )
                },
        "Status" to
            listOf(
                listOf("Updated UTC", "Categories", "kcal goal", "Protein goal", "Complete days"),
                listOf(
                    Instant.now().toString(),
                    gson.toJson(d.categories),
                    // A goal that follows the burned calories has no number of its own.
                    plan.goal ?: ("burned calories " + (if (less < 0) "+ " else "- ") + kotlin.math.abs(less).f()),
                    d.protein,
                    gson.toJson(d.reportableDays(java.time.LocalDate.now())),
                ),
            ),
    )
}

private fun exchange(c: Context, d: Diary, token: String): List<String> {
    val pref = c.getSharedPreferences("connection", Context.MODE_PRIVATE)
    val tables = rows(d)
    val sid =
        pref.getString("sheet", null)
            ?: run {
                val tabs =
                    (listOf("Inbox") + tables.keys).map {
                        mapOf(
                            "properties" to
                                mapOf(
                                    "title" to it,
                                    "gridProperties" to
                                        mapOf(
                                            "rowCount" to 20000,
                                            "columnCount" to 12,
                                            "frozenRowCount" to 1,
                                        ),
                                )
                        )
                    }
                val sid =
                    sheets(
                            token,
                            "",
                            mapOf("properties" to mapOf("title" to title), "sheets" to tabs),
                        )["spreadsheetId"]
                        .asString
                check(pref.edit().putString("sheet", sid).commit())
                sid
            }
    val values =
        sheets(token, "/$sid/values/Inbox!A2:A")
            .getAsJsonArray("values")
            ?.map { it.asJsonArray.firstOrNull()?.asString ?: "" }
            .orEmpty()
    val data = mutableListOf<Map<String, Any>>()
    fun table(range: String, values: List<List<Any>>) {
        data.add(mapOf("range" to range, "values" to values))
    }
    table("Inbox!A1", listOf(listOf("Request JSON", "Status")))
    if (values.isNotEmpty())
        table(
            "Inbox!B2",
            values.map { v ->
                listOf(
                    runCatching { if (request(v).id in d.applied) "Applied" else "Pending review" }
                        .getOrDefault("Invalid")
                )
            },
        )
    tables.forEach { (tab, list) ->
        val old = pref.getInt(tab, 0)
        require(list.size <= 20000)
        table("$tab!A1", list + List((old - list.size).coerceAtLeast(0)) { List(12) { "" } })
    }
    sheets(token, "/$sid/values:batchUpdate", mapOf("valueInputOption" to "RAW", "data" to data))
    pref.edit().apply { tables.forEach { (tab, list) -> putInt(tab, list.size) } }.apply()
    return values.filter { runCatching { request(it).id !in d.applied }.getOrDefault(false) }
}

/** The page behind Mira requests in Settings. */
@Composable
internal fun MiraPage(d: Diary, save: (Diary) -> Unit) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    var raw by remember { mutableStateOf("") }
    var pasting by remember { mutableStateOf(false) }
    var told by remember { mutableStateOf<Told?>(null) }
    var info by remember { mutableStateOf<String?>(null) }
    var queue by remember { mutableStateOf(emptyList<String>()) }
    var confirm by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    fun sync(token: String?) {
        if (token == null) {
            info = "MiraFit did not get access to Google Sheets."
            return
        }
        scope.launch {
            busy = true
            info = "Syncing meals…"
            try {
                queue = withContext(Dispatchers.IO) { exchange(c, d, token) }
                info = if (queue.size == 1) "Synced. 1 request to review." else "Synced. ${queue.size} requests to review."
            } catch (e: Exception) {
                info = "Sync failed. Check the connection and the access to Google Sheets."
            } finally {
                busy = false
            }
        }
    }
    val auth =
        rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r
            ->
            sync(
                runCatching {
                        Identity.getAuthorizationClient(c)
                            .getAuthorizationResultFromIntent(r.data)
                            .accessToken
                    }
                    .getOrNull()
            )
        }
    val pick =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null)
                scope.launch {
                    pasting = false
                    raw = ""
                    told =
                        try {
                            raw =
                                withContext(Dispatchers.IO) {
                                    checkNotNull(c.contentResolver.openInputStream(uri))
                                        .use { it.readNBytes(96001).decodeToString() }
                                        .also { request(it) }
                                }
                            null
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            Told(OPEN_REQUEST, "This is not a request from Mira", problem = true)
                        }
                }
        }

    ListCard(inset = BesideIcon) {
        add {
            TaskRow(OPEN_INBOX, "In your browser", R.drawable.ic_inbox, told) {
                told =
                    if (runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(INBOX))) }.isSuccess) null
                    else Told(OPEN_INBOX, "No browser could open it", problem = true)
            }
        }
        add {
            TaskRow(OPEN_REQUEST, "A request you downloaded", R.drawable.ic_folder, told) { pick.launch(arrayOf("*/*")) }
        }
        add {
            TaskRow("Paste a request", "Check it before it is added", R.drawable.ic_message, told) {
                told = null
                pasting = true
            }
        }
    }
    if (pasting || raw.isNotBlank())
        Panel {
            val field = remember { FocusRequester() }
            OutlinedTextField(
                raw,
                { raw = it.take(24000) },
                Modifier.fillMaxWidth().focusRequester(field),
                label = { Text("Request") },
                maxLines = 5,
                shape = ControlShape,
            )
            StartTyping(field, pasting && raw.isBlank())
            val value = runCatching { request(raw) }.getOrNull()
            val desc = value?.let { runCatching { d.describe(it) }.getOrNull() }
            if (raw.isNotBlank()) {
                if (desc != null) Text(desc)
                else Problem("This request can’t be used. Its food, date or units don’t fit your diary.")
            }
            if (value != null && desc != null && value.id !in d.applied)
                Action("Add to my diary", !busy) {
                    save(d.applyRequest(value))
                    raw = ""
                    pasting = false
                    if (queue.isNotEmpty()) info = "Sync again to share the updated diary."
                }
            TextAction({
                raw = ""
                pasting = false
            }) {
                Text("Cancel")
            }
        }
    val waiting = queue.filter { request(it).id !in d.applied }
    ListCard(inset = BesideIcon) {
        add {
            SettingRow(
                "Sync with Google Sheets",
                info ?: "Your meals in a private sheet",
                R.drawable.ic_spreadsheet,
                enabled = !busy,
            ) {
                confirm = true
            }
        }
        waiting.forEach { json ->
            add { SettingRow("Review a request", request(json).id, R.drawable.ic_message) { raw = json } }
        }
    }
    CardNote(
        "Nothing is added to your diary until you have checked it. To share your meals with Mira, " +
            "export all data in Backup and upload that file to the inbox."
    )
    if (confirm)
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Sync with Google Sheets?") },
            text = {
                Text(
                    "MiraFit keeps your foods, recipes, meals and goals in a private Google Sheet, and reads the requests that Mira left there. Health readings stay on this phone. Use the Google account that Mira uses."
                )
            },
            confirmButton = {
                DialogAction({
                    confirm = false
                    info = "Waiting for Google…"
                    val req =
                        AuthorizationRequest.builder()
                            .setRequestedScopes(
                                listOf(Scope("https://www.googleapis.com/auth/drive.file"))
                            )
                            .build()
                    Identity.getAuthorizationClient(c)
                        .authorize(req)
                        .addOnSuccessListener { result ->
                            if (result.hasResolution())
                                auth.launch(
                                    IntentSenderRequest.Builder(result.pendingIntent!!).build()
                                )
                            else sync(result.accessToken)
                        }
                        .addOnFailureListener {
                            info = "Google can’t be used right now. Open or paste a request instead."
                        }
                }) {
                    Text("Continue")
                }
            },
            dismissButton = { DialogAction({ confirm = false }) { Text("Cancel") } },
        )
}
