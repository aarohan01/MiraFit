package dev.mirafit

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** MiraFit's own count of the burned calories. All people and readings are made up. */
class OwnBurnTest {
    private val zone = ZoneId.of("America/Phoenix")
    private val day = LocalDate.of(2026, 12, 30)
    private val today = day.plusDays(1)
    private val fit = "com.google.android.apps.fitness"
    private val phone = "com.android.healthconnect.phone.ab12"

    private fun at(hour: Int, minute: Int = 0, on: LocalDate = day): Instant = on.atTime(hour, minute).atZone(zone).toInstant()

    private fun piece(app: String, from: Instant, minutes: Int, value: Double) = EnergyPiece(from, from.plusSeconds(minutes * 60L), app, value)

    /** What a step takes in these tests. */
    private val step = .04

    private fun count(records: MoveRecords, order: AppOrder? = null, added: List<AddedWorkout> = emptyList()) =
        activeOn(day, records, order, added, 1500.0, zone, step)

    private val woman = seed().copy(body = Body(172.0, "1988-05-14", FEMALE))

    /** Slow strolls far below rest, which an app can only write when rest is left out. */
    private fun strolls(app: String = ZEPP) = (8..12).map { piece(app, at(it), 10, 5.0) }

    @Test
    fun theFormulasGiveTheirPublishedResults() {
        val kg = 68.0
        fun rest(d: Diary, by: RestBy) = d.restOn(day, kg, by)!!
        assertEquals(10 * 68 + 6.25 * 172 - 5 * 38 - 161, rest(woman, RestBy.MIFFLIN), 1e-9)
        assertEquals(447.593 + 9.247 * 68 + 3.098 * 172 - 4.330 * 38, rest(woman, RestBy.HARRIS), 1e-9)
        val man = woman.copy(body = woman.body!!.copy(sex = MALE))
        assertEquals(rest(woman, RestBy.MIFFLIN) + 166, rest(man, RestBy.MIFFLIN), 1e-9)
        assertEquals(88.362 + 13.397 * 68 + 4.799 * 172 - 5.677 * 38, rest(man, RestBy.HARRIS), 1e-9)
        assertEquals(370 + 21.6 * 51, rest(seed().withRest(today) { copy(fat = 25.0) }, RestBy.KATCH), 1e-9)
    }

    @Test
    fun withoutADetailThereIsNoNumber() {
        assertEquals(RestBy.MIFFLIN, seed().restPlan(day).formula)
        assertNull(seed().restOn(day, 68.0))
        assertNull(woman.restOn(day, null))
        for (body in listOf(Body(172.0, "1988-05-14"), Body(172.0, sex = MALE), Body(born = "1988-05-14", sex = MALE)))
            assertNull(seed().copy(body = body).restOn(day, 68.0))
        assertEquals("Needs your height, birth date, and sex", seed().restText(day, 68.0))
        assertEquals("Needs your weight", woman.restText(day, null))
    }

    @Test
    fun anotherFormulaCountsFromItsDayOn() {
        val first = woman.withRest(day.minusDays(5)) { copy(by = "OWN", own = 1600.0) }
        // The first choice holds for the days before it too, so there is something to compare.
        assertEquals(1600.0, first.restOn(day.minusDays(30), 68.0)!!, 0.0)
        val later = first.withRest(day) { copy(by = "HARRIS") }.validate()
        assertEquals(1600.0, later.restOn(day.minusDays(1), 68.0)!!, 0.0)
        assertEquals(RestBy.HARRIS, later.restPlan(day).formula)
        assertEquals(later, later.withRest(today) { copy(by = "HARRIS") })
        assertEquals(2, later.withRest(day) { copy(by = "MIFFLIN") }.rests!!.size)
    }

