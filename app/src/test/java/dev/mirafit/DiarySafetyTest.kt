package dev.mirafit

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val PASS = "synthetic-pass"
private val day = LocalDate.of(2026, 12, 20)

private fun meals(vararg foods: String) =
    foods.foldIndexed(seed()) { i, d, food -> d.put(day.minusDays(i.toLong()).toString(), i, d.food(food).standard(), "entry-$i") }

private fun edited(d: Diary, change: JsonObject.() -> Unit): String =
    JsonParser.parseString(encode(d)).asJsonObject.apply(change).toString()

private fun JsonObject.entry(i: Int) = getAsJsonArray("log").get(i).asJsonObject

/** Broken parts of a diary, which must not lock the rest of it. */
class DiaryRepairTest {
    private val d = meals("egg", "rice", "gravy")

    @Test
    fun aDiaryInOrderIsLeftAlone() {
        val opened = openDiary(encode(d))
        assertEquals(d, opened.diary)
        assertFalse(opened.repaired)
        assertFalse(opened.repairs.any)
    }

    @Test
    fun anEntryThatDisagreesWithItsFoodKeepsItsOwnNumbers() {
        val wrong = d.log[1].n.kcal + 0.01
        val json = edited(d) { entry(1).getAsJsonObject("n").addProperty("kcal", wrong) }
        assertTrue(runCatching { decode(json) }.isFailure)
        val opened = openDiary(json)
        assertTrue(opened.repaired)
        assertEquals(emptyList<String>(), opened.repairs.lost)
        assertTrue(opened.repairs.kept.single(), opened.repairs.kept.single().startsWith(d.food("rice").name + " · Dec 19, 2026 · "))
        val mended = opened.diary.validate()
        assertEquals(listOf("entry-0", "entry-1", "entry-2"), mended.log.map { it.key })
        assertEquals(wrong, mended.log[1].n.kcal, 0.0)
        assertEquals(d.food("rice").name, mended.food(mended.log[1].portion.food).name)
        assertEquals(listOf(d.log[0], d.log[2]), listOf(mended.log[0], mended.log[2]))
        // Kitchen has nothing new in it.
        assertEquals(d.foods, mended.foods.dropLast(1))
        assertTrue(mended.foods.last().deleted)
        assertFalse(openDiary(encode(mended)).repaired)
    }

    @Test
    fun onlyWhatCantBeReadIsLeftOut() {
        val json = edited(d) {
            entry(0).addProperty("date", "someday")
            entry(1).getAsJsonObject("portion").addProperty("amount", "a lot")
            add("health", JsonParser.parseString("""{"2026-12-20":{"kg":80.0},"2026-12-19":{"kg":-1.0},"2026-12-18":7}"""))
        }
        val opened = openDiary(json)
        assertEquals(listOf(d.log[2]), opened.diary.log)
        assertEquals(setOf("2026-12-20"), opened.diary.health.keys)
        assertEquals(
            setOf("An entry of someday", "An entry of 2026-12-19", "Readings of 2026-12-19", "Readings of 2026-12-18"),
            opened.repairs.lost.toSet(),
        )
    }

    @Test
    fun aRecipeThatNoLongerAddsUpStaysAsAFood() {
        val gravy = d.food("gravy")
        val broken = gravy.copy(n = gravy.n.copy(kcal = gravy.n.kcal + 5))
        val opened = openDiary(encode(d.copy(foods = d.foods.map { if (it.key == "gravy") broken else it })))
        val mended = opened.diary.food("gravy")
        assertFalse(mended.recipe)
        assertEquals(broken.n, mended.n)
        assertEquals(3, opened.diary.log.size)
        assertEquals(d.log[2].n, opened.diary.log[2].n)
        assertTrue(gravy.name in opened.repairs.kept)
    }

