package dev.mirafit

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.NumberFormat
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

internal val BurnActiveColor = Color(0xFFFF881D)
internal val BurnPassiveColor = Color(0xFF0092D9)

internal enum class DiaryHealthLayout(val label: String) {
    OFF("Off"),
    GRID("2×2"),
    COMPACT("Compact row"),
}

internal val Diary.healthLayout: DiaryHealthLayout
    get() =
        DiaryHealthLayout.entries.firstOrNull { it.name == diaryHealthLayout }
            ?: DiaryHealthLayout.GRID

internal val diaryHealthMetrics =
    listOf(HealthMetric.TOTAL, HealthMetric.STEPS, HealthMetric.ACTIVE, HealthMetric.SLEEP)

internal fun HealthTimeline.forDay(
    diary: Diary,
    day: LocalDate,
    metric: HealthMetric,
): HealthSample? {
    val live = samples[metric]?.firstOrNull { it.day == day }
    val local = diary.health[day.toString()]?.let { savedHealthSample(it, metric, day) }
    return if (metric in setOf(HealthMetric.WEIGHT, HealthMetric.SLEEP) && local?.source == "Manual")
        local else live ?: local
}

internal data class BurnShare(
    val active: Float,
    val passive: Float,
    val remaining: Float,
    val minutesLeft: Long,
    val splitKnown: Boolean,
    val totalKnown: Boolean,
)

internal fun burnShare(
    active: Double?,
    total: Double?,
    date: LocalDate,
    now: ZonedDateTime,
): BurnShare? {
    if (date > now.toLocalDate()) return null
    val validTotal = total?.takeIf { it.isFinite() && it > 0 }
    val activeFraction = validTotal?.let { burn ->
        active?.takeIf { it in 0.0..burn }?.div(burn)
    }

    val start = date.atStartOfDay(now.zone).toInstant()
    val end = date.plusDays(1).atStartOfDay(now.zone).toInstant()
    val current = now.toInstant()
    val elapsed = (Duration.between(start, current).seconds.toDouble() /
        Duration.between(start, end).seconds).coerceIn(0.0, 1.0)
    val minutesLeft = Duration.between(current, end).toMinutes().coerceAtLeast(0)
    val recorded = if (validTotal != null) elapsed else 0.0
    val activeShare = recorded * (activeFraction ?: 0.0)
    return BurnShare(
        activeShare.toFloat(),
        (recorded - activeShare).toFloat(),
        (1.0 - elapsed).toFloat(),
        minutesLeft,
        activeFraction != null,
        validTotal != null,
    )
}

private fun HealthMetric.diaryLabel(compact: Boolean = false): String =
    when (this) {
        HealthMetric.TOTAL -> if (compact) "Total kcal" else "Total burned"
        HealthMetric.ACTIVE -> if (compact) "Active kcal" else title
        else -> title
    }

private fun remainingDayLabel(minutesLeft: Long): String {
    val hours = minutesLeft / 60
    val minutes = minutesLeft % 60
    return when {
        hours > 0 -> "${hours}h ${minutes}m left"
        minutes > 0 -> "${minutes}m left"
        else -> "<1m left"
    }
}

/**
 * One day's readings. Each metric is read and kept on its own, so a slow one does not hold back the
 * others and a day seen before shows its readings at once.
 */
@Composable
private fun HealthPages.diaryDay(date: LocalDate): HealthTimeline {
    val parts = diaryHealthMetrics.map { timeline(date, date, setOf(it)) }
    return HealthTimeline(
        parts.first().access,
        parts.fold(emptyMap<HealthMetric, List<HealthSample>>()) { all, part -> all + part.samples },
        parts.flatMapTo(mutableSetOf()) { it.failed },
        parts.mapNotNull { it.checkedAt }.takeIf { it.size == parts.size }?.max(),
    )
}

private suspend fun HealthPages.loadDiaryDay(date: LocalDate) = coroutineScope {
    diaryHealthMetrics.forEach { launch { load(date, date, setOf(it)) } }
}

