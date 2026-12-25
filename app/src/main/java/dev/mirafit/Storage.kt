package dev.mirafit

import android.content.Context
import androidx.room.*
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

@Entity data class Snapshot(@PrimaryKey val key: Int = 1, val json: String)

@Dao
abstract class Snapshots {
    @Query("SELECT * FROM Snapshot ORDER BY `key`") abstract fun chunks(): List<Snapshot>

    @Query("DELETE FROM Snapshot") abstract fun clearRows()

    @Insert abstract fun insertAll(rows: List<Snapshot>)

    @Transaction
    open fun get(): Snapshot? {
        val rows = chunks()
        if (rows.isEmpty()) return null
        return Snapshot(json = rows.joinToString("") { it.json })
    }

    @Transaction
    open fun save(row: Snapshot) {
        // Limit individual rows so long diaries fit through Android cursor windows.
        val pages = ArrayList<Snapshot>()
        var offset = 0
        while (offset < row.json.length) {
            var end = minOf(row.json.length, offset + 100000)
            if (end < row.json.length && row.json[end - 1].isHighSurrogate()) end--
            pages.add(Snapshot(pages.size + 1, row.json.substring(offset, end)))
            offset = end
        }
        require(pages.isNotEmpty())
        clearRows()
        insertAll(pages)
    }
}

@Database(entities = [Snapshot::class], version = 1, exportSchema = false)
abstract class LocalDb : RoomDatabase() {
    abstract fun snapshots(): Snapshots

    companion object {
        @Volatile private var db: LocalDb? = null

        fun open(c: Context) =
            db
                ?: synchronized(this) {
                    db
                        ?: Room.databaseBuilder(
                                c.applicationContext,
                                LocalDb::class.java,
                                "mirafit.db",
                            )
                            .build()
                            .also { db = it }
                }
    }
}

/**
 * The saved diary, for the open app and for the widgets beside it. The app keeps the diary in memory, so a change by a
 * widget raises [elsewhere], and the app reads it again before it saves anything itself.
 */
internal object DiaryStore {
    private val lock = Mutex()
    private val changes = MutableStateFlow(0)

    /** Counts the changes that the open app did not make. */
    val elsewhere: StateFlow<Int> = changes.asStateFlow()

    /** The diary as it was saved, or null before the first change to it. */
    suspend fun json(c: Context): String? = withContext(Dispatchers.IO) { LocalDb.open(c).snapshots().get()?.json }

    /** The diary for a widget, which never sees one that can't be read. */
    suspend fun read(c: Context): Diary {
        val json = json(c)
        return withContext(Dispatchers.Default) { (json?.let(::decode) ?: seed()).catalogUpdate() }
    }

    /** Saves [next] for the open app, unless something else changed the diary since [seen]. */
    suspend fun save(c: Context, next: Diary, seen: Int) =
        withContext(Dispatchers.IO) {
            lock.withLock {
                check(seen == changes.value) { "The diary was changed from a widget. Please try again." }
                LocalDb.open(c).snapshots().save(Snapshot(json = encode(next.validate())))
            }
        }

    /** Changes the saved diary beside the app, and returns it as it is then. */
    suspend fun change(c: Context, change: (Diary) -> Diary): Diary =
        withContext(Dispatchers.IO) {
            lock.withLock {
                val before = read(c)
                val next = change(before)
                if (next != before) {
                    LocalDb.open(c).snapshots().save(Snapshot(json = encode(next.validate())))
                    changes.value++
                    runCatching { scheduleBackup(c) }
                }
                next
            }
        }
}

/** Renames a finished file over an older one in one step. Unlike File.renameTo, this also works on Windows. */
internal fun File.takePlaceOf(older: File) {
    Files.move(toPath(), older.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
}
