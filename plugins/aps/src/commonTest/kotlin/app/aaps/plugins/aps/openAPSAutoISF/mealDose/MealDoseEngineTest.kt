package app.aaps.plugins.aps.openAPSAutoISF.mealDose

import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MealDoseEngineTest {

    private val app = FakeMealDosePorts()
    private val engine = MealDoseEngine(app)

    private val belowTarget = GlucoseNow(100.0, 1.0)
    private val atTarget = GlucoseNow(115.0, 2.0)

    private fun lunchBolus(units: Double, automatic: Boolean, size: MealSize = MealSize.Usual) =
        FakeMealDosePorts.Bolus(units, MealType.Lunch, size, automatic)

    // ---- the dose is given at once

    @Test
    fun theDoseIsGivenAtOnceWhenGlucoseAllowsIt() = runTest {
        val result = engine.start(MealType.Lunch, MealSize.Usual)

        assertEquals(MealStart.Given(2.0), result)
        assertEquals(listOf(lunchBolus(2.0, automatic = false)), app.boluses)
        assertEquals("", app.waitingText)
        assertFalse(engine.holdsSmb(app.now()))
        val meal = app.records().single()
        assertEquals(2.0, meal.given)
        assertEquals(app.now(), meal.givenAt)
        assertEquals(2.0, meal.baseDose)
        assertEquals(120.0, meal.startBgMgdl)
        assertEquals(40.0, meal.isfMgdl)
        assertEquals(0.5, meal.iobStart)
        assertNull(meal.result)
    }

    @Test
    fun smbsAreHeldBackUntilTheBolusIsQueued() = runTest {
        engine.start(MealType.Lunch, MealSize.Usual)
        assertEquals(1, app.pausesBegun.size)
        assertEquals(listOf(app.pausesBegun[0] to true), app.pausesEnded)
    }

    @Test
    fun theSizeScalesTheDose() = runTest {
        assertEquals(MealStart.Given(2.6), engine.start(MealType.Lunch, MealSize.More))
        assertEquals(listOf(lunchBolus(2.6, automatic = false, size = MealSize.More)), app.boluses)
        // the meal keeps the dose of a usual meal, so meals can be compared
        assertEquals(2.0, app.records().single().baseDose)
    }

    @Test
    fun theDoseIsNeverAboveMaxBolus() = runTest {
        app.maxBolusUnits = 1.5
        assertEquals(MealStart.Given(1.5), engine.start(MealType.Lunch, MealSize.Usual))
    }

    @Test
    fun aDoseTheUserConfirmsNeedsNoClosedLoop() = runTest {
        app.loopMayBolus = false
        assertEquals(MealStart.Given(2.0), engine.start(MealType.Lunch, MealSize.Usual))
    }

    // ---- the dose waits

    @Test
    fun belowTargetTheDoseWaitsAndTheLoopRunGivesItLater() = runTest {
        app.glucose = belowTarget
        val result = assertIs<MealStart.Waits>(engine.start(MealType.Lunch, MealSize.Usual))

        assertEquals(MealHold.BelowTarget, result.hold)
        assertEquals(app.now() + MealDoseRules.WAIT_MINUTES * MealDoseRules.MINUTE_MS, result.until)
        assertTrue(app.boluses.isEmpty())
        assertTrue(engine.holdsSmb(app.now()))
        assertEquals(0.0, app.records().single().given)

        // still below target at the next loop run
        app.passMinutes(5)
        engine.afterRun(app.now(), activity = false)
        assertTrue(app.boluses.isEmpty())
        assertTrue(engine.holdsSmb(app.now()))

        // glucose is at target now
        app.passMinutes(5)
        app.glucose = atTarget
        engine.afterRun(app.now(), activity = false)
        assertEquals(listOf(lunchBolus(2.0, automatic = true)), app.boluses)
        assertFalse(engine.holdsSmb(app.now()))
        assertEquals(2.0, app.records().single().given)
        assertEquals(app.now(), app.records().single().givenAt)
    }

    @Test
    fun aDoseIsNeverGivenTwice() = runTest {
        app.glucose = belowTarget
        engine.start(MealType.Lunch, MealSize.Usual)
        app.glucose = atTarget
        repeat(5) {
            app.passMinutes(5)
            engine.afterRun(app.now(), activity = false)
            engine.state()
        }
        assertEquals(1, app.boluses.size)
    }

    @Test
    fun theCardShowsAWaitingDoseButDoesNotGiveIt() = runTest {
        app.glucose = belowTarget
        engine.start(MealType.Lunch, MealSize.Usual)
        assertNotNull(engine.state().waiting)
        assertEquals(MealHold.BelowTarget, engine.state().waitingHold)

        // glucose allows the dose now, but only a loop run gives it: no bolus because a screen was opened
        app.glucose = atTarget
        val state = engine.state()
        assertNotNull(state.waiting)
        assertEquals(MealHold.None, state.waitingHold)
        assertTrue(app.boluses.isEmpty())

        engine.afterRun(app.now(), activity = false)
        assertNull(engine.state().waiting)
        assertEquals(listOf(lunchBolus(2.0, automatic = true)), app.boluses)
    }

    @Test
    fun theCardClearsADoseWhoseTimeRanOut() = runTest {
        app.glucose = belowTarget
        engine.start(MealType.Lunch, MealSize.Usual)
        app.passMinutes(MealDoseRules.WAIT_MINUTES + 1)
        assertNull(engine.state().waiting)
        assertEquals("", app.waitingText)
    }

    @Test
    fun fallingGlucoseHoldsTheDose() = runTest {
        app.glucose = GlucoseNow(180.0, -6.0)
        assertEquals(MealHold.Falling, assertIs<MealStart.Waits>(engine.start(MealType.Lunch, MealSize.Usual)).hold)
        app.passMinutes(5)
        app.glucose = GlucoseNow(176.0, 1.0)
        engine.afterRun(app.now(), activity = false)
        assertEquals(1, app.boluses.size)
    }

    @Test
    fun withoutGlucoseTheDoseWaits() = runTest {
        app.glucose = null
        assertEquals(MealHold.NoGlucose, assertIs<MealStart.Waits>(engine.start(MealType.Lunch, MealSize.Usual)).hold)
        assertEquals(0.0, app.records().single().startBgMgdl)
    }

    @Test
    fun aWaitingDoseIsNotGivenWhenTheLoopMayNotBolus() = runTest {
        app.glucose = belowTarget
        engine.start(MealType.Lunch, MealSize.Usual)
        app.loopMayBolus = false
        app.glucose = atTarget
        app.passMinutes(5)
        engine.afterRun(app.now(), activity = false)
        assertTrue(app.boluses.isEmpty())
        assertEquals(MealHold.LoopNotClosed, engine.state().waitingHold)
    }

    @Test
    fun aWaitingDoseIsDroppedWhenItsTimeRunsOut() = runTest {
        app.glucose = belowTarget
        engine.start(MealType.Lunch, MealSize.Usual)

        app.passMinutes(MealDoseRules.WAIT_MINUTES)
        assertTrue(engine.holdsSmb(app.now()))
        app.passMinutes(1)
        // the hold on SMBs ends with the time, before anything clears the store
        assertFalse(engine.holdsSmb(app.now()))

        app.glucose = atTarget
        engine.afterRun(app.now(), activity = false)
        assertTrue(app.boluses.isEmpty())
        assertEquals("", app.waitingText)
        // the meal stays noted, without a dose
        assertEquals(0.0, app.records().single().given)
    }

    @Test
    fun aBusyPumpHoldsTheDose() = runTest {
        app.pumpBusy = true
        assertEquals(MealHold.PumpBusy, assertIs<MealStart.Waits>(engine.start(MealType.Lunch, MealSize.Usual)).hold)
        app.pumpBusy = false
        engine.afterRun(app.now(), activity = false)
        assertEquals(listOf(lunchBolus(2.0, automatic = true)), app.boluses)
    }

    @Test
    fun movementHoldsTheDoseForAWhile() = runTest {
        engine.afterRun(app.now(), activity = true)
        app.passMinutes(2)
        assertEquals(MealHold.Moving, assertIs<MealStart.Waits>(engine.start(MealType.Lunch, MealSize.Usual)).hold)

        app.passMinutes(MealDoseRules.ACTIVITY_HOLD_MINUTES)
        engine.afterRun(app.now(), activity = false)
        assertEquals(1, app.boluses.size)
    }

    @Test
    fun theUserCanCancelAWaitingDose() = runTest {
        app.glucose = belowTarget
        engine.start(MealType.Lunch, MealSize.Usual)

        assertTrue(engine.cancelWaiting())
        assertFalse(engine.holdsSmb(app.now()))
        assertTrue(app.records().isEmpty())
        app.glucose = atTarget
        engine.afterRun(app.now(), activity = false)
        assertTrue(app.boluses.isEmpty())
        // nothing waits: nothing to cancel, and a new meal can be started at once
        assertFalse(engine.cancelWaiting())
        assertIs<MealStart.Given>(engine.start(MealType.Lunch, MealSize.Usual))
    }

    @Test
    fun switchingOffDropsAWaitingDoseForGood() = runTest {
        app.glucose = belowTarget
        engine.start(MealType.Lunch, MealSize.Usual)

        app.enabled = false
        assertFalse(engine.holdsSmb(app.now()))
        engine.afterRun(app.now(), activity = false)
        app.enabled = true
        app.glucose = atTarget
        engine.afterRun(app.now(), activity = false)
        assertTrue(app.boluses.isEmpty())
    }

    @Test
    fun aClockSetBackEndsAWaitingDose() = runTest {
        app.glucose = belowTarget
        engine.start(MealType.Lunch, MealSize.Usual)

        app.time -= 24 * 60 * MealDoseRules.MINUTE_MS
        assertFalse(engine.holdsSmb(app.now()))
        app.glucose = atTarget
        engine.afterRun(app.now(), activity = false)
        assertTrue(app.boluses.isEmpty())
        assertEquals("", app.waitingText)
    }

    @Test
    fun aStoredDoseThatWaitsLongerThanAllowedIsNoDose() = runTest {
        // as if the text came from somewhere else: it would wait for a day
        app.waitingText = MealDoseCodec.encodeWaiting(
            WaitingDose(MealType.Lunch, MealSize.Usual, 8.0, app.now(), app.now() + 24 * 60 * MealDoseRules.MINUTE_MS)
        )
        assertFalse(engine.holdsSmb(app.now()))
        engine.afterRun(app.now(), activity = false)
        assertTrue(app.boluses.isEmpty())
        assertEquals("", app.waitingText)
    }

    @Test
    fun aStoredDoseThatCannotBeReadIsNoDose() = runTest {
        app.waitingText = "garbage"
        assertFalse(engine.holdsSmb(app.now()))
        engine.afterRun(app.now(), activity = false)
        assertTrue(app.boluses.isEmpty())
        assertEquals("", app.waitingText)
    }

    // ---- refusals

    @Test
    fun nothingHappensWhileSwitchedOff() = runTest {
        app.enabled = false
        assertEquals(MealRefusal.Off, engine.preview(MealType.Lunch, MealSize.Usual).refusal)
        assertEquals(MealRefusal.Off, assertIs<MealStart.Refused>(engine.start(MealType.Lunch, MealSize.Usual)).refusal)
        assertTrue(app.boluses.isEmpty())
        assertTrue(app.records().isEmpty())
        assertFalse(engine.state().enabled)
    }

    @Test
    fun aSecondMealIsRefusedForAWhile() = runTest {
        engine.start(MealType.Lunch, MealSize.Usual)
        app.passMinutes(12)

        val refused = assertIs<MealStart.Refused>(engine.start(MealType.Lunch, MealSize.Usual))
        assertEquals(MealRefusal.TooSoon, refused.refusal)
        assertEquals(12, refused.minutesSinceLastMeal)
        assertEquals(1, app.boluses.size)
        assertEquals(1, app.records().size)

        app.passMinutes(MealDoseRules.MINUTES_BETWEEN_MEALS - 12)
        assertIs<MealStart.Given>(engine.start(MealType.Dinner, MealSize.Usual))
        assertEquals(2, app.boluses.size)
    }

    @Test
    fun aSecondMealIsRefusedWhileADoseWaits() = runTest {
        app.glucose = belowTarget
        engine.start(MealType.Lunch, MealSize.Usual)
        assertEquals(MealRefusal.DoseWaits, engine.preview(MealType.Dinner, MealSize.Usual).refusal)
        assertEquals(MealRefusal.DoseWaits, assertIs<MealStart.Refused>(engine.start(MealType.Dinner, MealSize.Usual)).refusal)
        assertEquals(1, app.records().size)
    }

    @Test
    fun aMealWithoutADoseIsOnlyNoted() = runTest {
        assertEquals(MealStart.Noted, engine.start(MealType.Breakfast, MealSize.Usual))
        assertTrue(app.boluses.isEmpty())
        assertFalse(engine.holdsSmb(app.now()))
        val meal = app.records().single()
        assertEquals(MealType.Breakfast, meal.type)
        assertEquals(0.0, meal.baseDose)
        assertEquals(0.0, meal.given)
    }

    @Test
    fun thePreviewChangesNothing() = runTest {
        app.glucose = belowTarget
        val preview = engine.preview(MealType.Lunch, MealSize.Less)
        assertEquals(1.4, preview.units)
        assertNull(preview.refusal)
        assertEquals(MealHold.BelowTarget, preview.hold)
        assertEquals(100.0, preview.bgMgdl)
        assertEquals(0.5, preview.iob)
        assertTrue(app.boluses.isEmpty())
        assertTrue(app.records().isEmpty())
        assertEquals("", app.waitingText)
        assertFalse(engine.holdsSmb(app.now()))
    }

    // ---- the bolus fails

    @Test
    fun aBolusAapsRefusesIsReportedAndNotTriedAgain() = runTest {
        app.refuseWith = "Pump disconnected"
        assertEquals(MealStart.Failed("Pump disconnected"), engine.start(MealType.Lunch, MealSize.Usual))

        assertEquals("", app.waitingText)
        // the pause on SMBs ends at once: no bolus is coming
        assertEquals(listOf(app.pausesBegun.single() to false), app.pausesEnded)
        assertEquals("Pump disconnected", engine.state().failure)

        app.refuseWith = null
        app.passMinutes(5)
        engine.afterRun(app.now(), activity = false)
        assertTrue(app.boluses.isEmpty())

        // the meal was dropped, so the user can tap again when the cause is gone
        assertTrue(app.records().isEmpty())
        assertEquals(MealStart.Given(2.0), engine.start(MealType.Lunch, MealSize.Usual))
        assertNull(engine.state().failure)
    }

    @Test
    fun aWaitedDoseThatIsRefusedIsNotTriedAgainAndItsMealStays() = runTest {
        app.glucose = belowTarget
        engine.start(MealType.Lunch, MealSize.Usual)
        app.refuseWith = "Loop suspended"
        app.glucose = atTarget
        app.passMinutes(5)
        engine.afterRun(app.now(), activity = false)

        assertEquals("", app.waitingText)
        assertFalse(engine.holdsSmb(app.now()))
        assertEquals(0.0, app.records().single().given)
        assertEquals(0L, app.records().single().givenAt)
        assertEquals("Loop suspended", engine.state().failure)

        app.refuseWith = null
        app.passMinutes(5)
        engine.afterRun(app.now(), activity = false)
        assertTrue(app.boluses.isEmpty())
    }

    @Test
    fun aBolusThePumpFailsLaterIsMarkedAsNotGiven() = runTest {
        engine.start(MealType.Lunch, MealSize.Usual)
        assertEquals(2.0, app.records().single().given)

        assertNotNull(app.lastOnRefused).invoke("Pump error")
        engine.afterRun(app.now(), activity = false)
        assertEquals(0.0, app.records().single().given)
        assertEquals("Pump error", engine.state().failure)
        // the next meal clears the message
        app.passMinutes(MealDoseRules.MINUTES_BETWEEN_MEALS)
        engine.start(MealType.Dinner, MealSize.Usual)
        assertNull(engine.state().failure)
    }

    @Test
    fun aFaultAtTheFirstCheckKeepsTheDoseWaiting() = runTest {
        app.targetFails = true
        val result = assertIs<MealStart.Waits>(engine.start(MealType.Lunch, MealSize.Usual))
        assertEquals(MealHold.NoGlucose, result.hold)
        assertTrue(app.boluses.isEmpty())
        assertTrue(engine.holdsSmb(app.now()))
        // the card still loads
        assertEquals(MealHold.NoGlucose, engine.state().waitingHold)

        app.targetFails = false
        engine.afterRun(app.now(), activity = false)
        assertEquals(listOf(lunchBolus(2.0, automatic = true)), app.boluses)
    }

    @Test
    fun aConfirmedDoseIsGivenEvenWhenTheScreenIsClosedMeanwhile() = runTest {
        var job: Job? = null
        // the user confirms and leaves the screen at once: the caller is cancelled half way
        app.whileStarting = { job?.cancel() }
        job = launch { engine.start(MealType.Lunch, MealSize.Usual) }
        job.join()

        assertTrue(job.isCancelled)
        assertEquals(listOf(lunchBolus(2.0, automatic = false)), app.boluses)
        assertEquals(2.0, app.records().single().given)
        assertEquals("", app.waitingText)
    }

    // ---- nothing here may stop the loop

    @Test
    fun aFaultInTheCheckAfterALoopRunIsCaught() = runTest {
        app.glucose = belowTarget
        engine.start(MealType.Lunch, MealSize.Usual)
        app.glucoseFails = true
        engine.afterRun(app.now(), activity = false)
        assertTrue(app.errors.isNotEmpty())
        assertTrue(app.boluses.isEmpty())
    }

    @Test
    fun aBrokenStoreDoesNotHoldSmbsBack() = runTest {
        app.glucose = belowTarget
        engine.start(MealType.Lunch, MealSize.Usual)
        app.storeFails = true
        assertFalse(engine.holdsSmb(app.now()))
        engine.afterRun(app.now(), activity = false)
        assertTrue(app.boluses.isEmpty())
    }

    // ---- the result of a meal

    @Test
    fun theResultIsWorkedOutOnceWhenTheTimeOfTheMealIsOver() = runTest {
        engine.start(MealType.Lunch, MealSize.Usual)

        app.passMinutes(MealDoseRules.MEAL_MINUTES - 1)
        engine.afterRun(app.now(), activity = false)
        assertNull(app.records().single().result)
        assertEquals(0, app.historyReads)

        app.passMinutes(1)
        app.insulin = 6.0
        app.iobNow = 1.0
        app.glucoseValue = 120.0
        engine.afterRun(app.now(), activity = false)
        val result = assertNotNull(app.records().single().result)
        assertEquals(MealExclusion.None, result.exclusion)
        // 6.0 given + 0.5 IOB at the start - 1.0 IOB at the end, glucose ended where it started
        assertEquals(5.5, result.needUnits, 1e-9)
        assertEquals(120.0, result.peakMgdl)

        engine.afterRun(app.now(), activity = false)
        assertEquals(1, app.historyReads)
        assertEquals(result, engine.state().meals.first { it.type == MealType.Lunch }.last?.result)
    }

    @Test
    fun theCardGetsTheTypicalRiseOfAFinishedMeal() = runTest {
        assertNull(engine.state().meals.first { it.type == MealType.Lunch }.rise)
        engine.start(MealType.Lunch, MealSize.Usual)
        assertNull(engine.state().meals.first { it.type == MealType.Lunch }.rise)

        app.passMinutes(MealDoseRules.MEAL_MINUTES)
        app.insulin = 6.0
        app.iobNow = 1.0
        engine.afterRun(app.now(), activity = false)

        val record = app.records().single()
        val rise = assertNotNull(engine.state().meals.first { it.type == MealType.Lunch }.rise)
        assertEquals(assertNotNull(MealDoseRules.rise(record)), rise.riseMgdl, 1e-9)
        assertEquals(assertNotNull(record.result?.peakMinutes), rise.minutes)
        assertEquals(1, rise.meals)
        // the other meals have none
        assertNull(engine.state().meals.first { it.type == MealType.Dinner }.rise)
    }

    @Test
    fun movementInTheTimeOfAMealExcludesIt() = runTest {
        engine.start(MealType.Lunch, MealSize.Usual)
        app.passMinutes(60)
        engine.afterRun(app.now(), activity = true)
        assertTrue(app.records().single().activity)

        app.passMinutes(MealDoseRules.MEAL_MINUTES)
        engine.afterRun(app.now(), activity = false)
        assertEquals(MealExclusion.Activity, app.records().single().result?.exclusion)
    }

    @Test
    fun movementAfterTheTimeOfAMealDoesNotCount() = runTest {
        engine.start(MealType.Lunch, MealSize.Usual)
        app.passMinutes(MealDoseRules.MEAL_MINUTES + 5)
        engine.afterRun(app.now(), activity = true)
        assertEquals(MealExclusion.None, app.records().single().result?.exclusion)
    }

    @Test
    fun aSecondMealInTheTimeOfTheFirstExcludesTheFirst() = runTest {
        engine.start(MealType.Lunch, MealSize.Usual)
        app.passMinutes(120)
        engine.start(MealType.Dinner, MealSize.Usual)
        app.passMinutes(MealDoseRules.MEAL_MINUTES)
        engine.afterRun(app.now(), activity = false)

        val (lunch, dinner) = app.records()
        assertEquals(MealExclusion.NextMeal, lunch.result?.exclusion)
        assertEquals(MealExclusion.None, dinner.result?.exclusion)
    }

    @Test
    fun aMealWhoseHistoryCannotBeReadIsClosedAsNotUsable() = runTest {
        engine.start(MealType.Lunch, MealSize.Usual)
        app.passMinutes(MealDoseRules.MEAL_MINUTES)
        app.historyFails = true
        engine.afterRun(app.now(), activity = false)
        assertEquals(MealExclusion.NoData, app.records().single().result?.exclusion)

        app.historyFails = false
        engine.afterRun(app.now(), activity = false)
        assertEquals(1, app.historyReads)
    }

    @Test
    fun onlyTheNewestMealsAreKept() = runTest {
        repeat(MealDoseRules.MAX_RECORDS + 3) {
            engine.start(MealType.Breakfast, MealSize.Usual)
            app.passMinutes(MealDoseRules.MEAL_MINUTES)
        }
        assertEquals(MealDoseRules.MAX_RECORDS, app.records().size)
        assertEquals(app.now() - MealDoseRules.MEAL_MINUTES * MealDoseRules.MINUTE_MS, app.records().last().start)
    }

    // ---- suggestions

    /** Five finished usual lunches that needed 6 U each, with the dose of now. */
    private fun fiveLunches() {
        val day = 24 * 60 * MealDoseRules.MINUTE_MS
        app.mealsText = MealDoseCodec.encodeRecords(
            (1..5).map { daysAgo ->
                MealRecord(
                    start = app.now() - daysAgo * day, type = MealType.Lunch, size = MealSize.Usual, baseDose = 2.0, given = 2.0,
                    givenAt = app.now() - daysAgo * day, startBgMgdl = 110.0, isfMgdl = 40.0, iobStart = 0.0,
                    result = MealResult(MealExclusion.None, 6.0, 6.0, 180.0, 90.0, 115.0)
                )
            }
        )
    }

    @Test
    fun aSuggestionIsShownAndOnlyApplyChangesTheDose() = runTest {
        fiveLunches()
        val suggestion = assertNotNull(engine.state().meals.first { it.type == MealType.Lunch }.learning.suggestion)
        assertEquals(2.2, suggestion.suggested)
        assertEquals(2.0, app.doses[DoseSlot.Lunch])

        assertTrue(engine.apply(suggestion))
        assertEquals(2.2, app.doses[DoseSlot.Lunch])
        val lunch = engine.state().meals.first { it.type == MealType.Lunch }
        assertEquals(2.2, lunch.dose)
        assertEquals(2.0, lunch.undoTo)
        // the next raise needs meals with the new dose first
        assertNull(lunch.learning.suggestion)
    }

    @Test
    fun theDoseBeforeApplyCanBePutBack() = runTest {
        fiveLunches()
        engine.apply(assertNotNull(engine.state().meals.first { it.type == MealType.Lunch }.learning.suggestion))

        assertTrue(engine.undo(MealType.Lunch, MealDay.Every))
        assertEquals(2.0, app.doses[DoseSlot.Lunch])
        assertNull(engine.state().meals.first { it.type == MealType.Lunch }.undoTo)
        assertFalse(engine.undo(MealType.Lunch, MealDay.Every))
        assertFalse(engine.undo(MealType.Dinner, MealDay.Every))
    }

    @Test
    fun aSuggestionIsNotAppliedWhenTheDoseChangedMeanwhile() = runTest {
        fiveLunches()
        val suggestion = assertNotNull(engine.state().meals.first { it.type == MealType.Lunch }.learning.suggestion)
        app.doses[DoseSlot.Lunch] = 3.0
        assertFalse(engine.apply(suggestion))
        assertEquals(3.0, app.doses[DoseSlot.Lunch])
        assertEquals("", app.undoText)
    }

    @Test
    fun theCardShowsTheMealOfTheClockAndEveryDose() = runTest {
        app.mealOfTheClock = MealType.Dinner
        val state = engine.state()
        assertTrue(state.enabled)
        assertEquals(MealType.Dinner, state.mealNow)
        assertEquals(10.0, state.maxBolus)
        assertEquals(listOf(MealType.Breakfast, MealType.Lunch, MealType.Dinner), state.meals.map { it.type })
        assertEquals(listOf(0.0, 2.0, 3.0), state.meals.map { it.dose })
        assertNull(state.waiting)
        assertNull(state.failure)
        // days are not kept apart
        assertFalse(state.splitDays)
        assertEquals(MealDay.Every, state.dayNow)
        assertTrue(state.meals.all { it.day == MealDay.Every })
    }

    // ---- work days and days off

    private val hour = 60 * MealDoseRules.MINUTE_MS

    /** The Automation action "Work day" ran [hoursAgo] hours ago. */
    private fun atWork(hoursAgo: Int) {
        app.workDayAt = app.now() - hoursAgo * hour
    }

    @Test
    fun withoutTheSwitchTheKindOfDayChangesNothing() = runTest {
        atWork(hoursAgo = 2)
        assertEquals(MealStart.Given(2.0), engine.start(MealType.Lunch, MealSize.Usual, MealDay.Off))
        assertEquals(MealDay.Every, app.records().single().day)
    }

    @Test
    fun onAWorkDayLunchTakesTheWorkDayDose() = runTest {
        app.splitDays = true
        atWork(hoursAgo = 2)
        assertEquals(MealDay.Work, engine.preview(MealType.Lunch, MealSize.Usual).day)
        assertEquals(MealStart.Given(2.0), engine.start(MealType.Lunch, MealSize.Usual))
        val meal = app.records().single()
        assertEquals(MealDay.Work, meal.day)
        assertEquals(2.0, meal.baseDose)
    }

    @Test
    fun onADayOffLunchTakesTheDayOffDose() = runTest {
        app.splitDays = true
        val preview = engine.preview(MealType.Lunch, MealSize.Usual)
        assertEquals(MealDay.Off, preview.day)
        assertEquals(1.0, preview.units)
        assertEquals(MealStart.Given(1.0), engine.start(MealType.Lunch, MealSize.Usual))
        val meal = app.records().single()
        assertEquals(MealDay.Off, meal.day)
        assertEquals(1.0, meal.baseDose)
    }

    @Test
    fun dinnerAfterWorkIsStillAWorkDay() = runTest {
        app.splitDays = true
        atWork(hoursAgo = 9)
        assertEquals(MealStart.Given(3.0), engine.start(MealType.Dinner, MealSize.Usual))
        assertEquals(MealDay.Work, app.records().single().day)
    }

    @Test
    fun yesterdayAtWorkDoesNotMakeTodayAWorkDay() = runTest {
        app.splitDays = true
        // the first "now" is about 11 hours into its day
        atWork(hoursAgo = 12)
        assertEquals(MealDay.Off, engine.state().dayNow)
        assertEquals(MealStart.Given(1.0), engine.start(MealType.Lunch, MealSize.Usual))
    }

    @Test
    fun aWorkDayFromAClockThatRanAheadDoesNotCount() = runTest {
        app.splitDays = true
        app.workDayAt = app.now() + hour
        assertEquals(MealDay.Off, engine.state().dayNow)
    }

    @Test
    fun breakfastHasOneDoseOnEveryDay() = runTest {
        app.splitDays = true
        app.doses[DoseSlot.Breakfast] = 1.2
        atWork(hoursAgo = 1)
        assertEquals(MealDay.Every, engine.preview(MealType.Breakfast, MealSize.Usual, MealDay.Off).day)
        assertEquals(MealStart.Given(1.2), engine.start(MealType.Breakfast, MealSize.Usual, MealDay.Off))
        assertEquals(MealDay.Every, app.records().single().day)
    }

    @Test
    fun whatTheUserPicksOnTheCardComesBeforeThePhone() = runTest {
        app.splitDays = true
        // no location today, but it is a work day
        assertEquals(2.0, engine.preview(MealType.Lunch, MealSize.Usual, MealDay.Work).units)
        assertEquals(MealStart.Given(2.0), engine.start(MealType.Lunch, MealSize.Usual, MealDay.Work))
        assertEquals(MealDay.Work, app.records().single().day)

        // the phone was at work, but it is a day off
        app.passMinutes(MealDoseRules.MINUTES_BETWEEN_MEALS)
        atWork(hoursAgo = 1)
        assertEquals(MealStart.Given(1.5), engine.start(MealType.Dinner, MealSize.Usual, MealDay.Off))
        assertEquals(MealDay.Off, app.records().last().day)
    }

    @Test
    fun theCardShowsTwoDosesForLunchAndDinner() = runTest {
        app.splitDays = true
        atWork(hoursAgo = 3)
        val state = engine.state()
        assertTrue(state.splitDays)
        assertEquals(MealDay.Work, state.dayNow)
        assertEquals(
            listOf(
                MealType.Breakfast to MealDay.Every,
                MealType.Lunch to MealDay.Work,
                MealType.Lunch to MealDay.Off,
                MealType.Dinner to MealDay.Work,
                MealType.Dinner to MealDay.Off
            ),
            state.meals.map { it.type to it.day }
        )
        assertEquals(listOf(0.0, 2.0, 1.0, 3.0, 1.5), state.meals.map { it.dose })
    }

    /** Five finished usual lunches of [day] that needed [need] U each, with the dose [baseDose]. */
    private fun lunches(day: MealDay, need: Double, baseDose: Double, firstDaysAgo: Int): List<MealRecord> =
        (firstDaysAgo until firstDaysAgo + 5).map { daysAgo ->
            MealRecord(
                start = app.now() - daysAgo * FakeMealDosePorts.DAY_MS, type = MealType.Lunch, size = MealSize.Usual, baseDose = baseDose,
                given = baseDose, givenAt = app.now() - daysAgo * FakeMealDosePorts.DAY_MS, startBgMgdl = 110.0, isfMgdl = 40.0, iobStart = 0.0,
                result = MealResult(MealExclusion.None, need, need, 180.0, 90.0, 115.0), day = day
            )
        }

    @Test
    fun eachKindOfDayLearnsFromItsOwnMeals() = runTest {
        app.splitDays = true
        // work day lunches needed 6 U, lunches on days off only 2 U
        app.mealsText = MealDoseCodec.encodeRecords(lunches(MealDay.Work, 6.0, 2.0, 1) + lunches(MealDay.Off, 2.0, 1.0, 6))
        val rows = engine.state().meals.filter { it.type == MealType.Lunch }

        val work = assertNotNull(rows.first { it.day == MealDay.Work }.learning.suggestion)
        assertEquals(MealDay.Work, work.day)
        assertEquals(2.0, work.current)
        assertEquals(2.2, work.suggested)
        assertEquals(6.0, work.medianNeed, 1e-9)

        val off = assertNotNull(rows.first { it.day == MealDay.Off }.learning.suggestion)
        assertEquals(MealDay.Off, off.day)
        assertEquals(1.0, off.current)
        // aims at 0.6 x 2.0 = 1.2, one step up from 1.0 is 1.1
        assertEquals(1.1, off.suggested)
        assertEquals(2.0, off.medianNeed, 1e-9)
    }

    @Test
    fun mealsFromBeforeTheSwitchAreNotUsedForOneKindOfDay() = runTest {
        app.mealsText = MealDoseCodec.encodeRecords(lunches(MealDay.Every, 6.0, 2.0, 1))
        assertNotNull(engine.state().meals.first { it.type == MealType.Lunch }.learning.suggestion)

        app.splitDays = true
        val rows = engine.state().meals.filter { it.type == MealType.Lunch }
        assertTrue(rows.all { it.learning.usable == 0 && it.learning.suggestion == null })
    }

    @Test
    fun withoutTheSwitchAllMealsOfAKindCountTogether() = runTest {
        app.mealsText = MealDoseCodec.encodeRecords(lunches(MealDay.Work, 6.0, 2.0, 1).take(3) + lunches(MealDay.Off, 6.0, 2.0, 6).take(2))
        assertEquals(5, engine.state().meals.first { it.type == MealType.Lunch }.learning.usable)
    }

    @Test
    fun applyAndUndoChangeTheDoseOfTheirKindOfDay() = runTest {
        app.splitDays = true
        app.mealsText = MealDoseCodec.encodeRecords(lunches(MealDay.Off, 2.0, 1.0, 1))
        val suggestion = assertNotNull(engine.state().meals.first { it.type == MealType.Lunch && it.day == MealDay.Off }.learning.suggestion)

        assertTrue(engine.apply(suggestion))
        assertEquals(1.1, app.doses[DoseSlot.LunchOff])
        assertEquals(2.0, app.doses[DoseSlot.Lunch])
        val rows = engine.state().meals.filter { it.type == MealType.Lunch }
        assertEquals(1.0, rows.first { it.day == MealDay.Off }.undoTo)
        assertNull(rows.first { it.day == MealDay.Work }.undoTo)

        assertFalse(engine.undo(MealType.Lunch, MealDay.Work))
        assertTrue(engine.undo(MealType.Lunch, MealDay.Off))
        assertEquals(1.0, app.doses[DoseSlot.LunchOff])
    }
}
