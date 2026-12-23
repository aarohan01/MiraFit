package dev.mirafit

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*

@Composable
fun Settings(
    d: Diary,
    save: (Diary) -> Unit,
    replaceDiary: (Diary) -> Unit = save,
    openHealth: () -> Unit,
) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    var kcal by remember(d.goal) { mutableStateOf(d.goal.f()) }
    var pro by remember(d.protein) { mutableStateOf(d.protein.f()) }
    var carbs by remember(d.carbTarget) { mutableStateOf(d.carbTarget.f()) }
    var fat by remember(d.fatTarget) { mutableStateOf(d.fatTarget.f()) }
    var fiber by remember(d.fiberTarget) { mutableStateOf(d.fiberTarget.f()) }
    Panel {
        Heading("Appearance")
        MotionSettings()
        HorizontalDivider()
        Subheading("Theme")
        ThemeGrid()
    }
    Panel {
        Heading("Diary display")
        Column(
            Modifier.semantics { testTag = "Diary health layout settings" },
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Subheading("Activity layout")
            Chips(DiaryHealthLayout.entries.map { it.label }, d.healthLayout.ordinal) {
                save(d.copy(diaryHealthLayout = DiaryHealthLayout.entries[it].name))
            }
        }
        HorizontalDivider()
        Liner {
            Text("Show week strip", Modifier.weight(1f))
            Switch(
                checked = d.hideDiaryWeek != true,
                onCheckedChange = { save(d.copy(hideDiaryWeek = !it)) },
                modifier = Modifier.semantics {
                    testTag = "Diary week strip setting"
                    contentDescription = "Show week strip"
                },
            )
        }
    }
    Panel {
        Heading("Report dates")
        Column(Modifier.semantics { testTag = "Report dates setting" }) {
            Chips(ReportDates.entries.map { it.label }, d.reportDateStyle.ordinal) {
                save(d.copy(reportDates = ReportDates.entries[it].name))
            }
        }
        Hint(d.reportDateStyle.explanation)
    }
    Panel {
        Heading("Food photos")
        Liner {
            Text("Offer a photo when saving", Modifier.weight(1f))
            Switch(
                checked = d.skipPhotoOffer != true,
                onCheckedChange = { save(d.copy(skipPhotoOffer = !it)) },
                modifier = Modifier.semantics {
                    testTag = "Photo offer setting"
                    contentDescription = "Offer a photo when saving"
                },
            )
        }
        Hint("Asks for a photo when you save a new recipe or ingredient, typed or scanned. You can always add one later by tapping its icon.")
    }
    TextAction(openHealth) { Text("Health Connect") }
    Panel {
        Heading("Daily targets")
        Liner {
            Input("Calories", kcal, true, Modifier.weight(1f)) { kcal = it }
            Input("Protein (g)", pro, true, Modifier.weight(1f)) { pro = it }
        }
        Input("Carbs (g)", carbs, true) { carbs = it }
        Liner {
            Input("Fat (g)", fat, true, Modifier.weight(1f)) { fat = it }
            Input("Fiber (g)", fiber, true, Modifier.weight(1f), enter = Enter.CLOSE) { fiber = it }
        }
        Action(
            "Update goals",
            listOf(kcal, pro, carbs, fat, fiber).all { it.toDoubleOrNull()?.positive() == true },
        ) {
            save(
                d.copy(
                    goal = kcal.toDouble(),
                    protein = pro.toDouble(),
                    carbohydrateGoal = carbs.toDouble(),
                    fatGoal = fat.toDouble(),
                    fiberGoal = fiber.toDouble(),
                )
            )
        }
        Hint(
            "These are editable tracking targets. Calories, carbs, and fat turn orange at 85% and red above 100%. Protein and fiber turn green when you reach your goal."
        )
    }
    Panel {
        Heading("Meal categories")
        d.categories.forEachIndexed { i, n ->
            var v by remember(i, n) { mutableStateOf(n) }
            Liner {
                Input("Meal " + (i + 1), v, false, Modifier.weight(1f), enter = Enter.CLOSE) { v = it }
                // One width for every choice, so all the fields end at the same place.
                Box(
                    Modifier.besideField().width(44.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    if (v != n)
                        TextAction(
                            {
                                save(
                                    d.copy(
                                        categories =
                                            d.categories.toMutableList().also { it[i] = v.trim() }
                                    )
                                )
                            },
                            enabled = v.isNotBlank() && v.trim() !in d.categories,
                            edge = Edge.END,
                        ) {
                            Text("Save")
                        }
                    else
                        TextAction(
                            { save(d.copy(hidden = d.hidden.toggle(i))) },
                            enabled = i in d.hidden || d.categories.size - d.hidden.size > 1,
                            edge = Edge.END,
                        ) {
                            Text(if (i in d.hidden) "Show" else "Hide")
                        }
                }
            }
        }
        var add by remember { mutableStateOf("") }
        Input("New category", add, enter = Enter.CLOSE) { add = it }
        TextAction(
            {
                save(d.copy(categories = d.categories + add.trim()))
                add = ""
            },
            enabled = add.isNotBlank() && add.trim() !in d.categories,
        ) {
            Text("Add category")
        }
    }
    MiraPanel(d, save)
    var pass by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var preview by remember { mutableStateOf<Diary?>(null) }
    var kind by remember { mutableStateOf("backup") }
    val export =
        rememberLauncherForActivityResult(CreateDocument("application/octet-stream")) { uri ->
            if (uri != null)
                scope.launch {
                    status = "Saving…"
                    status =
                        try {
                            withContext(Dispatchers.IO) {
                                val bytes =
                                    when (kind) {
                                        "csv" -> csv(d).toByteArray()
                                        "json" ->
                                            encode(
                                                d.copy(
                                                    health = emptyMap(),
                                                    complete = d.reportableDays(java.time.LocalDate.now()),
                                                )
                                            ).toByteArray()
                                        else -> backup(d, pass, FoodPhotos.read(c, encode(d)))
                                    }
                                checkNotNull(c.contentResolver.openOutputStream(uri, "wt")).use {
                                    it.write(bytes)
                                }
                            }
                            "Saved $kind"
                        } catch (e: Exception) {
                            "Save failed. Check destination."
                        }
                }
        }
    val load =
        rememberLauncherForActivityResult(OpenDocument()) { uri ->
            if (uri != null)
                scope.launch {
                    preview = null
                    status = "Checking file…"
                    status =
                        try {
                            preview =
                                withContext(Dispatchers.IO) {
                                    checkNotNull(c.contentResolver.openInputStream(uri)).use {
                                        restore(it.readBytes(), pass, d) { photos -> FoodPhotos.restore(c, photos) }
                                    }
                                }
                            "Backup verified"
                        } catch (e: Exception) {
                            "Unable to restore. Check file and passphrase. Your diary is unchanged."
                        }
                }
        }
    Panel {
        Heading("Backup & recovery")
        Hint(
            "Choose Drive or local storage in the file picker. Keep your passphrase separately. Photos of your foods are included. Health readings remain on this phone. Back up before changing phones or uninstalling."
        )
        Input("Passphrase · 10+ characters", pass, secret = true, enter = Enter.CLOSE) { pass = it }
        Action("Save encrypted backup", pass.length >= 10) {
            kind = "backup"
            export.launch("MiraFit-" + System.currentTimeMillis() + ".mfit")
        }
        SecondAction("Check & restore backup", pass.length >= 10) { load.launch(arrayOf("*/*")) }
        if (status.isNotBlank()) Text(status)
        Hint("Exports below contain unencrypted meal data. Keep private.")
        Liner {
            TextAction({
                kind = "csv"
                export.launch("diary.csv")
            }) {
                Text("Export CSV")
            }
            TextAction({
                kind = "json"
                export.launch("mirafit.json")
            }) {
                Text("Export JSON")
            }
        }
    }
    val previousSnapshot = remember { recoverySnapshotFile(c) }
    if (previousSnapshot.baseFile.isFile) {
        Panel {
            Heading("Previous recovery copy")
            Hint(
                "This is your diary from just before the last restore. Go back to it here, or export it as an encrypted file."
            )
            TextAction({
                scope.launch {
                    val copy =
                        withContext(Dispatchers.IO) {
                            runCatching { decode(previousSnapshot.openRead().bufferedReader().use { it.readText() }) }
                                .getOrNull()
                        }
                    if (copy == null) status = "This copy can’t be opened here. Export it instead."
                    else preview = copy
                }
            }) {
                Text("Go back to this copy")
            }
            RecoveryExportButton(pass, "Export previous recovery copy") {
                previousSnapshot.openRead().bufferedReader().use { it.readText() }
            }
        }
    }
    AutoPanel(pass)
    HealthTransfer(d, pass, save)
    preview?.let { v ->
        AlertDialog(
            onDismissRequest = { preview = null },
            title = { Text("Replace diary?") },
            text = {
                Text(
                    "Restore ${v.log.size} entries and ${v.foods.size} foods and recipes. MiraFit first keeps a copy of your current diary on this phone, under Previous recovery copy."
                )
            },
            confirmButton = {
                DialogAction({
                    replaceDiary(v)
                    preview = null
                    status = ""
                }) {
                    Text("Replace diary")
                }
            },
            dismissButton = { DialogAction({ preview = null }) { Text("Cancel") } },
        )
    }
}
