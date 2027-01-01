package dev.mirafit

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

internal val ColorScheme.burnActive get() = if (surface.luminance() < .5) Color(0xFFFF881D) else Color(0xFFDB6300)
internal val ColorScheme.burnPassive get() = if (surface.luminance() < .5) Color(0xFF36A9E6) else Color(0xFF0079B8)

internal enum class DiaryHealthLayout(val label: String) {
    OFF("Off"),
    GRID("Grid"),
    COMPACT("Row"),
}

internal val Diary.healthLayout: DiaryHealthLayout
    get() =
        DiaryHealthLayout.entries.firstOrNull { it.name == diaryHealthLayout }
            ?: DiaryHealthLayout.GRID

internal val diaryHealthMetrics =
    listOf(HealthMetric.TOTAL, HealthMetric.SLEEP, HealthMetric.ACTIVE, HealthMetric.STEPS)

/** The reading of a [day]. Burned calories are MiraFit's own from [Diary.ownFrom] on. */
internal fun HealthTimeline.forDay(
    diary: Diary,
    day: LocalDate,
    metric: HealthMetric,
    now: ZonedDateTime = ZonedDateTime.now(),
): HealthSample? =
    if (metric in burnMetrics && diary.countsOwn(day)) ownSample(diary, day, metric, now) else readDay(diary, day, metric)

