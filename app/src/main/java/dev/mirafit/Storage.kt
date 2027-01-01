package dev.mirafit

import android.content.Context
import android.database.sqlite.SQLiteDatabaseCorruptException
import androidx.room.*
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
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
        private const val FILE = "mirafit.db"

        @Volatile private var db: LocalDb? = null

        fun open(c: Context) =
            db
                ?: synchronized(this) {
                    db ?: builder(c.applicationContext, FILE).build().also { db = it }
                }

        internal fun builder(c: Context, name: String) =
            Room.databaseBuilder(c, LocalDb::class.java, name).openHelperFactory(KeepDamagedFile)

        /**
         * Moves a diary file that can't be read out of the way, so that a new one can take its place. It stays on the
         * phone for a while, see [tidyCopies].
         */
        internal fun setAside(c: Context) =
            synchronized(this) {
                runCatching { db?.close() }
                db = null
                val time = System.currentTimeMillis()
                val place = File(damagedFiles(c), time.toString()).apply { mkdirs() }
                val file = c.getDatabasePath(FILE)
                for (part in listOf("", "-wal", "-shm", "-journal")) {
                    val from = File(file.path + part)
                    if (from.isFile) from.takePlaceOf(File(place, from.name))
                }
                place.setLastModified(time)
                Unit
            }
    }
}

/** Android deletes a database that it finds damaged, and the diary would open as a new, empty one. This leaves it. */
private object KeepDamagedFile : SupportSQLiteOpenHelper.Factory {
    override fun create(configuration: SupportSQLiteOpenHelper.Configuration): SupportSQLiteOpenHelper {
        val room = configuration.callback
        val keeping =
            object : SupportSQLiteOpenHelper.Callback(room.version) {
                override fun onConfigure(db: SupportSQLiteDatabase) = room.onConfigure(db)

                override fun onCreate(db: SupportSQLiteDatabase) = room.onCreate(db)

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) =
                    room.onUpgrade(db, oldVersion, newVersion)

                override fun onDowngrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) =
                    room.onDowngrade(db, oldVersion, newVersion)

                override fun onOpen(db: SupportSQLiteDatabase) = room.onOpen(db)

                override fun onCorruption(db: SupportSQLiteDatabase) = Unit
            }
        return FrameworkSQLiteOpenHelperFactory()
            .create(
                SupportSQLiteOpenHelper.Configuration.builder(configuration.context)
                    .name(configuration.name)
                    .callback(keeping)
                    .build()
            )
    }
}

/** There was a diary on this phone, and now nothing is saved. */
internal class DiaryGone : IllegalStateException("The saved diary is gone")

/** The saved diary is there, as [raw], and can't be opened. */
internal class UnreadableDiary(val raw: String, cause: Throwable) : IllegalStateException("The saved diary can’t be opened", cause)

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
    suspend fun json(c: Context): String? = withContext(Dispatchers.IO) { saved(c) }

    private fun saved(c: Context): String? {
        val json = LocalDb.open(c).snapshots().get()?.json
        // A diary is never empty again after its first change, so something happened to its file.
        if (json == null && hasSecondCopy(c)) throw DiaryGone()
        return json
    }

    /** Opens the saved diary. Broken parts are repaired and saved, and the diary from before that is kept. */
    private fun opened(c: Context): Diary? {
        val raw = saved(c) ?: return null
        val opened =
            try {
                openDiary(raw)
            } catch (e: Exception) {
                throw UnreadableDiary(raw, e)
            }
        if (opened.repaired) {
            keepBeforeRepair(c, raw)
            noteRepairs(c, opened.repairs)
            LocalDb.open(c).snapshots().save(Snapshot(json = encode(opened.diary)))
        }
        return opened.diary
    }

    /** The saved diary, or null before the first change to it. */
    suspend fun open(c: Context): Diary? = withContext(Dispatchers.IO) { lock.withLock { opened(c) } }

    /** The diary for a widget, which never sees one that can't be read. */
    suspend fun read(c: Context): Diary = (open(c) ?: seed()).let { withContext(Dispatchers.IO) { it.catalogUpdate(c) } }

    /** Keeps a second copy of the saved diary beside it, for when its file is damaged. */
    suspend fun keepSecondCopy(c: Context) =
        withContext(Dispatchers.IO) { lock.withLock { saved(c)?.let { keepSecondCopy(c, it) } } }

    /** Puts [diary] in place of the saved one, which is kept, also when it can't be read. */
    suspend fun recover(c: Context, diary: Diary): Diary =
        withContext(Dispatchers.IO) {
            lock.withLock {
                val keep: (String) -> Unit = { keepReplaced(c, it) }
                if (runCatching { LocalDb.open(c).snapshots().get() }.isFailure) LocalDb.setAside(c)
                try {
                    installRecoveredDiary(LocalDb.open(c), diary, keep)
                } catch (_: SQLiteDatabaseCorruptException) {
                    LocalDb.setAside(c)
                    installRecoveredDiary(LocalDb.open(c), diary, keep)
                }
            }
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
                val before = (opened(c) ?: seed()).catalogUpdate(c)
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
