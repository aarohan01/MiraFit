package dev.mirafit

import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

/** The page with the details that the formulas need. The name is its title too. */
internal const val ABOUT_ME = "About me"

private const val CM_PER_INCH = 2.54

private const val FROM_HEALTH = "From Health Connect"

private fun Double.inches() = (this / CM_PER_INCH).roundToInt()

private fun age(born: String, today: LocalDate) = "${ChronoUnit.YEARS.between(LocalDate.parse(born), today)} years"

/** What the line in Settings says: what is missing, or else the height and the age. */
internal fun Diary.aboutText(today: LocalDate): String {
    val missing = missingDetails(today)
    if (missing.isNotEmpty()) return "Needs your " + missing.listed()
    return listOfNotNull(
        body?.height?.inches()?.let { "${it / 12} ft ${it % 12} in" },
        body?.born?.let { age(it, today) },
    ).joinToString().ifEmpty { "Height, birth date, and sex" }
}

/**
 * Feet and inches for a height of [cm]. Inches can be typed first, and wait for the feet. With [live] every letter counts,
 * for a place with a Save button of its own. [save] gets null when the height was emptied.
 */
@Composable
internal fun RowScope.HeightFields(cm: Double?, live: Boolean = false, save: (Double?) -> Unit) {
    val all = cm?.inches()
    var early by remember { mutableStateOf<Int?>(null) }
    fun part(from: IntRange) = { typed: String -> if (typed.isBlank() && cm != null) "" else typed.toIntOrNull()?.takeIf { it in from }?.toString() }
    fun set(feet: Int?, rest: Int?) {
        if (feet == null) early = rest else save(((feet * 12 + (rest ?: 0)) * CM_PER_INCH).takeIf { it in HEIGHTS })
    }
    fun feet(typed: String) = if (typed.isBlank()) save(null) else set(typed.toInt(), all?.rem(12) ?: early)
    fun inches(typed: String) = if (typed.isBlank()) save(null) else set(all?.div(12), typed.toInt())
    val feetOf = part(3..8)
    val inchesOf = part(0..11)
    AmountField(
        "Height in feet", all?.div(12)?.toString().orEmpty(), "ft", feetOf, 40.dp, 18.dp,
        typing = { typed -> if (live && typed.isNotBlank()) feetOf(typed)?.let(::feet) },
        save = ::feet,
    )
    Spacer(Modifier.width(8.dp))
    AmountField(
        "And inches", (all?.rem(12) ?: early)?.toString().orEmpty(), "in", inchesOf, 40.dp, 18.dp,
        typing = { typed -> if (live && typed.isNotBlank()) inchesOf(typed)?.let(::inches) },
        save = ::inches,
    )
}

/** The day somebody was born, which opens the calendar. */
@Composable
internal fun BirthDate(born: String?, today: LocalDate, save: (String) -> Unit) {
    var calendar by remember { mutableStateOf(false) }
    val day = born?.let(LocalDate::parse)
    TextAction({ calendar = true }, edge = Edge.END) { Text(day?.shown() ?: "Choose", fontWeight = FontWeight.Bold) }
    if (calendar)
        DayCalendar(day ?: today.minusYears(30), today.minusYears(10), { calendar = false }, today.minusYears(110)) { save(it.toString()) }
}

@Composable
internal fun SexChoice(sex: String?, save: (String) -> Unit) {
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    Box(Modifier.width(50.dp + 76.dp * scale)) {
        Chips(listOf("Female", "Male"), if (sex == null) -1 else if (sex == MALE) 1 else 0) { i -> save(if (i == 1) MALE else FEMALE) }
    }
}

/** A typed body fat the way it is saved, blank to take it away, or null when nobody has that. */
private fun fatText(typed: String): String? = if (typed.isBlank()) "" else typed.toDoubleOrNull()?.takeIf { it in BODY_FATS }?.f()

/** The body fat on its line. [note] says what it is for. */
@Composable
internal fun BodyFat(d: Diary, today: LocalDate, note: String, change: ((Diary) -> Diary) -> Unit) {
    val typed = d.restPlan(today).fat
    val read = d.body?.readFat?.takeIf { typed == null }
    ValueRow("Body fat", if (read != null) "$note. $FROM_HEALTH" else note) {
        AmountField("Body fat", (typed ?: read)?.f().orEmpty(), "%", ::fatText, 56.dp, 18.dp, last = true) { text ->
            change { it.withRest(today) { copy(fat = text.toDoubleOrNull()) } }
        }
    }
}

