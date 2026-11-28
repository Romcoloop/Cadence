package app.aaps.plugins.aps.openAPSAutoISF.basalCheck

import app.aaps.plugins.aps.openAPSAutoISF.mealDose.GlucosePoint
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BasalCheckRulesTest {

    private val minute = BasalCheckRules.MINUTE_MS
    private val hour = BasalCheckRules.HOUR_MS
    private val day = BasalCheckRules.DAY_MS

    /** Midnight of day 100. The tests take UTC as the time zone of the phone. */
    private val midnight = 100 * day
    private val now = midnight + 12 * hour

    private fun hourOfDay(time: Long): Int = ((time / hour) % 24).toInt()

    /** Start of the hour [hourOfDay] of the night [nightsAgo] nights before day 100. */
    private fun at(hourOfDay: Int, nightsAgo: Int = 0): Long = midnight - nightsAgo * day + hourOfDay * hour

    /** Readings every [stepMinutes] from [from] to [to], on a straight line from [first] to [last] mg/dl. */
    private fun line(from: Long, to: Long, first: Double, last: Double, stepMinutes: Int = 5): List<GlucosePoint> {
        val points = mutableListOf<GlucosePoint>()
        var time = from
        while (time < to) {
            points += GlucosePoint(time, first + (last - first) * (time - from) / (to - from))
            time += stepMinutes * minute
        }
        return points
    }

    private fun insulin(
        iobStart: Double = 0.0,
        iobEnd: Double = 0.0,
        bolusIobStart: Double = 0.0,
        aboveProfile: Double = 0.0,
        isf: Double = 45.0,
        basalThen: List<Double> = listOf(0.8, 0.8, 0.8, 0.8)
    ) = HourInsulin(iobStart, iobEnd, bolusIobStart, aboveProfile, isf, basalThen)

    private fun sample(nightsAgo: Int, needRate: Double, hourOfDay: Int = 2) = BasalSample(at(hourOfDay, nightsAgo), needRate)

    private fun assertRate(expected: Double, actual: Double?) {
        assertNotNull(actual)
        assertTrue(abs(expected - actual) < 0.0001, "expected $expected but was $actual")
    }

    // ---- which hours are quiet

    @Test
    fun aQuietHourGivesTheChangeOfGlucose() {
        val start = at(3)
        val verdict = BasalCheckRules.verdict(start, line(start - hour, start + 2 * hour, 100.0, 136.0), emptyList(), emptyList())

        assertIs<HourVerdict.Quiet>(verdict)
        assertTrue(abs(verdict.driftMgdl - 12.0) < 0.01, "drift was ${verdict.driftMgdl}")
    }

    @Test
    fun aBolusOfAnyKindUpToThreeHoursBeforeMakesTheHourUnusable() {
        val start = at(3)
        val glucose = line(start, start + hour, 100.0, 100.0)

        val tooClose = BasalCheckRules.verdict(start, glucose, listOf(start - 3 * hour + minute), emptyList())
        val farEnough = BasalCheckRules.verdict(start, glucose, listOf(start - 3 * hour - minute), emptyList())
        val inside = BasalCheckRules.verdict(start, glucose, listOf(start + 20 * minute), emptyList())

        assertEquals(HourVerdict.Skip(HourSkip.Bolus), tooClose)
        assertIs<HourVerdict.Quiet>(farEnough)
        assertEquals(HourVerdict.Skip(HourSkip.Bolus), inside)
    }

    @Test
    fun aBolusAfterTheHourDoesNotCount() {
        val start = at(3)
        val verdict = BasalCheckRules.verdict(start, line(start, start + hour, 100.0, 100.0), listOf(start + hour), emptyList())

        assertIs<HourVerdict.Quiet>(verdict)
    }

    @Test
    fun aMealUpToFourHoursBeforeMakesTheHourUnusable() {
        val start = at(3)
        val glucose = line(start, start + hour, 100.0, 100.0)

        val tooClose = BasalCheckRules.verdict(start, glucose, emptyList(), listOf(start - 4 * hour + minute))
        val farEnough = BasalCheckRules.verdict(start, glucose, emptyList(), listOf(start - 4 * hour - minute))

        assertEquals(HourVerdict.Skip(HourSkip.Carbs), tooClose)
        assertIs<HourVerdict.Quiet>(farEnough)
    }

    @Test
    fun theHoursAfterALowAreNotUsed() {
        val start = at(3)
        val glucose = listOf(GlucosePoint(start - 2 * hour, 65.0)) + line(start, start + hour, 90.0, 110.0)

        assertEquals(HourVerdict.Skip(HourSkip.AfterLow), BasalCheckRules.verdict(start, glucose, emptyList(), emptyList()))
        // Three hours later it is over.
        val later = start + 2 * hour
        assertIs<HourVerdict.Quiet>(BasalCheckRules.verdict(later, glucose + line(later, later + hour, 100.0, 100.0), emptyList(), emptyList()))
    }

    @Test
    fun aLowInAnHourWithNoBolusAndNoMealIsReported() {
        val start = at(3)
        val glucose = line(start, start + 30 * minute, 80.0, 62.0) + line(start + 30 * minute, start + hour, 62.0, 75.0)

        val verdict = BasalCheckRules.verdict(start, glucose, emptyList(), emptyList())

        assertIs<HourVerdict.Low>(verdict)
        assertTrue(verdict.mgdl < 63.0, "lowest was ${verdict.mgdl}")
        // The time of the first reading below 3.9 mmol/l, not of the lowest one.
        assertEquals(start + 20 * minute, verdict.time)
    }

    @Test
    fun aLowAfterABolusIsNotALowOnBasal() {
        val start = at(3)
        val glucose = line(start, start + hour, 80.0, 60.0)

        assertEquals(HourVerdict.Skip(HourSkip.Bolus), BasalCheckRules.verdict(start, glucose, listOf(start - hour), emptyList()))
    }

    @Test
    fun anHourWithTooFewReadingsOrAGapIsNotUsed() {
        val start = at(3)
        val few = line(start, start + hour, 100.0, 100.0, stepMinutes = 10)
        val gap = line(start, start + 20 * minute, 100.0, 100.0) + line(start + 40 * minute, start + hour, 100.0, 100.0, stepMinutes = 2)
        val lateStart = line(start + 20 * minute, start + hour, 100.0, 100.0, stepMinutes = 2)
        val earlyEnd = line(start, start + 40 * minute, 100.0, 100.0, stepMinutes = 2)

        for (glucose in listOf(few, gap, lateStart, earlyEnd, emptyList()))
            assertEquals(HourVerdict.Skip(HourSkip.NoData), BasalCheckRules.verdict(start, glucose, emptyList(), emptyList()))
    }

    @Test
    fun tenReadingsInTheHourAreEnoughAndNineAreNot() {
        val start = at(3)
        val ten = line(start, start + hour, 100.0, 100.0, stepMinutes = 6)
        val nine = line(start, start + hour, 100.0, 100.0, stepMinutes = 7)

        assertEquals(10, ten.size)
        assertEquals(9, nine.size)
        assertIs<HourVerdict.Quiet>(BasalCheckRules.verdict(start, ten, emptyList(), emptyList()))
        assertEquals(HourVerdict.Skip(HourSkip.NoData), BasalCheckRules.verdict(start, nine, emptyList(), emptyList()))
    }

    @Test
    fun aSensorWithAReadingEveryMinuteWorksToo() {
        val start = at(3)
        val verdict = BasalCheckRules.verdict(start, line(start, start + hour, 100.0, 109.0, stepMinutes = 1), emptyList(), emptyList())

        assertIs<HourVerdict.Quiet>(verdict)
        assertTrue(abs(verdict.driftMgdl - 9.0) < 0.01)
    }

    @Test
    fun aChangeTooFastForBasalIsNotUsed() {
        val start = at(3)

        assertEquals(HourVerdict.Skip(HourSkip.TooSteep), BasalCheckRules.verdict(start, line(start, start + hour, 100.0, 150.0), emptyList(), emptyList()))
        assertEquals(HourVerdict.Skip(HourSkip.TooSteep), BasalCheckRules.verdict(start, line(start, start + hour, 160.0, 110.0), emptyList(), emptyList()))
    }

    @Test
    fun oneOddReadingAtTheEndDoesNotMakeTheChange() {
        val start = at(3)
        val glucose = line(start, start + 55 * minute, 100.0, 100.0) + GlucosePoint(start + 55 * minute, 112.0)

        val verdict = BasalCheckRules.verdict(start, glucose, emptyList(), emptyList())

        assertIs<HourVerdict.Quiet>(verdict)
        // Last minus first would say 12 in 55 minutes. The line through all readings says less than half of that.
        assertTrue(verdict.driftMgdl > 0.0 && verdict.driftMgdl < 6.5, "drift was ${verdict.driftMgdl}")
    }

    // ---- what the basal was short of

    @Test
    fun theNeedIsTheChangeOfGlucoseOverTheIsf() {
        assertRate(0.4, BasalCheckRules.need(18.0, insulin(isf = 45.0)))
        assertRate(-0.4, BasalCheckRules.need(-18.0, insulin(isf = 45.0)))
    }

    @Test
    fun insulinThatWorkedOnTopOfTheProfileIsPartOfTheNeed() {
        // Level glucose, but only because the loop gave 0.10 U above the profile and 0.05 U of IOB was used up.
        assertRate(0.15, BasalCheckRules.need(0.0, insulin(iobStart = 0.30, iobEnd = 0.25, aboveProfile = 0.10)))
    }

    @Test
    fun aLoopThatHeldBasalBackShowsThatTheProfileIsTooHigh() {
        // Level glucose with 0.20 U less than the profile, and IOB went from -0.10 to -0.25.
        assertRate(-0.05, BasalCheckRules.need(0.0, insulin(iobStart = -0.10, iobEnd = -0.25, aboveProfile = -0.20)))
    }

    @Test
    fun noNeedWithoutAnIsf() {
        assertNull(BasalCheckRules.need(10.0, insulin(isf = 0.0)))
    }

    @Test
    fun bolusIobMayBeAQuarterOfOneHourOfBasal() {
        assertTrue(BasalCheckRules.bolusIobSmall(insulin(bolusIobStart = 0.20)))
        assertFalse(BasalCheckRules.bolusIobSmall(insulin(bolusIobStart = 0.21)))
        // The basal of the hour itself counts: the last value.
        assertFalse(BasalCheckRules.bolusIobSmall(insulin(bolusIobStart = 0.20, basalThen = listOf(1.0, 1.0, 1.0, 0.4))))
        assertFalse(BasalCheckRules.bolusIobSmall(insulin(bolusIobStart = 0.0, basalThen = emptyList())))
    }

    @Test
    fun allIobMayBeHalfAnHourOfBasalAboveOrBelowZero() {
        // Half an hour of 0.80 U/h is 0.40 U.
        assertTrue(BasalCheckRules.loopWasQuiet(insulin(iobStart = 0.40)))
        assertFalse(BasalCheckRules.loopWasQuiet(insulin(iobStart = 0.41)))
        assertTrue(BasalCheckRules.loopWasQuiet(insulin(iobStart = -0.40)))
        assertFalse(BasalCheckRules.loopWasQuiet(insulin(iobStart = -0.41)))
        // The basal of the hour itself counts: the last value.
        assertFalse(BasalCheckRules.loopWasQuiet(insulin(iobStart = 0.40, basalThen = listOf(1.0, 1.0, 1.0, 0.4))))
        assertFalse(BasalCheckRules.loopWasQuiet(insulin(iobStart = 0.0, basalThen = emptyList())))
    }

    @Test
    fun forALowOnlyInsulinOnTopOfTheProfileCounts() {
        assertTrue(BasalCheckRules.noExtraInsulin(insulin(iobStart = 0.40)))
        assertFalse(BasalCheckRules.noExtraInsulin(insulin(iobStart = 0.41)))
        // The loop held basal back and glucose still went low: that is a low on basal.
        assertTrue(BasalCheckRules.noExtraInsulin(insulin(iobStart = -2.0)))
        assertFalse(BasalCheckRules.noExtraInsulin(insulin(iobStart = 0.0, basalThen = emptyList())))
    }

    @Test
    fun hoursWithAnotherBasalThanNowAreNotUsed() {
        val same = listOf(0.8, 0.8, 0.9, 0.9)

        assertTrue(BasalCheckRules.basalAsNow(insulin(basalThen = same), same))
        assertTrue(BasalCheckRules.basalAsNow(insulin(basalThen = listOf(0.8, 0.8, 0.9, 0.9000001)), same))
        assertFalse(BasalCheckRules.basalAsNow(insulin(basalThen = listOf(0.8, 0.85, 0.9, 0.9)), same))
        assertFalse(BasalCheckRules.basalAsNow(insulin(basalThen = listOf(0.8, 0.8, 0.9)), same))
    }

    // ---- the suggestion for one hour

    @Test
    fun twoNightsThatNeededMoreRaiseByHalfOfTheSmallerNeed() {
        val row = BasalCheckRules.row(2, 0.80, listOf(sample(1, 0.20), sample(2, 0.10)), null)

        assertEquals(BasalVerdict.Raise, row.verdict)
        assertRate(0.85, row.suggested)
    }

    @Test
    fun aRaiseIsTenPercentAtMost() {
        val row = BasalCheckRules.row(2, 0.80, listOf(sample(1, 0.50), sample(2, 0.40)), null)

        assertEquals(BasalVerdict.Raise, row.verdict)
        assertRate(0.88, row.suggested)
    }

    @Test
    fun twoNightsThatNeededLessLowerByHalfOfTheSmallerNeed() {
        val row = BasalCheckRules.row(2, 0.80, listOf(sample(1, -0.30), sample(2, -0.10)), null)

        assertEquals(BasalVerdict.Lower, row.verdict)
        assertRate(0.75, row.suggested)
    }

    @Test
    fun aLoweringIsTwentyPercentAtMost() {
        val row = BasalCheckRules.row(2, 0.80, listOf(sample(1, -0.80), sample(2, -0.60)), null)

        assertEquals(BasalVerdict.Lower, row.verdict)
        assertRate(0.64, row.suggested)
    }

    @Test
    fun nightsThatDoNotAgreeSuggestNothing() {
        val opposite = BasalCheckRules.row(2, 0.80, listOf(sample(1, 0.10), sample(2, -0.10)), null)
        val oneFits = BasalCheckRules.row(2, 0.80, listOf(sample(1, 0.10), sample(2, 0.01)), null)

        assertEquals(BasalVerdict.NightsDiffer, opposite.verdict)
        assertNull(opposite.suggested)
        assertEquals(BasalVerdict.NightsDiffer, oneFits.verdict)
        assertNull(oneFits.suggested)
    }

    @Test
    fun smallNeedsOnBothNightsMeanTheBasalFits() {
        // 5 % of 0.80 is 0.04.
        val row = BasalCheckRules.row(2, 0.80, listOf(sample(1, 0.035), sample(2, -0.03)), null)

        assertEquals(BasalVerdict.Fits, row.verdict)
        assertNull(row.suggested)
    }

    @Test
    fun oneNightIsNotEnough() {
        val row = BasalCheckRules.row(2, 0.80, listOf(sample(1, 0.30)), null)

        assertEquals(BasalVerdict.TooFewNights, row.verdict)
        assertNull(row.suggested)
        assertEquals(1, row.samples.size)
    }

    @Test
    fun aLowOnBasalComesFirstAndOneNightIsEnoughForIt() {
        val low = BasalLow(at(4, 1), at(4, 1) + 20 * minute, 62.0)

        val withRaise = BasalCheckRules.row(2, 0.80, listOf(sample(1, 0.20), sample(2, 0.10)), low)
        val alone = BasalCheckRules.row(2, 0.80, emptyList(), low)

        for (row in listOf(withRaise, alone)) {
            assertEquals(BasalVerdict.LowOnBasal, row.verdict)
            assertRate(0.72, row.suggested)
            assertEquals(low, row.low)
        }
    }

    @Test
    fun aChangeSmallerThanOneStepOfThePumpIsNoSuggestion() {
        val row = BasalCheckRules.row(2, 0.10, listOf(sample(1, 0.008), sample(2, 0.006)), null)

        assertEquals(BasalVerdict.Fits, row.verdict)
        assertNull(row.suggested)
    }

    @Test
    fun aBasalOfZeroGetsNoSuggestion() {
        val low = BasalLow(at(4, 1), at(4, 1), 62.0)

        assertNull(BasalCheckRules.row(2, 0.0, listOf(sample(1, 0.2), sample(2, 0.2)), null).suggested)
        assertNull(BasalCheckRules.row(2, 0.0, emptyList(), low).suggested)
    }

    @Test
    fun aSuggestionIsNeverBelowOneStep() {
        val row = BasalCheckRules.row(2, 0.01, listOf(sample(1, -0.5), sample(2, -0.5)), null)

        // 20 % less than 0.01 rounds to 0.01 again: nothing to suggest.
        assertEquals(BasalVerdict.Fits, row.verdict)
    }

    // ---- from quiet hours to the hours of the profile

    /** The same need in the hours [hours] of the nights [nights]. */
    private fun needs(hours: List<Int>, nights: List<Int>, need: Double) = nights.flatMap { night -> hours.map { HourNeed(at(it, night), need) } }

    private val flatBasal = List(24) { 0.80 }

    @Test
    fun theNeedOfAnHourGoesToTheThreeHoursBeforeIt() {
        val rows = BasalCheckRules.rows(needs(listOf(3, 4, 5), listOf(1, 2), 0.30), emptyList(), flatBasal, ::hourOfDay, now)

        assertEquals(24, rows.size)
        // Hour 2 has the hours 3, 4 and 5 behind it, hour 1 has 3 and 4, hour 3 has 4 and 5.
        for (profileHour in listOf(1, 2, 3)) {
            assertEquals(BasalVerdict.Raise, rows[profileHour].verdict, "hour $profileHour")
            assertEquals(2, rows[profileHour].samples.size)
            assertRate(0.30, rows[profileHour].samples[0].needRate)
            assertRate(0.88, rows[profileHour].suggested)
        }
        // Hour 0 has only hour 3 behind it, hour 4 only hour 5: one quiet hour is not enough.
        for (profileHour in listOf(0, 4, 5, 6, 12, 23)) {
            assertEquals(BasalVerdict.TooFewNights, rows[profileHour].verdict, "hour $profileHour")
            assertTrue(rows[profileHour].samples.isEmpty())
        }
    }

    @Test
    fun aSampleIsTheMiddleOfTheNeedsBehindTheHour() {
        val night = listOf(HourNeed(at(3, 1), 0.10), HourNeed(at(4, 1), 0.20), HourNeed(at(5, 1), 0.60))
        val rows = BasalCheckRules.rows(night, emptyList(), flatBasal, ::hourOfDay, now)

        assertRate(0.30, rows[2].samples.single().needRate)
        assertRate(0.15, rows[1].samples.single().needRate)
        assertRate(0.40, rows[3].samples.single().needRate)
    }

    @Test
    fun onlyTheTwoNewestNightsCount() {
        val all = needs(listOf(3, 4, 5), listOf(1, 2), 0.30) + needs(listOf(3, 4, 5), listOf(3, 4, 5), -0.30)
        val rows = BasalCheckRules.rows(all, emptyList(), flatBasal, ::hourOfDay, now)

        assertEquals(BasalVerdict.Raise, rows[2].verdict)
        assertEquals(listOf(at(2, 1), at(2, 2)), rows[2].samples.map { it.hourStart })
    }

    @Test
    fun nightsOlderThanSevenDaysAreNotUsed() {
        val rows = BasalCheckRules.rows(needs(listOf(3, 4, 5), listOf(1, 8), 0.30), emptyList(), flatBasal, ::hourOfDay, now)

        assertEquals(BasalVerdict.TooFewNights, rows[2].verdict)
        assertEquals(1, rows[2].samples.size)
    }

    @Test
    fun theHoursBeforeMidnightGetTheNeedsOfTheHoursAfterIt() {
        val rows = BasalCheckRules.rows(needs(listOf(0, 1), listOf(1, 2), -0.30), emptyList(), flatBasal, ::hourOfDay, now)

        // Hour 23 of the evening before has the hours 0 and 1 behind it.
        assertEquals(BasalVerdict.Lower, rows[23].verdict)
        assertEquals(listOf(at(0, 1) - hour, at(0, 2) - hour), rows[23].samples.map { it.hourStart })
    }

    @Test
    fun eachHourGetsTheBasalOfItsOwn() {
        val basal = List(24) { if (it == 2) 2.0 else 0.80 }
        val rows = BasalCheckRules.rows(needs(listOf(3, 4, 5), listOf(1, 2), 0.30), emptyList(), basal, ::hourOfDay, now)

        // Half of 0.30 is 0.15: below the 10 % limit of 2.00, above that of 0.80.
        assertRate(2.15, rows[2].suggested)
        assertRate(0.88, rows[1].suggested)
    }

    @Test
    fun aLowMarksTheThreeHoursBeforeItForThreeDays() {
        val fresh = BasalLow(at(4, 1), at(4, 1) + 10 * minute, 60.0)
        val old = BasalLow(at(10, 4), at(10, 4) + 10 * minute, 60.0)
        val rows = BasalCheckRules.rows(emptyList(), listOf(old, fresh), flatBasal, ::hourOfDay, now)

        for (profileHour in listOf(1, 2, 3)) {
            assertEquals(BasalVerdict.LowOnBasal, rows[profileHour].verdict, "hour $profileHour")
            assertRate(0.72, rows[profileHour].suggested)
            assertEquals(fresh, rows[profileHour].low)
        }
        for (profileHour in listOf(0, 4, 7, 8, 9)) assertEquals(BasalVerdict.TooFewNights, rows[profileHour].verdict, "hour $profileHour")
    }

    @Test
    fun nothingKnownGivesTwentyFourRowsWithoutASuggestion() {
        val rows = BasalCheckRules.rows(emptyList(), emptyList(), flatBasal, ::hourOfDay, now)

        assertEquals((0..23).toList(), rows.map { it.hour })
        assertTrue(rows.all { it.verdict == BasalVerdict.TooFewNights && it.suggested == null })
    }
}
