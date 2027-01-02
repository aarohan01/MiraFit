package dev.mirafit

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.google.gson.JsonParser
import java.time.LocalDate
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val PASS = "fixture-only"

/** The encrypted files: new ones are harder to guess, and every older one opens. */
class FileKindTest {
    private fun file(name: String) = javaClass.getResourceAsStream("/$name")!!.readBytes()

    private val saved = decode(file("diary0617.json").decodeToString())

    /** Opens a file without the code of the app, so that a change of the format can't go unnoticed. */
    private fun open(bytes: ByteArray, rounds: Int): String {
        val spec = PBEKeySpec(PASS.toCharArray(), bytes.copyOfRange(4, 20), rounds, 256)
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, bytes, 20, 12))
        cipher.updateAAD(bytes, 0, 4)
        return cipher.doFinal(bytes, 32, bytes.size - 32).decodeToString()
    }

    private fun kind(bytes: ByteArray) = bytes.copyOf(4).decodeToString()

    @Test
    fun newFilesTakeSixHundredThousandRounds() {
        val new = listOf(backup(saved, PASS), encryptedRecoveryCopy(encode(saved), PASS), healthFile(saved, PASS))
        assertEquals(listOf("MF02", "MFR2", "MFH2"), new.map(::kind))
        new.forEach { bytes ->
            assertTrue(open(bytes, 600_000).startsWith("{"))
            assertTrue(runCatching { open(bytes, 210_000) }.isFailure)
        }
    }

    @Test
    fun filesFromTheReleased0617Open() {
        val backup = file("diary0617.mfit")
        val copy = file("diary0617.mfr")
        val health = file("diary0617.mfh")
        assertEquals(listOf("MF01", "MFR1", "MFH1"), listOf(backup, copy, health).map(::kind))
        val opened = openBackup(backup, PASS)
        assertEquals(saved, opened.diary)
        assertEquals(emptySet<String>(), opened.unknown)
        assertFalse(opened.repaired)
        assertArrayEquals(byteArrayOf(7, 8, 9), opened.photos.getValue("photo"))
        assertEquals(saved, restore(copy, PASS, seed()))
        assertEquals(saved.health, readHealthFile(health, PASS))
        assertEquals(2, saved.health.size)
        // What 0.6.17 brought is in them.
        assertEquals(true, saved.planSelf)
        assertNotNull(saved.planChange)
        assertTrue(saved.plans!!.all { it.kg == 82.4 })
    }

    @Test
    fun filesFromTheReleased0618Open() {
        val old = opensUnchanged("diary0618")
        // What 0.6.18 brought is in it: a scanned product, a dish, and a day with a fixed goal.
        assertNotNull(old.withBarcode("8901234567890"))
        assertTrue(old.foods.any { it.dish })
        assertEquals(1, old.plans!!.count { it.goal != null })
        assertNotNull(old.activeWeightGoal(LocalDate.of(2026, 12, 26)))
    }

    @Test
    fun filesFromTheReleased0701Open() {
        val old = opensUnchanged("diary0701")
        assertNotNull(old.withBarcode("8901234567890"))
        // The way to the target weight starts again from the day on which it was chosen anew.
        assertNotNull(old.activeWeightGoal(LocalDate.of(2026, 12, 26)))
    }

    @Test
    fun filesFromTheReleased0702Open() {
        val old = opensUnchanged("diary0702")
        assertNotNull(old.withBarcode("8901234567890"))
        // 0.7.3 brought icons and colors of the owner's choice. Without any, each meal has its first ones.
        assertNull(old.mealLooks)
    }

    @Test
    fun filesFromTheReleased0703Open() {
        val old = opensUnchanged("diary0703")
        assertEquals(mapOf(0 to MealLook("coffee", "teal"), 4 to MealLook(color = "theme")), old.mealLooks)
        assertEquals("coffee", old.mealIcon(0).name)
        assertEquals("theme", old.mealColor(4).name)
    }

    @Test
    fun filesFromTheReleased0704Open() {
        val old = opensUnchanged("diary0704")
        assertEquals("coffee", old.mealIcon(0).name)
        // A recipe with a scanned food still counts with its ingredients.
        val recipe = old.food("oats-dal")
        assertEquals(2, recipe.parts.size)
        assertEquals(old.recipe(recipe.name, recipe.parts, 1.0, "serving", 200.0, key = "again").n, recipe.n)
        val product = recipe.parts.first().food
        assertEquals("Acme Masala Oats", old.food(product).titleLine)
        val next = old.editIngredient(old.food(product), ServingForms(old.food(product)).apply { first.fields[0] = "300" }.food(old.food(product).name, "Label", null))
        assertEquals(2, next.latest("oats-dal")!!.parts.size)
        assertEquals(old.log, next.log)
    }

    @Test
    fun filesFromTheReleased0705Open() {
        val old = opensUnchanged("diary0705")
        val powder = old.food("powder-1")
        assertEquals(listOf("Milk Powder", "Doodh Powder"), powder.otherNames)
        assertEquals(MoreAmount(270.0), powder.n.moreOf(More.CALCIUM))
        assertEquals(MoreAmount(2.0, percent = true), powder.n.moreOf(More.VITAMIN_C))
        assertEquals(2, old.food("milk-tea").parts.size)
    }

    @Test
    fun filesFromTheReleased0711Open() {
        val old = opensUnchanged("diary0711")
        assertEquals(170.0, old.body!!.cm!!, 0.0)
        assertEquals(listOf("com.example.watch", "com.example.phone"), old.sources!!.single().active!!.apps)
        assertEquals(150.0, old.workouts!!.single().kcal, 0.0)
        // 0.7.12 brought the units of the USDA, and everything else stays as it was.
        assertFalse("cup" in old.food("fdc_168878").units)
        val listed = java.io.File("src/main/assets/usda.tsv").readLines().associate { it.substringBefore('\t') to unitsOf(it.substringAfterLast('\t')) }
        val now = old.withUnits(old.lackingUnits(), listed).validate()
        assertEquals(158.0, Portion("fdc_168878", 1.0, "cup").gramsOf(now.food("fdc_168878"))!!, 1e-6)
        assertEquals(old.copy(foods = emptyList()), now.copy(foods = emptyList()))
        assertEquals(old.foods.map { it.copy(units = emptyMap()) }, now.foods.map { it.copy(units = emptyMap()) })
    }

    @Test
    fun filesFromTheReleased0712Open() {
        val old = opensUnchanged("diary0712")
        // The switch to the own count begins with 0.7.13, and nothing from before says otherwise.
        assertNull(old.ownFrom)
        assertNull(old.ownDays)
        assertTrue(old.plans!!.all { it.own == null })
        assertEquals(170.0, old.body!!.height!!, 0.0)
        val today = LocalDate.of(2027, 1, 2)
        val day = today.minusDays(1)
        val now = old.withOwnDays(day, emptyMap()).withOwnDays(today, mapOf(day to OwnDay(1700.0, 250.0, today.toString()))).validate()
        assertEquals(now, decode(encode(now)))
        assertEquals(old, now.copy(ownFrom = null, ownDays = null))
    }

    @Test
    fun filesFromTheReleased0714Open() {
        val old = opensUnchanged("diary0714")
        assertEquals("2026-12-20", old.ownFrom)
        assertEquals(6, old.ownDays!!.size)
        assertEquals(true, old.plans!!.last().own)
        assertEquals(24.0, old.fatOn(LocalDate.of(2026, 12, 25))!!, 0.0)
        // 0.7.15 counts steps too, so each of these days is counted once more, and then only the last ones.
        val today = LocalDate.of(2026, 12, 26)
        val days = old.daysToCount(today, true)
        assertEquals(old.ownDays!!.keys, days.map { it.toString() }.toSet())
        val now = old.withOwnDays(today, days.associateWith { OwnDay(1680.0, 330.0, today.toString(), COUNT_RULE) }).validate()
        assertEquals(now, decode(encode(now)))
        assertEquals(listOf(today.minusDays(1), today.minusDays(2)), now.daysToCount(today, true))
        assertEquals(old, now.copy(ownDays = old.ownDays))
    }

    @Test
    fun filesFromTheReleased0715Open() {
        val old = opensUnchanged("diary0715")
        val today = LocalDate.of(2026, 12, 26)
        assertEquals(listOf(today.minusDays(1), today.minusDays(2)), old.daysToCount(today, true))
        // Its goal by weight still went by Health Connect. It goes over on the day of the update, and no day before it.
        assertTrue(old.plans!!.all { it.own == null })
        val later = today.plusDays(7)
        val now = old.withOwnGoalIfCounted(later).validate()
        assertEquals(GoalPlan(later.toString(), deficit = 650.0, steps = 9000.0, own = true), now.plans!!.last())
        assertEquals(old.plans, now.plans!!.dropLast(1))
        assertEquals(now, decode(encode(now)))
    }

    /** Nothing in the files with this [name] changes when they are opened, kept up to date, and saved again. */
    private fun opensUnchanged(name: String): Diary {
        val json = file("$name.json").decodeToString()
        val old = decode(json)
        assertEquals(JsonParser.parseString(json), JsonParser.parseString(encode(old)))
        assertEquals(old, openDiary(json).diary)
        assertTrue(openDiary(json).repairs.let { it.kept.isEmpty() && it.lost.isEmpty() })
        assertEquals(old, old.catalogUpdate().tidyTrash(LocalDate.of(2026, 12, 26)))
        val opened = openBackup(file("$name.mfit"), PASS)
        assertEquals(old, opened.diary)
        assertFalse(opened.repaired)
        assertArrayEquals(byteArrayOf(7, 8, 9), opened.photos.getValue("photo"))
        assertEquals(old, restore(file("$name.mfr"), PASS, seed()))
        assertEquals(old.health, readHealthFile(file("$name.mfh"), PASS))
        return old
    }

    @Test
    fun filesFromEveryOtherVersionOpen() {
        for (name in listOf("saved0615.mfit", "saved0616.mfit", "diary0616.mfit")) {
            assertEquals("MF01", kind(file(name)))
            assertTrue(name, openBackup(file(name), PASS).diary.log.isNotEmpty())
        }
    }

    @Test
    fun aChangedFileOrAnotherPassphraseIsRefused() {
        val bytes = backup(saved, PASS)
        assertTrue(runCatching { openBackup(bytes, "another-pass") }.isFailure)
        // The first letters are checked too, so a backup can't pass for another kind of file.
        assertTrue(runCatching { openBackup("MFR2".toByteArray() + bytes.drop(4), PASS) }.isFailure)
        for (at in listOf(5, 25, 40, bytes.lastIndex)) {
            val changed = bytes.copyOf().also { it[at] = (it[at].toInt() xor 1).toByte() }
            assertTrue(runCatching { openBackup(changed, PASS) }.isFailure)
        }
        assertTrue(runCatching { readHealthFile(bytes, PASS) }.isFailure)
        assertTrue(runCatching { openBackup(healthFile(saved, PASS), PASS) }.isFailure)
    }

    @Test
    fun aKindThatComesLaterSaysThatMiraFitHasToBeUpdated() {
        val bytes = backup(saved, PASS).drop(4).toByteArray()
        assertThrows(NewerDiary::class.java) { openBackup("MF03".toByteArray() + bytes, PASS) }
        assertThrows(NewerDiary::class.java) { openBackup("MFR3".toByteArray() + bytes, PASS) }
        assertThrows(NewerDiary::class.java) { readHealthFile("MFH3".toByteArray() + bytes, PASS) }
        for (other in listOf("%PDF", "MF", "MFXY"))
            assertFalse(runCatching { openBackup(other.toByteArray() + bytes, PASS) }.exceptionOrNull() is NewerDiary)
    }
}