@Composable
internal fun DiaryHealth(
    diary: Diary,
    date: LocalDate,
    now: ZonedDateTime,
    health: HealthPages,
    settled: Boolean,
    openSleep: () -> Unit,
    openHealth: () -> Unit,
    openReports: () -> Unit,
) {
    if (diary.healthLayout == DiaryHealthLayout.OFF) return
    val today = date == now.toLocalDate()
    val timeline = health.diaryDay(date)
    val fiveMinutes = if (today) now.toEpochSecond() / 300 else 0
    val opened = remember { fiveMinutes }
    LaunchedEffect(fiveMinutes) { if (fiveMinutes != opened) health.loadDiaryDay(date) }
    // Read the days around this one once its own readings are in, so they slide in filled.
    val loaded = timeline.checkedAt != null
    LaunchedEffect(settled, loaded, health.visit) {
        if (settled && loaded)
            for (offset in listOf(-1L, 1L, -2L, -3L)) {
                val day = date.plusDays(offset)
                if (day <= now.toLocalDate()) health.loadDiaryDay(day)
            }
    }
    // Returning from the permission screen resumes the app, which reads the new access.
    val requestSleep = rememberLauncherForActivityResult(RequestPermission()) {}
    var details by remember(date) { mutableStateOf<HealthMetric?>(null) }
    val active = timeline.forDay(diary, date, HealthMetric.ACTIVE)
    val total = timeline.forDay(diary, date, HealthMetric.TOTAL)
    val share = burnShare(active?.value, total?.value, date, now)
    val mixedSources = share?.splitKnown == true && active?.source != total?.source
    val burnCaption = listOfNotNull(
        if (mixedSources) "Estimated split" else null,
        if (today && share != null) remainingDayLabel(share.minutesLeft) else null,
    ).joinToString(" · ")
    val sleep = timeline.forDay(diary, date, HealthMetric.SLEEP)
    val canRequestSleep = timeline.access.available && !timeline.access.canRead(HealthMetric.SLEEP)
    Panel {
        Column {
            Liner {
                Row(
                    Modifier.weight(1f).heightIn(min = 48.dp)
                        .clickable(role = Role.Button, onClickLabel = "Open activity reports", onClick = openReports),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Heading("Activity")
                    Icon(
                        Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(openHealth) { Glyph(R.drawable.ic_health, "Open Health") }
            }
            if (timeline.samples.values.any { it.isNotEmpty() }) {
                val checked = timeline.checkedAt?.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
                Hint(if (checked == null) "Health Connect" else "Health Connect · $checked")
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val compact =
                diary.healthLayout == DiaryHealthLayout.COMPACT &&
                    maxWidth >= 265.dp &&
                    LocalDensity.current.fontScale <= 1.25f
            Column(
                Modifier.semantics {
                    testTag = if (compact) "Diary health compact" else "Diary health grid"
                },
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                diaryHealthMetrics.chunked(if (compact) 4 else 2).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 12.dp)) {
                        row.forEach { metric ->
                            val reading = timeline.forDay(diary, date, metric)
                            Surface(
                                onClick = { if (metric == HealthMetric.SLEEP) openSleep() else details = metric },
                                modifier = Modifier.weight(1f),
                                shape = ControlShape,
                                color = Color.Transparent,
                            ) {
                                Column(
                                    Modifier.padding(if (compact) 4.dp else 8.dp),
                                    horizontalAlignment =
                                        if (compact) Alignment.CenterHorizontally else Alignment.Start,
                                ) {
                                    val textAlign = if (compact) TextAlign.Center else TextAlign.Start
                                    Text(
                                        if (metric == HealthMetric.TOTAL && today && !compact)
                                            "Burned so far" else metric.diaryLabel(compact),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = textAlign,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val value = reading?.let {
                                        if (compact && metric in setOf(HealthMetric.ACTIVE, HealthMetric.TOTAL))
                                            NumberFormat.getIntegerInstance().format(it.value)
                                        else metric.display(it.value)
                                    } ?: "—"
                                    Text(
                                        value,
                                        style =
                                            if (compact) MaterialTheme.typography.titleSmall
                                            else MaterialTheme.typography.titleLarge,
                                        textAlign = textAlign,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = if (compact) 1 else Int.MAX_VALUE,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (metric == HealthMetric.TOTAL && !compact) {
                                        Column(
                                            Modifier.padding(top = 6.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            BurnBar(share, Modifier.widthIn(max = 104.dp).fillMaxWidth())
                                            if (burnCaption.isNotEmpty()) BurnCaption(burnCaption)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (compact) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.weight(1f, fill = false)) {
                            BurnBar(share, Modifier.widthIn(max = 96.dp).fillMaxWidth())
                        }
                        if (burnCaption.isNotEmpty()) BurnCaption(burnCaption)
                    }
                }
            }
        }
        if (sleep == null && date <= now.toLocalDate() && canRequestSleep) {
            TextButton({ requestSleep.launch(HealthMetric.SLEEP.permission) }) {
                Text("Allow sleep access")
            }
        }
    }
    details?.let { metric ->
        val reading = timeline.forDay(diary, date, metric)
        AlertDialog(
            onDismissRequest = { details = null },
            title = { Text(metric.diaryLabel()) },
            text = {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(reading?.let { metric.display(it.value) } ?: timeline.missing(metric))
                    Hint(date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)))
                    reading?.let { Hint("Source · " + it.source) }
                    if (metric == HealthMetric.TOTAL && share?.splitKnown == true && active != null && total != null)
                        Hint(
                            "Orange · " + HealthMetric.ACTIVE.display(active.value) +
                                " active\nBlue · " + HealthMetric.ACTIVE.display(total.value - active.value) +
                                " passive (total minus active)" +
                                (if (today) "\nGray · rest of the day" else "") +
                                (if (mixedSources) "\nEstimated split · the readings come from different sources." else "")
                        )
                    if (metric == HealthMetric.TOTAL && share?.splitKnown != true) {
                        if (share?.totalKnown == true) Hint("Blue shows total burn. An active reading within the total is needed to show the split.")
                        else Hint("A total-burn reading is needed to color the burn bar.")
                    }
                    timeline.checkedAt?.let {
                        Hint(
                            "Last checked " +
                                it.format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT))
                        )
                    }
                }
            },
            confirmButton = { TextButton({ details = null }) { Text("Done") } },
            dismissButton = {
                TextButton({
                    details = null
                    openHealth()
                }) {
                    Text("Open Health")
                }
            },
        )
    }
}

@Composable
internal fun DiarySleepPage(diary: Diary, date: LocalDate, save: (Diary) -> Unit) {
    val metric = HealthMetric.SLEEP
    val context = LocalContext.current
    var settingsError by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    val timeline = rememberHealthTimeline(date, date, setOf(metric), refresh)
    val reading = timeline.forDay(diary, date, metric)
    val requestSleep = rememberLauncherForActivityResult(RequestPermission()) { refresh++ }
    val canRequestSleep = timeline.access.available && !timeline.access.canRead(metric)
    val pastOrToday = date <= LocalDate.now()
    val dayKey = date.toString()

    Panel {
        Hint(date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)))
        if (reading == null) {
            Text(timeline.missing(metric))
        } else {
            NameAndValue("Sleep duration", metric.display(reading.value))
            Hint("Source · " + reading.source)
        }
        if (pastOrToday && canRequestSleep) {
            TextButton({ requestSleep.launch(metric.permission) }) { Text("Allow sleep access") }
        }
        if (pastOrToday && timeline.access.available) {
            if (timeline.access.canRead(metric)) {
                val live = timeline.samples[metric]?.firstOrNull { it.day == date }
                if (live == null) {
                    if (reading != null) Hint(timeline.missing(metric))
                    if (timeline.checkedAt != null && metric !in timeline.failed)
                        Hint("Open Zepp to sync your watch, then check that Zepp can write Sleep in Health Connect.")
                } else if (live != reading) {
                    Hint("Health Connect · " + metric.display(live.value) + " · " + live.source)
                }
                TextButton({ refresh++ }, enabled = timeline.checkedAt != null) { Text("Refresh sleep") }
            }
            TextButton({
                settingsError = runCatching {
                    context.startActivity(Intent("android.health.connect.action.HEALTH_HOME_SETTINGS"))
                }.isFailure
            }) { Text("Open Health Connect settings") }
            if (settingsError) Hint("Open Health Connect in Android Settings and check app permissions for Sleep.")
        }
    }

    if (pastOrToday) {
        val saved = diary.health[dayKey]
        val manual = saved?.takeIf { it.sleepSource == "Manual" }?.sleepMinutes?.toInt()
        var sleepHours by remember(dayKey, manual) { mutableStateOf(manual?.div(60)?.toString().orEmpty()) }
        var sleepMinutes by remember(dayKey, manual) { mutableStateOf(manual?.rem(60)?.toString().orEmpty()) }
        val hours = sleepHours.ifBlank { "0" }.toIntOrNull()
        val minutes = sleepMinutes.ifBlank { "0" }.toIntOrNull()
        val duration =
            if (hours != null && minutes != null && hours in 0..24 && minutes in 0..59)
                hours * 60 + minutes else 0
        Panel {
            Heading("Log sleep manually")
            Liner {
                Input("Hours", sleepHours, true, Modifier.weight(1f)) { sleepHours = it }
                Input("Minutes", sleepMinutes, true, Modifier.weight(1f)) { sleepMinutes = it }
            }
            Action("Save sleep", enabled = duration in 1..1440) {
                val readingToSave = (saved ?: Reading()).copy(
                    sleepMinutes = duration.toDouble(), sleepSource = "Manual",
                )
                save(diary.copy(health = diary.health + (dayKey to readingToSave)))
            }
            if (manual != null) {
                TextButton({
                    checkNotNull(saved)
                    val updated = saved.copy(sleepMinutes = null, sleepSource = null)
                    val health = if (updated == Reading()) diary.health - dayKey
                        else diary.health + (dayKey to updated)
                    save(diary.copy(health = health))
                }) { Text("Remove manual sleep") }
            }
        }
    }
}

@Composable
private fun BurnBar(share: BurnShare?, modifier: Modifier) {
    val track = MaterialTheme.colorScheme.outlineVariant
    val active = share?.active ?: 0f
    val blue = share?.passive ?: 0f
    Row(
        modifier.height(5.dp).clip(CircleShape)
            .background(track)
            .semantics {
                contentDescription = when {
                    share?.splitKnown == true -> "Active burn, passive burn, and day remaining"
                    share?.totalKnown == true -> "Total burn and day remaining"
                    else -> "Burn breakdown unavailable"
                }
            },
    ) {
        if (active > 0f) {
            Spacer(Modifier.weight(active).fillMaxHeight().background(BurnActiveColor))
        }
        if (blue > 0f) {
            Spacer(Modifier.weight(blue).fillMaxHeight().background(BurnPassiveColor))
        }
        val gray = (1f - active - blue).coerceAtLeast(0f)
        if (gray > 0f) Spacer(Modifier.weight(gray))
    }
}

@Composable
private fun BurnCaption(caption: String) {
    Text(
        caption,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
