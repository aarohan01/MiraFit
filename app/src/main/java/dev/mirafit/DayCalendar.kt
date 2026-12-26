package dev.mirafit

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.WeekFields
import java.util.Locale

/** Steps through days, or picks one from the calendar behind the date. [last] is the latest one that can be chosen. */
@Composable
fun DateStrip(day: LocalDate, last: LocalDate? = null, move: (LocalDate) -> Unit) {
    var calendar by remember { mutableStateOf(false) }
    Liner {
        StepIcon(false, "Previous day") { move(day.minusDays(1)) }
        TextAction({ calendar = true }, Modifier.weight(1f), edge = null) {
            Text(day.named(), fontWeight = FontWeight.Bold)
        }
        StepIcon(true, "Next day", last == null || day < last) { move(day.plusDays(1)) }
    }
    if (calendar) DayCalendar(day, last, { calendar = false }, choose = move)
}

/**
 * The [phone]'s language with weeks that begin on Monday, as they do in Reports and in the goals. Android's calendars go
 * by the region, where it can be Sunday.
 */
internal fun mondayFirst(phone: Locale = Locale.getDefault()): Locale =
    sequenceOf<() -> Locale>(
        { phone },
        { Locale.Builder().setLocale(phone).setUnicodeLocaleKeyword("fw", "mon").build() },
        // A phone that doesn't know that keyword takes the week from a region.
        { Locale(phone.language, "GB") },
    )
        .mapNotNull { runCatching(it).getOrNull() }
        .firstOrNull { WeekFields.of(it).firstDayOfWeek == DayOfWeek.MONDAY } ?: phone

/** The calendar behind every single date. Only days from [first] to [last] can be chosen. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DayCalendar(
    day: LocalDate,
    last: LocalDate? = null,
    close: () -> Unit,
    first: LocalDate? = null,
    choose: (LocalDate) -> Unit,
) {
    fun fits(chosen: LocalDate) = (first == null || chosen >= first) && (last == null || chosen <= last)
    val picker =
        remember {
            DatePickerState(
                mondayFirst(),
                initialSelectedDateMillis = day.toEpochDay() * DAY_MS,
                selectableDates = object : SelectableDates {
                    override fun isSelectableDate(utcTimeMillis: Long): Boolean =
                        fits(LocalDate.ofEpochDay(Math.floorDiv(utcTimeMillis, DAY_MS)))
                    override fun isSelectableYear(year: Int): Boolean =
                        (first == null || year >= first.year) && (last == null || year <= last.year)
                },
            )
        }
    fun pick(chosen: LocalDate) {
        choose(chosen)
        close()
    }
    DatePickerDialog(
        onDismissRequest = close,
        confirmButton = {
            val chosen = picker.selectedDateMillis?.let { LocalDate.ofEpochDay(Math.floorDiv(it, DAY_MS)) }
            DialogAction({ pick(chosen!!) }, enabled = chosen != null) { Text("Select") }
        },
        dismissButton = { if (fits(LocalDate.now())) DialogAction({ pick(LocalDate.now()) }) { Text("Today") } },
    ) {
        DatePicker(picker)
    }
}
