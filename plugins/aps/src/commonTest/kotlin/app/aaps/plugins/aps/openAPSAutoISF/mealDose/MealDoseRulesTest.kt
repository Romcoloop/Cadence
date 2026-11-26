package app.aaps.plugins.aps.openAPSAutoISF.mealDose

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MealDoseRulesTest {

    private val minute = MealDoseRules.MINUTE_MS
    private val hour = 60 * minute
    private val day = 24 * hour

    /** A finished usual lunch that needed [need] U, [daysAgo] days before day 100. */
    private fun lunch(
        daysAgo: Int,
        need: Double,
        baseDose: Double = 2.0,
        lowest: Double = 90.0,
        size: MealSize = MealSize.Usual,
        exclusion: MealExclusion = MealExclusion.None,
        given: Double = baseDose,
        type: MealType = MealType.Lunch
    ) = MealRecord(
        start = (100 - daysAgo) * day,
        type = type,
        size = size,
        baseDose = baseDose,
        given = given,
        givenAt = if (given > 0.0) (100 - daysAgo) * day else 0L,
        startBgMgdl = 110.0,
        isfMgdl = 40.0,
        iobStart = 0.0,
        result = MealResult(exclusion, need, need, 180.0, lowest, 115.0)
    )

    private fun lunches(count: Int, need: Double, baseDose: Double = 2.0) = (1..count).map { lunch(it, need, baseDose) }

    // ---- the dose for one meal

    @Test
    fun theDoseIsTheSettingTimesTheSize() {
        assertEquals(2.0, MealDoseRules.units(2.0, MealSize.Usual, 10.0))
        assertEquals(1.4, MealDoseRules.units(2.0, MealSize.Less, 10.0))
        assertEquals(2.6, MealDoseRules.units(2.0, MealSize.More, 10.0))
    }

    @Test
    fun theDoseIsAWholeStep() {
        // 1.15 x 1.3 = 1.495
        assertEquals(1.5, MealDoseRules.units(1.15, MealSize.More, 10.0))
        // 2.2 must stay 2.2, not 2.2000000000000006
        assertEquals(2.2, MealDoseRules.units(2.2, MealSize.Usual, 10.0))
    }

    @Test
    fun theDoseIsNeverAboveMaxBolusOrTheHardLimit() {
        assertEquals(2.5, MealDoseRules.units(3.0, MealSize.Usual, 2.5))
        // max bolus 3.33 is cut down to a whole step
        assertEquals(3.3, MealDoseRules.units(5.0, MealSize.Usual, 3.33))
        assertEquals(MealDoseRules.MAX_DOSE, MealDoseRules.units(9.0, MealSize.More, 25.0))
    }

    @Test
    fun noDoseWithoutASettingOrWithoutAMaxBolus() {
        assertEquals(0.0, MealDoseRules.units(0.0, MealSize.Usual, 10.0))
        assertEquals(0.0, MealDoseRules.units(-1.0, MealSize.Usual, 10.0))
        assertEquals(0.0, MealDoseRules.units(Double.NaN, MealSize.Usual, 10.0))
        assertEquals(0.0, MealDoseRules.units(2.0, MealSize.Usual, 0.0))
        assertEquals(0.0, MealDoseRules.units(2.0, MealSize.Usual, Double.NaN))
    }

    // ---- when a dose may be given

    private fun hold(
        bg: Double? = 120.0, delta: Double? = 1.0, target: Double? = 110.0,
        moving: Boolean = false, loopClosed: Boolean = true, pumpBusy: Boolean = false
    ) = MealDoseRules.hold(bg, delta, target, moving, loopClosed, pumpBusy)

    @Test
    fun theDoseIsGivenAtOrAboveTargetWhenGlucoseDoesNotFall() {
        assertEquals(MealHold.None, hold())
        assertEquals(MealHold.None, hold(bg = 110.0, delta = 0.0))
        // a fall the sensor noise can make is not a fall
        assertEquals(MealHold.None, hold(delta = -2.0))
        // below target by less than the screen shows
        assertEquals(MealHold.None, hold(bg = 109.5))
    }

    @Test
    fun theDoseWaitsBelowTargetAndWhileGlucoseFalls() {
        assertEquals(MealHold.BelowTarget, hold(bg = 108.9))
        assertEquals(MealHold.Falling, hold(delta = -2.1))
        assertEquals(MealHold.Falling, hold(bg = 250.0, delta = -8.0))
    }

    @Test
    fun theDoseWaitsWithoutGlucoseOrProfile() {
        assertEquals(MealHold.NoGlucose, hold(bg = null))
        assertEquals(MealHold.NoGlucose, hold(delta = null))
        assertEquals(MealHold.NoGlucose, hold(target = null))
        assertEquals(MealHold.NoGlucose, hold(bg = Double.NaN))
    }

    @Test
    fun theDoseWaitsWhileMovingWithAnOpenLoopAndWithABusyPump() {
        assertEquals(MealHold.Moving, hold(moving = true))
        assertEquals(MealHold.LoopNotClosed, hold(loopClosed = false))
        assertEquals(MealHold.PumpBusy, hold(pumpBusy = true))
    }

    @Test
    fun glucoseChecksComeBeforeTheOthers() {
        assertEquals(MealHold.BelowTarget, hold(bg = 90.0, moving = true, loopClosed = false, pumpBusy = true))
        assertEquals(MealHold.Falling, hold(delta = -5.0, moving = true, loopClosed = false, pumpBusy = true))
        assertEquals(MealHold.Moving, hold(moving = true, loopClosed = false, pumpBusy = true))
    }

    // ---- the result of one meal

    private val start = 50 * day
    private val open = MealRecord(
        start = start, type = MealType.Lunch, size = MealSize.Usual, baseDose = 2.0, given = 2.0, givenAt = start,
        startBgMgdl = 110.0, isfMgdl = 40.0, iobStart = 0.5
    )
    private val end = MealDoseRules.end(open)

    /** A reading every 5 minutes: up to a peak after one hour, then down to [last]. */
    private fun curve(first: Double = 110.0, peak: Double = 190.0, last: Double = 130.0): List<GlucosePoint> =
        (0..48).map { i ->
            val value = if (i <= 12) first + (peak - first) * i / 12.0 else peak + (last - peak) * (i - 12) / 36.0
            GlucosePoint(start + i * 5 * minute, value)
        }

    @Test
    fun theNeedIsTheInsulinThatWorkedPlusTheInsulinForTheGlucoseLeft() {
        val result = MealDoseRules.result(open, end, curve(), insulinUnits = 6.0, iobEnd = 1.0, nextMealStart = null)
        assertEquals(MealExclusion.None, result.exclusion)
        // 6.0 given + 0.5 IOB at the start - 1.0 IOB at the end + (130 - 110) / 40
        assertEquals(6.0, result.needUnits, 1e-9)
        assertEquals(6.0, result.insulinUnits, 1e-9)
        assertEquals(190.0, result.peakMgdl, 1e-9)
        assertEquals(110.0, result.lowestMgdl, 1e-9)
        assertEquals(130.0, result.endMgdl, 1e-9)
    }

    @Test
    fun theResultKeepsTheMinutesToTheHighestGlucose() {
        // curve(): the highest reading is one hour after the button
        assertEquals(60, MealDoseRules.result(open, end, curve(), insulinUnits = 6.0, iobEnd = 1.0, nextMealStart = null).peakMinutes)
        // a flat top counts from where it starts
        val flat = curve().map { if (it.time >= start + 30 * minute && it.time <= start + 90 * minute) it.copy(mgdl = 200.0) else it }
        assertEquals(30, MealDoseRules.result(open, end, flat, insulinUnits = 6.0, iobEnd = 1.0, nextMealStart = null).peakMinutes)
        // a meal that is not used for the dose keeps them too
        assertEquals(60, MealDoseRules.result(open, end, curve(), insulinUnits = null, iobEnd = 1.0, nextMealStart = null).peakMinutes)
        // no readings: nothing to tell
        assertNull(MealDoseRules.result(open, end, emptyList(), insulinUnits = 6.0, iobEnd = 1.0, nextMealStart = null).peakMinutes)
    }

    @Test
    fun aMealThatEndsBelowItsStartNeededLess() {
        val result = MealDoseRules.result(open, end, curve(last = 70.0), insulinUnits = 6.0, iobEnd = 1.0, nextMealStart = null)
        // 6.0 + 0.5 - 1.0 + (70 - 110) / 40
        assertEquals(4.5, result.needUnits, 1e-9)
    }

    @Test
    fun withoutAStartGlucoseTheFirstReadingIsUsed() {
        val result = MealDoseRules.result(open.copy(startBgMgdl = 0.0), end, curve(first = 120.0, last = 140.0), 6.0, 1.0, null)
        assertEquals(6.0, result.needUnits, 1e-9)
    }

    @Test
    fun aMealWithAGlucoseGapIsNotUsed() {
        val withGap = curve().filterNot { it.time in (start + 60 * minute)..(start + 95 * minute) }
        val result = MealDoseRules.result(open, end, withGap, 6.0, 1.0, null)
        assertEquals(MealExclusion.NoData, result.exclusion)
        assertEquals(0.0, result.needUnits)
        // what is known is still shown
        assertTrue(result.peakMgdl > 0.0)
    }

    @Test
    fun aMealWithNoReadingsAtTheStartOrAtTheEndIsNotUsed() {
        val lateStart = curve().filter { it.time >= start + 35 * minute }
        assertEquals(MealExclusion.NoData, MealDoseRules.result(open, end, lateStart, 6.0, 1.0, null).exclusion)
        val earlyEnd = curve().filter { it.time <= end - 35 * minute }
        assertEquals(MealExclusion.NoData, MealDoseRules.result(open, end, earlyEnd, 6.0, 1.0, null).exclusion)
        assertEquals(MealExclusion.NoData, MealDoseRules.result(open, end, emptyList(), 6.0, 1.0, null).exclusion)
    }

    @Test
    fun aMealWithoutInsulinDataIsNotUsed() {
        assertEquals(MealExclusion.NoData, MealDoseRules.result(open, end, curve(), null, 1.0, null).exclusion)
        assertEquals(MealExclusion.NoData, MealDoseRules.result(open, end, curve(), 6.0, null, null).exclusion)
        assertEquals(MealExclusion.NoData, MealDoseRules.result(open, end, curve(), Double.NaN, 1.0, null).exclusion)
    }

    @Test
    fun readingsOutsideTheMealAreNotCounted() {
        val outside = listOf(GlucosePoint(start - 5 * minute, 300.0), GlucosePoint(end + 5 * minute, 40.0))
        val result = MealDoseRules.result(open, end, curve() + outside, 6.0, 1.0, null)
        assertEquals(190.0, result.peakMgdl, 1e-9)
        assertEquals(110.0, result.lowestMgdl, 1e-9)
    }

    @Test
    fun aSecondMealInsideTheTimeExcludesTheFirst() {
        val result = MealDoseRules.result(open, end, curve(), 6.0, 1.0, nextMealStart = start + 3 * hour)
        assertEquals(MealExclusion.NextMeal, result.exclusion)
        // a meal after the end does not
        assertEquals(MealExclusion.None, MealDoseRules.result(open, end, curve(), 6.0, 1.0, nextMealStart = end + minute).exclusion)
    }

    @Test
    fun activityExcludesTheMeal() {
        val result = MealDoseRules.result(open.copy(activity = true), end, curve(), 6.0, 1.0, null)
        assertEquals(MealExclusion.Activity, result.exclusion)
        // the numbers are still worked out, to show them
        assertEquals(6.0, result.needUnits, 1e-9)
    }

    @Test
    fun aNeedThatMakesNoSenseExcludesTheMeal() {
        // no ISF
        assertEquals(MealExclusion.Implausible, MealDoseRules.result(open.copy(isfMgdl = 0.0), end, curve(), 6.0, 1.0, null).exclusion)
        // more IOB left than insulin given: the need is below zero
        val negative = MealDoseRules.result(open, end, curve(last = 110.0), insulinUnits = 0.2, iobEnd = 3.0, nextMealStart = null)
        assertEquals(MealExclusion.Implausible, negative.exclusion)
        assertEquals(0.0, negative.needUnits)
        assertEquals(MealExclusion.Implausible, MealDoseRules.result(open, end, curve(), 80.0, 1.0, null).exclusion)
    }

    // ---- the suggestion

    @Test
    fun noSuggestionFromTooFewMeals() {
        val learning = MealDoseRules.learn(MealType.Lunch, 2.0, lunches(MealDoseRules.MEALS_MIN - 1, 6.0))
        assertEquals(MealDoseRules.MEALS_MIN - 1, learning.usable)
        assertNull(learning.suggestion)
    }

    @Test
    fun theDoseGoesUpByOneStepTowardsTheShareOfTheNeed() {
        // need 6.0 U: the rule aims at 3.6 U, the dose is 2.0 U
        val suggestion = assertNotNull(MealDoseRules.learn(MealType.Lunch, 2.0, lunches(5, 6.0)).suggestion)
        assertEquals(MealSuggestionReason.NeedIsHigher, suggestion.reason)
        assertEquals(2.0, suggestion.current)
        assertEquals(2.2, suggestion.suggested)
        assertEquals(5, suggestion.meals)
        assertEquals(6.0, suggestion.medianNeed, 1e-9)
    }

    @Test
    fun aRaiseStopsAtTheShareOfTheNeed() {
        // aims at 0.6 x 3.5 = 2.1, one step would be 2.2
        val suggestion = assertNotNull(MealDoseRules.learn(MealType.Lunch, 2.0, lunches(5, 3.5)).suggestion)
        assertEquals(2.1, suggestion.suggested)
    }

    @Test
    fun aRaiseNeedsMealsWithTheDoseOfNow() {
        // five usable meals, but only two with the dose of now
        val records = lunches(2, 6.0, baseDose = 2.2) + (3..5).map { lunch(it, 6.0, baseDose = 2.0) }
        val learning = MealDoseRules.learn(MealType.Lunch, 2.2, records)
        assertEquals(5, learning.usable)
        assertNull(learning.suggestion)
        // with a third meal the next step comes
        val more = lunches(3, 6.0, baseDose = 2.2) + (4..5).map { lunch(it, 6.0, baseDose = 2.0) }
        assertEquals(2.4, assertNotNull(MealDoseRules.learn(MealType.Lunch, 2.2, more).suggestion).suggested)
    }

    @Test
    fun aSmallDoseStillGoesUpByAWholeStep() {
        // 10 % of 0.2 U is less than a step
        val suggestion = assertNotNull(MealDoseRules.learn(MealType.Lunch, 0.2, lunches(5, 6.0, baseDose = 0.2)).suggestion)
        assertEquals(0.25, suggestion.suggested)
    }

    @Test
    fun theDoseGoesDownWhenTheNeedIsLower() {
        // need 4.0 U and a dose of 4.0 U: above the limit of 80 %, which is 3.2 U. One step down is 20 %.
        val suggestion = assertNotNull(MealDoseRules.learn(MealType.Lunch, 4.0, lunches(5, 4.0, baseDose = 4.0)).suggestion)
        assertEquals(MealSuggestionReason.NeedIsLower, suggestion.reason)
        assertEquals(3.2, suggestion.suggested)
    }

    @Test
    fun goingDownNeedsNoMealsWithTheDoseOfNow() {
        val suggestion = assertNotNull(MealDoseRules.learn(MealType.Lunch, 4.0, lunches(5, 4.0, baseDose = 3.0)).suggestion)
        assertEquals(3.2, suggestion.suggested)
    }

    @Test
    fun theDoseIsNeverAboveTheSmallestNeed() {
        // middle need 6.0 U would allow 3.6 U, but one meal needed only 2.5 U
        val records = lunches(4, 6.0, baseDose = 3.0) + lunch(5, 2.5, baseDose = 3.0)
        val suggestion = assertNotNull(MealDoseRules.learn(MealType.Lunch, 3.0, records).suggestion)
        assertEquals(MealSuggestionReason.NeedIsLower, suggestion.reason)
        assertEquals(2.5, suggestion.suggested)
    }

    @Test
    fun noSuggestionWhenTheDoseIsAlreadyThere() {
        // aims at 0.6 x 5.0 = 3.0
        assertNull(MealDoseRules.learn(MealType.Lunch, 3.0, lunches(5, 5.0, baseDose = 3.0)).suggestion)
        // aims at 3.02: less than a step away
        assertNull(MealDoseRules.learn(MealType.Lunch, 3.0, lunches(5, 5.03, baseDose = 3.0)).suggestion)
    }

    @Test
    fun withoutADoseTheFirstSuggestionIsHalfOfTheAim() {
        // meals that were only noted: no dose set, none given
        val records = (1..5).map { lunch(it, 6.0, baseDose = 0.0, given = 0.0) }
        val suggestion = assertNotNull(MealDoseRules.learn(MealType.Lunch, 0.0, records).suggestion)
        assertEquals(MealSuggestionReason.FirstDose, suggestion.reason)
        assertEquals(0.0, suggestion.current)
        // 0.5 x 0.6 x 6.0
        assertEquals(1.8, suggestion.suggested)
    }

    @Test
    fun aLowAfterAMealLowersTheDoseAtOnce() {
        val records = listOf(lunch(1, 6.0, lowest = 62.0)) + (2..3).map { lunch(it, 6.0) }
        val learning = MealDoseRules.learn(MealType.Lunch, 2.0, records)
        val suggestion = assertNotNull(learning.suggestion)
        assertEquals(MealSuggestionReason.LowAfterMeal, suggestion.reason)
        assertEquals(1.6, suggestion.suggested)
        assertEquals(records[0].start, suggestion.lowAt)
        assertEquals(62.0, suggestion.lowMgdl)
        // the meal with the low is not counted as usable
        assertEquals(2, learning.usable)
    }

    @Test
    fun aLowComesBeforeARaise() {
        val records = listOf(lunch(1, 6.0, lowest = 62.0)) + (2..7).map { lunch(it, 6.0) }
        assertEquals(MealSuggestionReason.LowAfterMeal, assertNotNull(MealDoseRules.learn(MealType.Lunch, 2.0, records).suggestion).reason)
    }

    @Test
    fun anOldLowOrALowWithAnotherDoseDoesNotLowerTheDose() {
        // the low is the fourth newest meal
        val old = (1..3).map { lunch(it, 3.3) } + lunch(4, 3.3, lowest = 62.0) + (5..8).map { lunch(it, 3.3) }
        assertNull(MealDoseRules.learn(MealType.Lunch, 2.0, old).suggestion)
        // the low was with 2.5 U, the dose is 2.0 U now
        val otherDose = listOf(lunch(1, 3.3, baseDose = 2.5, lowest = 62.0)) + (2..6).map { lunch(it, 3.3) }
        assertNull(MealDoseRules.learn(MealType.Lunch, 2.0, otherDose).suggestion)
    }

    @Test
    fun aLowThatTheDoseDidNotCauseDoesNotLowerTheDose() {
        // the dose was not given
        val notGiven = listOf(lunch(1, 3.3, lowest = 62.0, given = 0.0)) + (2..6).map { lunch(it, 3.3) }
        assertNull(MealDoseRules.learn(MealType.Lunch, 2.0, notGiven).suggestion)
        // the user moved
        val activity = listOf(lunch(1, 3.3, lowest = 62.0, exclusion = MealExclusion.Activity)) + (2..6).map { lunch(it, 3.3) }
        assertNull(MealDoseRules.learn(MealType.Lunch, 2.0, activity).suggestion)
    }

    @Test
    fun onlyUsualMealsWithoutExclusionAreUsedForTheNeed() {
        val records = lunches(4, 6.0) +
            lunch(5, 6.0, size = MealSize.More) +
            lunch(6, 6.0, size = MealSize.Less) +
            lunch(7, 6.0, exclusion = MealExclusion.Activity) +
            lunch(8, 6.0, exclusion = MealExclusion.NextMeal) +
            lunch(9, 0.0, exclusion = MealExclusion.NoData) +
            lunch(10, 0.0, exclusion = MealExclusion.Implausible)
        val learning = MealDoseRules.learn(MealType.Lunch, 2.0, records)
        assertEquals(4, learning.usable)
        assertNull(learning.suggestion)
    }

    @Test
    fun otherMealsAndOpenMealsAreNotUsed() {
        val records = lunches(4, 6.0) +
            lunch(5, 6.0, type = MealType.Dinner) +
            lunch(6, 6.0).copy(result = null)
        assertEquals(4, MealDoseRules.learn(MealType.Lunch, 2.0, records).usable)
        assertEquals(1, MealDoseRules.learn(MealType.Dinner, 2.0, records).usable)
        assertEquals(0, MealDoseRules.learn(MealType.Breakfast, 2.0, records).usable)
    }

    @Test
    fun onlyTheNewestMealsAreUsed() {
        // seven new meals needed 4.0 U, ten older ones 9.0 U
        val records = lunches(7, 4.0, baseDose = 2.4) + (8..17).map { lunch(it, 9.0, baseDose = 2.4) }
        val learning = MealDoseRules.learn(MealType.Lunch, 2.4, records)
        assertEquals(MealDoseRules.MEALS_USED, learning.usable)
        // aims at 0.6 x 4.0 = 2.4: nothing to change
        assertNull(learning.suggestion)
    }

    @Test
    fun aSuggestionIsNeverAboveTheHardLimit() {
        val suggestion = assertNotNull(MealDoseRules.learn(MealType.Lunch, 9.8, lunches(5, 40.0, baseDose = 9.8)).suggestion)
        assertEquals(MealDoseRules.MAX_DOSE, suggestion.suggested)
        assertNull(MealDoseRules.learn(MealType.Lunch, MealDoseRules.MAX_DOSE, lunches(5, 40.0, baseDose = MealDoseRules.MAX_DOSE)).suggestion)
    }

    // ---- work days and days off

    private val morning = 100 * day
    private val noon = morning + 12 * hour

    @Test
    fun aDayIsAWorkDayFromTheMomentThePhoneSaysSoUntilMidnight() {
        assertEquals(MealDay.Work, MealDoseRules.day(MealType.Lunch, true, workDayAt = noon - 4 * hour, startOfDay = morning, now = noon))
        assertEquals(MealDay.Work, MealDoseRules.day(MealType.Dinner, true, workDayAt = noon - 4 * hour, startOfDay = morning, now = morning + 23 * hour))
        assertEquals(MealDay.Work, MealDoseRules.day(MealType.Lunch, true, workDayAt = noon, startOfDay = morning, now = noon))
        assertEquals(MealDay.Work, MealDoseRules.day(MealType.Lunch, true, workDayAt = morning, startOfDay = morning, now = noon))
    }

    @Test
    fun withoutAWorkDayTodayItIsADayOff() {
        assertEquals(MealDay.Off, MealDoseRules.day(MealType.Lunch, true, workDayAt = 0L, startOfDay = morning, now = noon))
        // yesterday
        assertEquals(MealDay.Off, MealDoseRules.day(MealType.Lunch, true, workDayAt = morning - 1, startOfDay = morning, now = noon))
        // from a clock that ran ahead
        assertEquals(MealDay.Off, MealDoseRules.day(MealType.Lunch, true, workDayAt = noon + 1, startOfDay = morning, now = noon))
    }

    @Test
    fun breakfastAndASwitchedOffSplitHaveNoKindOfDay() {
        assertEquals(MealDay.Every, MealDoseRules.day(MealType.Breakfast, true, workDayAt = noon, startOfDay = morning, now = noon))
        assertEquals(MealDay.Every, MealDoseRules.day(MealType.Lunch, false, workDayAt = noon, startOfDay = morning, now = noon))
    }

    @Test
    fun everyMealAndDayHasItsDose() {
        assertEquals(DoseSlot.Breakfast, DoseSlot.of(MealType.Breakfast, MealDay.Every))
        // breakfast is never split
        assertEquals(DoseSlot.Breakfast, DoseSlot.of(MealType.Breakfast, MealDay.Off))
        assertEquals(DoseSlot.Lunch, DoseSlot.of(MealType.Lunch, MealDay.Every))
        assertEquals(DoseSlot.Lunch, DoseSlot.of(MealType.Lunch, MealDay.Work))
        assertEquals(DoseSlot.LunchOff, DoseSlot.of(MealType.Lunch, MealDay.Off))
        assertEquals(DoseSlot.Dinner, DoseSlot.of(MealType.Dinner, MealDay.Work))
        assertEquals(DoseSlot.DinnerOff, DoseSlot.of(MealType.Dinner, MealDay.Off))
    }

    @Test
    fun aKindOfDayLearnsOnlyFromItsOwnMeals() {
        val work = lunches(5, 6.0).map { it.copy(day = MealDay.Work) }
        val off = (6..8).map { lunch(it, 2.0).copy(day = MealDay.Off) }
        val records = work + off
        assertEquals(5, MealDoseRules.learn(MealType.Lunch, 2.0, records, MealDay.Work).usable)
        assertEquals(MealDay.Work, assertNotNull(MealDoseRules.learn(MealType.Lunch, 2.0, records, MealDay.Work).suggestion).day)
        assertEquals(3, MealDoseRules.learn(MealType.Lunch, 2.0, records, MealDay.Off).usable)
        assertNull(MealDoseRules.learn(MealType.Lunch, 2.0, records, MealDay.Off).suggestion)
        // with days not kept apart all lunches count
        assertEquals(MealDoseRules.MEALS_USED, MealDoseRules.learn(MealType.Lunch, 2.0, records).usable)
    }

    @Test
    fun aLowOnADayOffDoesNotLowerTheWorkDayDose() {
        val records = listOf(lunch(1, 6.0, lowest = 62.0).copy(day = MealDay.Off)) + (2..6).map { lunch(it, 3.3).copy(day = MealDay.Work) }
        assertNull(MealDoseRules.learn(MealType.Lunch, 2.0, records, MealDay.Work).suggestion)
        assertEquals(MealSuggestionReason.LowAfterMeal, assertNotNull(MealDoseRules.learn(MealType.Lunch, 2.0, records, MealDay.Off).suggestion).reason)
    }

    // ---- the typical rise, which is only shown

    /** A usual lunch with glucose [startBg] at the button and [peak] as the highest, [minutes] after the button. */
    private fun lunchWithRise(daysAgo: Int, startBg: Double, peak: Double, minutes: Int?) =
        lunch(daysAgo, 6.0).let { it.copy(startBgMgdl = startBg, result = it.result?.copy(peakMgdl = peak, peakMinutes = minutes)) }

    @Test
    fun theRiseOfAMealIsFromTheButtonToTheHighestGlucose() {
        // lunch(): 110 at the button, 180 as the highest
        assertEquals(70.0, MealDoseRules.rise(lunch(1, 6.0)))
        // glucose only went down
        assertEquals(0.0, MealDoseRules.rise(lunchWithRise(1, 200.0, 180.0, 0)))
        // no glucose at the button, and a meal that is still open
        assertNull(MealDoseRules.rise(lunch(1, 6.0).copy(startBgMgdl = 0.0)))
        assertNull(MealDoseRules.rise(lunch(1, 6.0).copy(result = null)))
    }

    @Test
    fun theTypicalRiseIsTheMiddleOfTheUsableMeals() {
        val records = listOf(
            lunchWithRise(1, 100.0, 160.0, 50),
            lunchWithRise(2, 100.0, 190.0, 70),
            lunchWithRise(3, 100.0, 220.0, 120)
        )
        val rise = assertNotNull(MealDoseRules.typicalRise(MealType.Lunch, records))
        assertEquals(90.0, rise.riseMgdl, 1e-9)
        assertEquals(70, rise.minutes)
        assertEquals(3, rise.meals)
    }

    @Test
    fun theTypicalRiseLeavesOutMealsThatAreNotUsedForTheDose() {
        val records = listOf(
            lunchWithRise(1, 100.0, 150.0, 40),
            lunch(2, 6.0, size = MealSize.More).let { it.copy(result = it.result?.copy(peakMgdl = 300.0, peakMinutes = 200)) },
            lunch(3, 6.0, exclusion = MealExclusion.Activity),
            lunch(4, 6.0, lowest = 60.0),
            lunch(5, 6.0, type = MealType.Dinner),
            lunch(6, 6.0).copy(result = null)
        )
        val rise = assertNotNull(MealDoseRules.typicalRise(MealType.Lunch, records))
        assertEquals(50.0, rise.riseMgdl, 1e-9)
        assertEquals(40, rise.minutes)
        assertEquals(1, rise.meals)
        assertNull(MealDoseRules.typicalRise(MealType.Breakfast, records))
    }

    @Test
    fun theTypicalRiseUsesOnlyTheNewestMeals() {
        // 7 new lunches with a rise of 50, and older ones with a rise of 150
        val records = (1..7).map { lunchWithRise(it, 100.0, 150.0, 60) } + (8..12).map { lunchWithRise(it, 100.0, 250.0, 180) }
        val rise = assertNotNull(MealDoseRules.typicalRise(MealType.Lunch, records))
        assertEquals(50.0, rise.riseMgdl, 1e-9)
        assertEquals(60, rise.minutes)
        assertEquals(MealDoseRules.MEALS_USED, rise.meals)
    }

    @Test
    fun mealsOfAnOlderBuildHaveARiseButNoMinutes() {
        val old = (1..3).map { lunchWithRise(it, 100.0, 170.0, null) }
        val rise = assertNotNull(MealDoseRules.typicalRise(MealType.Lunch, old))
        assertEquals(70.0, rise.riseMgdl, 1e-9)
        assertNull(rise.minutes)
        // the minutes come from the meals that have them
        val mixed = old + lunchWithRise(4, 100.0, 170.0, 45)
        assertEquals(45, assertNotNull(MealDoseRules.typicalRise(MealType.Lunch, mixed)).minutes)
    }

    @Test
    fun aKindOfDayHasItsOwnTypicalRise() {
        val records = (1..3).map { lunchWithRise(it, 100.0, 160.0, 60).copy(day = MealDay.Work) } +
            (4..5).map { lunchWithRise(it, 100.0, 220.0, 90).copy(day = MealDay.Off) }
        assertEquals(60.0, assertNotNull(MealDoseRules.typicalRise(MealType.Lunch, records, MealDay.Work)).riseMgdl, 1e-9)
        assertEquals(120.0, assertNotNull(MealDoseRules.typicalRise(MealType.Lunch, records, MealDay.Off)).riseMgdl, 1e-9)
        assertEquals(5, assertNotNull(MealDoseRules.typicalRise(MealType.Lunch, records)).meals)
    }

    // ---- the rise moves the share of the need that is given at the start

    /**
     * The newest usual lunches, all with the dose [dose] and a need of 6.0 U. Glucose went from 100
     * up by [rise] mg/dl and was highest [minutes] after the button.
     */
    private fun lunchesWithRise(dose: Double, rise: Double, minutes: Int?, count: Int = 5) =
        (1..count).map { daysAgo ->
            lunch(daysAgo, 6.0, baseDose = dose, lowest = 95.0).let {
                it.copy(startBgMgdl = 100.0, result = it.result?.copy(peakMgdl = 100.0 + rise, peakMinutes = minutes))
            }
        }

    @Test
    fun aHighAndEarlyRiseLetsTheDoseGoAboveTheFirstShare() {
        // 3.6 U is 60 % of 6.0 U. Glucose went up by 72 mg/dl (4 mmol/l) and was highest after one hour.
        val suggestion = assertNotNull(MealDoseRules.learn(MealType.Lunch, 3.6, lunchesWithRise(3.6, 72.0, 60)).suggestion)
        assertEquals(MealSuggestionReason.RiseIsHigh, suggestion.reason)
        assertEquals(0.7, suggestion.share, 1e-9)
        // towards 4.2 U; one step of 10 % is 3.96 U
        assertEquals(3.95, suggestion.suggested)
        val rise = assertNotNull(suggestion.rise)
        assertEquals(72.0, rise.riseMgdl, 1e-9)
        assertEquals(60, rise.minutes)
        assertEquals(5, rise.meals)
    }

    @Test
    fun theShareGoesUpStepByStepAndStopsAtItsLimit() {
        // at 70 % the next aim is 80 %, which is 4.8 U; one step from 4.2 U is 4.62 U
        val second = assertNotNull(MealDoseRules.learn(MealType.Lunch, 4.2, lunchesWithRise(4.2, 72.0, 60)).suggestion)
        assertEquals(0.8, second.share, 1e-9)
        assertEquals(4.6, second.suggested)
        // at 80 % a high rise changes nothing more
        assertNull(MealDoseRules.learn(MealType.Lunch, 4.8, lunchesWithRise(4.8, 72.0, 60)).suggestion)
    }

    @Test
    fun aHighRiseDoesNotRaiseWhenItIsNotSafeOrNotClear() {
        // one of the meals went down to 75 mg/dl: still usable, but too near to low for more insulin
        val nearLow = lunchesWithRise(3.6, 72.0, 60).mapIndexed { i, m -> if (i == 2) m.copy(result = m.result?.copy(lowestMgdl = 75.0)) else m }
        assertNull(MealDoseRules.learn(MealType.Lunch, 3.6, nearLow).suggestion)
        // meals of an older build have no time of the highest glucose
        assertNull(MealDoseRules.learn(MealType.Lunch, 3.6, lunchesWithRise(3.6, 72.0, null)).suggestion)
        // highest between the early and the late limit
        assertNull(MealDoseRules.learn(MealType.Lunch, 3.6, lunchesWithRise(3.6, 72.0, 135)).suggestion)
        // a rise that is not high
        assertNull(MealDoseRules.learn(MealType.Lunch, 3.6, lunchesWithRise(3.6, 40.0, 60)).suggestion)
    }

    @Test
    fun theRiseCountsOnlyWithEnoughMealsWithTheDoseOfNow() {
        // two meals with 3.6 U, the older ones with 3.3 U: too few to tell
        val records = lunchesWithRise(3.6, 72.0, 60, count = 2) + (3..6).map { lunch(it, 6.0, baseDose = 3.3) }
        assertNull(MealDoseRules.learn(MealType.Lunch, 3.6, records).suggestion)
    }

    @Test
    fun aShareTheRiseHasEarnedIsNotTakenBack() {
        // the dose was raised to 3.95 U a moment ago: no meal with it yet
        assertNull(MealDoseRules.learn(MealType.Lunch, 3.95, lunchesWithRise(3.6, 72.0, 60)).suggestion)
        // and it stays with meals whose rise is in between
        assertNull(MealDoseRules.learn(MealType.Lunch, 4.2, lunchesWithRise(4.2, 40.0, 60)).suggestion)
        // above the limit of 80 % it comes down to it: 5.4 U is 90 % of 6.0 U
        val above = assertNotNull(MealDoseRules.learn(MealType.Lunch, 5.4, lunchesWithRise(5.4, 40.0, 60)).suggestion)
        assertEquals(MealSuggestionReason.NeedIsLower, above.reason)
        assertEquals(0.8, above.share, 1e-9)
        assertEquals(4.8, above.suggested)
    }

    @Test
    fun aSlowMealDoesNotRaiseTheDose() {
        // highest after 3 hours. Without that the dose would go up from 2.0 U towards 3.6 U.
        assertNull(MealDoseRules.learn(MealType.Lunch, 2.0, lunchesWithRise(2.0, 72.0, 180)).suggestion)
        assertEquals(2.2, assertNotNull(MealDoseRules.learn(MealType.Lunch, 2.0, lunchesWithRise(2.0, 72.0, 135)).suggestion).suggested)
        // a dose above the limit still comes down
        assertEquals(4.8, assertNotNull(MealDoseRules.learn(MealType.Lunch, 5.4, lunchesWithRise(5.4, 72.0, 180)).suggestion).suggested)
    }

    @Test
    fun aLowRiseTakesTheShareDownAndNeverUp() {
        // glucose went up by 10 mg/dl only. 3.6 U is 60 % of the need: towards 50 %, which is 3.0 U.
        val suggestion = assertNotNull(MealDoseRules.learn(MealType.Lunch, 3.6, lunchesWithRise(3.6, 10.0, 30)).suggestion)
        assertEquals(MealSuggestionReason.RiseIsLow, suggestion.reason)
        assertEquals(0.5, suggestion.share, 1e-9)
        assertEquals(3.0, suggestion.suggested)
        // at 50 % it stays
        assertNull(MealDoseRules.learn(MealType.Lunch, 3.0, lunchesWithRise(3.0, 10.0, 30)).suggestion)
        // and a dose below that does not go up while glucose hardly rises
        assertNull(MealDoseRules.learn(MealType.Lunch, 2.0, lunchesWithRise(2.0, 10.0, 30)).suggestion)
        // a low rise with the highest glucose late is still a low rise
        assertEquals(MealSuggestionReason.RiseIsLow, assertNotNull(MealDoseRules.learn(MealType.Lunch, 3.6, lunchesWithRise(3.6, 10.0, 200)).suggestion).reason)
    }

    @Test
    fun theSmallestNeedAndALowComeBeforeTheRise() {
        // a high rise would allow 4.2 U, but one of the meals needed only 3.8 U
        val oneSmall = lunchesWithRise(3.6, 72.0, 60).mapIndexed { i, m -> if (i == 4) m.copy(result = m.result?.copy(needUnits = 3.8)) else m }
        val capped = assertNotNull(MealDoseRules.learn(MealType.Lunch, 3.6, oneSmall).suggestion)
        assertEquals(MealSuggestionReason.RiseIsHigh, capped.reason)
        assertEquals(3.8, capped.suggested)
        // a low after the newest meal lowers the dose, whatever the rise says
        val low = lunchesWithRise(3.6, 72.0, 60).mapIndexed { i, m -> if (i == 0) m.copy(result = m.result?.copy(lowestMgdl = 62.0)) else m }
        assertEquals(MealSuggestionReason.LowAfterMeal, assertNotNull(MealDoseRules.learn(MealType.Lunch, 3.6, low).suggestion).reason)
    }

    @Test
    fun theFirstDoseDoesNotLookAtTheRise() {
        // meals that were only noted, with a high and early rise
        val suggestion = assertNotNull(MealDoseRules.learn(MealType.Lunch, 0.0, lunchesWithRise(0.0, 72.0, 60)).suggestion)
        assertEquals(MealSuggestionReason.FirstDose, suggestion.reason)
        assertEquals(1.8, suggestion.suggested)
        assertNull(suggestion.rise)
    }

    @Test
    fun theLimitsOfTheRiseRule() {
        // the numbers the manual gives: 3.0, 1.0 and 4.4 mmol/l, 2 and 2.5 hours, 50 to 80 %
        assertEquals(54.0, MealDoseRules.RISE_HIGH_MGDL)
        assertEquals(18.0, MealDoseRules.RISE_LOW_MGDL)
        assertEquals(80.0, MealDoseRules.RISE_SAFE_LOWEST_MGDL)
        assertEquals(120, MealDoseRules.EARLY_PEAK_MINUTES)
        assertEquals(150, MealDoseRules.LATE_PEAK_MINUTES)
        assertEquals(0.5, MealDoseRules.SHARE_MIN)
        assertEquals(0.8, MealDoseRules.SHARE_MAX)
        // just at a limit nothing happens: the rise must be above 54 and the time not above 120
        assertNull(MealDoseRules.learn(MealType.Lunch, 3.6, lunchesWithRise(3.6, 54.0, 60)).suggestion)
        assertNotNull(MealDoseRules.learn(MealType.Lunch, 3.6, lunchesWithRise(3.6, 55.0, 120)).suggestion)
        assertNull(MealDoseRules.learn(MealType.Lunch, 3.6, lunchesWithRise(3.6, 55.0, 121)).suggestion)
        assertNotNull(MealDoseRules.learn(MealType.Lunch, 2.0, lunchesWithRise(2.0, 55.0, 150)).suggestion)
        assertNull(MealDoseRules.learn(MealType.Lunch, 2.0, lunchesWithRise(2.0, 55.0, 151)).suggestion)
    }

    // ---- small helpers

    @Test
    fun theMiddleValue() {
        assertEquals(0.0, MealDoseRules.median(emptyList()))
        assertEquals(3.0, MealDoseRules.median(listOf(9.0, 1.0, 3.0)))
        assertEquals(2.5, MealDoseRules.median(listOf(4.0, 1.0, 2.0, 3.0)))
    }

    @Test
    fun roundingGivesExactSteps() {
        assertEquals(2.2, MealDoseRules.roundToStep(2.2))
        assertEquals(2.2, MealDoseRules.roundToStep(2.21))
        assertEquals(2.25, MealDoseRules.roundToStep(2.23))
        assertEquals(3.3, MealDoseRules.floorToStep(3.33))
        assertEquals(3.35, MealDoseRules.floorToStep(3.35))
        assertTrue(MealDoseRules.sameDose(2.2, 2.2000000000000006))
        assertFalse(MealDoseRules.sameDose(2.2, 2.25))
    }

    @Test
    fun theClockPicksTheMeal() {
        assertEquals(MealType.Breakfast, MealType.atMinuteOfDay(6 * 60))
        assertEquals(MealType.Breakfast, MealType.atMinuteOfDay(MealType.LUNCH_FROM_MINUTE - 1))
        assertEquals(MealType.Lunch, MealType.atMinuteOfDay(MealType.LUNCH_FROM_MINUTE))
        assertEquals(MealType.Lunch, MealType.atMinuteOfDay(MealType.DINNER_FROM_MINUTE - 1))
        assertEquals(MealType.Dinner, MealType.atMinuteOfDay(MealType.DINNER_FROM_MINUTE))
        assertEquals(MealType.Dinner, MealType.atMinuteOfDay(23 * 60 + 59))
        assertEquals(MealType.Breakfast, MealType.atMinuteOfDay(0))
    }
}