    @Test
    fun everyMomentCountsOnce() {
        // Two records of one app at the same time are one, and of one that lies half under another, half counts.
        val twice = listOf(piece("a", at(10), 30, 90.0), piece("a", at(10), 30, 90.0), piece("a", at(10, 15), 30, 60.0))
        assertEquals(90.0 + 30, count(MoveRecords(active = twice)).kcal, 1e-9)
        assertEquals(90.0 + 30, samples(HealthMetric.STEPS, twice, AppOrder()).single().value, 1e-9)
    }

    @Test
    fun aRecordAcrossMidnightIsSharedByBothDays() {
        val late = MoveRecords(active = listOf(piece(ZEPP, at(23, 30), 60, 100.0)))
        assertEquals(50.0, count(late).kcal, 1e-9)
        assertEquals(50.0, activeOn(today, late, null, emptyList(), 1500.0, zone, step).kcal, 1e-9)
    }

    @Test
    fun zeppsTotalsOfMovementFillItsActiveCalories() {
        val ride = at(17, 42)
        val records = MoveRecords(
            active = listOf(piece(ZEPP, ride, 26, 260.0), piece(phone, at(9), 10, 30.0), piece(phone, at(20), 10, 25.0)),
            // The ride is in both, and ordinary walking only here.
            total = strolls() + piece(ZEPP, ride, 26, 260.0) + piece(fit, at(0), 1440, 1700.0),
            workouts = listOf(RecordedWorkout(ride, ride.plusSeconds(26 * 60), ZEPP, 5), RecordedWorkout(ride, ride.plusSeconds(26 * 60), fit, 5)),
        )
        val active = count(records)
        assertEquals(listOf(ZEPP, phone), active.parts.keys.toList())
        assertEquals(260.0 + 25, active.parts[ZEPP]!!, 1e-9)
        // The phone only has the time without Zepp.
        assertEquals(25.0, active.parts[phone]!!, 1e-9)
        assertEquals(mapOf(fit to Totals.WITH_REST), active.leftOut)
        assertEquals("The total calories of Google Fit are left out, because resting calories are in them.", leftOutText(active.leftOut))
        assertEquals(setOf(ZEPP, phone), active.apps.keys)
        assertEquals(260.0, active.workouts.single().kcal, 1e-9)
    }

    @Test
    fun theOrderAndTheSwitchesDecide() {
        val records = MoveRecords(active = listOf(piece(ZEPP, at(10), 10, 50.0)), steps = listOf(piece(phone, at(10), 20, 1500.0)))
        // The phone has the same walk for longer, and counts for the part without the watch.
        assertEquals(50.0 + 30, count(records).kcal, 1e-9)
        assertEquals(60.0, count(records, AppOrder(listOf(phone, ZEPP))).kcal, 1e-9)
        assertEquals(mapOf(phone to 60.0), count(records, AppOrder(off = setOf(ZEPP))).parts)
        // An app that was never put in order comes after the others.
        assertEquals(listOf(phone, ZEPP, fit), AppOrder(listOf(phone)).all(listOf(fit, ZEPP, phone)))
        assertEquals(listOf(ZEPP, fit, phone), usualOrder(listOf(phone, fit, ZEPP)))
    }

    @Test
    fun aStepTakesWhatStudiesMeasured() {
        // 2.4 joules for each kilogram and meter, with a step of 0.414 times the height.
        assertEquals(2.4 * 68 * .414 * 1.72 / 4184, stepKcal(68.0, 172.0), 1e-12)
        // Until weight and height are there, it is what an adult of average size takes.
        assertEquals(stepKcal(70.0, 170.0), stepKcal(null, null), 0.0)
    }

