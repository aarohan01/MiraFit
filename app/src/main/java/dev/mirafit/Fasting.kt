package dev.mirafit

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.sp
import java.time.LocalDate

/** The days that were fasted. They count as 0 kcal eaten, while other days without food say nothing. */
internal fun Diary.fastedDays(): Set<String> =
    if (fasts.isNullOrEmpty()) emptySet() else fasts - log.mapTo(mutableSetOf()) { it.date }

/** Records that nothing was eaten on [day], or takes that back. */
internal fun Diary.withFast(day: LocalDate, fasted: Boolean): Diary {
    val days = fasts.orEmpty()
    return copy(fasts = (if (fasted) days + day.toString() else days - day.toString()).ifEmpty { null })
}

/** Food that is logged on a day ends its fast, also when it is deleted again. */
internal fun Diary.endBrokenFasts(): Diary = if (fasts == null) this else copy(fasts = fastedDays().ifEmpty { null })

/** Stands below the meals of a day without food. */
@Composable
internal fun FastLine(fasted: Boolean, today: Boolean, record: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (fasted)
            Text(
                if (today) "Fasted today" else "Fasted",
                // As much space as the button has at its other end, so both together stand in the middle.
                Modifier.padding(start = textActionPadding),
                fontSize = 15.sp,
                lineHeight = 20.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        TextAction({ record(!fasted) }, edge = null) { Text(if (fasted) "Undo" else "Record fast") }
    }
}
