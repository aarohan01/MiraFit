package dev.mirafit

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** What is known about the copies of the diary outside this phone. */
internal data class BackupState(
    val automatic: Boolean = false,
    val failed: Boolean = false,
    /** The day of the newest copy, saved by hand or automatically. */
    val last: LocalDate? = null,
    /** The person closed the reminder, so it stays away until this day. */
    val quietUntil: LocalDate? = null,
)

private const val BACKUP_DAYS = 7L

/**
 * The line that the Diary shows when its meals could be lost with the phone, or null. It waits until there are
 * [BACKUP_DAYS] days without a copy, or a few days of meals that were never copied.
 */
internal fun Diary.backupReminder(state: BackupState, today: LocalDate): String? {
    val days = log.map { it.date }.distinct().filter { it <= today.toString() }
    if (days.size < 3 || state.quietUntil?.let { today < it } == true) return null
    if (state.automatic && state.failed) return "The last backup failed"
    // Automatic backups that were just turned on are given time for the first one.
    val last = state.last ?: return if (state.automatic) null else "Your diary is not backed up"
    val behind = ChronoUnit.DAYS.between(last, LocalDate.parse(days.max()))
    return if (behind < BACKUP_DAYS) null else "No backup since " + last.shown()
}

private fun reminderPrefs(c: Context) = c.getSharedPreferences("BackupReminder", Context.MODE_PRIVATE)

internal fun backupState(c: Context): BackupState {
    val prefs = reminderPrefs(c)
    fun day(name: String) = prefs.getLong(name, -1).takeIf { it >= 0 }?.let(LocalDate::ofEpochDay)
    val auto = automaticBackup(c)
    return auto.copy(last = listOfNotNull(auto.last, day("saved")).maxOrNull(), quietUntil = day("quiet"))
}

/** Remembers a backup that was saved by hand. */
internal fun noteBackupSaved(c: Context, day: LocalDate = LocalDate.now()) =
    reminderPrefs(c).edit().putLong("saved", day.toEpochDay()).apply()

internal fun quietBackupReminder(c: Context, today: LocalDate) =
    reminderPrefs(c).edit().putLong("quiet", today.plusDays(BACKUP_DAYS).toEpochDay()).apply()

/** One quiet line above the day. It leads to the backup in Settings, and the cross puts it off for a week. */
@Composable
internal fun BackupLine(text: String, open: () -> Unit, later: () -> Unit) =
    QuietLine(text, "Back up", "Remind me in a week", open, later)

/** One quiet line above the day, with one thing to do. The cross closes it, and is named by what that does. */
@Composable
internal fun QuietLine(text: String, action: String, closing: String, open: () -> Unit, close: () -> Unit) {
    Liner {
        Text(
            text,
            Modifier.weight(1f).clickable(onClick = open).padding(vertical = 6.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
        TextAction(open, edge = null, padding = PaddingValues(horizontal = 4.dp)) { Text(action) }
        EdgeIcon(close, Edge.END, 5.dp, height = 4.dp) {
            Icon(Icons.Default.Close, closing, Modifier.size(18.dp))
        }
    }
}
