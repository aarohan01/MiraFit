package dev.mirafit

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import java.time.Duration
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSystemClock

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h850dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HealthSetupTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()

    private val all = HealthMetric.entries.toSet()
    private val yesterday = LocalDate.of(2026, 12, 20)
    private val history = HealthHistoryPreview(
        mapOf(
            yesterday to mapOf(HealthMetric.STEPS to HealthSample(9000.0, yesterday, "Zepp")),
            yesterday.minusYears(1) to
                mapOf(HealthMetric.SLEEP to HealthSample(420.0, yesterday.minusYears(1), "Zepp")),
        ),
        emptySet(),
    )
    private val app: Application get() = ui.activity.application
    private val asked = mutableListOf<Set<String>>()
    private var reads = 0

    @Before
    fun forget() {
        app.getSharedPreferences("health-setup", 0).edit().clear().commit()
        shadowOf(app).denyPermissions(*healthSetupPermissions(app).toTypedArray())
    }

    private fun newSetup() =
        HealthSetup(
            ui.activity,
            CoroutineScope(Dispatchers.Unconfined),
            readAccess = { HealthAccess(true, healthAccess(it).granted) },
        ) {
            reads++
            history
        }.also { setup -> setup.askForAccess = { asked += it.toSet() } }

    private fun allow(permissions: Collection<String>) =
        shadowOf(app).grantPermissions(*permissions.toTypedArray())

    private fun capture(name: String) {
        val file = java.io.File("build/previews/$name.png")
        file.parentFile!!.mkdirs()
        ui.waitForIdle()
        val image = ui.runOnIdle {
            val view = org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView
            android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888)
                .also { view.draw(android.graphics.Canvas(it)) }
        }
        file.outputStream().use { image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun needFollowsAccessAndImports() {
        val connected = HealthAccess(true, all)
        assertEquals(HealthNeed.NONE, healthNeed(HealthAccess(false, emptySet()), emptySet(), false))
        assertEquals(HealthNeed.CONNECT, healthNeed(HealthAccess(true, emptySet()), emptySet(), true))
        assertEquals(HealthNeed.ACCESS, healthNeed(connected, setOf(HISTORY_PERMISSION), true))
        assertEquals(HealthNeed.IMPORT, healthNeed(connected, emptySet(), false))
        assertEquals(HealthNeed.NONE, healthNeed(connected, emptySet(), true))
    }

    @Test
    fun earlierImportsAreRecognizedButManualReadingsAreNot() {
        assertFalse(hasImportedReadings(mapOf("2026-12-20" to Reading(kg = 80.0, weightSource = "Manual"))))
        assertTrue(hasImportedReadings(mapOf("2026-12-20" to Reading(steps = 5.0, source = "Health Connect"))))
        assertTrue(hasImportedReadings(mapOf("2026-12-20" to Reading(kg = 80.0, steps = 5.0, stepsSource = "Zepp"))))
    }

    @Test
    fun undoRemovesOnlyWhatTheImportAdded() {
        val before = mapOf("2026-12-20" to Reading(kg = 80.0, weightSource = "Manual"))
        val added = mergeHealthHistory(before, history)
        val undo = HealthImportUndo(added.keys.associateWith { before[it] }, added)
        assertEquals(80.0, added.getValue("2026-12-20").kg!!, 0.0)
        assertEquals(before, undo.apply(before + added))
        val edited = Reading(sleepMinutes = 400.0, sleepSource = "Manual")
        assertEquals(before + ("2025-12-20" to edited), undo.apply(before + added + ("2025-12-20" to edited)))
    }

    @Test
    fun onePressAsksForEverythingAndThenImports() {
        val setup = newSetup()
        val permissions = healthSetupPermissions(app).toSet()
        assertTrue(HealthMetric.SLEEP.permission in permissions && HealthMetric.WORKOUT.permission in permissions)
        assertEquals(HealthNeed.CONNECT.action, setup.diaryAction(emptyMap()))
        setup.connect()
        setup.connect()
        assertEquals(listOf(permissions + bodyPermissions), asked)
        assertEquals(0, reads)
        allow(permissions)
        setup.accessAnswered()
        assertEquals(HealthStep.Read(history), setup.step)
        assertEquals(1, reads)
        assertTrue(setup.answered)
    }

    @Test
    fun partialAccessImportsAndNamesWhatIsStillOff() {
        val setup = newSetup()
        setup.connect()
        allow(healthSetupPermissions(app) - HealthMetric.SLEEP.permission)
        setup.accessAnswered()
        val added = mergeHealthHistory(emptyMap(), history)
        setup.saved(history, emptyMap(), added)
        val done = setup.step as HealthStep.Done
        assertTrue(done.message, "2 days" in done.message && "still off for sleep" in done.message)
        setup.close()
        assertEquals(HealthNeed.ACCESS.action, setup.diaryAction(added))
    }

    @Test
    fun aRefusalImportsNothingAndALockedRequestOpensSettings() {
        val setup = newSetup()
        setup.connect()
        ShadowSystemClock.advanceBy(Duration.ofSeconds(5))
        setup.accessAnswered()
        assertEquals("Not connected", (setup.step as HealthStep.Done).title)
        assertNull(shadowOf(ui.activity).nextStartedActivity)
        // Android answers at once when it no longer shows its screen.
        setup.connect()
        setup.accessAnswered()
        assertEquals(HealthStep.InSettings, setup.step)
        assertEquals(
            android.health.connect.HealthConnectManager.ACTION_MANAGE_HEALTH_PERMISSIONS,
            shadowOf(ui.activity).nextStartedActivity.action,
        )
        // MiraFit resumes briefly before the settings cover it.
        setup.resumed()
        assertEquals(HealthStep.InSettings, setup.step)
        setup.paused()
        allow(healthSetupPermissions(app))
        setup.resumed()
        assertEquals(HealthStep.Read(history), setup.step)
    }

    @Test
    fun managingAccessGoesOnWhereAndroidKeepsAPageToItself() {
        val opened = mutableListOf<String?>()
        fun phone(vararg refused: String) = object : android.content.ContextWrapper(app) {
            override fun startActivity(intent: android.content.Intent) {
                opened += intent.action
                if (intent.action in refused) throw SecurityException("requires GRANT_RUNTIME_PERMISSIONS")
            }
        }
        val own = android.health.connect.HealthConnectManager.ACTION_MANAGE_HEALTH_PERMISSIONS
        val details = android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS
        assertTrue(openHealthPermissions(phone()))
        assertEquals(listOf<String?>(own), opened)
        opened.clear()
        assertTrue(openHealthPermissions(phone(own)))
        assertEquals(listOf<String?>(own, HEALTH_CONNECT_HOME), opened)
        opened.clear()
        assertTrue(openHealthPermissions(phone(own, HEALTH_CONNECT_HOME)))
        assertEquals(details, opened.last())
        assertFalse(openHealthPermissions(phone(own, HEALTH_CONNECT_HOME, details)))
    }

    @Test
    fun aMissingNightNamesTheNewestOneInHealthConnect() {
        val today = LocalDate.of(2026, 12, 21)
        fun read(vararg nights: LocalDate) = HealthTimeline(
            HealthAccess(true, all),
            mapOf(HealthMetric.SLEEP to nights.map { HealthSample(420.0, it, "Zepp") }),
        )
        val late = read(today.minusDays(3), yesterday).lateSleep(today)!!
        assertTrue(late, "Sun, Dec 20, from Zepp" in late)
        assertTrue("last 30 days" in read().lateSleep(today)!!)
        assertNull(read(yesterday, today).lateSleep(today))
        // An error or a read that isn't finished has a text of its own.
        assertNull(read(yesterday).copy(failed = setOf(HealthMetric.SLEEP)).lateSleep(today))
        assertNull(read(yesterday).copy(pending = setOf(HealthMetric.SLEEP)).lateSleep(today))
        assertNull(HealthTimeline(HealthAccess(true, emptySet())).lateSleep(today))
    }

    @Test
    fun notNowLastsUntilAllAccessIsLost() {
        val first = newSetup()
        assertFalse(first.answered)
        first.notNow()
        assertTrue(newSetup().answered)
        allow(healthSetupPermissions(app))
        assertTrue(newSetup().answered)
        shadowOf(app).denyPermissions(*healthSetupPermissions(app).toTypedArray())
        val lost = newSetup()
        assertFalse(lost.answered)
        lost.notNow()
        assertTrue(newSetup().answered)
    }

    @Test
    fun importWaitsForTheDiaryThenSavesOnceAndCanBeUndone() {
        allow(healthSetupPermissions(app))
        val setup = newSetup()
        var diary by mutableStateOf(seed())
        var busy by mutableStateOf(true)
        var saves = 0
        ui.setContent {
            MiraTheme {
                SaveHealthImport(setup, diary, busy) { next, after ->
                    saves++
                    diary = next
                    after()
                }
                HealthSetupDialogs(setup, diary.health, offer = true) { change ->
                    diary = diary.copy(health = change.apply(diary.health))
                    setup.undone()
                }
            }
        }
        ui.onNodeWithText("Import all your health data?").assertExists()
        ui.onNodeWithText("Import").performClick()
        ui.onNodeWithText("Importing health data").assertExists()
        assertEquals(0, saves)
        ui.runOnIdle { busy = false }
        ui.onNodeWithText("Health data imported").assertExists()
        capture("Health-result")
        assertEquals(1, saves)
        assertEquals(2, diary.health.size)
        assertEquals(HealthNeed.NONE, setup.need(diary.health))
        ui.onNodeWithText("Undo").performClick()
        ui.waitForIdle()
        assertTrue(diary.health.isEmpty())
        ui.onNodeWithText("Import all your health data?").assertDoesNotExist()
        assertEquals(HealthNeed.IMPORT, setup.need(diary.health))
    }

    @Test
    fun aFailedSaveIsReportedOnce() {
        allow(healthSetupPermissions(app))
        val setup = newSetup()
        var saves = 0
        ui.setContent {
            MiraTheme {
                SaveHealthImport(setup, seed(), false) { _, _ -> saves++ }
                HealthSetupDialogs(setup, emptyMap(), offer = false) {}
            }
        }
        ui.runOnIdle { setup.connect() }
        ui.onNodeWithText("Import stopped").assertExists()
        assertEquals(1, saves)
    }

    private fun page(name: String, setup: HealthSetup, pages: HealthPages) {
        var diary by mutableStateOf(seed().copy(health = mapOf("2026-12-20" to Reading(kg = 80.0, sleepMinutes = 405.0, stepsSource = "Zepp"))))
        ui.setContent {
            MiraTheme {
                Surface(color = MaterialTheme.colorScheme.background) {
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        HealthConnection(diary.health, setup, pages)
                        ManualReadings(diary, yesterday, yesterday.plusDays(2), LeaveGuard()) { diary = it }
                    }
                }
            }
        }
        ui.waitForIdle()
        val image = ui.runOnIdle {
            val view = ui.activity.window.decorView
            android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888)
                .also { view.draw(android.graphics.Canvas(it)) }
        }
        java.io.File("build/previews/$name.png").apply { parentFile!!.mkdirs() }
            .outputStream().use { image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun pages(access: HealthAccess, read: suspend (HealthMetric) -> HealthTimeline) =
        HealthPages(
            java.io.File(app.cacheDir, "pages-" + id() + ".txt"),
            CoroutineScope(Dispatchers.Unconfined),
            { access },
            { true },
        ) { metric, _, _ -> read(metric) }

    @Test
    fun theHealthPageHasButtonsOfOneSizeAndSyncsOnRequest() {
        allow(healthSetupPermissions(app))
        val access = HealthAccess(true, all)
        val synced = mutableListOf<HealthMetric>()
        val time = java.time.LocalDateTime.now()
        val nights = listOf(HealthSample(420.0, LocalDate.now().minusDays(1), "Zepp"))
        val pages = pages(access) { metric ->
            synced += metric
            val samples = if (metric == HealthMetric.SLEEP) nights else emptyList()
            HealthTimeline(access, mapOf(metric to samples), checkedAt = time)
        }
        val setup = newSetup()
        page("Health-page-connected", setup, pages)
        ui.onNodeWithText("Connected").assertExists()
        val buttons = listOf("Sync now", "Import all data again", "Manage permissions", "Save readings")
            .map { ui.onNodeWithText(it).fetchSemanticsNode().size }
        assertEquals(buttons.toString(), 1, buttons.toSet().size)
        ui.onNodeWithText("Sync now").performClick()
        ui.waitUntil(20000) { synced.toSet() == all - HealthMetric.WORKOUT }
        ui.onNodeWithText("Last synced", substring = true).assertExists()
        ui.onNodeWithText("no sleep from last night", substring = true).assertExists()

        // One form takes every reading of the day, and Save waits for a change that makes sense.
        fun field(label: String) = ui.onNode(hasSetTextAction() and hasText(label))
        ui.onNodeWithText("Save readings").assertIsNotEnabled()
        field("Weight (kg)").assertTextContains("80")
        field("Sleep (h)").assertTextContains("6")
        field("Sleep (min)").assertTextContains("45").performTextReplacement("75")
        ui.onNodeWithText("Save readings").assertIsNotEnabled()
        field("Sleep (min)").performTextReplacement("50")
        field("Steps").performTextInput("9120")
        ui.onNodeWithText("Save readings").performScrollTo().assertIsEnabled().performClick()
        field("Steps").assertTextContains("9120")
        field("Sleep (min)").assertTextContains("50")
        ui.onNodeWithText("Save readings").assertIsNotEnabled()
    }

    @Test
    fun theDetailsAreAskedForOnceAndNeverBodyFat() {
        allow(healthSetupPermissions(app))
        val today = LocalDate.now()
        val setup = newSetup()
        assertFalse("Health Connect asks first", setup.asksForDetails(seed(), today))
        setup.notNow()
        assertTrue(setup.asksForDetails(seed(), today))
        assertFalse(setup.asksForDetails(seed().copy(body = Body(172.0, "1988-05-14", FEMALE)), today))
        // A number of one's own needs no details.
        assertFalse(setup.asksForDetails(seed().withRest(today) { copy(by = "OWN", own = 1500.0) }, today))
        var body: Body? = null
        ui.setContent { MiraTheme { DetailsQuestion(seed().copy(body = Body(readCm = 172.0)), today, {}) { body = it } } }
        ui.onNodeWithText("5 ft 8 in").assertExists()
        ui.onNodeWithText("Body fat", substring = true).assertDoesNotExist()
        ui.onNodeWithText("Save").assertIsNotEnabled()
        capture("Details-question")
        ui.onNodeWithText("Male").performClick()
        ui.onNodeWithText("Choose").performClick()
        ui.onNodeWithText("Select").performClick()
        ui.onNodeWithText("Save").assertIsEnabled().performClick()
        assertEquals(listOf(null, MALE, 172.0), listOf(body!!.cm, body!!.sex, body!!.readCm))
        setup.detailsAnswered()
        assertFalse(newSetup().asksForDetails(seed(), today))
    }

    @Test
    fun heightCanBeTypedInsteadOfReadInEitherOrder() {
        var body: Body? = null
        ui.setContent { MiraTheme { DetailsQuestion(seed().copy(body = Body(born = "1988-05-14", sex = FEMALE)), LocalDate.now(), {}) { body = it } } }
        ui.onNode(hasSetTextAction() and hasText("And inches")).performTextInput("8")
        ui.onNodeWithText("Save").assertIsNotEnabled()
        ui.onNode(hasSetTextAction() and hasText("Height in feet")).performTextInput("5")
        ui.onNodeWithText("Save").assertIsEnabled().performClick()
        assertEquals(172.72, body!!.cm!!, 1e-9)
    }

    @Test
    fun heightAndBodyFatAreAskedForAlongButNeverMissed() {
        allow(healthSetupPermissions(app) - HealthMetric.SLEEP.permission)
        shadowOf(app).denyPermissions(*bodyPermissions.toTypedArray())
        val setup = newSetup()
        assertEquals(setOf(HealthMetric.SLEEP.permission), setup.missing)
        setup.connect()
        assertEquals(setOf(HealthMetric.SLEEP.permission) + bodyPermissions, asked.single())
        allow(healthSetupPermissions(app))
        assertEquals(emptySet<String>(), newSetup().missing)
    }

    @Test
    fun theHealthPageOffersToConnectFirst() {
        page("Health-page-connect", newSetup(), pages(HealthAccess(true, emptySet())) { error("Not allowed") })
        ui.onNodeWithText("Not connected").assertExists()
        ui.onNodeWithText("Connect and import all data").assertExists()
        ui.onNodeWithText("Sync now").assertDoesNotExist()
        ui.onNodeWithText("Last synced", substring = true).assertDoesNotExist()
    }

    @Test
    fun offerNamesTheAccessItNeeds() {
        var need by mutableStateOf(HealthNeed.CONNECT)
        var pressed = ""
        ui.setContent {
            MiraTheme {
                HealthOffer(
                    need, setOf(HealthMetric.SLEEP.permission, HISTORY_PERMISSION),
                    { pressed = "connect" }, { pressed = "later" },
                )
            }
        }
        ui.onNodeWithText("Connect Health Connect?").assertExists()
        capture("Health-offer")
        ui.onNodeWithText("Not now").performClick()
        assertEquals("later", pressed)
        ui.runOnIdle { need = HealthNeed.ACCESS }
        ui.onNodeWithText("sleep, older history", substring = true).assertExists()
        ui.onNodeWithText("Connect and import").performClick()
        assertEquals("connect", pressed)
    }
}