    @Test
    fun theOtherStepsOfTheWatchGetTheirCalories() {
        // Zepp shares calories only for a walk from 10:03 to 10:08, and steps for blocks of ten minutes.
        val records = MoveRecords(
            active = listOf(piece(ZEPP, at(10, 3), 5, 20.0)),
            steps = listOf(piece(ZEPP, at(10), 10, 600.0), piece(ZEPP, at(11), 10, 200.0)),
        )
        val active = count(records)
        // Half of the first block is that walk already.
        assertEquals(20.0 + 300 * step + 200 * step, active.kcal, 1e-9)
        assertEquals(mapOf(ZEPP to 500 * step), active.fromSteps)
        // Calories of nothing, such as from a watch on a table, don't stand in for steps.
        assertEquals(200 * step, count(MoveRecords(active = listOf(piece(ZEPP, at(11), 10, 0.0)), steps = listOf(piece(ZEPP, at(11), 10, 200.0)))).kcal, 1e-9)
        // Its totals can't be told apart on the first days. The steps count all the same.
        val brisk = count(MoveRecords(total = listOf(piece(ZEPP, at(11), 10, 45.0)), steps = listOf(piece(ZEPP, at(11), 10, 1000.0))))
        assertEquals(mapOf(ZEPP to 1000 * step), brisk.parts)
        assertEquals(mapOf(ZEPP to Totals.UNCLEAR), brisk.leftOut)
    }

    @Test
    fun aWorkoutDoesNotCountItsStepsAgain() {
        val run = at(17, 40)
        val records = MoveRecords(
            active = listOf(piece(ZEPP, run, 30, 300.0)),
            workouts = listOf(RecordedWorkout(run, run.plusSeconds(1800), ZEPP, 33)),
            steps = (0..3).map { piece(ZEPP, run.plusSeconds(it * 600L), 10, 1500.0) },
        )
        val active = count(records)
        assertEquals(300.0 + 1500 * step, active.kcal, 1e-9)
        assertEquals(300.0, active.workouts.single().kcal, 1e-9)
        // The same for one that was added by hand.
        val own = AddedWorkout(day = day.toString(), start = "17:40", minutes = 30, kind = "RUNNING", kcal = 250.0)
        assertEquals(mapOf(ADDED to 250.0, ZEPP to 1500 * step), count(records, added = listOf(own)).parts)
    }

    @Test
    fun thePhoneCountsByItsStepsWhereTheWatchHasNothing() {
        fun both(phoneAt: Instant, minutes: Int = 5, watch: MoveRecords = MoveRecords(steps = listOf(piece(ZEPP, at(10), 10, 500.0)))) =
            count(watch.copy(steps = watch.steps + piece(phone, phoneAt, minutes, 400.0))).parts[phone] ?: 0.0
        // The watch has the block from 10:00 to 10:10.
        assertEquals(0.0, both(at(10, 2)), 1e-9)
        assertEquals(400 * step, both(at(10, 10)), 1e-9)
        assertEquals(400 * step, both(at(9, 55)), 1e-9)
        assertEquals("A record that reaches into it counts for the rest", 200 * step, both(at(10, 5), 10), 1e-9)
        // A walk with calories takes the whole blocks it lies in, here from 10:00 to 10:20.
        val walk = MoveRecords(active = listOf(piece(ZEPP, at(10, 4), 10, 50.0)))
        assertEquals(0.0, both(at(10), 4, walk), 1e-9)
        assertEquals(0.0, both(at(10, 15), 5, walk), 1e-9)
        assertEquals(400 * step, both(at(10, 20), 5, walk), 1e-9)
        // A block without steps holds nothing back.
        assertEquals(400 * step, both(at(10, 2), watch = MoveRecords(steps = listOf(piece(ZEPP, at(10), 10, 0.0)))), 1e-9)
    }

    @Test
    fun thePhonesOwnCaloriesNeverCountBesideItsSteps() {
        val calories = listOf(piece(phone, at(9), 5, 30.0), piece(phone, at(15), 5, 25.0))
        val active = count(MoveRecords(active = calories, steps = listOf(piece(phone, at(9), 5, 400.0))))
        assertEquals(mapOf(phone to 400 * step), active.parts)
        assertEquals(active.parts, active.fromSteps)
        // Without the permission for steps there is nothing else to go by.
        assertEquals(mapOf(phone to 55.0), count(MoveRecords(active = calories)).parts)
    }