    @Test
    fun wrongMealsKeysAndSettingsAreMended() {
        val json = edited(d) {
            entry(0).addProperty("category", 40)
            entry(1).addProperty("key", "entry-2")
            addProperty("goal", 0)
            addProperty("weightAnswer", "someday")
            getAsJsonArray("categories").set(2, com.google.gson.JsonPrimitive(" "))
            add("plans", JsonParser.parseString("""[{"from":"2026-12-20","deficit":500},{"from":"2026-12-19","deficit":400}]"""))
        }
        val mended = openDiary(json).diary.validate()
        assertEquals(3, mended.log.size)
        assertEquals(5, mended.log[0].category)
        assertEquals(3, mended.log.map { it.key }.toSet().size)
        assertEquals(1800.0, mended.goal, 0.0)
        assertEquals("Meal 3", mended.categories[2])
        assertEquals(listOf("2026-12-20"), mended.plans!!.map { it.from })
        assertNull(mended.weightAnswer)
    }

    @Test
    fun aBrokenAnswerAboutThePlanLeavesThePlan() {
        val planned = d.copy(
            weightGoal = WeightGoal("2026-12-01", 80.0, 76.0, "2027-03-01"),
            plans = listOf(GoalPlan("2026-12-01", deficit = 400.0, kg = 80.0)),
            planSelf = true,
        ).validate()
        val json = edited(planned) {
            addProperty("planAnswer", "someday")
            add("planChange", JsonParser.parseString("""{"day":"2026-12-20","deficit":400,"until":"later"}"""))
        }
        val opened = openDiary(json)
        assertTrue(opened.repaired)
        assertEquals(planned, opened.diary)
    }

    @Test
    fun whatIsNoDiaryIsNotOpened() {
        for (json in listOf("{broken", "{}", "[]", "", encode(d).dropLast(200)))
            assertTrue(json.take(20), runCatching { openDiary(json) }.isFailure)
        assertThrows(NewerDiary::class.java) { openDiary(edited(d) { addProperty("version", 2) }) }
    }
}

/** What goes into a backup and comes back out. */
class BackupContentsTest {
    private val typed = Reading(kg = 80.0, weightSource = TYPED)
    private val d = meals("egg", "rice").copy(health = mapOf("2026-12-20" to typed, "2026-12-19" to Reading(steps = 4000.0)))

    @Test
    fun readingsAreInTheBackup() {
        assertEquals(d, restore(backup(d, PASS), PASS, seed()))
        assertEquals(d, recoverDiaryBackup(backup(d, PASS), PASS, emptyMap()))
    }

    @Test
    fun thePlanAndItsAnswersAreInTheBackup() {
        val planned = d.copy(
            weightGoal = WeightGoal("2026-12-01", 80.0, 76.0, "2027-03-01"),
            plans = listOf(GoalPlan("2026-12-01", deficit = 400.0), GoalPlan("2026-12-18", deficit = 450.0, kg = 79.6)),
            planSelf = true,
            planAnswer = "2026-12-18",
            planChange = PlanChange("2026-12-18", 400.0, "2027-03-01"),
        ).validate()
        val opened = openBackup(backup(planned, PASS), PASS)
        assertEquals(planned, opened.diary)
        assertEquals(emptySet<String>(), opened.unknown)
        assertEquals(planned, restore(backup(planned, PASS), PASS, seed()))
    }

    @Test
    fun readingsOnThePhoneStayAndGapsAreFilled() {
        val here = seed().copy(
            health = mapOf(
                "2026-12-20" to Reading(steps = 9000.0, source = "Health Connect"),
                "2026-12-19" to Reading(steps = 5000.0),
                "2026-12-21" to Reading(kg = 79.0),
            )
        )
        val health = restore(backup(d, PASS), PASS, here).health
        assertEquals(setOf("2026-12-19", "2026-12-20", "2026-12-21"), health.keys)
        assertEquals(80.0, health.getValue("2026-12-20").kg!!, 0.0)
        assertEquals(TYPED, health.getValue("2026-12-20").weightSource)
        assertEquals(9000.0, health.getValue("2026-12-20").steps!!, 0.0)
        assertEquals("Health Connect", health.getValue("2026-12-20").source)
        assertEquals(5000.0, health.getValue("2026-12-19").steps!!, 0.0)
    }

