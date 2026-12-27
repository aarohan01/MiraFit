package dev.mirafit

import android.content.res.Configuration
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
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

/** The width of Android's calendars. They cut off what doesn't fit. */
private val CalendarWidth = 360.dp

/** Android's calendar in [content] with weeks that begin on Monday, made smaller where [width] is too little for it. */
@Composable
internal fun FittedCalendar(width: Dp, content: @Composable () -> Unit) {
    val phone = LocalConfiguration.current
    // The calendar takes its weeks from here, not from its state.
    val monday = remember(phone) { Configuration(phone).apply { setLocale(mondayFirst(phone.locales[0])) } }
    val density = LocalDensity.current
    val fit = (width / CalendarWidth).coerceAtMost(1f)
    CompositionLocalProvider(
        LocalConfiguration provides monday,
        LocalDensity provides Density(density.density * fit, density.fontScale),
        content = content,
    )
}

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
    FeelMonths { picker.displayedMonthMillis }
    fun pick(chosen: LocalDate) {
        choose(chosen)
        close()
    }
    // Android's dialog for it is never narrower than its calendar, also when the screen is.
    Dialog(close, DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints {
            val width = minOf(maxWidth, CalendarWidth)
            Surface(
                Modifier.width(width).heightIn(max = 568.dp),
                shape = DatePickerDefaults.shape,
                color = DatePickerDefaults.colors().containerColor,
                tonalElevation = DatePickerDefaults.TonalElevation,
            ) {
                Column {
                    Box(Modifier.weight(1f, fill = false)) { FittedCalendar(width) { DatePicker(picker) } }
                    Row(Modifier.align(Alignment.End).padding(end = 6.dp, bottom = 8.dp)) {
                        if (fits(LocalDate.now())) DialogAction({ pick(LocalDate.now()) }) { Text("Today") }
                        val chosen = picker.selectedDateMillis?.let { LocalDate.ofEpochDay(Math.floorDiv(it, DAY_MS)) }
                        DialogAction({ pick(chosen!!) }, enabled = chosen != null) { Text("Select") }
                    }
                }
            }
        }
    }
}