    @Test
    fun stepsThatWereCopiedOrSummedUpNeverCount() {
        // Google Fit passes on the steps of the phone and the watch, and a sum of hours doesn't tell when someone walked.
        val records = MoveRecords(steps = listOf(piece(fit, at(9), 10, 900.0), piece("com.example.band", at(0), 1440, 8000.0), piece(phone, at(11), 5, 300.0)))
        val active = count(records)
        assertEquals(mapOf(phone to 300 * step), active.parts)
        assertEquals(setOf(phone), active.apps.keys)
    }

    @Test
    fun aLateWatchReplacesThePhone() {
        val carried = MoveRecords(steps = listOf(piece(phone, at(16, 21), 3, 300.0), piece(phone, at(16, 26), 4, 280.0), piece(phone, at(16, 31), 2, 90.0)))
        assertEquals(670 * step, count(carried).kcal, 1e-9)
        val synced = carried.copy(steps = carried.steps + piece(ZEPP, at(16, 20), 10, 540.0))
        assertEquals(mapOf(ZEPP to 540 * step, phone to 90 * step), count(synced).parts)
    }

    @Test
    fun totalsWithRestNeverCount() {
        // Zepp could begin to write real totals. Then the day itself says so, whatever the days before were like.
        val real = (0 until 144).map { piece(ZEPP, at(0).plusSeconds(it * 600L), 10, 12.0) }
        val before = (8..12).map { piece(ZEPP, at(it, on = day.minusDays(1)), 10, 5.0) }
        assertEquals(Totals.WITH_REST, totalsOf(real, before + real, 1500.0))
        assertEquals(0.0, count(MoveRecords(total = before + real)).kcal, 0.0)
        assertEquals(Totals.MOVEMENT, totalsOf(emptyList(), before, 1500.0))
        // A few brisk walks could be either.
        val walks = (8..10).map { piece(ZEPP, at(it), 10, 45.0) }
        assertEquals(Totals.UNCLEAR, totalsOf(walks, walks, 1500.0))
        assertEquals(mapOf(ZEPP to Totals.UNCLEAR), count(MoveRecords(total = walks)).leftOut)
    }

    @Test
    fun anAddedWorkoutReplacesItsMinutes() {
        val own = AddedWorkout(day = day.toString(), start = "17:40", minutes = 30, kind = "INDOOR_CYCLING", kcal = 200.0)
        own.check()
        val records = MoveRecords(
            steps = listOf(piece(phone, at(17, 30), 20, 500.0)),
            workouts = listOf(RecordedWorkout(at(17, 45), at(18), phone, 5)),
        )
        val active = count(records, added = listOf(own))
        assertEquals(200.0, active.parts[ADDED]!!, 1e-9)
        assertEquals(250 * step, active.parts[phone]!!, 1e-9)
        assertTrue("The copy of an app is not a second workout", active.workouts.isEmpty())
        assertEquals((6.8 - 1) * 70 / 2, WorkoutKind.INDOOR_CYCLING.kcal(70.0, 30), 1e-9)
        assertEquals("Every type belongs to one kind", WorkoutKind.entries.sumOf { it.types.size }, WorkoutKind.entries.flatMap { it.types.toList() }.toSet().size)
    }

    @Test
    fun todayHasOnlyTheRestSoFar() {
        val noon = day.atTime(12, 0).atZone(zone)
        val rest = woman.restOn(day, 68.0)!!
        val own = woman.ownBurn(day, noon, 68.0, 300.0)
        assertEquals(rest / 2, own.rest!!, 1e-9)
        assertEquals(rest / 2 + 300, own.total!!, 1e-9)
        assertEquals(rest, woman.ownBurn(day.minusDays(1), noon, 68.0, 300.0).rest!!, 1e-9)
        // What was typed goes first.
        val typed = woman.withReadings(day, Reading().typed(null, null, 500.0, 2000.0, null))
        assertEquals(TwoParts(1500.0, 500.0, 2000.0), typed.ownBurn(day, noon, 68.0, 300.0))
        assertNull(seed().ownBurn(day, noon, 68.0, 300.0).total)
    }