/** The reading of a [day] as Health Connect has it, or as it was typed. */
internal fun HealthTimeline.readDay(diary: Diary, day: LocalDate, metric: HealthMetric): HealthSample? {
    val live = samples[metric]?.firstOrNull { it.day == day }
    val local = diary.health[day.toString()]?.let { savedHealthSample(it, metric, day) }
    return chosenSample(local, live)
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
        HealthMetric.TOTAL -> if (compact) "Burned kcal" else "Total burned"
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
internal fun DiaryHealth(
    diary: Diary,
    date: LocalDate,
    now: ZonedDateTime,
    health: HealthPages,
    settled: Boolean,
    openHealth: () -> Unit,
    openReports: () -> Unit,
    setup: HealthSetup? = null,
    openAbout: () -> Unit = {},
) {
    if (diary.healthLayout == DiaryHealthLayout.OFF) return
    val today = date == now.toLocalDate()
    val metrics = remember { diaryHealthMetrics.toSet() }
    val timeline = health.timeline(date, date, metrics)
    val fiveMinutes = if (today) now.toEpochSecond() / 300 else 0
    val opened = remember { fiveMinutes }
    LaunchedEffect(fiveMinutes) { if (fiveMinutes != opened) health.load(date, date, metrics, force = true) }
    // Read the days around this one once its own readings are in, so they slide in filled.
    LaunchedEffect(settled, health.visit) {
        if (settled) for (offset in listOf(0L, -1L, 1L, -2L, -3L)) {
            val day = date.plusDays(offset)
            health.load(day, day, metrics)
        }
    }
    val plan = diary.planFor(date)
    val active = timeline.forDay(diary, date, HealthMetric.ACTIVE, now)
    val total = timeline.forDay(diary, date, HealthMetric.TOTAL, now)
    val share = burnShare(active?.value, total?.value, date, now)
    val mixedSources = share?.splitKnown == true && active?.source != total?.source
    val burnCaption = listOfNotNull(
        if (mixedSources) "Estimated split" else null,
        if (today && share != null) remainingDayLabel(share.minutesLeft) else null,
    ).joinToString(" · ")
    // The whole card opens Reports. Only the heart and the connect line have their own taps.
    Panel(
        Modifier.clip(CardShape)
            .clickable(role = Role.Button, onClickLabel = "Open activity reports", onClick = openReports)
    ) {
        Column {
            Liner {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Heading("Activity")
                    Arrow(Way.RIGHT, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                // The drawn heart, not its larger touch area, ends at the edge of the card's text.
                IconButton(openHealth, Modifier.overhang(Edge.END, 16.dp, 10.dp).offset(y = (-1).dp)) {
                    Glyph(R.drawable.ic_health, "Open Health Connect")
                }
            }
            // The line is there before the first reading of the day, so that nothing moves down for it.
            if (metrics.any(timeline.access::canRead)) {
                val read = timeline.samples.values.any { it.isNotEmpty() }
                val checked = timeline.checkedAt?.takeIf { read }?.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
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
                    Row(horizontalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp)) {
                        row.forEach { metric ->
                            val reading = timeline.forDay(diary, date, metric, now)
                            Column(
                                Modifier.weight(1f).padding(vertical = if (compact) 4.dp else 8.dp),
                            ) {
                                Text(
                                    if (metric == HealthMetric.TOTAL && today && !compact)
                                        "Burned so far" else metric.diaryLabel(compact),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val goal = when (metric) {
                                    HealthMetric.STEPS -> plan.steps
                                    HealthMetric.SLEEP -> plan.sleep
                                    else -> null
                                }.takeIf { reading != null }?.let { "/ " + metric.display(it) }
                                val look = Modifier.appears(reading != null)
                                @Composable
                                fun Amount(value: String) =
                                    Text(
                                        if (goal == null || compact) AnnotatedString(value) else value.withGoal(goal),
                                        look,
                                        style =
                                            if (compact) MaterialTheme.typography.titleSmall
                                            else figure,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = if (compact) 1 else Int.MAX_VALUE,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                if (reading == null) Amount("—")
                                else
                                    Counting(reading.value) {
                                        Amount(
                                            if (compact && metric in setOf(HealthMetric.ACTIVE, HealthMetric.TOTAL)) whole(it)
                                            else metric.display(it)
                                        )
                                    }
                                // Four in a row leave no space beside the value.
                                if (goal != null && compact) BurnCaption(goal)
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
                if (compact) {
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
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
        if (today && setup?.detailsAsked == true && timeline.access.canRead(HealthMetric.ACTIVE))
            health.missingForOwn(diary, date)?.let { TextAction(openAbout) { Text("Add $it for your own count") } }
        if (date <= now.toLocalDate())
            setup?.let {
                val action = it.diaryAction(diary.health)
                if (action != null) TextAction(it::connect) { Text(action) }
            }
    }
}

/** What the own count still needs, or null when nothing is missing or the weight isn't read yet. */
@Composable
private fun HealthPages.missingForOwn(d: Diary, today: LocalDate): String? {
    val details = d.missingDetails(today)
    if (details.isNotEmpty()) return details.listed()
    val weights = timeline(today.minusDays(60), today, setOf(HealthMetric.WEIGHT))
    val known = remember(d, weights, today) { d.restOn(today, d.weightNow(today, weights)?.kg) != null }
    return if (known || HealthMetric.WEIGHT in weights.pending) null else "your weight"
}

/** A value with its [goal] behind it, smaller and lighter. The goal stays in one piece when it needs a line of its own. */
@Composable
private fun String.withGoal(goal: String): AnnotatedString = buildAnnotatedString {
    append(this@withGoal)
    val quiet =
        SpanStyle(MaterialTheme.colorScheme.onSurfaceVariant, TextSize.SMALL, FontWeight.Normal, letterSpacing = 0.sp)
    withStyle(quiet) { append(" " + goal.replace(' ', '\u00A0')) }
}

@Composable
internal fun BurnBar(share: BurnShare?, modifier: Modifier) {
    val track = MaterialTheme.colorScheme.track
    val active = share?.active ?: 0f
    val blue = share?.passive ?: 0f
    Row(
        modifier.height(5.dp).clip(BarShape)
            .background(track)
            .semantics {
                contentDescription = when {
                    share?.splitKnown == true -> "Active burn, passive burn, and day remaining"
                    share?.totalKnown == true -> "Total burned and day remaining"
                    else -> "Burn breakdown unavailable"
                }
            },
    ) {
        if (active > 0f) {
            Spacer(Modifier.weight(active).fillMaxHeight().background(MaterialTheme.colorScheme.burnActive))
        }
        if (blue > 0f) {
            Spacer(Modifier.weight(blue).fillMaxHeight().background(MaterialTheme.colorScheme.burnPassive))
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
