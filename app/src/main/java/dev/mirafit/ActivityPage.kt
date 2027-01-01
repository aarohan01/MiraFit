package dev.mirafit

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.ZonedDateTime
import kotlin.math.abs

/** The page that holds everything about burned calories. The name is its title too. */
internal const val ACTIVITY = "Activity"

/** The apps whose movement counts, the first one on top. [named] can put a word before them. */
@Composable
internal fun HealthPages.activeText(d: Diary, today: LocalDate, named: (String) -> String = { it }): String {
    val active = activeDay(d, today)
    val apps = (d.sources.order(today, HealthMetric.ACTIVE) ?: AppOrder()).text(active?.apps?.keys.orEmpty())
    return if (apps.isNotEmpty()) named(apps) else if (active == null) "The watch first, then the phone" else "No app shares them yet"
}

/** What the line in Settings says about the count. */
internal fun Diary.activityText(today: LocalDate, apps: Collection<String>): String {
    val first = (sources.order(today, HealthMetric.ACTIVE) ?: AppOrder()).used(apps).firstOrNull()?.let(SourceNames::app)
    return restPlan(today).formula.title + first?.let { ", active from " + if (it == THIS_PHONE) "this phone" else it }.orEmpty()
}

/** The page behind Activity in Settings. */
@Composable
internal fun ActivityPage(d: Diary, now: ZonedDateTime, health: HealthPages, open: (String) -> Unit) {
    val today = now.toLocalDate()
    health.LoadOwnBurn(today, now)
    LaunchedEffect(today, health.visit) { health.load(today, today, burnMetrics) }
    val kg = health.weightOn(d, today)
    val timeline = health.timeline(today, today, burnMetrics)
    val total = timeline.forDay(d, today, HealthMetric.TOTAL, now)?.value
    val active = timeline.forDay(d, today, HealthMetric.ACTIVE, now)?.value
    Panel {
        Hint("Burned so far today")
        Text(total?.let(::kcalText) ?: "—", style = figure, fontWeight = FontWeight.Bold)
        BurnBar(burnShare(active, total, today, now), Modifier.fillMaxWidth())
        if (total != null && active != null && active <= total) Hint(whole(total - active) + " resting + " + whole(active) + " active")
    }
    ListCard {
        add { SettingRow(RESTING, d.restText(today, kg)) { open(RESTING) } }
        add { SettingRow("Active calories", health.activeText(d, today) { "From " + it.replaceFirst(THIS_PHONE, "this phone") }) { open(ACTIVE_FROM) } }
        add { SettingRow(BURNED, "Each app’s part, your workouts, and Health Connect’s count") { open(BURNED) } }
    }
    CardNote("MiraFit works out resting calories from your details in $ABOUT_ME. The phone only counts while your watch has nothing.")
}

/** The goal of today by both counts beside each other. Nothing changes without [use]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GoalStep(old: Ledger?, new: Ledger, close: () -> Unit, use: () -> Unit) {
    val more = old?.let { kotlin.math.round(new.goal - it.goal) }
    AskSheet("Use MiraFit’s count for your goal?", close) {
        Text(
            when (more) {
                null -> "Health Connect has no burned calories, so your goal can’t follow them now."
                0.0 -> "Today’s goal stays the same."
                else -> "Today you could eat " + kcalText(abs(more)) + (if (more > 0) " more" else " less") + " than with the goal you have now."
            }
        )
        Column {
            GoalLine("kcal", "Now", "New", title = true)
            GoalLine("Rest, whole day", old?.rest, new.rest)
            GoalLine("Active so far", old?.active?.takeIf { old.split }, new.active)
            if (old != null && old.correction != 0.0) GoalLine("Correction from your weight", signed(old.correction), "0")
            if (new.deficit != 0.0) GoalLine(if (new.deficit > 0) "Deficit" else "Extra", old?.let { signed(it.deficit) } ?: "—", signed(new.deficit))
            InnerLine()
            GoalLine("Daily goal", old?.goal, new.goal, bold = true)
        }
        Hint(
            "It counts from today on. The days before keep their goals. " +
                (if (old != null && old.correction != 0.0) "The correction starts again, because it belonged to the old count. " else "") +
                "After four weeks MiraFit checks the new goal against your weight."
        )
        Action("Use the new goal from today", click = use)
        SecondAction("Keep the goal I have", click = close)
    }
}

@Composable
private fun GoalLine(name: String, old: Double?, new: Double, bold: Boolean = false) = GoalLine(name, old?.let(::whole) ?: "—", whole(new), bold = bold)

@Composable
private fun GoalLine(name: String, old: String, new: String, title: Boolean = false, bold: Boolean = false) =
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        val size = if (title) TextSize.SMALL else TextSize.NORMAL
        val height = if (title) TextSize.SMALL_LINE else TextSize.NORMAL_LINE
        val weight = if (bold) FontWeight.Bold else null
        Text(name, Modifier.weight(1.7f), fontSize = size, lineHeight = height, fontWeight = weight)
        Text(old, Modifier.weight(1f), fontSize = size, lineHeight = height, fontWeight = weight, textAlign = TextAlign.End,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(new, Modifier.weight(1f), fontSize = size, lineHeight = height, fontWeight = weight, textAlign = TextAlign.End,
            color = if (title) MaterialTheme.colorScheme.primary else LocalContentColor.current)
    }