/** The page behind About me in Settings. */
@Composable
internal fun AboutPage(
    d: Diary,
    now: ZonedDateTime,
    health: HealthPages,
    access: HealthAccess,
    open: (String) -> Unit,
    change: ((Diary) -> Diary) -> Unit,
) {
    val today = now.toLocalDate()
    val weights = health.weights(today)
    val weight = remember(d, weights, today) { d.weightNow(today, weights) }
    val body = d.body ?: Body()
    val allow = if (access.granted.isNotEmpty()) bodyAccess() else null
    fun set(next: Body.() -> Body) = change { it.copy(body = (it.body ?: Body()).next()) }
    ListCard {
        add {
            if (weight == null)
                ValueRow("Weight", "Type it once, or connect a scale") {
                    AmountField("Weight", "", "kg", ::weightText, 84.dp, 34.dp) { typed -> change { it.recordWeight(today, typed.toDouble()) } }
                }
            else {
                val source = weights.samples[HealthMetric.WEIGHT]?.lastOrNull { it.day == weight.last }?.source
                ValueRow(
                    "Weight",
                    (if (weight.last > today.minusDays(7)) "Average of the last 7 days" else "From " + weight.last.shown()) +
                        source?.let { ", from $it" }.orEmpty(),
                ) {
                    Text(kgText(weight.kg), fontWeight = FontWeight.Bold)
                }
            }
        }
        add {
            WideValueRow(
                "Height",
                if (body.cm != null) "${body.cm.roundToInt()} cm" else if (body.readCm != null) FROM_HEALTH else "Not typed yet",
                240.dp,
            ) {
                HeightFields(body.height) { cm -> set { copy(cm = cm) } }
            }
        }
        add {
            ValueRow("Birth date", body.born?.let { age(it, today) } ?: "For your age") { BirthDate(body.born, today) { set { copy(born = it) } } }
        }
        add { WideValueRow("Sex", "For the formulas", 250.dp) { SexChoice(body.sex) { set { copy(sex = it) } } } }
        add { BodyFat(d, today, "Optional, only for Katch-McArdle", change) }
        allow?.let { ask -> add { ask() } }
    }
    CardNote(
        (if (body.readCm != null || body.readFat != null) "What you type goes first. Empty it to go back to Health Connect. " else "") +
            "Your details are kept on this phone and in your encrypted backups."
    )
    GroupTitle("Used for")
    ListCard { add { SettingRow(RESTING, d.restText(today, weight?.kg)) { open(RESTING) } } }
}

/** The line that asks Android for height and body fat, or null when both can be read. */
@Composable
private fun bodyAccess(): (@Composable () -> Unit)? {
    val context = LocalContext.current
    var missing by remember { mutableStateOf(bodyPermissions.filterNot { canRead(context, it) }) }
    var asked by remember { mutableLongStateOf(0L) }
    val ask = rememberLauncherForActivityResult(RequestMultiplePermissions()) {
        val before = missing
        missing = bodyPermissions.filterNot { canRead(context, it) }
        // After two refusals Android answers by itself, without showing anything.
        if (missing == before && SystemClock.elapsedRealtime() - asked < 1000) openHealthPermissions(context)
    }
    if (missing.isEmpty()) return null
    val name = if (missing.size == 2) "Read height and body fat" else if (HEIGHT_PERMISSION in missing) "Read height" else "Read body fat"
    return {
        SettingRow(name, "From Health Connect, if an app shares it") {
            asked = SystemClock.elapsedRealtime()
            ask.launch(missing.toTypedArray())
        }
    }
}

/** Asks once for what the own count still needs. Body fat is never among it. */
@Composable
internal fun DetailsQuestion(d: Diary, today: LocalDate, notNow: () -> Unit, save: (Body) -> Unit) {
    // What was missing at first stays on the list while it is filled in.
    val missing = remember { d.missingDetails(today) }
    var typed by remember { mutableStateOf(Body()) }
    val old = d.body ?: Body()
    val body = Body(typed.cm ?: old.cm, typed.born ?: old.born, typed.sex ?: old.sex, old.readCm, old.readFat)
    @Composable
    fun Line(name: String, note: String? = null, value: @Composable RowScope.() -> Unit) =
        Row(Modifier.fillMaxWidth().heightIn(min = 54.dp), verticalAlignment = Alignment.CenterVertically) {
            Words(name, note)
            value()
        }
    AlertDialog(
        onDismissRequest = notNow,
        properties = androidx.compose.ui.window.DialogProperties(dismissOnClickOutside = false),
        title = { Text("Count your calories more exactly?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("With these, MiraFit works out what you burn at rest.")
                Column {
                    if (body.height != null && typed.cm == null)
                        Line("Height", if (old.cm == null) FROM_HEALTH else null) {
                            val inches = body.height!!.inches()
                            Text("${inches / 12} ft ${inches % 12} in", fontWeight = FontWeight.Bold)
                        }
                    else Line("Height") { HeightFields(typed.cm, live = true) { typed = typed.copy(cm = it) } }
                    if ("birth date" in missing) {
                        InnerLine()
                        Line("Birth date") { BirthDate(body.born, today) { typed = typed.copy(born = it) } }
                    }
                    if ("sex" in missing) {
                        InnerLine()
                        Line("Sex") { SexChoice(body.sex) { typed = typed.copy(sex = it) } }
                    }
                }
                Hint("MiraFit works it out on this phone. You can change them later in $ABOUT_ME.")
            }
        },
        confirmButton = { DialogAction({ save(body) }, enabled = d.copy(body = body).missingDetails(today).isEmpty()) { Text("Save") } },
        dismissButton = { DialogAction(notNow) { Text("Not now") } },
    )
}