/** What Export all data holds. Anyone can read that file, and Mira gets it. */
class ExportTest {
    private val saved = decode(javaClass.getResourceAsStream("/diary0617.json")!!.bufferedReader().readText())
    private val today = LocalDate.of(2026, 12, 25)
    private val export = JsonParser.parseString(encode(saved.forExport(today))).asJsonObject

    @Test
    fun trashWeightAndReadingsStayAway() {
        assertEquals(2, saved.trashCount)
        assertEquals(0, export.getAsJsonObject("health").size())
        val away = listOf("trash", "weightGoal", "weightAnswer", "planSelf", "planAnswer", "planChange")
        assertEquals(emptyList<String>(), away.filter(export::has))
        export.getAsJsonArray("plans").forEach { assertFalse(it.asJsonObject.has("kg")) }
        // The chicken is only in the trash. Oats that a meal still uses stay, so that the meal keeps its food.
        val foods = export.getAsJsonArray("foods").map { it.asJsonObject.get("key").asString }
        val used = saved.log.map { it.portion.food }.toSet()
        assertTrue(foods.containsAll(used))
        assertTrue(saved.food("thigh").deleted)
        assertEquals("thigh" in saved.copy(trash = null).withoutUnusedFoods().foods.map { it.key }, "thigh" in foods)
        assertEquals(saved.foods.filterNot { it.deleted }.map { it.key }, foods.filter { !saved.food(it).deleted })
    }

