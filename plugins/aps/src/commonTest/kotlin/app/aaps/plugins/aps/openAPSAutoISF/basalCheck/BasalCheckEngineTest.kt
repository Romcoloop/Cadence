package app.aaps.plugins.aps.openAPSAutoISF.basalCheck

import app.aaps.plugins.aps.openAPSAutoISF.mealDose.GlucosePoint
import kotlinx.coroutines.test.runTest
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BasalCheckEngineTest {

    private val minute = BasalCheckRules.MINUTE_MS
    private val hour = BasalCheckRules.HOUR_MS
    private val day = BasalCheckRules.DAY_MS

    private val app = FakeBasalCheckPorts()
    private val engine = BasalCheckEngine(app)

    /** Midnight of the day of [FakeBasalCheckPorts.time]. */
    private val midnight = 100 * day

    /** A reading every 5 minutes from [from] to [to]: [mgdlAt] says the glucose for the minutes since [from]. */
    private fun glucose(from: Long, to: Long, mgdlAt: (Long) -> Double): List<GlucosePoint> {
        val points = mutableListOf<GlucosePoint>()
        var time = from
        while (time < to) {
            points += GlucosePoint(time, mgdlAt((time - from) / minute))
            time += 5 * minute
        }
        return points
    }

    /** Ten days of glucose that goes up by [perHour] mg/dl in each hour of the night, and starts again at midnight. */
    private fun risingNights(perHour: Double): List<GlucosePoint> =
        (0..10).flatMap { nightsAgo ->
            val from = midnight - nightsAgo * day
            glucose(from, from + 8 * hour) { 100.0 + perHour * it / 60.0 }
        }

    private fun assertRate(expected: Double, actual: Double?) {
        assertNotNull(actual)
        assertTrue(abs(expected - actual) < 0.0001, "expected $expected but was $actual")
    }

    @Test
    fun withTheSwitchOffNothingIsRead() = runTest {
        app.enabled = false

        val state = engine.check()

        assertFalse(state.enabled)
        assertTrue(state.rows.isEmpty())
        assertEquals(0, app.historyReads)
        assertTrue(app.askedHours.isEmpty())
    }

    @Test
    fun withoutAProfileNothingIsChecked() = runTest {
        app.basal = null

        val state = engine.check()

        assertTrue(state.enabled)
        assertFalse(state.hasProfile)
        assertTrue(state.rows.isEmpty())
        assertEquals(0, app.historyReads)
    }

    @Test
    fun nightsThatGoUpOnBasalAloneRaiseTheHoursBeforeThem() = runTest {
        // 9 mg/dl in each hour with an ISF of 45: every quiet hour was 0.20 U short.
        app.glucose = risingNights(9.0)

        val state = engine.check()

        assertTrue(state.enabled && state.hasProfile)
        assertEquals(24, state.rows.size)
        assertEquals(app.time, state.checkedAt)
        // The hours 0 to 7 of 8 nights are quiet: today and the 7 nights before.
        assertEquals(64, state.quietHours)
        // Hours 0 to 5 have two quiet hours or more behind them, and so have 22 and 23 of the evening before.
        for (profileHour in listOf(22, 23, 0, 1, 2, 3, 4, 5)) {
            val row = state.rows[profileHour]
            assertEquals(BasalVerdict.Raise, row.verdict, "hour $profileHour")
            assertRate(0.20, row.samples[0].needRate)
            // Half of 0.20, but 10 % of 0.80 at most.
            assertRate(0.88, row.suggested)
        }
        for (profileHour in listOf(6, 7, 12, 21)) assertEquals(BasalVerdict.TooFewNights, state.rows[profileHour].verdict, "hour $profileHour")
    }

    @Test
    fun theTwoNewestNightsAreUsed() = runTest {
        app.glucose = risingNights(9.0)

        val row = engine.check().rows[2]

        assertEquals(listOf(midnight + 2 * hour, midnight - day + 2 * hour), row.samples.map { it.hourStart })
    }

    @Test
    fun onlyHoursThatLookQuietAreAskedForIob() = runTest {
        app.glucose = risingNights(9.0)
        // An SMB every two hours, all the time.
        app.bolusTimes = (0..(12 * 12)).map { app.time - it * 2 * hour }

        val state = engine.check()

        assertTrue(app.askedHours.isEmpty())
        assertEquals(0, state.quietHours)
        assertTrue(state.rows.all { it.verdict == BasalVerdict.TooFewNights })
    }

    @Test
    fun aMealInTheEveningTakesTheFirstHoursOfTheNightAway() = runTest {
        app.glucose = risingNights(9.0)
        // A meal with the "Eating" button at 22:30 of every evening, with no bolus.
        app.mealTimes = (0..10).map { midnight - it * day - 90 * minute }

        val state = engine.check()

        // The hours 0, 1 and 2 start less than 4 hours after the meal. 3 to 7 are left, on 8 nights.
        assertEquals(40, state.quietHours)
        assertTrue(app.askedHours.none { app.hourOfDay(it) < 3 })
    }

    @Test
    fun hoursWithTooMuchIobFromBolusesAreNotUsed() = runTest {
        app.glucose = risingNights(9.0)
        app.insulin = { HourInsulin(0.5, 0.4, 0.5, 0.0, 45.0, listOf(0.80, 0.80, 0.80, 0.80)) }

        val state = engine.check()

        assertEquals(0, state.quietHours)
        assertTrue(state.rows.all { it.suggested == null })
    }

    @Test
    fun hoursInWhichTheLoopWasCorrectingAreNotUsed() = runTest {
        app.glucose = risingNights(9.0)
        // No bolus at all, but temp basals left 0.9 U on board: more than half an hour of basal.
        app.insulin = { HourInsulin(0.9, 0.6, 0.0, 0.5, 45.0, listOf(0.80, 0.80, 0.80, 0.80)) }

        val state = engine.check()

        assertEquals(0, state.quietHours)
        assertEquals(64, state.skipped[HourSkip.LoopCorrecting])
        assertTrue(state.rows.all { it.suggested == null })
    }

    @Test
    fun hoursInWhichTheLoopHeldMuchBasalBackAreNotUsedEither() = runTest {
        app.glucose = risingNights(0.0)
        app.insulin = { HourInsulin(-0.9, -0.6, 0.0, -0.5, 45.0, listOf(0.80, 0.80, 0.80, 0.80)) }

        val state = engine.check()

        assertEquals(0, state.quietHours)
        assertEquals(64, state.skipped[HourSkip.LoopCorrecting])
    }

    @Test
    fun theStateSaysWhyHoursWereNotUsed() = runTest {
        app.glucose = risingNights(9.0)
        // An SMB at 23:30 of every evening takes the hours 0, 1 and 2 of each night away.
        app.bolusTimes = (0..10).map { midnight - it * day - 30 * minute }

        val state = engine.check()

        // 7 days and the 12 hours of today.
        assertEquals(180, state.hours)
        // Hours 3 to 7 of 8 nights are quiet.
        assertEquals(40, state.quietHours)
        // Hour 23 of 7 evenings and the hours 0, 1 and 2 of 8 nights have the SMB in or before them.
        assertEquals(31, state.skipped[HourSkip.Bolus])
        // All the other hours have no glucose readings.
        assertEquals(109, state.skipped[HourSkip.NoData])
        assertEquals(state.hours, state.quietHours + state.skipped.values.sum())
    }

    @Test
    fun hoursFromBeforeAChangeOfTheProfileAreNotUsed() = runTest {
        app.glucose = risingNights(9.0)
        // The profile had 0.70 U/h until two days ago.
        val changedAt = midnight - 2 * day + 12 * hour
        app.insulin = { start ->
            val rates = (3 downTo 0).map { if (start - it * hour < changedAt) 0.70 else 0.80 }
            HourInsulin(0.0, 0.0, 0.0, 0.0, 45.0, rates)
        }

        val state = engine.check()

        // Only the two nights after the change are left.
        assertEquals(16, state.quietHours)
        assertEquals(BasalVerdict.Raise, state.rows[2].verdict)
        assertEquals(2, state.rows[2].samples.size)
    }

    @Test
    fun eachHourIsComparedWithItsOwnBasalOfNow() = runTest {
        app.glucose = risingNights(9.0)
        // The basal of now steps up at 03:00, and the profile of the past had the same step.
        app.basal = List(24) { if (it >= 3) 1.00 else 0.80 }
        app.insulin = { start ->
            HourInsulin(0.0, 0.0, 0.0, 0.0, 45.0, (3 downTo 0).map { if (app.hourOfDay(start - it * hour) >= 3) 1.00 else 0.80 })
        }

        val state = engine.check()

        assertEquals(64, state.quietHours)
        assertRate(0.88, state.rows[2].suggested)
        assertRate(1.10, state.rows[3].suggested)
    }

    @Test
    fun anHourWithoutAProfileOfItsTimeIsNotUsed() = runTest {
        app.glucose = risingNights(9.0)
        app.insulin = { null }

        val state = engine.check()

        assertEquals(0, state.quietHours)
        assertTrue(app.askedHours.isNotEmpty())
    }

    @Test
    fun insulinTheLoopGaveOnTopOfTheProfileCountsAsNeed() = runTest {
        // Level glucose, but the loop gave 0.10 U above the profile in every hour.
        app.glucose = risingNights(0.0)
        app.insulin = { HourInsulin(0.0, 0.0, 0.0, 0.10, 45.0, listOf(0.80, 0.80, 0.80, 0.80)) }

        val row = engine.check().rows[2]

        assertEquals(BasalVerdict.Raise, row.verdict)
        assertRate(0.10, row.samples[0].needRate)
        assertRate(0.85, row.suggested)
    }

    @Test
    fun levelNightsMeanTheBasalFits() = runTest {
        app.glucose = risingNights(0.5)

        val row = engine.check().rows[2]

        assertEquals(BasalVerdict.Fits, row.verdict)
        assertNull(row.suggested)
    }

    @Test
    fun aLowOnBasalAloneLowersTheHoursBeforeIt() = runTest {
        // Last night glucose fell from 02:00 on and went below 3.9 mmol/l in the hour from 04:00.
        val night = midnight
        app.glucose = glucose(night, night + 2 * hour) { 100.0 } +
            glucose(night + 2 * hour, night + 5 * hour) { 100.0 - 15.0 * it / 60.0 } +
            glucose(night + 5 * hour, night + 8 * hour) { 55.0 + 10.0 * it / 60.0 }

        val state = engine.check()

        // The hours 1, 2 and 3 are before the hour with the low.
        for (profileHour in listOf(1, 2, 3)) {
            val row = state.rows[profileHour]
            assertEquals(BasalVerdict.LowOnBasal, row.verdict, "hour $profileHour")
            assertRate(0.72, row.suggested)
            assertEquals(night + 4 * hour, row.low?.hourStart)
        }
        assertEquals(BasalVerdict.TooFewNights, state.rows[5].verdict)
        // The three hours after the low are not used: 5, 6 and 7 are no quiet hours.
        assertEquals(4, state.quietHours)
    }

    @Test
    fun aLowAfterTheLoopGaveMuchInsulinIsNotALowOnBasal() = runTest {
        val night = midnight
        app.glucose = glucose(night, night + 8 * hour) { 100.0 - 10.0 * it / 60.0 }
        // No bolus, but temp basals left 0.9 U on board.
        app.insulin = { HourInsulin(0.9, 0.6, 0.0, 0.0, 45.0, listOf(0.80, 0.80, 0.80, 0.80)) }

        val state = engine.check()

        assertTrue(state.rows.none { it.verdict == BasalVerdict.LowOnBasal })
    }

    @Test
    fun aLowWhileTheLoopHeldBasalBackIsStillALowOnBasal() = runTest {
        val night = midnight
        app.glucose = glucose(night, night + 8 * hour) { 100.0 - 10.0 * it / 60.0 }
        app.insulin = { HourInsulin(-0.9, -0.6, 0.0, -0.5, 45.0, listOf(0.80, 0.80, 0.80, 0.80)) }

        val state = engine.check()

        // Glucose is below 3.9 mmol/l from 03:05 on: the hours 0, 1 and 2 are before the hour with the low.
        for (profileHour in listOf(0, 1, 2)) assertEquals(BasalVerdict.LowOnBasal, state.rows[profileHour].verdict, "hour $profileHour")
        // The falling hours before the low are not used as quiet hours: the loop held much basal back.
        assertEquals(0, state.quietHours)
    }

    @Test
    fun aLowWithIobFromABolusIsNotALowOnBasal() = runTest {
        val night = midnight
        app.glucose = glucose(night, night + 8 * hour) { 100.0 - 10.0 * it / 60.0 }
        app.insulin = { HourInsulin(0.6, 0.4, 0.6, 0.0, 45.0, listOf(0.80, 0.80, 0.80, 0.80)) }

        val state = engine.check()

        assertTrue(state.rows.none { it.verdict == BasalVerdict.LowOnBasal })
    }
}
