package dev.mirafit

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

private const val HOME = "Connected agents"
private const val ACTIVITY = "Agent activity"
private const val DETAIL = "Review change"
private const val BULK = "Undo changes"
private const val SAMPLE = "Sample diary"
private const val REQUEST = "Meal request"
private const val RIGHTS = "Permissions"
private const val PRESETS = "Choose a preset"
private const val SYNC = "Sync and privacy"
private const val SETUP = "Connect your server"
private const val ADD = "Allow an agent"
private const val BROWSER = "Browser sign-in"
private const val CONFIRM = "Confirm access"
private const val KEY = "Access key"
private const val ERASE = "Delete online copy"
private const val REMOVE = "Remove agent"

private val LocalExamples = staticCompositionLocalOf<MutableState<AgentExamples>?> { null }

@Composable
internal fun WithAgentPreview(content: @Composable () -> Unit) {
    val examples = rememberSaveable(saver = keptState(AgentExamples::class.java)) { mutableStateOf(AgentExamples()) }
    CompositionLocalProvider(LocalExamples provides examples, content = content)
}

@Composable
internal fun AgentPreviewSetting(open: (String) -> Unit) {
    val s = LocalExamples.current
    val note = if (s?.value?.waiting == true) "Demo · 1 sample request" else "Demo · Try permissions and undo"
    SettingRow(HOME, note, R.drawable.ic_shield) { open(HOME) }
}

@Composable
internal fun AgentPreviewNote(place: AppPlace) {
    val state = LocalExamples.current ?: return
    val d = state.value
    if (!d.showOnToday || !d.connected) return
    val recent = !d.seen && d.recent.isNotEmpty()
    if (!d.waiting && !recent) return
    ListCard {
        if (d.waiting) add { SettingRow("Demo · 1 meal request", "From Luma", R.drawable.ic_inbox) { place.open(REQUEST) } }
        if (recent) add {
            ValueRow("Demo · Mira updated meals", "Sample diary only") {
                TextAction({ place.open(SAMPLE) }) { Text("Review") }
                TextAction({ state.value = state.value.copy(seen = true) }, edge = Edge.END) { Text("Hide") }
            }
        }
    }
}

@Composable
private fun Initial(name: String) {
    val c = MaterialTheme.colorScheme
    Box(Modifier.size(38.dp).background(if (name == "Luma") c.surfaceVariant else c.primaryContainer, CircleShape),
        contentAlignment = Alignment.Center) {
        Text(name.take(1), fontWeight = FontWeight.Bold,
            color = if (name == "Luma") c.onSurface else c.onPrimaryContainer)
    }
}