    @Test
    fun aFoodThatIsOnlyInTheTrashIsLeftOut() {
        val own = Food("mine", "Own bread.", Nutrition(250.0), mapOf("g" to 100.0), note = "Label")
        val d = seed().copy(foods = seed().foods + own).trashFood("mine", today)
        assertTrue(d.foods.any { it.key == "mine" })
        assertFalse(d.forExport(today).foods.any { it.key == "mine" })
        val eaten = seed().copy(foods = seed().foods + own).put("2026-12-20", 0, Portion("mine", 50.0, "g")).trashFood("mine", today)
        assertTrue(eaten.forExport(today).foods.single { it.key == "mine" }.deleted)
    }

    @Test
    fun miraFindsWhatItNeeds() {
        // The inbox takes these and refuses a file without them, or one with readings.
        for (part in listOf("version", "foods", "log", "categories", "applied", "complete")) assertTrue(part, export.has(part))
        assertEquals(saved.log.size, export.getAsJsonArray("log").size())
        val again = decode(export.toString())
        assertEquals(saved.log, again.log)
        assertEquals(saved.reportableDays(today), again.complete)
        assertEquals(saved.fasts, again.fasts)
        assertEquals(saved.plans!!.map { it.deficit }, again.plans!!.map { it.deficit })
    }

