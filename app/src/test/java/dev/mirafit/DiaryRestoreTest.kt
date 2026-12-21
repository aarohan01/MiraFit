package dev.mirafit

import android.util.AtomicFile
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DiaryRestoreTest {
    private val date = "2026-12-18"
    private val password = "synthetic-restore-test"

    @get:Rule val temporaryFolder = TemporaryFolder()

    private val database = lazy {
        Room.inMemoryDatabaseBuilder(
                ApplicationProvider.getApplicationContext(),
                LocalDb::class.java,
            )
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun closeDatabase() {
        if (database.isInitialized()) database.value.close()
    }

    @Test
    fun encryptedMealBackupRestoresInFreshDatabase() {
        val original =
            seed()
                .catalogUpdate()
                .put(date, 0, Portion("cup", 1.5, "cup"))
                .put(date, 4, seed().food("gravy").standard())
                .copy(
                    goal = 1850.0,
                    favorites = setOf("gravy"),
                    health = mapOf(date to Reading(kg = 85.0)),
                )
        val exported = backup(original, password)
        val clean = database.value
        assertNull(clean.snapshots().get())
        val recovered = recoverDiaryBackup(exported, password, emptyMap())
        installRecoveredDiary(clean, recovered) {
            error("A clean database has no prior snapshot")
        }
        val reopened = decode(clean.snapshots().get()!!.json)
        assertEquals(original.copy(health = emptyMap()), reopened)
        assertEquals(original.log.map { it.n }, reopened.log.map { it.n })
    }

    @Test
    fun archiveFailureKeepsOriginalRowsAndSuccessfulRestoreArchivesExactBytes() {
        val original = """{"version":1,"foods":[],"health":{"2026-12-18":{"kg":85.0}}}"""
        val recovered =
            recoverDiaryBackup(backup(seed(), password), password, validLocalHealth(original))
        assertEquals(85.0, recovered.health.getValue(date).kg!!, 0.0)
        val db = database.value
        db.snapshots().save(Snapshot(json = original))
        assertThrows(IllegalStateException::class.java) {
            installRecoveredDiary(db, recovered) { error("Disk full") }
        }
        assertEquals(original, db.snapshots().get()!!.json)
        val archived = AtomicFile(File(temporaryFolder.newFolder(), "recovery.json"))
        val reopened = installRecoveredDiary(db, recovered) { keepRecoverySnapshot(archived, it) }
        assertArrayEquals(original.toByteArray(), archived.readFully())
        assertEquals(reopened, decode(db.snapshots().get()!!.json))
    }

    @Test
    fun encryptedRecoveryCopyPreservesHealthAndVerifiesPassphrase() {
        val diary = seed().copy(health = mapOf(date to Reading(steps = 4321.0)))
        val bytes = encryptedRecoveryCopy(encode(diary), password)
        assertEquals(diary, recoverDiaryBackup(bytes, password, emptyMap()))
        assertTrue(
            runCatching { recoverDiaryBackup(bytes, "wrong-passphrase", emptyMap()) }.isFailure
        )
        bytes[bytes.lastIndex] = (bytes.last().toInt() xor 1).toByte()
        assertTrue(runCatching { recoverDiaryBackup(bytes, password, emptyMap()) }.isFailure)
    }
}
