package dev.mirafit

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.*

/** A typed target the way it is saved, or null when it can't be one. */
internal fun targetText(typed: String): String? = typed.toDoubleOrNull()?.f()?.takeIf { it.toDouble().positive() }

/**
 * A field that saves what is typed by itself: once typing pauses, when the cursor leaves, and when the page or the app
 * is left. [tidy] gives the text the way it is saved, or null for something that can't be saved. That stays only while
 * the cursor is in the field, then the [saved] text comes back.
 */
@Composable
private fun SavedInput(
    label: String,
    saved: String,
    tidy: (String) -> String?,
    num: Boolean = false,
    m: Modifier = Modifier.fillMaxWidth(),
    enter: Enter = Enter.NEXT,
    typing: (String) -> Unit = {},
    save: (String) -> Unit,
) {
    var text by remember { mutableStateOf(saved) }
    // Typed since the last time it was handed over to be saved.
    var fresh by remember { mutableStateOf(false) }
    val settle by rememberUpdatedState {
        if (fresh) {
            fresh = false
            tidy(text)?.takeIf { it != saved }?.let(save)
        }
    }
    // A value from elsewhere, such as a restored backup, replaces the text. The field's own value leaves it as typed.
    LaunchedEffect(saved) { if (!fresh && tidy(text) != saved) text = saved }
    LaunchedEffect(text) {
        delay(700)
        settle()
    }
    LifecycleResumeEffect(Unit) { onPauseOrDispose { settle() } }
    Input(
        label,
        text,
        num,
        m.onFocusChanged {
            if (it.hasFocus) return@onFocusChanged
            settle()
            text = tidy(text) ?: saved
            typing(text)
        },
        enter = enter,
    ) {
        text = it
        fresh = true
        typing(it)
    }
}

/** A card that opens a page of its own. */
@Composable
private fun PagePanel(title: String, note: String, open: () -> Unit) {
    Panel(Modifier.clip(CardShape).clickable(role = Role.Button, onClick = open)) {
        Liner {
            Column(Modifier.weight(1f)) {
                Heading(title)
                Hint(note)
            }
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                null,
                Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Settings(
    d: Diary,
    save: (Diary) -> Unit,
    change: ((Diary) -> Diary) -> Unit,
    replaceDiary: (Diary) -> Unit,
    toBackup: Boolean = false,
    openHealth: () -> Unit,
    openVersion: () -> Unit,
) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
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
            Chips(DiaryHealthLayout.entries.map { it.label }, d.healthLayout.ordinal) { chosen ->
                change { it.copy(diaryHealthLayout = DiaryHealthLayout.entries[chosen].name) }
            }
        }
        HorizontalDivider()
        Liner {
            Text("Show week strip", Modifier.weight(1f))
            Switch(
                checked = d.hideDiaryWeek != true,
                onCheckedChange = { on -> change { it.copy(hideDiaryWeek = !on) } },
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
            Chips(ReportDates.entries.map { it.label }, d.reportDateStyle.ordinal) { chosen ->
                change { it.copy(reportDates = ReportDates.entries[chosen].name) }
            }
        }
        Hint(d.reportDateStyle.explanation)
    }
    PagePanel("Health", "Health Connect, and readings you type yourself", openHealth)
    Panel {
        Heading("Daily targets")
        @Composable
        fun Target(
            label: String,
            saved: Double,
            m: Modifier = Modifier.fillMaxWidth(),
            enter: Enter = Enter.NEXT,
            set: Diary.(Double) -> Diary,
        ) =
            SavedInput(label, saved.f(), ::targetText, true, m, enter) { typed -> change { it.set(typed.toDouble()) } }
        Liner {
            Target("Calories", d.goal, Modifier.weight(1f)) { copy(goal = it) }
            Target("Protein (g)", d.protein, Modifier.weight(1f)) { copy(protein = it) }
        }
        Target("Carbs (g)", d.carbTarget) { copy(carbohydrateGoal = it) }
        Liner {
            Target("Fat (g)", d.fatTarget, Modifier.weight(1f)) { copy(fatGoal = it) }
            Target("Fiber (g)", d.fiberTarget, Modifier.weight(1f), Enter.CLOSE) { copy(fiberGoal = it) }
        }
        Hint(
            "Targets save as you type. Calories, carbs, and fat turn orange at 85% and red above 100%. Protein and fiber turn green when you reach your goal."
        )
    }
    Panel {
        Heading("Meal categories")
        d.categories.forEachIndexed { i, n ->
            var taken by remember { mutableStateOf(false) }
            Liner {
                SavedInput(
                    "Meal " + (i + 1),
                    n,
                    { typed -> typed.trim().takeIf { it == n || d.canNameMeal(it) } },
                    m = Modifier.weight(1f),
                    enter = Enter.CLOSE,
                    typing = { typed -> taken = typed.trim().let { it != n && it in d.categories } },
                ) { typed ->
                    change { it.withMealName(i, typed) }
                }
                // One width for both words, so all the fields end at the same place.
                Box(
                    Modifier.besideField().width(44.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    TextAction(
                        { change { it.withMealToggled(i) } },
                        enabled = d.withMealToggled(i) !== d,
                        edge = Edge.END,
                    ) {
                        Text(if (i in d.hidden) "Show" else "Hide")
                    }
                }
            }
            if (taken) Hint("Another meal already has this name.")
        }
        Hint("Names save as you type.")
        var add by remember { mutableStateOf("") }
        Input("New category", add, enter = Enter.CLOSE) { add = it }
        TextAction(
            {
                val name = add.trim()
                change { if (it.canNameMeal(name)) it.copy(categories = it.categories + name) else it }
                add = ""
            },
            enabled = d.canNameMeal(add.trim()),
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
                            if (kind == "backup") noteBackupSaved(c)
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
    val backups = remember { BringIntoViewRequester() }
    LaunchedEffect(toBackup) {
        if (!toBackup) return@LaunchedEffect
        // The page needs its size before it can scroll.
        withFrameNanos {}
        backups.bringIntoView()
    }
    Panel(Modifier.bringIntoViewRequester(backups)) {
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
    PagePanel("Version", remember { installedVersion(c, c.packageName).orEmpty() }, openVersion)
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
