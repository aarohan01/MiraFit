package dev.mirafit

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.LocalDate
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
    listOf(HealthMetric.STEPS, HealthMetric.SLEEP, HealthMetric.WORKOUT, HealthMetric.TOTAL)

internal fun HealthTimeline.forDay(
    diary: Diary,
    day: LocalDate,
    metric: HealthMetric,
): HealthSample? {
    val live = samples[metric]?.firstOrNull { it.day == day }
    val local = diary.health[day.toString()]?.let { savedHealthSample(it, metric, day) }
    return if (metric == HealthMetric.WEIGHT && local?.source == "Manual") local else live ?: local
}

@Composable
internal fun DiaryHealth(diary: Diary, date: LocalDate, openHealth: () -> Unit) {
    if (diary.healthLayout == DiaryHealthLayout.OFF) return
    val timeline = rememberHealthTimeline(date, date, diaryHealthMetrics.toSet())
    var details by remember(date) { mutableStateOf<HealthMetric?>(null) }
    val today = date == LocalDate.now()
    Panel {
        Liner {
            Box(Modifier.weight(1f)) { Heading("Activity & sleep") }
            IconButton(openHealth) { Glyph(R.drawable.ic_health, "Open Health") }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val compact =
                diary.healthLayout == DiaryHealthLayout.COMPACT &&
                    maxWidth >= 300.dp &&
                    LocalDensity.current.fontScale <= 1.10f
            Column(
                Modifier.semantics {
                    testTag = if (compact) "Diary health compact" else "Diary health grid"
                },
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                diaryHealthMetrics.chunked(if (compact) 4 else 2).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { metric ->
                            val reading = timeline.forDay(diary, date, metric)
                            Surface(
                                onClick = { details = metric },
                                modifier = Modifier.weight(1f),
                                shape = ControlShape,
                                color = MaterialTheme.colorScheme.background,
                            ) {
                                Column(Modifier.padding(if (compact) 6.dp else 12.dp)) {
                                    val label =
                                        when (metric) {
                                            HealthMetric.WORKOUT ->
                                                if (compact) "Workout kcal" else "Workout calories"
                                            HealthMetric.TOTAL -> "Total burned"
                                            else -> metric.title
                                        }
                                    Text(
                                        label,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        minLines = if (compact) 2 else 1,
                                    )
                                    val value =
                                        reading?.let {
                                            if (
                                                compact &&
                                                    metric in
                                                        listOf(
                                                            HealthMetric.WORKOUT,
                                                            HealthMetric.TOTAL,
                                                        )
                                            )
                                                java.text.NumberFormat.getIntegerInstance()
                                                    .format(it.value)
                                            else metric.display(it.value)
                                        } ?: "—"
                                    Text(
                                        value,
                                        style =
                                            if (compact) MaterialTheme.typography.titleMedium
                                            else MaterialTheme.typography.titleLarge,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    when {
                                        metric == HealthMetric.TOTAL && today && reading != null ->
                                            Text(
                                                "so far",
                                                style = MaterialTheme.typography.labelSmall,
                                            )
                                        !compact && reading == null ->
                                            Text(
                                                timeline.missing(metric),
                                                style = MaterialTheme.typography.bodySmall,
                                            )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    details?.let { metric ->
        val reading = timeline.forDay(diary, date, metric)
        AlertDialog(
            onDismissRequest = { details = null },
            title = { Text(if (metric == HealthMetric.TOTAL) "Total burned" else metric.title) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(reading?.let { metric.display(it.value) } ?: timeline.missing(metric))
                    Hint(date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)))
                    reading?.let { Hint("Source · " + it.source) }
                    if (metric == HealthMetric.WORKOUT && reading != null)
                        Hint("Estimated active energy recorded during workout sessions.")
                    timeline.checkedAt?.let {
                        Hint(
                            "Last checked " +
                                it.format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT))
                        )
                    }
                    if (today && metric == HealthMetric.TOTAL)
                        Hint("Today’s burn is still in progress.")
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
