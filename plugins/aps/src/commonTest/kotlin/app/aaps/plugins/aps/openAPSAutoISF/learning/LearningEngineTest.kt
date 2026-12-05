package app.aaps.plugins.aps.openAPSAutoISF.learning

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LearningEngineTest {

    private val minute = LearningRules.MINUTE_MS
    private val hour = LearningRules.HOUR_MS
    private val day = LearningRules.DAY_MS

    private val app = FakeLearningPorts()
    private val engine = LearningEngine(app)

    /** Day 20001 is a Saturday, see [FakeLearningPorts.time]. */
    private val saturday = 20001 * day

    /** Reads the whole history, and returns how many steps that took. */
    private suspend fun readAll(): Int {
        var steps = 1
        while (!engine.catchUp()) {
            steps++
            assertTrue(steps < 200, "the history is never read to its end")
        }
        return steps
    }

    private fun minuteOfDay(time: Long): Int = ((time % day) / minute).toInt()

    /** Glucose that goes down by 8 mg/dl in each hour and starts again at the next one: every hour needed less basal. */
    private val fallingHours: (Long) -> Double? = { 120.0 - 8.0 * ((it % hour) / minute) / 60.0 }

    /** The same, going up: every hour needed more basal. */
    private val risingHours: (Long) -> Double? = { 100.0 + 8.0 * ((it % hour) / minute) / 60.0 }

    /**
     * A meal at noon on every day: glucose goes from 100 to 148 in one hour and stays there until 17:00.
     * The rise is seen at 12:15, and four hours later glucose is still high.
     */
    private val mealThatStaysHigh: (Long) -> Double? = {
        val m = minuteOfDay(it)
        when {
            m < 720  -> 100.0
            m < 780  -> 100.0 + 4.0 * (m - 720) / 5.0
            m < 1020 -> 148.0
            m < 1140 -> 148.0 - 48.0 * (m - 1020) / 120.0
            else     -> 100.0
        }
    }

    /** The same meal, but glucose goes down to 60 at 15:00 and is back at 100 at 16:30. */
    private val mealWithALow: (Long) -> Double? = {
        val m = minuteOfDay(it)
        when {
            m < 720 -> 100.0
            m < 780 -> 100.0 + 4.0 * (m - 720) / 5.0
            m < 900 -> 148.0 - 88.0 * (m - 780) / 120.0
            m < 930 -> 60.0
            m < 990 -> 60.0 + 40.0 * (m - 930) / 60.0
            else    -> 100.0
        }
    }

    /** The same meal, back at 100 two hours after the peak: a fine end. */
    private val mealThatEndsFine: (Long) -> Double? = {
        val m = minuteOfDay(it)
        when {
            m < 720 -> 100.0
            m < 780 -> 100.0 + 4.0 * (m - 720) / 5.0
            m < 900 -> 148.0 - 48.0 * (m - 780) / 120.0
            else    -> 100.0
        }
    }

    /** One loop run at 12:15 of [dayStart], in the rise of the meal, and then the reading of the history at 17:00. */
    private suspend fun loopDay(dayStart: Long, paused: Boolean = false): LearningRun {
        app.time = dayStart + 12 * hour + 15 * minute
        val run = engine.before(paused)
        engine.sens(40.0, 60.0, 0.7, 2.0)
        app.time = dayStart + 17 * hour
        readAll()
        return run
    }

    /** Ten days with the meal and a loop run in each rise, from the Saturday on. Returns what the learning asked on each day. */
    private suspend fun tenDaysOfRises(): List<LearningRun> {
        app.glucoseAt = mealThatStaysHigh
        app.time = saturday + 8 * hour
        readAll()
        return (0 until 10).map { loopDay(saturday + it * day) }
    }

    // ---- off and no data ----

    @Test
    fun withBothSwitchesOffNothingIsReadAndNothingIsAsked() = runTest {
        app.smbOn = false
        app.basalOn = false

        val run = engine.before(paused = false)

        assertEquals(LearningRun(), run)
        assertTrue(engine.catchUp())
        assertFalse(engine.due())
        assertEquals(0, app.historyReads)
        assertEquals(LearningState(), engine.state())
        assertEquals("", app.progressText)
    }

    @Test
    fun withoutFreshGlucoseNothingIsAsked() = runTest {
        app.glucoseAt = { if (it > app.time - 30 * minute) null else 100.0 }

        val run = engine.before(paused = false)

        assertEquals(1.0, run.smbFactor)
        assertEquals(1.0, run.basalFactor)
        assertEquals(Why.NoData, engine.state().now?.smb?.why)
    }

    @Test
    fun sensWithoutARiseChangesNothing() = runTest {
        engine.before(paused = false)

        assertEquals(40.0, engine.sens(40.0, 60.0, 0.7, 2.0))
    }

    // ---- reading the history ----

    @Test
    fun theHistoryIsReadInStepsOfOneDay() = runTest {
        assertTrue(engine.due())

        val steps = readAll()

        // 56 days and the morning of today.
        assertTrue(steps in 56..60, "steps: $steps")
        val state = engine.state()
        assertEquals(state.daysToRead, state.daysRead)
        // Level glucose and no insulin on top of the profile: every hour is quiet.
        assertEquals(56 * 24 + 12, state.quietHours)
        assertEquals(0, state.rises)
        assertFalse(engine.due())

        app.time += hour
        assertTrue(engine.due(), "a new hour of history is there")
    }

    @Test
    fun whileTheHistoryIsReadTheCardShowsHowFar() = runTest {
        repeat(10) { engine.catchUp() }

        val state = engine.state()

        assertEquals(LearningRules.KEEP_DAYS, state.daysToRead)
        assertEquals(10, state.daysRead)
        assertEquals(0L, state.builtAt)
    }

    @Test
    fun theSamplesAreKeptAcrossARestart() = runTest {
        app.glucoseAt = fallingHours
        readAll()
        val before = engine.state()

        val restarted = LearningEngine(app)
        val reads = app.historyReads

        assertTrue(restarted.catchUp(), "nothing is left to read")
        assertEquals(reads, app.historyReads)
        assertEquals(before.quietHours, restarted.state().quietHours)
        assertEquals(before.quietRows, restarted.state().quietRows)
    }

    @Test
    fun anHourAfterCarbsIsNotQuiet() = runTest {
        // Carbs at 08:00 on each of the last days.
        app.carbTimes = (1..56).map { saturday - it * day + 8 * hour }

        readAll()

        // Five hours of each of the 56 days are gone: the hour of the carbs and the 4 hours after it.
        assertEquals(56 * 24 + 12 - 56 * 5, engine.state().quietHours)
    }

    @Test
    fun anHourWithoutAProfileIsLeftOut() = runTest {
        app.insulin = { null }

        readAll()

        assertEquals(0, engine.state().quietHours)
        assertTrue(app.errors.isEmpty())
    }

    // ---- basal in a quiet time ----

    @Test
    fun hoursThatNeededLessLowerBasalInAQuietTime() = runTest {
        app.glucoseAt = fallingHours
        readAll()

        val run = engine.before(paused = false)

        // Each hour needed 75 % of the basal. The limit is 80 %.
        assertEquals(0.80, run.basalFactor, 0.0001)
        assertEquals(1.0, run.smbFactor)
        assertTrue(run.log.contains("basal x0.80"), run.log)
        val now = assertNotNull(engine.state().now)
        assertFalse(now.rising)
        assertEquals(Why.Used, now.basal?.why)
    }

    @Test
    fun aTempTargetOrTheStepRulesPauseTheLearning() = runTest {
        app.glucoseAt = fallingHours
        readAll()

        val run = engine.before(paused = true)

        assertEquals(1.0, run.basalFactor)
        assertEquals(Why.Paused, engine.state().now?.basal?.why)
    }

    @Test
    fun whileAutosensSeesResistanceBasalIsNotLowered() = runTest {
        app.glucoseAt = fallingHours
        readAll()

        val run = engine.before(paused = false, resistance = true)

        assertEquals(1.0, run.basalFactor)
        assertEquals(Why.Resistance, engine.state().now?.basal?.why)
    }

    @Test
    fun withGlucoseWellAboveTheTargetBasalIsNotLowered() = runTest {
        app.glucoseAt = fallingHours
        readAll()
        // Glucose is 120 now. With a target of 100 that is near enough, with 80 it is not.
        assertEquals(0.80, engine.before(paused = false).basalFactor, 0.0001)

        app.target = 80.0
        val run = engine.before(paused = false)

        assertEquals(1.0, run.basalFactor)
        assertEquals(Why.GlucoseHigh, engine.state().now?.basal?.why)
    }

    @Test
    fun withTheBasalSwitchOffBasalIsNotLowered() = runTest {
        app.glucoseAt = fallingHours
        readAll()
        app.basalOn = false

        val run = engine.before(paused = false)

        assertEquals(1.0, run.basalFactor)
        assertEquals(Why.SwitchOff, engine.state().now?.basal?.why)
    }

    @Test
    fun hoursThatNeededMoreAreOnlyShown() = runTest {
        app.glucoseAt = risingHours
        readAll()

        val run = engine.before(paused = false)

        assertEquals(1.0, run.basalFactor)
        val basal = assertNotNull(engine.state().now?.basal)
        assertEquals(Why.OnlyShown, basal.why)
        assertEquals(1.20, basal.estimate, 0.0001)
    }

    @Test
    fun inARiseTheBasalPartDoesNothing() = runTest {
        // Every hour of the night needed less basal, and there is a rise at noon.
        app.glucoseAt = { if (minuteOfDay(it) < 720) fallingHours(it) else mealThatStaysHigh(it) }
        app.time = saturday + 8 * hour
        readAll()
        assertEquals(0.80, engine.before(paused = false).basalFactor, 0.0001)

        app.time = saturday + 12 * hour + 15 * minute
        val rising = engine.before(paused = false)
        assertEquals(1.0, rising.basalFactor)
        assertTrue(assertNotNull(engine.state().now).rising)

        // One hour after the rise it is not quiet yet.
        app.time = saturday + 14 * hour + 30 * minute
        val after = engine.before(paused = false)
        assertEquals(1.0, after.basalFactor)
        assertNull(engine.state().now?.basal)
    }

    // ---- SMB in a rise ----

    @Test
    fun theHistoryAloneNeverMakesSmbsStronger() = runTest {
        app.glucoseAt = mealThatStaysHigh
        // A Wednesday, in the rise.
        app.time = saturday + 4 * day + 12 * hour + 15 * minute
        readAll()

        val run = engine.before(paused = false)

        assertEquals(1.0, run.smbFactor)
        val state = engine.state()
        assertEquals(56, state.rises)
        val now = assertNotNull(state.now)
        assertTrue(now.rising)
        // Nobody knows the AutoISF numbers of those days.
        assertEquals(Why.TuningChanged, now.smb.why)
        assertTrue(now.smb.estimate > 1.05)
    }

    @Test
    fun afterEnoughRisesWithTheNumbersOfNowSmbsGetStronger() = runTest {
        val asked = tenDaysOfRises()

        // Ten days: six of them are work days, as many as a part of the week needs.
        assertTrue(asked.all { it.smbFactor == 1.0 }, "asked: ${asked.map { it.smbFactor }}")

        // The next Tuesday, in the rise.
        app.time = saturday + 10 * day + 12 * hour + 15 * minute
        val run = engine.before(paused = false)

        assertEquals(1.10, run.smbFactor, 0.0001)
        assertTrue(run.log.contains("SMB x1.10"), run.log)
        assertEquals(Why.Used, engine.state().now?.smb?.why)
        val part = engine.state().riseRows.first { it.bucket == Bucket(workDay = true, block = 3) }
        assertEquals(Why.Used, part.why)
        assertTrue(engine.state().riseScore.good)

        // The factor goes on the ISF: AutoISF made 40 of 60, and with 10 % more that is 36.4.
        assertEquals(36.4, engine.sens(40.0, 60.0, 0.7, 2.0), 0.0001)
        // The card shows what worked on the ISF, after its rounding.
        assertEquals(40.0 / 36.4, assertNotNull(engine.state().now).smb.factor, 0.0001)
        assertEquals(Why.Used, engine.state().now?.smb?.why)
    }

    @Test
    fun aFactorThatFitsOnlyInPartIsShownAsWhatWorked() = runTest {
        tenDaysOfRises()
        app.time = saturday + 10 * day + 12 * hour + 15 * minute
        assertEquals(1.10, engine.before(paused = false).smbFactor, 0.0001)

        // AutoISF made 31.6 of 60, a factor of 1.9. Its limit is 2.0, so only 5 % of the 10 % fit: 30.0.
        assertEquals(30.0, engine.sens(31.6, 60.0, 0.7, 2.0), 0.0001)

        assertEquals(31.6 / 30.0, assertNotNull(engine.state().now).smb.factor, 0.0001)
        assertEquals(31.6 / 30.0, LearningCodec.decodeProgress(app.progressText).open.last().applied, 0.001)
    }

    @Test
    fun aFactorAutoIsfHasNoRoomForIsLearnedAsNoFactor() = runTest {
        tenDaysOfRises()
        app.time = saturday + 10 * day + 12 * hour + 15 * minute
        assertEquals(1.10, engine.before(paused = false).smbFactor, 0.0001)

        // AutoISF is at its limit of 2.0 already.
        assertEquals(30.0, engine.sens(30.0, 60.0, 0.7, 2.0), 0.0001)

        val open = LearningCodec.decodeProgress(app.progressText).open.last()
        assertEquals(1, open.runs)
        assertEquals(1.0, open.applied, 0.0001)
        // The card does not say that SMBs were changed.
        assertEquals(Why.AtLimit, engine.state().now?.smb?.why)
        assertEquals(1.0, engine.state().now?.smb?.factor)
    }

    @Test
    fun aRunThatCannotGiveAnSmbKeepsItsIsfAndIsNotCountedForTheRise() = runTest {
        tenDaysOfRises()
        app.time = saturday + 10 * day + 12 * hour + 15 * minute
        assertEquals(1.10, engine.before(paused = false).smbFactor, 0.0001)

        // The target is odd, or the IOB is over its limit.
        assertEquals(40.0, engine.sens(40.0, 60.0, 0.7, 2.0, smbPossible = false), 0.0001)

        assertEquals(Why.NoSmb, engine.state().now?.smb?.why)
        assertEquals(1.0, engine.state().now?.smb?.factor)
        assertEquals(0, LearningCodec.decodeProgress(app.progressText).open.last().runs)
    }

    @Test
    fun afterAChangeOfTheAutoIsfNumbersSmbsAreNotMadeStrongerAtOnce() = runTest {
        tenDaysOfRises()
        app.time = saturday + 10 * day + 12 * hour + 15 * minute
        assertEquals(1.10, engine.before(paused = false).smbFactor, 0.0001)

        app.tuningNow = 9
        val run = engine.before(paused = false)

        assertEquals(1.0, run.smbFactor)
        assertEquals(Why.TuningChanged, engine.state().now?.smb?.why)
        assertTrue(engine.due(), "the model is built again for the new numbers")
    }

    @Test
    fun withTheSmbSwitchOffRisesAreStillLearnedFrom() = runTest {
        app.smbOn = false
        tenDaysOfRises()

        app.time = saturday + 10 * day + 12 * hour + 15 * minute
        val off = engine.before(paused = false)
        assertEquals(1.0, off.smbFactor)
        assertEquals(Why.SwitchOff, engine.state().now?.smb?.why)

        // The ten rises are there when the switch goes on.
        app.smbOn = true
        assertEquals(1.10, engine.before(paused = false).smbFactor, 0.0001)
    }

    @Test
    fun aRiseInWhichTheLoopWasHeldBackIsNotLearnedFrom() = runTest {
        app.glucoseAt = mealThatStaysHigh
        app.time = saturday + 8 * hour
        readAll()

        val run = loopDay(saturday, paused = true)

        assertEquals(1.0, run.smbFactor)
        val rises = LearningCodec.decodeSamples(app.samplesText).first
        assertTrue(rises.none { it.start >= saturday }, "the rise of the Saturday must not be a sample")
        // The rise of the day before is one.
        assertTrue(rises.any { it.start == saturday - day + 12 * hour + 15 * minute })
    }

    @Test
    fun aRiseTheLoopWasNotHeldBackInIsASampleFourHoursLater() = runTest {
        app.glucoseAt = mealThatStaysHigh
        app.time = saturday + 8 * hour
        readAll()

        // The same day as in the tests below, without a run that is held back.
        loopDay(saturday)

        val rise = LearningCodec.decodeSamples(app.samplesText).first.single { it.start >= saturday }
        assertEquals(saturday + 12 * hour + 15 * minute, rise.start)
        assertEquals(7, rise.tuning)
        assertEquals(RiseEnd.StillHigh, rise.end)
    }

    @Test
    fun aRunThatIsHeldBackAndCannotGiveAnSmbStillMarksTheRise() = runTest {
        app.glucoseAt = mealThatStaysHigh
        app.time = saturday + 8 * hour
        readAll()

        // The sport guard: the run is held back, and it cannot give an SMB either.
        app.time = saturday + 12 * hour + 15 * minute
        engine.before(paused = true)
        assertTrue(LearningCodec.decodeProgress(app.progressText).open.last().paused)
        engine.sens(40.0, 60.0, 0.7, 2.0, smbPossible = false)

        app.time = saturday + 17 * hour
        readAll()
        assertTrue(LearningCodec.decodeSamples(app.samplesText).first.none { it.start >= saturday }, "the rise of the Saturday must not be a sample")
    }

    @Test
    fun aRunThatIsHeldBackLaterInTheTimeOfARiseMarksItToo() = runTest {
        app.glucoseAt = mealThatStaysHigh
        app.time = saturday + 8 * hour
        readAll()
        app.time = saturday + 12 * hour + 15 * minute
        engine.before(paused = false)
        engine.sens(40.0, 60.0, 0.7, 2.0)

        // A walk three hours later: the factor of the rise does not work any more, but the rise is still looked at.
        app.time = saturday + 15 * hour + 15 * minute
        engine.before(paused = true)

        assertTrue(LearningCodec.decodeProgress(app.progressText).open.last().paused)
        app.time = saturday + 17 * hour
        readAll()
        assertTrue(LearningCodec.decodeSamples(app.samplesText).first.none { it.start >= saturday }, "the rise of the Saturday must not be a sample")
    }

    @Test
    fun aRunThatIsHeldBackAfterTheTimeOfARiseDoesNotMarkIt() = runTest {
        app.glucoseAt = mealThatStaysHigh
        app.time = saturday + 12 * hour + 15 * minute
        engine.before(paused = false)
        engine.sens(40.0, 60.0, 0.7, 2.0)

        // The rise is looked at until 16:15.
        app.time = saturday + 16 * hour + 30 * minute
        engine.before(paused = true)

        assertFalse(LearningCodec.decodeProgress(app.progressText).open.last().paused)
    }

    @Test
    fun aRiseWithATempTargetIsNotLearnedFrom() = runTest {
        app.glucoseAt = mealThatStaysHigh
        app.tempTarget = { true }

        readAll()

        assertEquals(0, engine.state().rises)
        assertTrue(engine.state().quietHours > 0)
    }

    @Test
    fun aTempTargetLaterInTheTimeOfARiseCountsToo() = runTest {
        app.glucoseAt = mealThatStaysHigh
        // The rise is seen at 12:15 and looked at until 16:15. On every day a short temp target runs from 15:30 to 15:40.
        app.tempTarget = { minuteOfDay(it) in 930 until 940 }

        readAll()

        assertEquals(0, engine.state().rises)
    }

    @Test
    fun aTempTargetAfterTheTimeOfARiseDoesNotCount() = runTest {
        app.glucoseAt = mealThatStaysHigh
        // From 17:00 to 18:00.
        app.tempTarget = { minuteOfDay(it) in 1020 until 1080 }

        readAll()

        assertEquals(56, engine.state().rises)
    }

    @Test
    fun lowsAfterRisesInTheHistoryMakeSmbsWeaker() = runTest {
        app.glucoseAt = mealWithALow
        app.time = saturday + 4 * day + 12 * hour + 15 * minute
        readAll()

        val run = engine.before(paused = false)

        assertEquals(0.80, run.smbFactor, 0.0001)
        assertEquals(Why.Used, engine.state().now?.smb?.why)
        // AutoISF made 40 of 60: its factor of 1.5 becomes 1.2.
        assertEquals(50.0, engine.sens(40.0, 60.0, 0.7, 2.0), 0.0001)
    }

    @Test
    fun aLowNowAndThenInTheHistoryDoesNotMakeSmbsWeaker() = runTest {
        // A low after the meal on every fifth day, a fine end on the other days.
        app.glucoseAt = { if ((it / day) % 5 == 0L) mealWithALow(it) else mealThatEndsFine(it) }
        app.time = saturday + 4 * day + 12 * hour + 15 * minute
        readAll()

        val run = engine.before(paused = false)

        // The rises like this one say "a little weaker", but on the past that guess was wrong more often than right.
        assertEquals(1.0, run.smbFactor)
        val now = assertNotNull(engine.state().now)
        assertTrue(now.smb.estimate < 1.0, "estimate: ${now.smb.estimate}")
        assertEquals(Why.NotBetter, now.smb.why)
        assertTrue(engine.state().riseRows.none { it.weakerOpen })
        // The ISF of AutoISF stays as it is.
        assertEquals(40.0, engine.sens(40.0, 60.0, 0.7, 2.0), 0.0001)
    }

    @Test
    fun aLowAfterARiseStopsStrongerSmbsForSomeDays() = runTest {
        tenDaysOfRises()
        // On the next day glucose goes low after the rise.
        app.glucoseAt = { if (it >= saturday + 10 * day && it < saturday + 11 * day) mealWithALow(it) else mealThatStaysHigh(it) }
        loopDay(saturday + 10 * day)

        // Wednesday, in the rise.
        app.time = saturday + 11 * day + 12 * hour + 15 * minute
        val run = engine.before(paused = false)

        assertTrue(run.smbFactor <= 1.0, "asked: ${run.smbFactor}")
        val part = engine.state().riseRows.first { it.bucket == Bucket(workDay = true, block = 3) }
        assertEquals(Why.AfterLow, part.why)
    }

    // ---- what the loop notes ----

    @Test
    fun theLoopNotesARiseWithItsFactorAndTheAutoIsfNumbers() = runTest {
        app.glucoseAt = mealThatStaysHigh
        app.time = saturday + 12 * hour + 15 * minute

        engine.before(paused = false)
        engine.sens(40.0, 60.0, 0.7, 2.0)
        app.time += 5 * minute
        engine.before(paused = false)
        engine.sens(40.0, 60.0, 0.7, 2.0)

        val open = LearningCodec.decodeProgress(app.progressText).open.single()
        assertEquals(saturday + 12 * hour + 15 * minute, open.start)
        assertEquals(12.0, open.slopeMgdl, 0.0001)
        assertEquals(2, open.runs)
        assertEquals(1.0, open.applied, 0.0001)
        assertEquals(7, open.tuning)
        assertFalse(open.paused)
    }

    @Test
    fun theWorkDayActionMakesAWeekendDayAWorkDay() = runTest {
        engine.before(paused = false)
        assertEquals(false, engine.state().now?.situation?.workDay)

        app.workDayAt = app.time - 2 * hour
        engine.before(paused = false)

        assertEquals(true, engine.state().now?.situation?.workDay)
        assertEquals(listOf(app.time - 2 * hour), LearningCodec.decodeProgress(app.progressText).workMarks)
    }

    @Test
    fun stepsAndHeartRateArePartOfTheMoment() = runTest {
        // A walk of a whole day: 400 steps in each 5 minutes.
        app.steps = (1..288).map { k ->
            StepRow(app.time - day + k * 5 * minute, 400, 2400, 4800, minOf(k, 36) * 400)
        }
        // A reading each minute: 55 at night for 20 nights, 60 by day, and 110 in the last hour.
        app.heart = (0 until 20 * 24 * 60).map { back ->
            val at = app.time - back * minute
            val bpm = when {
                back < 60               -> 110.0
                minuteOfDay(at) < 6 * 60 -> 55.0
                else                    -> 60.0
            }
            PulsePoint(at, bpm, minute)
        }.sortedBy { it.time }

        engine.before(paused = false)

        val situation = assertNotNull(engine.state().now?.situation)
        assertEquals(14400, situation.steps3h)
        assertEquals(8 * 14400, situation.steps24h)
        // The steps explain the heart rate of the last hour: no effort on top of them.
        assertEquals(0, situation.effortMinutes)
        assertEquals(0.0, assertNotNull(situation.restingPulse), 0.0001)
        assertTrue(engine.state().hasSteps)
        assertTrue(engine.state().hasPulse)
    }

    @Test
    fun stepsThatComeInALittleLateAreStillCounted() = runTest {
        val late = app.time - 10 * minute
        engine.before(paused = false)

        // Five minutes later the watch brings a row with an older time.
        app.time += 5 * minute
        app.steps = listOf(StepRow(late, 100, 300, 400, 500))
        engine.before(paused = false)

        // Three hours after that row there is a new one: together they hold the steps of six hours.
        app.time = late + 3 * hour
        app.steps = app.steps + StepRow(app.time, 100, 300, 600, 1000)
        engine.before(paused = false)

        assertEquals(1500, engine.state().now?.situation?.steps24h)
    }

    @Test
    fun theHeartRateOfTheLastNightCanComeInLate() = runTest {
        // A reading every minute in the 14 nights before the last one: 55 beats.
        val nightsBefore = (1..14).flatMap { back -> (0 until 360).map { PulsePoint(saturday - back * day + it * minute, 55.0, minute) } }
        app.heart = nightsBefore.sortedBy { it.time }
        engine.before(paused = false)
        assertNull(engine.state().now?.situation?.restingPulse)

        // The watch brings the last night later: 60 beats.
        app.heart = (nightsBefore + (0 until 360).map { PulsePoint(saturday + it * minute, 60.0, minute) }).sortedBy { it.time }
        app.time += 5 * minute
        engine.before(paused = false)

        assertEquals(5.0, assertNotNull(engine.state().now?.situation?.restingPulse), 0.0001)
    }
}