    @Test
    fun aCopyOfAReplacedDiaryOpensInTheSameWay() {
        assertEquals(d, restore(encryptedRecoveryCopy(encode(d), PASS), PASS, seed()))
    }

    @Test
    fun aBrokenEntryDoesNotLockABackup() {
        val json = edited(d) { entry(1).getAsJsonObject("n").addProperty("kcal", 1.0) }
        val opened = openBackup(encryptedRecoveryCopy(json, PASS), PASS)
        assertEquals(2, opened.diary.log.size)
        assertEquals(1, opened.repairs.kept.size)
        assertEquals(emptySet<String>(), opened.unknown)
    }

    @Test
    fun whatThisVersionDoesntKnowIsNoticed() {
        assertEquals(emptySet<String>(), openBackup(backup(d, PASS, mapOf("a" to byteArrayOf(1))), PASS).unknown)
        val newer = edited(d) {
            add("mood", JsonParser.parseString("""{"2026-12-20":"good"}"""))
            entry(0).addProperty("note", "with salt")
            getAsJsonObject("health").getAsJsonObject("2026-12-20").addProperty("water", 2)
        }
        val opened = openBackup(encryptedRecoveryCopy(newer, PASS), PASS)
        assertEquals(setOf("mood", "log.note", "health.2026-12-20.water"), opened.unknown)
        assertEquals(d, opened.diary)
    }

    @Test
    fun aNewerFormatSaysThatMiraFitHasToBeUpdated() {
        val newer = encryptedRecoveryCopy(edited(d) { addProperty("version", 2) }, PASS)
        assertThrows(NewerDiary::class.java) { openBackup(newer, PASS) }
        val unreadable = backup(d.copy(foods = emptyList(), log = emptyList(), goal = 1800.0), PASS, version = 900)
        assertEquals(0, openBackup(unreadable, PASS).diary.log.size)
        val wrong = runCatching { openBackup(backup(d, PASS, version = 900), "another-pass") }.exceptionOrNull()
        assertFalse(wrong is NewerDiary)
    }

    @Test
    fun aBackupIsOpenedBeforeItIsSaved() {
        val photos = mapOf("photo" to byteArrayOf(1, 2))
        val opened = openBackup(provenBackup(d, PASS, photos), PASS)
        assertEquals(d, opened.diary)
        assertArrayEquals(byteArrayOf(1, 2), opened.photos.getValue("photo"))
        val broken = d.copy(log = d.log.map { it.copy(n = it.n.copy(kcal = 1.0)) })
        assertTrue(runCatching { provenBackup(broken, PASS, emptyMap()) }.isFailure)
    }
}

/** A diary and a backup that the released 0.6.16 wrote, with goals, fasts, and things in Trash. */
class ReleasedBackup0616Test {
    private val json = javaClass.getResourceAsStream("/diary0616.json")!!.bufferedReader().readText()
    private val saved = decode(json)

    @Test
    fun nothingIsLostOrChanged() {
        assertEquals(JsonParser.parseString(json), JsonParser.parseString(encode(saved)))
        val opened = openDiary(json)
        assertFalse(opened.repaired)
        assertEquals(saved, opened.diary)
        assertEquals(emptySet<String>(), unknownParts(json))
        assertEquals(saved, saved.catalogUpdate().tidyTrash(LocalDate.parse("2026-12-25")))
        assertEquals(11, saved.log.size)
        assertEquals(2, saved.trashCount)
        assertEquals(listOf(500.0, 650.0), saved.plans!!.map { it.deficit })
        assertEquals(78.0, saved.weightGoal!!.target, 0.0)
        assertEquals(setOf("2026-12-22"), saved.fasts)
    }

    @Test
    fun itsBackupComesBack() {
        val bytes = javaClass.getResourceAsStream("/diary0616.mfit")!!.readBytes()
        val opened = openBackup(bytes, "fixture-only")
        // It holds no readings, so the ones on the phone stay.
        assertEquals(saved.copy(health = emptyMap()), opened.diary)
        assertEquals(emptySet<String>(), opened.unknown)
        assertArrayEquals(byteArrayOf(4, 5, 6), opened.photos.values.single())
        assertEquals(saved, restore(bytes, "fixture-only", seed().copy(health = saved.health)))
        val old = javaClass.getResourceAsStream("/saved0615.mfit")!!.readBytes()
        assertEquals(emptySet<String>(), openBackup(old, "fixture-only").unknown)
    }

