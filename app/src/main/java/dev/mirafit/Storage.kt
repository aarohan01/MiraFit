package dev.mirafit

import android.content.Context
import androidx.room.*
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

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

/** Renames a finished file over an older one in one step. Unlike File.renameTo, this also works on Windows. */
internal fun File.takePlaceOf(older: File) {
    Files.move(toPath(), older.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
}
