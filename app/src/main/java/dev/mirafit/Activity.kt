package dev.mirafit

import android.content.Context
import android.content.pm.PackageManager
import android.health.connect.HealthConnectManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlinx.coroutines.CancellationException

fun whole(x: Double) = String.format(Locale.US, "%,d", x.roundToLong())

// The latest weight on or before the selected day, so an occasional weigh-in still shows.
fun Diary.latestWeight(day: LocalDate, days: Long = 14): Pair<LocalDate, Double>? =
    (0..days)
        .asSequence()
        .map { day.minusDays(it) }
        .firstNotNullOfOrNull { d -> health[d.toString()]?.kg?.let { d to it } }

fun Reading.sourceLabel(): String {
    if (!source.startsWith("Health Connect")) return "Entered manually"
    val time = source.split(" · ").getOrNull(1)?.takeIf { it.length >= 16 }?.substring(11, 16)
    val mixed = if (source.endsWith("earlier values")) " · includes earlier values" else ""
    return "Health Connect" + (time?.let { " · updated $it" } ?: "") + mixed
}

@Composable
private fun Tile(label: String, value: String, note: String?, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            label,
            fontSize = 13.sp,
            lineHeight = 17.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(value, fontSize = 20.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold)
        if (note != null)
            Text(
                note,
                fontSize = 12.sp,
                lineHeight = 15.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
    }
}

// Steps, energy and weight for the selected day, between nutrition and meals.
@Composable
fun ActivityCard(d: Diary, date: LocalDate, eaten: Nutrition, open: () -> Unit) {
    val r = d.health[date.toString()]
    val today = date == LocalDate.now()
    val weight = d.latestWeight(date)
    Surface(
        open,
        Modifier.fillMaxWidth().semantics { testTag = "activity card" },
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { Heading("Activity") }
                Hint(r?.sourceLabel() ?: "No readings")
            }
            if (r == null && weight == null) {
                Hint("Tap to import from Health Connect or enter readings.")
                return@Column
            }
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Tile(
                    if (today) "Burned so far" else "Burned",
                    r?.burn?.let { whole(it) + " kcal" } ?: "—",
                    null,
                    Modifier.weight(1f),
                )
                Tile("Steps", r?.steps?.let { whole(it) } ?: "—", null, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Tile(
                    "Active",
                    r?.active?.let { whole(it) + " kcal" } ?: "—",
                    null,
                    Modifier.weight(1f),
                )
                Tile(
                    "Weight",
                    weight?.let { it.second.f() + " kg" } ?: "—",
                    weight?.first?.takeIf { it != date }?.let {
                        "From " + it.format(DateTimeFormatter.ofPattern("MMM d"))
                    },
                    Modifier.weight(1f),
                )
            }
            val burn = r?.burn
            when {
                r == null -> Hint("Tap to import from Health Connect or enter readings.")
                burn != null && !today && eaten.kcal > 0 -> {
                    val balance = burn - eaten.kcal
                    Text(
                        (if (balance >= 0) "Estimated deficit " else "Estimated surplus ") +
                            whole(abs(balance)) +
                            " kcal",
                        fontWeight = FontWeight.Medium,
                    )
                }
                burn != null && today -> Hint("Today’s burn keeps rising until the day ends.")
            }
        }
    }
}

// Reads today, yesterday and the selected day from Health Connect. Manual and mixed days
// are never overwritten, and only new or changed values are returned.
suspend fun healthUpdates(
    c: Context,
    saved: Map<String, Reading>,
    selected: LocalDate,
): Map<String, Reading> {
    if (c.getSystemService(HealthConnectManager::class.java) == null) return emptyMap()
    if (permissions.none { c.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED })
        return emptyMap()
    val today = LocalDate.now()
    val days =
        listOf(today, today.minusDays(1), selected).distinct().filter {
            !it.isAfter(today) && !it.isBefore(today.minusDays(29))
        }
    val readings = mutableMapOf<String, Reading>()
    for (day in days) {
        try {
            readings[day.toString()] = health(c, day)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {}
    }
    return importWeek(saved, readings)
}

// Imports quietly whenever the Diary is shown or the app returns to the foreground.
@Composable
fun AutoHealthImport(d: Diary, date: LocalDate, save: (Diary) -> Unit) {
    val c = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var resumed by remember { mutableIntStateOf(0) }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumed++
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    val latest by rememberUpdatedState(d)
    val store by rememberUpdatedState(save)
    LaunchedEffect(resumed, date) {
        if (resumed == 0) return@LaunchedEffect
        val changes = healthUpdates(c, latest.health, date)
        if (changes.isNotEmpty()) store(latest.copy(health = latest.health + changes))
    }
}
