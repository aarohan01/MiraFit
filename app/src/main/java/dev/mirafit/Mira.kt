package dev.mirafit

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.google.android.gms.auth.api.identity.*
import com.google.android.gms.common.api.Scope
import com.google.gson.*
import java.net.*
import java.time.Instant
import kotlinx.coroutines.*

const val title = "MiraFit - Meal sync"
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
                    d.goal,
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

@Composable
fun MiraPanel(d: Diary, save: (Diary) -> Unit) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    var raw by remember { mutableStateOf("") }
    var info by remember { mutableStateOf("") }
    var queue by remember { mutableStateOf(emptyList<String>()) }
    var confirm by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    fun sync(token: String?) {
        if (token == null) {
            info = "No Google authorization."
            return
        }
        scope.launch {
            busy = true
            info = "Syncing meals…"
            try {
                queue = withContext(Dispatchers.IO) { exchange(c, d, token) }
                info = "Synced. ${queue.size} requests to review."
            } catch (e: Exception) {
                info = "Sync failed. Check connection, OAuth registration and Sheets access."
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
    Panel {
        Heading("Mira requests")
        InboxLink { raw = it }
        Hint(
            "Paste a request from Mira and review it. Google sync is optional and requires an Android OAuth registration."
        )
        OutlinedTextField(
            raw,
            { raw = it.take(24000) },
            Modifier.fillMaxWidth(),
            label = { Text("Request JSON") },
            maxLines = 5,
            shape = ControlShape,
        )
        val value = runCatching { request(raw) }.getOrNull()
        val desc = value?.let { runCatching { d.describe(it) }.getOrNull() }
        if (raw.isNotBlank()) Text(desc ?: "Check request, food ID, date and units.")
        if (value != null && desc != null && value.id !in d.applied)
            Action("Apply request", !busy) {
                save(d.applyRequest(value))
                raw = ""
                info = "Sync again to publish the updated diary."
            }
        SecondAction("Sync private Sheet", !busy) { confirm = true }
        if (info.isNotBlank()) Hint(info)
        queue
            .filter { request(it).id !in d.applied }
            .forEach { json -> TextAction({ raw = json }) { Text("Review " + request(json).id) } }
    }
    if (confirm)
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Sync meal data?") },
            text = {
                Text(
                    "Create or update a private Google Sheet with foods, recipes, meal entries and targets. This excludes Health Connect readings. Pending requests require your review. Use the Google account connected to Mira."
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
                            info =
                                "Google connection unavailable. Register this APK in Google Cloud or use paste."
                        }
                }) {
                    Text("Continue")
                }
            },
            dismissButton = { DialogAction({ confirm = false }) { Text("Cancel") } },
        )
}