    @Test
    fun aNewBackupHoldsAllOfIt() = assertEquals(saved, restore(backup(saved, PASS), PASS, seed()))
}

/** The warnings about copies that would be lost with the phone, or that no longer come. */
class BackupTroubleTest {
    private val today = LocalDate.of(2026, 12, 25)
    private val d = listOf(0L, 1, 9).fold(seed()) { d, ago -> d.quick(today.minusDays(ago), 0, "Meal", 500.0, null) }

    @Test
    fun copiesOnThePhoneAreNoBackup() {
        val here = BackupState(automatic = true, last = today, onlyHere = true)
        assertEquals("Your backups are only on this phone", d.backupReminder(here, today))
        assertEquals("Your backups are only on this phone" to true, d.backupLine(here, today))
        // It is closed for a month, and says nothing about a backup that fails after that.
        assertNull(d.backupReminder(here.copy(hereQuietUntil = today.plusDays(1)), today))
        assertNotNull(d.backupReminder(here.copy(hereQuietUntil = today.plusDays(1), failed = true), today))
        assertNotNull(d.backupReminder(here.copy(quietUntil = today.plusDays(1)), today))
        assertEquals("Backed up today" to false, d.backupLine(here.copy(onlyHere = false), today))
        val folder = AutoBackup("MiraFit folder", false, last = today.atTime(8, 10))
        val status = backupStatus(folder, today, today, BackupTrouble.ONLY_HERE)
        assertEquals("Only on this phone", status.title)
        assertFalse(status.good || status.done)
    }

    @Test
    fun automaticBackupsThatStopAreNoticed() {
        val on = BackupState(automatic = true)
        assertNull(d.backupReminder(on, today))
        assertNull(d.backupReminder(on.copy(since = today.minusDays(1)), today))
        assertEquals("No automatic backup was made yet", d.backupReminder(on.copy(since = today.minusDays(2)), today))
        assertNull(d.backupReminder(on.copy(last = today.minusDays(2)), today))
        assertEquals("No backup since Dec 22, 2026", d.backupReminder(on.copy(last = today.minusDays(3)), today))
        // One by hand is given a week.
        assertNull(d.backupReminder(BackupState(last = today.minusDays(6)), today))
        val drive = AutoBackup("Google Drive", true, waiting = true)
        assertEquals("No backup yet", backupStatus(drive, null, today, BackupTrouble.NOT_STARTED).title)
        assertEquals("Backups have stopped", backupStatus(drive, today.minusDays(4), today, BackupTrouble.BEHIND).title)
    }
}

