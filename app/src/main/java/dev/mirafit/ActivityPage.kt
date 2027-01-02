package dev.mirafit

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import java.time.LocalDate
import java.time.ZonedDateTime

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
