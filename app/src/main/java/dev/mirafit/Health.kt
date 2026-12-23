package dev.mirafit

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import java.time.LocalDate
import kotlin.math.roundToInt

/** Puts typed amounts into a day's readings. An amount that stays the same keeps its source. */
internal fun Reading.typed(
    kg: Double?,
    steps: Double?,
    active: Double?,
    burn: Double?,
    sleepMinutes: Double?,
): Reading {
    fun source(new: Double?, old: Double?, from: String?) = if (new == null || new == old) from else "Manual"
    return copy(
        kg = kg,
        steps = steps,
        active = active,
        burn = burn,
        sleepMinutes = sleepMinutes,
        weightSource = source(kg, this.kg, weightSource),
        stepsSource = source(steps, this.steps, stepsSource),
        activeSource = source(active, this.active, activeSource),
        burnSource = source(burn, this.burn, burnSource),
        sleepSource = source(sleepMinutes, this.sleepMinutes, sleepSource),
    )
}

/** Saves one day's readings, or removes the day when nothing is left of it. */
internal fun Diary.withReadings(day: LocalDate, reading: Reading): Diary {
    val key = day.toString()
    val empty = HealthMetric.entries.all { it.value(reading) == null }
    return copy(health = if (empty) health - key else health + (key to reading))
}

/** Weight, activity, and sleep typed by hand for one day. It opens on the day the Diary was showing. */
@Composable
internal fun ManualReadings(d: Diary, shown: LocalDate, today: LocalDate, save: (Diary) -> Unit) {
    var day by remember(shown) { mutableStateOf(minOf(shown, today)) }
    val saved = d.health[day.toString()] ?: Reading()
    Panel {
        Heading("Manual entries")
        DateStrip(day, today) { day = minOf(it, today) }
        key(day, saved) {
            val sleep = saved.sleepMinutes?.roundToInt()
            val before = remember {
                listOf(saved.kg, saved.steps, saved.active, saved.burn).map { it?.f().orEmpty() } +
                    listOf(sleep?.div(60), sleep?.rem(60)).map { it?.toString().orEmpty() }
            }
            val typed = remember { mutableStateListOf<String>().apply { addAll(before) } }
            val labels = listOf(
                "Weight (kg)", "Steps", "Active (kcal)", "Burned (kcal)", "Sleep (h)", "Sleep (min)",
            )
            // Two columns, or one when large text would break the labels.
            labels.indices.chunked(if (LocalDensity.current.fontScale > 1.2f) 1 else 2).forEach { row ->
                Liner {
                    row.forEach { i ->
                        Input(
                            labels[i],
                            typed[i],
                            true,
                            Modifier.weight(1f),
                            enter = if (i == labels.lastIndex) Enter.CLOSE else Enter.NEXT,
                        ) {
                            typed[i] = it
                        }
                    }
                }
            }
            val next = saved.fromText(before, typed.toList())
            if (next == null) Hint("Check the numbers. Steps are whole, and minutes go up to 59.")
            Action("Save readings", next != null && typed.toList() != before) { save(d.withReadings(day, next!!)) }
            Hint("Weight and sleep you type replace synced ones. For steps and calories, a synced reading comes first.")
        }
    }
}

/** Reads the fields of [ManualReadings], or returns null when one of them cannot be right. */
private fun Reading.fromText(before: List<String>, now: List<String>): Reading? {
    val old = listOf(kg, steps, active, burn)
    val amounts = old.indices.map { i ->
        val number = now[i].toDoubleOrNull()
        when {
            now[i] == before[i] -> old[i]
            now[i].isBlank() -> null
            number == null || !number.isFinite() || number !in 0.0..1e7 -> return null
            i == 0 && number == 0.0 || i == 1 && number % 1.0 != 0.0 -> return null
            else -> number
        }
    }
    val sleep =
        if (now.drop(4) == before.drop(4)) sleepMinutes
        else if (now[4].isBlank() && now[5].isBlank()) null
        else {
            val hours = now[4].ifBlank { "0" }.toIntOrNull()?.takeIf { it in 0..24 } ?: return null
            val minutes = now[5].ifBlank { "0" }.toIntOrNull()?.takeIf { it in 0..59 } ?: return null
            (hours * 60 + minutes).takeIf { it in 1..1440 }?.toDouble() ?: return null
        }
    return typed(amounts[0], amounts[1], amounts[2], amounts[3], sleep)
}
