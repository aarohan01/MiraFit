package dev.mirafit

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** What is known about the copies of the diary outside MiraFit. */
internal data class BackupState(
    val automatic: Boolean = false,
    val failed: Boolean = false,
    /** The day of the newest copy, saved by hand or automatically. */
    val last: LocalDate? = null,
    /** The person closed the reminder, so it stays away until this day. */
    val quietUntil: LocalDate? = null,
    /** The day automatic backups were turned on, as far as it is known. */
    val since: LocalDate? = null,
    /** No copy of the last [AWAY_DAYS] days is anywhere but on this phone. */
    val onlyHere: Boolean = false,
    /** The same as [quietUntil], for the reminder that the copies are only on this phone. */
    val hereQuietUntil: LocalDate? = null,
)

/** Why the diary could be lost with the phone, the most urgent one first. */
internal enum class BackupTrouble {
    FAILED,
    /** Automatic backups are off, and there is no copy at all. */
    NO_COPY,
    /** Automatic backups are on, and the first one was never made. */
    NOT_STARTED,
    /** Days of meals are missing from the last copy. */
    BEHIND,
    ONLY_HERE;

    /** How long the reminder stays away after it was closed. */
    val quietDays
        get() = if (this == ONLY_HERE) AWAY_DAYS else BACKUP_DAYS
}

private const val BACKUP_DAYS = 7L
private const val AUTOMATIC_DAYS = 3L
private const val FIRST_DAYS = 2L
private const val AWAY_DAYS = 30L

/** It waits until there are a few days of meals, and [BACKUP_DAYS] without a copy, or [AUTOMATIC_DAYS] when it is automatic. */
internal fun Diary.backupTrouble(state: BackupState, today: LocalDate): BackupTrouble? {
    val days = log.map { it.date }.distinct().filter { it <= today.toString() }
    if (days.size < 3) return null
    if (state.automatic && state.failed) return BackupTrouble.FAILED
    val last =
        state.last
            ?: return when {
                !state.automatic -> BackupTrouble.NO_COPY
                // Backups that were just turned on are given time for the first one.
                state.since == null || ChronoUnit.DAYS.between(state.since, today) < FIRST_DAYS -> null
                else -> BackupTrouble.NOT_STARTED
            }
    val behind = ChronoUnit.DAYS.between(last, LocalDate.parse(days.max()))
    return when {
        behind >= (if (state.automatic) AUTOMATIC_DAYS else BACKUP_DAYS) -> BackupTrouble.BEHIND
        state.onlyHere -> BackupTrouble.ONLY_HERE
        else -> null
    }
}

internal fun BackupTrouble.text(state: BackupState): String =
    when (this) {
        BackupTrouble.FAILED -> "The last backup failed"
        BackupTrouble.NO_COPY -> "Your diary is not backed up"
        BackupTrouble.NOT_STARTED -> "No automatic backup was made yet"
        BackupTrouble.BEHIND -> "No backup since " + state.last?.shown()
        BackupTrouble.ONLY_HERE -> "Your backups are only on this phone"
    }

/** What the Diary says when its meals could be lost with the phone, or null. */
internal fun Diary.backupReminder(state: BackupState, today: LocalDate): String? {
    val trouble = backupTrouble(state, today) ?: return null
    val quiet = if (trouble == BackupTrouble.ONLY_HERE) state.hereQuietUntil else state.quietUntil
    return if (quiet != null && today < quiet) null else trouble.text(state)
}

private fun reminderPrefs(c: Context) = c.getSharedPreferences("BackupReminder", Context.MODE_PRIVATE)

private const val SAVED = "saved"
private const val AWAY = "away"
private const val QUIET = "quiet"
private const val HERE_QUIET = "quiet here"

internal fun backupState(c: Context, today: LocalDate = LocalDate.now()): BackupState {
    val prefs = reminderPrefs(c)
    fun day(name: String) = prefs.getLong(name, -1).takeIf { it >= 0 }?.let(LocalDate::ofEpochDay)
    val auto = automaticBackup(c)
    val last = listOfNotNull(auto.last, day(SAVED)).maxOrNull()
    // Where a file went that was saved before 0.6.17 is not known, so nothing is said about it.
    val away = listOfNotNull(lastAway(c), if (prefs.contains(AWAY)) day(AWAY) else day(SAVED)).maxOrNull()
    return auto.copy(
        last = last,
        quietUntil = day(QUIET),
        onlyHere = last != null && (away == null || away < today.minusDays(AWAY_DAYS)),
        hereQuietUntil = day(HERE_QUIET),
    )
}

/** Remembers a backup that was saved by hand, and whether it is [here], on this phone. */
internal fun noteBackupSaved(c: Context, here: Boolean = false, day: LocalDate = LocalDate.now()) {
    val prefs = reminderPrefs(c)
    val saved = prefs.getLong(SAVED, -1)
    val away = if (prefs.contains(AWAY)) prefs.getLong(AWAY, -1) else saved
    prefs.edit()
        .putLong(SAVED, maxOf(saved, day.toEpochDay()))
        .putLong(AWAY, if (here) away else maxOf(away, day.toEpochDay()))
        .apply()
}

/** Whether files at this [place] are on the phone itself, so that they are lost with it. */
internal fun staysOnPhone(place: Uri): Boolean =
    place.authority in
        setOf(
            "com.android.externalstorage.documents",
            "com.android.providers.downloads.documents",
            "com.android.providers.media.documents",
        )

internal fun quietBackupReminder(c: Context, trouble: BackupTrouble, today: LocalDate) =
    reminderPrefs(c).edit()
        .putLong(if (trouble == BackupTrouble.ONLY_HERE) HERE_QUIET else QUIET, today.plusDays(trouble.quietDays).toEpochDay())
        .apply()

/** One quiet line above the day. It leads to the backup in Settings, and the cross puts it off for [days]. */
@Composable
internal fun BackupLine(text: String, days: Long, open: () -> Unit, later: () -> Unit) =
    QuietLine(text, "Back up", if (days > 7) "Remind me in a month" else "Remind me in a week", open, later)

/** One quiet line above the day, with one thing to do. The cross closes it, and is named by what that does. */
@Composable
internal fun QuietLine(text: String, action: String, closing: String, open: () -> Unit, close: () -> Unit) {
    QuietRow(open) {
        Text(
            text,
            Modifier.weight(1f).padding(vertical = 6.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
        TextAction(open, edge = null, padding = PaddingValues(horizontal = 4.dp)) { Text(action) }
        EdgeIcon(close, Edge.END, 5.dp, height = 4.dp) {
            Icon(Icons.Default.Close, closing, Modifier.size(18.dp))
        }
    }
}

/** A quiet line of which every part opens the same, except the buttons on top of it. */
@Composable
internal fun QuietRow(open: () -> Unit, body: @Composable RowScope.() -> Unit) =
    Row(
        Modifier.fillMaxWidth().clip(ControlShape).clickable(onClick = open),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = body,
    )