    @Test
    fun averagesCompareTheSameDays() {
        val whole = TwoParts(1500.0, 300.0)
        val days = averages(listOf(whole to TwoParts(1300.0, 400.0), TwoParts(1700.0, 500.0) to TwoParts(1500.0, 200.0), whole to TwoParts(null, 90.0, null)))!!
        assertEquals(2, days.days)
        assertEquals(TwoParts(1600.0, 400.0), days.own)
        assertEquals(TwoParts(1400.0, 300.0), days.usual)
        assertNull(averages(listOf(whole to TwoParts(null, null))))
    }

    @Test
    fun sourcesChangeFromTheirDayOnAndLeaveNothingBehind() {
        val order = AppOrder(listOf(phone, ZEPP))
        val d = seed().withOrder(today, HealthMetric.STEPS, order).validate()
        assertNull(d.sources.order(day, HealthMetric.STEPS))
        assertEquals(order, d.sources.order(today.plusDays(4), HealthMetric.STEPS))
        assertNull(d.sources.order(today, HealthMetric.SLEEP))
        assertEquals(seed().sources, d.withOrder(today, HealthMetric.STEPS, null).sources)
        val later = d.withOrder(today.plusDays(2), HealthMetric.STEPS, null)
        assertEquals(order, later.sources.order(today.plusDays(1), HealthMetric.STEPS))
        assertNull(later.sources.order(today.plusDays(2), HealthMetric.STEPS))
    }

    private fun samples(metric: HealthMetric, pieces: List<EnergyPiece>, order: AppOrder) =
        orderedSamples(metric, pieces, listOf(day, today), zone, { order }) { it.sorted().joinToString() }

    @Test
    fun stepsSleepAndWeightFollowTheirOrder() {
        val steps = listOf(piece(ZEPP, at(9), 10, 900.0), piece(phone, at(9), 20, 2000.0), piece(phone, at(9, on = today), 10, 700.0))
        assertEquals(listOf(900.0, 700.0), samples(HealthMetric.STEPS, steps, AppOrder(listOf(ZEPP, phone))).map { it.value })
        assertEquals(listOf(2000.0, 700.0), samples(HealthMetric.STEPS, steps, AppOrder(listOf(phone, ZEPP))).map { it.value })
        // A night is never put together from two apps, and a nap of the same app belongs to it.
        val nights = listOf(
            piece(ZEPP, at(23, on = day.minusDays(1)), 420, 400.0), piece(ZEPP, at(14), 30, 30.0), piece(fit, at(22, on = day.minusDays(1)), 540, 540.0),
            piece(fit, at(23), 480, 450.0),
        )
        val slept = samples(HealthMetric.SLEEP, nights, AppOrder(listOf(ZEPP, fit)))
        assertEquals(listOf(430.0, 450.0), slept.map { it.value })
        assertEquals(listOf(ZEPP, fit), slept.map { it.source })
        val weights = listOf(EnergyPiece(at(7), at(7), "scale", 70.0), EnergyPiece(at(8), at(8), "scale", 71.0), EnergyPiece(at(6), at(6), "other", 90.0))
        assertEquals(70.5, samples(HealthMetric.WEIGHT, weights, AppOrder(listOf("scale", "other"))).single().value, 1e-9)
        assertEquals(90.0, samples(HealthMetric.WEIGHT, weights, AppOrder(off = setOf("scale"))).single().value, 1e-9)
    }