/** The files that MiraFit keeps for itself, and the app on a diary that was damaged. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DamagedDiaryTest {
    @get:Rule val ui = createEmptyComposeRule()
    private val c get() = RuntimeEnvironment.getApplication()
    private val uri = Uri.parse("content://files/chosen")
    private val d = meals("egg", "rice", "gravy")
    private val photo by lazy { File(File(c.filesDir, "food-photos").apply { mkdirs() }, id() + ".jpg") }

    @Before
    @After
    fun fresh() {
        LocalDb.setAside(c)
        c.noBackupFilesDir.listFiles().orEmpty().forEach { it.deleteRecursively() }
        forgetRepairs(c)
        c.getSharedPreferences("BackupReminder", 0).edit().clear().commit()
        c.getSharedPreferences("AutoBackup", 0).edit().clear().commit()
    }

    private fun shown(s: String) = ui.onAllNodesWithText(s, substring = true).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(s: String) =
        try {
            ui.waitUntil(20000) { shown(s) }
        } catch (e: ComposeTimeoutException) {
            val there = ui.onAllNodes(hasText("", substring = true)).fetchSemanticsNodes()
                .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }
            throw AssertionError("No “$s” among $there", e)
        }

    private fun saved() = decode(runBlocking(Dispatchers.IO) { LocalDb.open(c).snapshots().get()!!.json })

    private fun save(json: String) = runBlocking(Dispatchers.IO) { LocalDb.open(c).snapshots().save(Snapshot(json = json)) }

    /** Overwrites the diary file, from its beginning or only the pages with the diary in them. */
    private fun damage(whole: Boolean) {
        val long = (1..400).fold(d) { d, i -> d.put(day.minusDays(i.toLong()).toString(), 0, Portion("egg", 1.0, "egg")) }
        runBlocking(Dispatchers.IO) {
            LocalDb.builder(c, "mirafit.db").build().apply {
                snapshots().save(Snapshot(json = encode(long)))
                close()
            }
        }
        val f = c.getDatabasePath("mirafit.db")
        listOf("-wal", "-shm").forEach { File(f.path + it).delete() }
        RandomAccessFile(f, "rw").use {
            for (page in (if (whole) 0L else 3L) until it.length() / 4096) {
                it.seek(page * 4096)
                it.write(ByteArray(4096) { 7 })
            }
        }
    }

    @Test
    fun aDamagedFileIsNeverAnEmptyDiary() {
        for (whole in listOf(true, false)) {
            LocalDb.setAside(c)
            damage(whole)
            val size = c.getDatabasePath("mirafit.db").length()
            assertTrue(runCatching { runBlocking { DiaryStore.json(c) } }.isFailure)
            assertTrue(runCatching { runBlocking { DiaryStore.read(c) } }.isFailure)
            assertTrue(runCatching { runBlocking { DiaryStore.change(c) { it.copy(goal = 1.0) } } }.isFailure)
            assertEquals(size, c.getDatabasePath("mirafit.db").length())
        }
    }

    @Test
    fun aDamagedDiaryComesBackFromTheSecondCopy() {
        damage(whole = true)
        keepSecondCopy(c, encode(d))
        photo.writeBytes(byteArrayOf(1, 2, 3))
        photo.setLastModified(System.currentTimeMillis() - 5 * 86_400_000L)
        ActivityScenario.launch(MainActivity::class.java).use {
            waitFor("Diary recovery")
            waitFor("3 entries, up to Dec 20, 2026")
            ui.onNodeWithText("Export recovery copy").assertDoesNotExist()
            ui.onNodeWithText("Second copy", substring = true).performScrollTo().performClick()
            waitFor("Restore this diary?")
            ui.onNodeWithText("Restore diary").performClick()
            waitFor("Breakfast")
            assertEquals(d.log, saved().log)
            // The damaged file is still there, and so are the photos that only it may name.
            val kept = damagedFiles(c).walk().filter { it.name == "mirafit.db" }.toList()
            assertEquals(1, kept.size)
            ui.waitForIdle()
            assertTrue(photo.exists())
        }
    }

    @Test
    fun aDiaryThatIsGoneIsNotStartedAnew() {
        save(encode(d))
        runBlocking { DiaryStore.keepSecondCopy(c) }
        runBlocking(Dispatchers.IO) { LocalDb.open(c).snapshots().clearRows() }
        assertThrows(DiaryGone::class.java) { runBlocking { DiaryStore.json(c) } }
        val back = runBlocking { DiaryStore.recover(c, openDiary(diaryCopies(c).single().json()).diary) }
        assertEquals(back, runBlocking { DiaryStore.open(c) })
        assertEquals(d.log, back.log)
    }

    @Test
    fun aDiaryThatIsGoneComesBackFromTheSecondCopy() {
        keepSecondCopy(c, encode(d))
        ActivityScenario.launch(MainActivity::class.java).use {
            waitFor("Your saved diary is no longer on this phone")
            // The list of copies is read after the page is there.
            waitFor("Second copy")
            ui.onNodeWithText("Second copy").performScrollTo().performClick()
            waitFor("Restore this diary?")
            // Nothing is left that could stay.
            assertFalse(shown("can’t be opened"))
            ui.onNodeWithText("Restore diary").performClick()
            waitFor("Breakfast")
            assertEquals(d.log, saved().log)
        }
    }

    @Test
    fun oneBrokenEntryIsRepairedAndNamedOnce() {
        val json = edited(d) { entry(1).getAsJsonObject("n").addProperty("kcal", 321.0) }
        save(json)
        ActivityScenario.launch(MainActivity::class.java).use {
            waitFor("Part of your diary was damaged")
            assertTrue(shown("321 kcal"))
            ui.onNodeWithText("OK").performClick()
            waitFor("Breakfast")
            assertEquals(321.0, saved().log[1].n.kcal, 0.0)
            assertEquals(json, diaryCopies(c, CopyKind.REPAIRED).single().json())
            it.recreate()
            waitFor("Breakfast")
            assertFalse(shown("Part of your diary was damaged"))
        }
    }

    @Test
    fun severalRestoresKeepEveryDiaryTheyReplaced() {
        val diaries = listOf(1111.0, 2222.0, 3333.0).map { encode(d.copy(goal = it)) }
        fun goals() = diaryCopies(c, CopyKind.REPLACED).map { decode(it.json()).goal }
        // The first one is where 0.6.16 kept it.
        keepRecoverySnapshot(recoverySnapshotFile(c), diaries[0])
        recoverySnapshotFile(c).baseFile.setLastModified(System.currentTimeMillis() - 5000)
        keepReplaced(c, diaries[1])
        recoverySnapshotFile(c).baseFile.setLastModified(System.currentTimeMillis() - 3000)
        keepReplaced(c, diaries[2])
        assertEquals(listOf(3333.0, 2222.0, 1111.0), goals())
        // Going back to an earlier one and forth again keeps each diary once.
        keepReplaced(c, diaries[2])
        assertEquals(3, goals().size)
        recoverySnapshotFile(c).baseFile.setLastModified(System.currentTimeMillis() - 1000)
        keepReplaced(c, diaries[0])
        assertEquals(listOf(1111.0, 3333.0, 2222.0), goals())
        tidyCopies(c)
        assertEquals(3, goals().size)
        tidyCopies(c, System.currentTimeMillis() + 31 * 86_400_000L)
        assertEquals(listOf(1111.0), goals())
    }

    @Test
    fun theSecondCopyFollowsTheDiaryAtMostOnceAnHour() {
        fun goal() = decode(diaryCopies(c, CopyKind.SECOND).single().json()).goal
        keepSecondCopy(c, encode(d))
        keepSecondCopy(c, encode(d.copy(goal = 2000.0)))
        assertEquals(d.goal, goal(), 0.0)
        val later = System.currentTimeMillis() + 3_700_000L
        assertTrue(runCatching { keepSecondCopy(c, "{broken", later) }.isFailure)
        assertEquals(d.goal, goal(), 0.0)
        keepSecondCopy(c, encode(d.copy(goal = 2000.0)), later)
        assertEquals(2000.0, goal(), 0.0)
    }

    @Test
    fun thePlaceOfACopyDecidesWhetherItCountsAsAway() {
        val today = LocalDate.now()
        val phone = "content://com.android.externalstorage.documents/tree/primary%3ADocuments"
        assertTrue(staysOnPhone(Uri.parse(phone)))
        assertFalse(staysOnPhone(Uri.parse("content://com.google.android.apps.docs.storage/document/1")))
        // Saved by an earlier version, so its place is not known.
        val reminder = c.getSharedPreferences("BackupReminder", 0)
        reminder.edit().putLong("saved", today.toEpochDay()).commit()
        assertFalse(backupState(c).onlyHere)
        reminder.edit().clear().commit()
        noteBackupSaved(c, here = true)
        assertTrue(backupState(c).onlyHere)
        assertEquals(today, backupState(c).last)
        noteBackupSaved(c, here = false, day = today.minusDays(29))
        assertFalse(backupState(c).onlyHere)
        reminder.edit().clear().commit()
        val auto = c.getSharedPreferences("AutoBackup", 0)
        auto.edit().putString("dest", phone).putString("last", "$today 08:10").commit()
        assertTrue(backupState(c).onlyHere)
        auto.edit().putString("dest", "drive").commit()
        assertFalse(backupState(c).onlyHere)
        // Moved to Google Drive, where nothing has arrived yet.
        auto.edit().putString("away", "").commit()
        assertTrue(backupState(c).onlyHere)
    }

    private fun backUp(activity: ActivityScenario<MainActivity>) {
        waitFor("Breakfast")
        ui.onNodeWithText("Settings").performClick()
        ui.onNodeWithText("Backup").performScrollTo().performClick()
        ui.onNodeWithText("Save a backup file").performScrollTo().performClick()
        waitFor("Same passphrase again")
        val save = ui.onNodeWithText("Choose where to save")
        ui.onNode(hasSetTextAction() and hasText("Passphrase")).performTextInput(PASS)
        waitFor("Type it once more")
        save.assertIsNotEnabled()
        val again = ui.onNode(hasSetTextAction() and hasText("Same passphrase again"))
        again.performTextInput("synthetic-pasS")
        waitFor("The two are not the same")
        save.assertIsNotEnabled()
        again.performTextReplacement(PASS)
        waitFor("Both are the same")
        save.assertIsEnabled().performClick()
        ui.waitForIdle()
        activity.onActivity {
            val asked = checkNotNull(shadowOf(it).nextStartedActivityForResult)
            shadowOf(it).receiveResult(asked.intent, Activity.RESULT_OK, Intent().setData(uri))
        }
    }

    @Test
    fun aBackupIsReadBackAfterSaving() {
        save(encode(d))
        val file = ByteArrayOutputStream()
        shadowOf(c.contentResolver).registerOutputStream(uri, file)
        shadowOf(c.contentResolver).registerInputStreamSupplier(uri) { ByteArrayInputStream(file.toByteArray()) }
        ActivityScenario.launch(MainActivity::class.java).use {
            backUp(it)
            waitFor("Saved and checked")
            assertEquals(d.log, openBackup(file.toByteArray(), PASS).diary.log)
            assertEquals(LocalDate.now(), backupState(c).last)
        }
    }

    @Test
    fun aBackupThatDidNotArriveIsNoBackup() {
        save(encode(d))
        val file = ByteArrayOutputStream()
        shadowOf(c.contentResolver).registerOutputStream(uri, file)
        shadowOf(c.contentResolver).registerInputStreamSupplier(uri) {
            ByteArrayInputStream(file.toByteArray().let { it.copyOf(it.size / 2) })
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            backUp(it)
            waitFor("The saved file could not be read back")
            assertNull(backupState(c).last)
        }
    }

    @Test
    fun aNewerBackupWarnsBeforeItIsRestored() {
        save(encode(d))
        val newer = encryptedRecoveryCopy(edited(d.copy(goal = 2000.0)) { addProperty("mood", "good") }, PASS)
        shadowOf(c.contentResolver).registerInputStreamSupplier(uri) { ByteArrayInputStream(newer) }
        ActivityScenario.launch(MainActivity::class.java).use { activity ->
            waitFor("Breakfast")
            ui.onNodeWithText("Settings").performClick()
            ui.onNodeWithText("Backup").performScrollTo().performClick()
            ui.onNodeWithText("Restore from a backup").performScrollTo().performClick()
            ui.waitForIdle()
            activity.onActivity {
                val asked = checkNotNull(shadowOf(it).nextStartedActivityForResult)
                shadowOf(it).receiveResult(asked.intent, Activity.RESULT_OK, Intent().setData(uri))
            }
            waitFor("Enter the passphrase")
            ui.onNode(hasSetTextAction() and hasText("Passphrase")).performTextInput(PASS)
            ui.onNodeWithText("Open the file").performClick()
            waitFor("saved by a newer MiraFit")
            ui.onNodeWithText("Cancel").performClick()
            assertEquals(d.goal, saved().goal, 0.0)
        }
    }
}