    /** A new part of the diary goes into the open file by itself. Decide in [forExport] whether it may, then add it. */
    @Test
    fun everyPartOfTheDiaryWasLookedAt() {
        fun parts(type: Class<*>) =
            type.declaredFields.filterNot { it.isSynthetic || java.lang.reflect.Modifier.isStatic(it.modifiers) }.map { it.name }.toSet()
        val open =
            "version foods log categories hidden favorites goal protein complete applied carbohydrateGoal fatGoal fiberGoal " +
                "diaryHealthLayout hideDiaryWeek excludedReportDays reportDates plans macrosFollow fasts mealLooks"
        val away = "health trash weightGoal weightAnswer planSelf planAnswer planChange body rests sources workouts ownFrom ownDays"
        assertEquals((open + " " + away).split(" ").toSet(), parts(Diary::class.java))
        assertEquals("from goal deficit correction steps sleep kg own".split(" ").toSet(), parts(GoalPlan::class.java))
    }
}

/** The access to a folder ends with the automatic backups that needed it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FolderAccessTest {
    private val c: Context get() = RuntimeEnvironment.getApplication()
    private val prefs get() = c.getSharedPreferences("AutoBackup", 0)
    private val both = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    private val documents = "content://com.android.externalstorage.documents/tree/primary%3A"

    private fun give(name: String) = c.contentResolver.takePersistableUriPermission(Uri.parse(documents + name), both)

    private fun held() = c.contentResolver.persistedUriPermissions.map { it.uri.toString().removePrefix(documents) }

    @After
    fun reset() {
        prefs.edit().clear().commit()
        giveBackFolders(c)
    }

    @Test
    fun onlyTheFolderInUseIsKept() {
        give("Old")
        give("MiraFit")
        assertEquals(setOf("Old", "MiraFit"), held().toSet())
        giveBackFolders(c, keep = documents + "MiraFit")
        assertEquals(listOf("MiraFit"), held())
        giveBackFolders(c)
        assertEquals(emptyList<String>(), held())
        // There is nothing left to give back.
        giveBackFolders(c)
    }

    @Test
    fun accessThatWasLeftOverByAnOlderVersionEnds() {
        give("MiraFit")
        scheduleBackup(c)
        assertEquals(emptyList<String>(), held())
    }

    @Test
    fun backupsThatAreOnKeepTheirFolder() {
        give("MiraFit")
        prefs.edit().putString("dest", documents + "MiraFit").commit()
        runCatching { scheduleBackup(c) }
        assertEquals(listOf("MiraFit"), held())
    }
}

/** The page that Android opens from the permissions of Health Connect. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PrivacyPageTest {
    @get:Rule val ui = createAndroidComposeRule<Privacy>()

    @Test
    fun itCanBeReadToTheEndAndLeft() {
        ui.onNodeWithText("Privacy").assertIsDisplayed()
        for ((title, text) in privacy) {
            ui.onNode(hasText(title) and isHeading()).performScrollTo().assertIsDisplayed()
            ui.onNodeWithText(text.split("\n\n").last()).performScrollTo().assertIsDisplayed()
        }
        ui.onNodeWithContentDescription("Back").performClick()
        ui.waitUntil(5000) { ui.activity.isFinishing }
    }
}