    @Test
    fun theSameWalkHasItsStepsOnce() {
        fun steps(vararg phones: EnergyPiece, order: AppOrder = AppOrder(listOf(ZEPP, phone))) =
            samples(HealthMetric.STEPS, listOf(piece(ZEPP, at(10), 10, 900.0), *phones), order)
        // Both cut one walk into different minutes. The phone stays out from 9:45 to 10:25.
        assertEquals(900.0, steps(piece(phone, at(9, 57), 8, 600.0), piece(phone, at(10, 5), 8, 400.0)).single().value, 1e-9)
        // A walk without the watch counts, and a record that reaches into that time counts for the rest of it.
        val apart = steps(piece(phone, at(10, 25), 10, 700.0), piece(phone, at(9, 15), 60, 600.0)).single()
        assertEquals(900.0 + 700 + 300, apart.value, 1e-9)
        assertEquals("$ZEPP, $phone".split(", ").sorted().joinToString(), apart.source)
        // The app that goes first is the one that counts, and only it is named.
        val phoneFirst = steps(piece(phone, at(9, 57), 16, 1000.0), order = AppOrder(listOf(phone, ZEPP))).single()
        assertEquals(1000.0 to phone, phoneFirst.value to phoneFirst.source)
        // A walk of the watch just before midnight holds for the minutes after it.
        val late = samples(HealthMetric.STEPS, listOf(piece(ZEPP, at(23, 50), 9, 800.0), piece(phone, at(0, 2, on = today), 5, 300.0)), AppOrder(listOf(ZEPP, phone)))
        assertEquals(listOf(day to 800.0), late.map { it.day to it.value })
    }

    @Test
    fun theDiaryKeepsItAndExportsLeaveItOut() {
        val own = AddedWorkout("k", day.toString(), "17:40", 30, "YOGA", 50.0)
        val d = woman.withRest(day) { copy(by = "KATCH", fat = 26.0) }.withOrder(day, HealthMetric.ACTIVE, AppOrder(off = setOf(phone)))
            .copy(workouts = listOf(own), ownFrom = day.toString(), ownDays = mapOf(day.toString() to OwnDay(1500.0, 300.0, today.toString()))).validate()
        assertEquals(d, decode(encode(d)))
        val file = encode(d.forExport(today))
        for (word in listOf("body", "rests", "sources", "workouts", "ownFrom", "ownDays", "1988")) assertFalse(word, word in file)
        // A broken part doesn't take the rest along.
        val broken = openDiary(encode(d.copy(rests = d.rests!! + RestPlan("2020-01-01"), workouts = listOf(own, own.copy("x", minutes = -4)), body = Body(5.0),
            ownDays = d.ownDays!! + ("someday" to OwnDay(1.0, 1.0, today.toString())) + (today.toString() to OwnDay(-1.0, 1.0, today.toString())))))
        assertTrue(broken.repaired)
        assertEquals(d.rests, broken.diary.rests)
        assertEquals(listOf(own), broken.diary.workouts)
        assertNull(broken.diary.body)
        assertEquals(d.sources, broken.diary.sources)
        assertEquals(d.ownDays, broken.diary.ownDays)
        assertEquals(d.ownFrom, broken.diary.ownFrom)
    }

    @Test
    fun recordsAreReadAWeekAtATimeAndTheLastDaysAgain() = runBlocking {
        val asked = mutableListOf<Pair<LocalDate, LocalDate>>()
        var broken = false
        val days = MoveDays({ zone }) { from, until ->
            if (broken) error("No access")
            asked += from to until
            MoveRecords(active = strolls())
        }
        days.load(today.minusDays(9), today, today)
        assertEquals(listOf(today.minusDays(6) to today, today.minusDays(9) to today.minusDays(7)), asked)
        assertEquals(5, days.around(day)!!.active.size)
        assertEquals(0, days.around(day.minusDays(1))!!.active.size)
        asked.clear()
        days.load(today.minusDays(9), today, today)
        assertEquals(emptyList<Any>(), asked)
        days.load(today, today, today, force = true)
        days.resume()
        days.load(today.minusDays(9), today, today)
        assertEquals(listOf(today to today, today.minusDays(2) to today), asked)
        broken = true
        days.resume()
        days.load(today, today, today)
        assertTrue(days.failed)
        assertEquals("What was known stays", 5, days.around(day)!!.active.size)
    }
}
