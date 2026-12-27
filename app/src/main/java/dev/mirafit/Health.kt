package dev.mirafit

import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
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
    fun source(new: Double?, old: Double?, from: String?) = if (new == null || new == old) from else TYPED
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

/** These readings, with the gaps filled from [other]. What is filled in keeps its own source. */
internal fun Reading.filledFrom(other: Reading): Reading {
    val more = other.source
    return copy(
        kg = kg ?: other.kg,
        steps = steps ?: other.steps,
        active = active ?: other.active,
        burn = burn ?: other.burn,
        sleepMinutes = sleepMinutes ?: other.sleepMinutes,
        workoutCalories = workoutCalories ?: other.workoutCalories,
        weightSource = if (kg == null && other.kg != null) other.weightSource ?: more else weightSource,
        stepsSource = if (steps == null && other.steps != null) other.stepsSource ?: more else stepsSource,
        activeSource = if (active == null && other.active != null) other.activeSource ?: more else activeSource,
        burnSource = if (burn == null && other.burn != null) other.burnSource ?: more else burnSource,
        sleepSource = if (sleepMinutes == null && other.sleepMinutes != null) other.sleepSource ?: more else sleepSource,
        workoutSource =
            if (workoutCalories == null && other.workoutCalories != null) other.workoutSource ?: more else workoutSource,
    )
}

/** The readings of all days in either, where the ones here come first. */
internal fun Map<String, Reading>.filledFrom(other: Map<String, Reading>): Map<String, Reading> =
    other + mapValues { (day, reading) -> other[day]?.let(reading::filledFrom) ?: reading }

/** Saves one day's readings, or removes the day when nothing is left of it. */
internal fun Diary.withReadings(day: LocalDate, reading: Reading): Diary {
    val key = day.toString()
    val empty = HealthMetric.entries.all { it.value(reading) == null }
    return copy(health = if (empty) health - key else health + (key to reading))
}

/** Weight, activity, and sleep typed by hand for one day. It opens on the day the Diary was showing. */
@Composable
internal fun ManualReadings(d: Diary, shown: LocalDate, today: LocalDate, guard: LeaveGuard, save: (Diary) -> Unit) {
    var day by rememberSaveable(shown) { mutableStateOf(minOf(shown, today)) }
    val saved = d.health[day.toString()] ?: Reading()
    Panel {
        Heading("Manual entries")
        DateStrip(day, today) { next -> guard.leave { day = minOf(next, today) } }
        key(day, saved) {
            val sleep = saved.sleepMinutes?.roundToInt()
            val before = remember {
                listOf(saved.kg, saved.steps, saved.active, saved.burn).map { it?.f().orEmpty() } +
                    listOf(sleep?.div(60), sleep?.rem(60)).map { it?.toString().orEmpty() }
            }
            var typed by rememberSaveable { mutableStateOf(before) }
            guard.Watch(typed != before)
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
                            typed = typed.toMutableList().apply { set(i, it) }
                        }
                    }
                }
            }
            val next = saved.fromText(before, typed)
            if (next == null) Hint("Check the numbers. Steps are whole and go up to 200,000, calories up to 25,000, and minutes up to 59.")
            Action("Save readings", next != null && typed != before) { save(d.withReadings(day, next!!)) }
            Hint("What you type replaces the synced reading of that day. Empty a field to go back to the synced one.")
        }
    }
}

/** What can be typed or read from a file at most. A diary that already has more still opens. */
internal const val MOST_KG = 1000.0
internal const val MOST_STEPS = 200_000.0
internal const val MOST_CALORIES = 25_000.0
internal const val MOST_SLEEP = 1440.0

/** Whether the readings of a file could be those of a day. */
internal val Reading.possible: Boolean
    get() =
        (kg == null || kg > 0 && kg <= MOST_KG) &&
            (steps ?: 0.0) in 0.0..MOST_STEPS &&
            (steps ?: 0.0) % 1.0 == 0.0 &&
            listOfNotNull(active, burn, workoutCalories).all { it in 0.0..MOST_CALORIES } &&
            (sleepMinutes ?: 0.0) in 0.0..MOST_SLEEP

/** Reads the fields of [ManualReadings], or returns null when one of them cannot be right. */
private fun Reading.fromText(before: List<String>, now: List<String>): Reading? {
    val old = listOf(kg, steps, active, burn)
    val amounts = old.indices.map { i ->
        val number = now[i].toDoubleOrNull()
        when {
            now[i] == before[i] -> old[i]
            now[i].isBlank() -> null
            number == null || !number.isFinite() || number !in 0.0..listOf(MOST_KG, MOST_STEPS, MOST_CALORIES, MOST_CALORIES)[i] -> return null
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