@Composable
private fun By(name: String, note: String, extra: String = "") {
    Liner {
        Initial(name)
        Column(Modifier.weight(1f)) {
            Text(name, fontWeight = FontWeight.Bold)
            Hint(note)
        }
        if (extra.isNotEmpty()) Text(extra, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun PickExample(title: String, value: String, options: List<String>, change: (String) -> Unit) {
    var show by remember { mutableStateOf(false) }
    ValueRow(title) {
        TextAction({ show = true }, edge = Edge.END) { Text(value + " ▾") }
    }
    if (show) AskSheet(title, { show = false }) {
        ListCard {
            options.forEach { option ->
                add {
                    SettingRow(option, if (value == option) "Selected" else null) {
                        change(option)
                        show = false
                    }
                }
            }
        }
    }
}

@Composable
internal fun AgentPreviewPage(place: AppPlace, page: String) {
    val state = LocalExamples.current ?: return
    ExamplePages(place, state).Show(page)
}

private class ExamplePages(val place: AppPlace, val state: MutableState<AgentExamples>) {
    private var d by state
    private fun open(page: String) = place.open(page)
    private fun log() {
        d = d.copy(filter = "All", period = "All dates", kind = "All actions", picked = emptySet())
        open(ACTIVITY)
    }
    private fun detail(id: String) {
        d = d.copy(selected = id)
        open(DETAIL)
    }

    @Composable
    fun Show(page: String) {
        Hint("Preview · Sample data only. Nothing is sent or saved to your diary.")
        when (page) {
            HOME -> Home()
            ACTIVITY -> ActivityLog(false)
            BULK -> ActivityLog(true)
            DETAIL -> Detail()
            SAMPLE -> Sample()
            REQUEST -> RequestReview()
            RIGHTS -> Rights()
            PRESETS -> Presets()
            SYNC -> Privacy()
            SETUP, ADD, BROWSER, CONFIRM, KEY -> Pairing(page)
            REMOVE, ERASE -> Removal(page == ERASE)
        }
    }

    @Composable
    private fun Master() {
        SwitchRow("Agent access", if (d.enabled) "Demo synced " + d.synced else "Paused for everyone", d.enabled) {
            d = d.copy(enabled = it)
        }
    }

    @Composable
    private fun Home() {
        if (!d.connected) {
            Panel {
                Heading("Connect an assistant")
                Text("Choose what each agent can read or change. Review requests and undo changes on this phone.")
                Action(SETUP) { open(SETUP) }
            }
            Hint("Only authorized data would be shared. Health sharing starts off.")
        } else {
            ListCard { add { Master() } }
            if (d.waiting) {
                GroupTitle("Waiting for you")
                Panel {
                    By("Luma", "Today · Lunch", "+ 340 kcal")
                    Text("Chicken gravy · 200 g")
                    Hint("One new entry in your sample diary")
                    ButtonPair({ SecondAction("Decline") { d = d.decide(false) } }, { Action("Review") { open(REQUEST) } })
                }
            } else if (d.status != "Waiting") Hint("Meal request · " + d.status)
            GroupTitle("Agents")
            ListCard {
                d.grants.forEach { (name, access) ->
                    add {
                        Row(Modifier.fillMaxWidth().clickable { d = d.copy(name = name); open(RIGHTS) }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Initial(name)
                            Column(Modifier.weight(1f)) {
                                Text(name)
                                val used = when (name) { "Mira" -> "5 min ago"; "Luma" -> "1 h ago"; else -> "Just now" }
                                Hint(exampleProfiles[access.preset] + " · " + used)
                            }
                            Text("›", fontSize = TextSize.TITLE)
                        }
                    }
                }
                add { SettingRow(ADD, "Pair with a one-time code", R.drawable.ic_shield) { open(ADD) } }
            }
        }
        GroupTitle("Manage")
        ListCard(inset = BesideIcon) {
            add { SettingRow(ACTIVITY, "Review changes, undo or redo", R.drawable.ic_notebooktext) { log() } }
            add { SettingRow(SAMPLE, "Try the new indicators and summary", R.drawable.ic_utensils) { open(SAMPLE) } }
            add { SettingRow(SYNC, "Shared data, keys and history", R.drawable.ic_cloud) { open(SYNC) } }
        }
        Hint("An agent can send the data it reads to its provider.")
        SecondAction("Reset demo") { d = AgentExamples() }
    }

    @Composable
    private fun RequestReview() {
        Panel {
            By("Luma", "Today · 12:42 PM")
            HorizontalDivider()
            Heading("Add to Lunch")
            Liner {
                Text("Chicken gravy · 200 g", Modifier.weight(1f))
                Text("340 kcal", fontWeight = FontWeight.Bold)
            }
            Hint("34 g protein · 15 g carbs · 16 g fat")
            if (d.waiting) Text("Daily intake   " + d.total + " → " + (d.total + 340) + " kcal")
        }
        if (d.waiting) {
            if (!d.allowed) Hint("Access is paused or meal logging is blocked.")
            ButtonPair(
                { SecondAction("Decline") { d = d.decide(false); place.back() } },
                { Action("Add to sample diary", enabled = d.allowed) { d = d.decide(true) } },
            )
        } else {
            Hint("Request · " + d.status)
            if (d.status == "Added") Action("Review change") { detail("gravy") }
        }
        SecondAction("View sample diary") { open(SAMPLE) }
    }

    @Composable
    private fun Sample() {
        Panel {
            Heading("Today · " + d.total + " kcal")
            Hint((1800 - d.total).toString() + " kcal remaining of 1,800")
        }
        if (!d.seen && d.recent.isNotEmpty()) {
            Panel {
                val count = (if ("rice" in d.recent) 1 else 0) + (if ("breakfast" in d.recent) 3 else 0)
                Liner {
                    Text(if (count == 1) "Mira made 1 change" else "Mira made " + count + " changes",
                        Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                    TextAction({ d = d.copy(seen = true) }, edge = Edge.END) { Text("Hide") }
                }
                Hint(listOfNotNull(if (count >= 3) "3 breakfast items added" else null,
                    if ("rice" in d.recent) "Rice portion updated" else null).joinToString(" · "))
                ButtonPair({ SecondAction("Review") {
                    d = d.copy(filter = "Mira", period = "Today", kind = "All actions")
                    open(ACTIVITY)
                } }, { Action("Undo all") {
                    d = d.copy(filter = "Mira", period = "Today", kind = "All actions", picked = d.recent)
                    open(BULK)
                } })
            }
        }
        if (d.waiting) ListCard { add { SettingRow("1 request from Luma", "Review before adding to Lunch", R.drawable.ic_inbox) { open(REQUEST) } } }
        if ("breakfast" !in d.undone) {
            GroupTitle("Breakfast · 360 kcal")
            ListCard { add { SampleLine("Coffee, eggs and apple", "3 items", "Mira", "breakfast") } }
        }
        GroupTitle("Lunch · " + (d.total - if ("breakfast" in d.undone) 0 else 360) + " kcal")
        ListCard {
            add { ValueRow("Chicken wrap", "1 serving") { Text("550 kcal") } }
            add {
                val old = "rice" in d.undone
                SampleLine("Cooked rice", if (old) "150 g · 195 kcal" else "200 g · 260 kcal", if (old) "" else "Mira", "rice")
            }
            if (d.status == "Added" && "gravy" !in d.undone)
                add { SampleLine("Chicken gravy", "200 g · 340 kcal", "Luma", "gravy") }
        }
        SecondAction(ACTIVITY) { log() }
    }

    @Composable
    private fun SampleLine(title: String, note: String, agent: String, id: String) {
        val tagged = d.indicators && agent.isNotEmpty()
        SettingRow(title, if (tagged) note + " · " + agent else note, if (tagged) R.drawable.ic_shield else null) { detail(id) }
    }

    @Composable
    private fun ActivityLog(bulk: Boolean) {
        var confirm by remember { mutableStateOf(false) }
        val names = listOf("All", "Mira", "Luma")
        Chips(names, names.indexOf(d.filter).coerceAtLeast(0)) { d = d.copy(filter = names[it], picked = emptySet()) }
        ListCard {
            add { PickExample("When", d.period, listOf("All dates", "Today", "Yesterday")) { d = d.copy(period = it, picked = emptySet()) } }
            add { PickExample("Action", d.kind, listOf("All actions", "Meal", "Recipe", "Correction", "Read")) {
                d = d.copy(kind = it, picked = emptySet())
            } }
        }
        val visible = d.visible.filter { !bulk || it.kind != "Read" }
        val eligible = visible.filter { it.reversible && it.key !in d.undone }.map { it.key }.toSet()
        if (bulk) {
            val all = eligible.isNotEmpty() && eligible == d.picked
            TextAction({ d = d.copy(picked = if (all) emptySet() else eligible) }, enabled = eligible.isNotEmpty()) {
                Text(if (all) "Clear selection" else "Select all")
            }
        } else {
            TextAction({ d = d.copy(picked = emptySet()); open(BULK) }) { Text("Select changes to undo") }
        }
        if (visible.isEmpty()) Hint("No activity for these filters.")
        for (whenText in listOf("Today", "Yesterday")) {
            val rows = visible.filter { (whenText == "Yesterday") == (it.time == "Yesterday") }
            if (rows.isNotEmpty()) {
                GroupTitle(whenText)
                ListCard { rows.forEach { event -> add { EventRow(event, bulk) } } }
            }
        }
        if (bulk) {
            val selection = visible.filter { it.key in d.picked && it.key in eligible }
            Action("Review selection (" + selection.size + ")", enabled = selection.isNotEmpty()) { confirm = true }
            if (confirm) AskSheet("Undo selected changes?", { confirm = false }) {
                selection.forEach { Text(it.title + " · " + it.agent) }
                val after = d.reverse(selection.map { it.key }.toSet())
                Hint("Daily intake   " + d.total + " → " + after.total + " kcal. Newer edits are protected.")
                ButtonPair({ SecondAction("Cancel") { confirm = false } }, { Action("Undo selected") {
                    confirm = false
                    d = after
                    place.back()
                } })
            }
        } else Hint("Tap a change to compare values. Newer edits are protected.")
    }

    @Composable
    private fun EventRow(e: ExampleEvent, bulk: Boolean) {
        val undone = e.key in d.undone
        val canSelect = bulk && e.reversible && !undone
        val picked = e.key in d.picked
        val time = if (e.time == "Yesterday") "" else e.time + " · "
        val note = e.agent + " · " + time + (if (undone) "Undone" else e.how)
        val click: () -> Unit = {
            if (canSelect) d = d.copy(picked = if (picked) d.picked - e.key else d.picked + e.key)
            else detail(e.key)
        }
        Row(Modifier.fillMaxWidth().clickable(enabled = e.kind != "Read" && (!bulk || !undone), onClick = click)
            .padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (canSelect) Checkbox(picked, null) else Initial(e.agent)
            Column(Modifier.weight(1f)) {
                Text(e.title)
                Hint(note)
            }
            if (e.kind != "Read" && (!bulk || !e.reversible))
                TextAction(click, edge = Edge.END) { Text(if (!e.reversible) "Review" else if (undone) "Redo" else "Undo") }
        }
    }

    @Composable
    private fun Detail() {
        val e = d.events.firstOrNull { it.key == d.selected } ?: return
        val redo = e.key in d.undone
        if (!e.reversible) {
            Panel {
                Heading("You edited this entry later")
                Text("Mira changed your coffee to 2 cups. You then changed it to 1½ cups.")
                Hint("Undo is unavailable because it would replace your newer edit.")
            }
            Action("Keep my edit") { place.back() }
            return
        }
        Panel {
            By(e.agent, e.time + " · " + e.how)
            HorizontalDivider()
            Heading(e.label)
            Liner {
                Spacer(Modifier.weight(1.1f))
                Text("Before", Modifier.weight(1f), textAlign = TextAlign.End, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("After", Modifier.weight(1f), textAlign = TextAlign.End, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            e.values.forEach { (title, before, after) ->
                Liner {
                    Text(title, Modifier.weight(1.1f))
                    Text(before, Modifier.weight(1f), textAlign = TextAlign.End)
                    Text(after, Modifier.weight(1f), textAlign = TextAlign.End, fontWeight = FontWeight.Bold)
                }
            }
            HorizontalDivider()
            Text(if (redo) "Change undone" else "Change applied", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
        }
        if (e.key == "breakfast") Hint("All three breakfast items belong to this request.")
        val after = d.reverse(setOf(e.key), redo)
        Hint(if (e.impact == 0) "Earlier diary entries keep their original nutrition."
            else "Daily intake   " + d.total + " → " + after.total + " kcal")
        Action(if (redo) "Redo change" else "Undo change") { d = after }
        SecondAction("View sample diary") { open(SAMPLE) }
    }

    @Composable
    private fun Rights() {
        val access = d.access
        ListCard {
            add { SettingRow(d.name, exampleProfiles[access.preset] + " · Change preset", R.drawable.ic_shield) { open(PRESETS) } }
            add { PickExample("History", access.range, listOf("7 days", "30 days", "90 days", "1 year", "All")) {
                d = d.grant(d.access.copy(range = it))
            } }
            add { PickExample("Access expires", access.expiry, listOf("7 days", "30 days", "90 days", "1 year", "Never")) {
                d = d.grant(d.access.copy(expiry = it))
            } }
        }
        GroupTitle("What " + d.name + " can read")
        ReadRows(exampleReads.take(4))
        GroupTitle("Health data")
        Hint("In a live connection, these readings would be shared online with " + d.name + " and its provider.")
        ReadRows(exampleReads.drop(4))
        GroupTitle("What " + d.name + " can change")
        Hint("Ask waits for your approval. Auto applies on this phone after validation and records the change in Activity.")
        ListCard {
            exampleWrites.forEachIndexed { i, title ->
                add {
                    PickExample(title, access.actions[i], listOf("Block", "Ask", "Auto")) { choice ->
                        d = d.grant(d.access.copy(preset = 4, actions = d.access.actions.toMutableList().apply { this[i] = choice }))
                    }
                }
            }
        }
        if (d.name in d.grants) {
            TextAction({ open(REMOVE) }) { Text("Remove " + d.name, color = MaterialTheme.colorScheme.error) }
        } else Action("Review access") { place.back() }
    }

    @Composable
    private fun ReadRows(labels: List<String>) {
        ListCard {
            labels.forEach { label ->
                add {
                    ValueRow(label) {
                        Switch(label in d.access.reads, { on ->
                            val access = d.access
                            d = d.grant(access.copy(preset = 4, reads = if (on) access.reads + label else access.reads - label))
                        })
                    }
                }
            }
        }
    }

    @Composable
    private fun Presets() {
        val notes = listOf(
            "Read meals, ingredients and recipes.",
            "Read nutrition data. Ask before making changes.",
            "Read nutrition data and suggest goals. Choose health readings separately.",
            "Automatically add single meals, ingredients and recipes. Ask for other changes.",
            "Choose each permission yourself. Keep your current choices.",
        )
        Hint("Choose a starting point for " + d.name + ". Presets reset health sharing to off. Custom keeps your settings.")
        ListCard {
            exampleProfiles.forEachIndexed { i, preset ->
                add { ChoiceRow(preset, notes[i], d.access.preset == i) { d = d.grant(d.access.choose(i)); place.back() } }
            }
        }
    }

    @Composable
    private fun Privacy() {
        if (d.connected) {
            ListCard {
                add { Master() }
                add { SettingRow("Sync now", "Simulated · " + d.synced, R.drawable.ic_cloud) { d = d.copy(synced = "just now") } }
            }
            GroupTitle("Shared online")
            Panel {
                val fields = exampleReads.filter { field -> d.grants.values.any { field in it.reads } }
                Text(fields.joinToString().ifEmpty { "Nothing selected" })
                Hint("Each agent sees only its own selection. Agent sync excludes photos, Trash and backups.")
            }
        }
        GroupTitle("Activity")
        ListCard {
            add { SwitchRow("Show diary indicators", "Label sample entries changed by agents", d.indicators) { d = d.copy(indicators = it) } }
            add { SwitchRow("Show demo on Today", "Try the compact notices in your Debug diary", d.showOnToday) {
                d = d.copy(showOnToday = it, seen = false)
            } }
            add { PickExample("Keep history", d.retention, listOf("30 days", "90 days", "1 year", "Unlimited")) { d = d.copy(retention = it) } }
        }
        Hint("Undo is available while the change is in history and the affected items still match.")
        GroupTitle("Manage access")
        ListCard {
            if (d.connected) add { SettingRow("Make an access key", "For agents without browser sign-in", R.drawable.ic_shield) { open(KEY) } }
            add { SettingRow(SETUP, "Try setup with example details", R.drawable.ic_cloud) { open(SETUP) } }
        }
        if (d.connected) TextAction({ open(ERASE) }) { Text(ERASE, color = MaterialTheme.colorScheme.error) }
    }

    @Composable
    private fun Pairing(page: String) {
        when (page) {
            SETUP -> {
                Panel {
                    Heading("Connect an assistant")
                    Text("Your diary stays on this phone. Decide what each agent may read or change.")
                    HorizontalDivider()
                    Hint("Server address")
                    Text("https://demo.example")
                    Hint("Setup code")
                    Text("•••• •••• ••••")
                }
                Hint("Only examples are used here. No credentials are needed.")
                Action("Connect demo") { d = d.copy(connected = true, enabled = true, synced = "just now"); place.back() }
            }
            ADD -> {
                Panel {
                    Heading("Enter the code")
                    Text("Use the eight characters from the sign-in window. Codes work once for 10 minutes.")
                    Text("4F7K 2M8P", style = figure)
                    Hint("This example code is filled in for you.")
                    Action("Check code") {
                        d = d.copy(name = "Atlas", draft = ExampleAccess())
                        open(CONFIRM)
                    }
                }
                SecondAction("View browser sign-in") { open(BROWSER) }
            }
            BROWSER -> Panel {
                Heading("Connect Atlas?")
                Text("Access would go to atlas.example. Continue only if you started this request.")
                Text("4F7K 2M8P", style = figure)
                Hint("Expires in 10 minutes. In Connected agents, choose Allow an agent.")
                Action("Return to MiraFit") { place.back() }
            }
            CONFIRM -> {
                Panel {
                    By("Atlas", "atlas.example · Browser sign-in")
                    Text("Only allow this request if you started it. The provider can see the information its agent reads.")
                    Text(exampleProfiles[d.access.preset] + " · " + d.access.range)
                    Hint("Reads " + d.access.reads.joinToString().ifEmpty { "nothing" } +
                        ". Access duration · " + d.access.expiry)
                    SecondAction("Choose permissions") { open(RIGHTS) }
                }
                if ("Atlas" in d.grants) Hint("Atlas is already connected.")
                ButtonPair({ SecondAction("Decline") { place.back() } }, {
                    Action("Allow Atlas", enabled = "Atlas" !in d.grants) {
                        d = d.copy(grants = d.grants + ("Atlas" to d.draft))
                        place.back()
                        place.back()
                    }
                })
            }
            KEY -> {
                var revealed by remember { mutableStateOf(false) }
                Panel {
                    Heading("Connect without a browser")
                    Text("A key lets an agent use the permissions you give it. Store it privately.")
                    if (revealed) Hint("DEMO ONLY · This sample key grants no access.")
                    else Action("Preview sample key") { revealed = true }
                }
            }
        }
    }

    @Composable
    private fun Removal(all: Boolean) {
        Panel {
            Heading(if (all) "End all agent access?" else "Remove " + d.name + "?")
            Text(if (all) "Remove the sample online copy and all waiting requests. Your local history stays on this phone."
                else "End access and cancel waiting requests from this agent. Previous changes stay in your history.")
            ButtonPair({ SecondAction("Cancel") { place.back() } }, {
                OutlinedButton({
                    if (all) {
                        d = d.copy(connected = false, grants = emptyMap(), status = if (d.waiting) "Cancelled" else d.status)
                    } else d = d.remove(d.name)
                    place.back()
                    place.back()
                }, shape = ControlShape) {
                    Text(if (all) "Delete copy" else "Remove", color = MaterialTheme.colorScheme.error)
                }
            })
        }
    }
}
