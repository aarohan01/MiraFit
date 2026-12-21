package dev.mirafit

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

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
    return if (metric == HealthMetric.WEIGHT && local?.source == "Manual") local else live ?: local
}

internal data class BurnShare(
    val active: Float,
    val passive: Float,
    val remaining: Float,
    val minutesLeft: Long,
)

internal fun burnShare(
    active: Double?,
    total: Double?,
    date: LocalDate,
    now: ZonedDateTime,
): BurnShare? {
    if (active == null || total == null || total <= 0 || active !in 0.0..total ||
        !total.isFinite() || date > now.toLocalDate()
    ) return null

    val start = date.atStartOfDay(now.zone).toInstant()
    val end = date.plusDays(1).atStartOfDay(now.zone).toInstant()
    val current = now.toInstant()
    val elapsed = (Duration.between(start, current).seconds.toDouble() /
        Duration.between(start, end).seconds).coerceIn(0.0, 1.0)
    val minutesLeft = Duration.between(current, end).toMinutes().coerceAtLeast(0)
    val activeFraction = active / total
    return BurnShare(
        (elapsed * activeFraction).toFloat(),
        (elapsed * (1.0 - activeFraction)).toFloat(),
        (1.0 - elapsed).toFloat(),
        minutesLeft,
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

@Composable
internal fun DiaryHealth(diary: Diary, date: LocalDate, now: ZonedDateTime, openHealth: () -> Unit) {
    if (diary.healthLayout == DiaryHealthLayout.OFF) return
    val today = date == now.toLocalDate()
    val refresh = if (today) (now.toEpochSecond() / 300).toInt() else 0
    val timeline = rememberHealthTimeline(date, date, diaryHealthMetrics.toSet(), refresh)
    var details by remember(date) { mutableStateOf<HealthMetric?>(null) }
    val active = timeline.forDay(diary, date, HealthMetric.ACTIVE)
    val total = timeline.forDay(diary, date, HealthMetric.TOTAL)
    val share = if (active?.source == total?.source) {
        burnShare(active?.value, total?.value, date, now)
    } else null
    Panel {
        Liner {
            Box(Modifier.weight(1f)) { Heading("Activity") }
            if (timeline.samples.values.any { it.isNotEmpty() }) {
                Hint(
                    "Health Connect" +
                        (timeline.checkedAt?.let {
                            " · " + it.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
                        } ?: "")
                )
            }
            IconButton(openHealth) { Glyph(R.drawable.ic_health, "Open Health") }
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
                                onClick = { details = metric },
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
                                        metric.diaryLabel(compact) +
                                            if (metric == HealthMetric.TOTAL && today && !compact)
                                                " so far" else "",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = textAlign,
                                        minLines = if (compact) 2 else 1,
                                        maxLines = if (compact) 2 else Int.MAX_VALUE,
                                    )
                                    val value = reading?.let {
                                        if (compact && metric in setOf(HealthMetric.ACTIVE, HealthMetric.TOTAL))
                                            java.text.NumberFormat.getIntegerInstance().format(it.value)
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
                                }
                            }
                        }
                    }
                }
            }
        }
        if (share != null) {
            Column(
                Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Row(
                    Modifier.widthIn(max = 220.dp).fillMaxWidth(0.82f)
                        .height(5.dp).clip(CircleShape)
                        .semantics { contentDescription = "Active burn, passive burn, and day remaining" },
                ) {
                    if (share.active > 0f) {
                        Spacer(Modifier.weight(share.active).fillMaxHeight().background(Color(0xFFFF8A1F)))
                    }
                    if (share.passive > 0f) {
                        Spacer(Modifier.weight(share.passive).fillMaxHeight().background(Color(0xFF008DCE)))
                    }
                    if (share.remaining > 0f) {
                        Spacer(
                            Modifier.weight(share.remaining).fillMaxHeight()
                                .background(MaterialTheme.colorScheme.outlineVariant)
                        )
                    }
                }
                if (today) {
                    Text(
                        remainingDayLabel(share.minutesLeft),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
    details?.let { metric ->
        val reading = timeline.forDay(diary, date, metric)
        AlertDialog(
            onDismissRequest = { details = null },
            title = { Text(metric.diaryLabel()) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(reading?.let { metric.display(it.value) } ?: timeline.missing(metric))
                    Hint(date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)))
                    reading?.let { Hint("Source · " + it.source) }
                    if (metric == HealthMetric.TOTAL && share != null && active != null && total != null)
                        Hint(
                            "Orange · " + HealthMetric.ACTIVE.display(active.value) +
                                " active\nBlue · " + HealthMetric.ACTIVE.display(total.value - active.value) +
                                " passive (total minus active)" +
                                if (today) "\nGray · rest of the day" else ""
                        )
                    if (metric == HealthMetric.TOTAL && total != null && share == null)
                        Hint("The burn split needs active and total readings from the same source, with active energy within the total.")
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
