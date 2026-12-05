package app.aaps.plugins.aps.openAPSAutoISF.learning

import app.aaps.plugins.aps.openAPSAutoISF.mealDose.GlucosePoint
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LearningRulesTest {

    private val minute = LearningRules.MINUTE_MS
    private val hour = LearningRules.HOUR_MS
    private val day = LearningRules.DAY_MS
    private val step = LearningRules.GRID_MS

    /** Midnight of a Monday, in UTC. */
    private val monday = 20003 * day

    private fun startOfDay(time: Long): Long = time - time % day

    private fun assertNear(expected: Double, actual: Double, tolerance: Double = 0.0001) =
        assertTrue(abs(expected - actual) <= tolerance, "expected $expected but was $actual")

    /** A grid from [first] with one value every 5 minutes. */
    private fun grid(first: Long, vararg values: Double?): GlucoseGrid = GlucoseGrid(first, values.toList())

    /** A grid from [first] over [minutes]: [mgdlAt] says the glucose for the minutes since [first]. */
    private fun curve(first: Long, minutes: Int, mgdlAt: (Int) -> Double?): GlucoseGrid =
        GlucoseGrid(first, (0..minutes / 5).map { mgdlAt(it * 5) })

    private val noon = Situation(minuteOfDay = 12 * 60, workDay = true)

    private fun rise(
        daysAgo: Int, end: RiseEnd, tuning: Int = 0, applied: Double = 1.0, at: Situation = noon, now: Long = monday + 30 * day + 12 * hour
    ) = RiseSample(
        start = now - daysAgo * day,
        situation = at,
        slopeMgdl = 12.0,
        applied = applied,
        tuning = tuning,
        end = end,
        peakMgdl = 160.0,
        lowestMgdl = if (end == RiseEnd.Low) 60.0 else 100.0
    )

    private fun quiet(daysAgo: Int, ratio: Double, at: Situation = noon, now: Long = monday + 30 * day + 12 * hour) =
        QuietSample(start = now - daysAgo * day, situation = at, ratio = ratio, weight = 1.0)

    private val now = monday + 30 * day + 12 * hour

    // ---- the grid ----

    @Test
    fun aValueOfTheGridIsTheMeanOfTheFiveMinutesBeforeIt() {
        val readings = listOf(
            GlucosePoint(monday + 1 * minute, 100.0),
            GlucosePoint(monday + 3 * minute, 104.0),
            GlucosePoint(monday + 5 * minute, 108.0),
            GlucosePoint(monday + 15 * minute, 120.0)
        )

        val grid = GlucoseGrid.of(readings, monday, monday + 15 * minute)

        assertEquals(monday, grid.first)
        assertEquals(4, grid.size)
        assertNull(grid.values[0])
        assertNear(104.0, assertNotNull(grid.values[1]))
        assertNull(grid.values[2])
        assertNear(120.0, assertNotNull(grid.values[3]))
    }

    @Test
    fun theGridEndsAtTheAnchorAlsoWhenThatIsNoRoundTime() {
        val anchor = monday + 17 * minute

        val grid = GlucoseGrid.of(listOf(GlucosePoint(anchor, 99.0)), monday, anchor)

        assertEquals(anchor, grid.time(grid.size - 1))
        assertTrue(grid.first <= monday)
        assertNear(99.0, assertNotNull(grid.values.last()))
    }

    // ---- a rise ----

    @Test
    fun glucoseThatGoesUpFastIsARise() {
        val grid = grid(monday, 100.0, 100.0, 103.0, 106.0, 110.0)

        assertFalse(LearningRules.surgeAt(grid, 3), "6 mg/dl in 15 minutes is not enough")
        assertTrue(LearningRules.surgeAt(grid, 4), "10 mg/dl in 15 minutes")
    }

    @Test
    fun aStepDownInTheFifteenMinutesIsNoRise() {
        val grid = grid(monday, 100.0, 99.0, 104.0, 112.0)

        assertFalse(LearningRules.surgeAt(grid, 3))
    }

    @Test
    fun aMissingValueIsNoRise() {
        val grid = grid(monday, 100.0, null, 106.0, 112.0)

        assertFalse(LearningRules.surgeAt(grid, 3))
    }

    @Test
    fun theWayBackFromALowIsNoRise() {
        // 60 mg/dl one hour before glucose goes up fast.
        val grid = curve(monday, 90) { if (it < 20) 60.0 else if (it < 70) 75.0 else 75.0 + (it - 70) * 1.0 }

        assertFalse(LearningRules.surgeBetween(grid, monday, monday + 2 * hour))
    }

    @Test
    fun aSecondSurgeSoonAfterBelongsToTheSameRise() {
        // Up from 100 to 130 in the first half hour, level, and up again after 90 minutes.
        val grid = curve(monday, 240) {
            when {
                it <= 30  -> 100.0 + it
                it < 90   -> 130.0
                it <= 120 -> 130.0 + (it - 90)
                else      -> 160.0
            }
        }

        val starts = LearningRules.riseStarts(grid, 0L, monday)

        assertEquals(1, starts.size)
        assertEquals(monday + 15 * minute, starts[0].time)
        assertNear(15.0, starts[0].slopeMgdl)
    }

    @Test
    fun aSurgeTwoHoursLaterIsANewRise() {
        val grid = curve(monday, 300) {
            when {
                it <= 30   -> 100.0 + it
                it < 150   -> 130.0
                it <= 180  -> 130.0 + (it - 150)
                else       -> 160.0
            }
        }

        val starts = LearningRules.riseStarts(grid, 0L, monday)

        // The second one is seen when glucose is 10 mg/dl up, 10 minutes after it starts to go up again.
        assertEquals(listOf(monday + 15 * minute, monday + 160 * minute), starts.map { it.time })
    }

    @Test
    fun aRiseBeforeTheGridHoldsANewOneBack() {
        val grid = curve(monday, 60) { 100.0 + it }

        // The grid ends 90 minutes after that rise: too soon for a new one.
        assertTrue(LearningRules.riseStarts(grid, monday - 30 * minute, monday).isEmpty())
        assertEquals(1, LearningRules.riseStarts(grid, monday - 3 * hour, monday).size)
    }

    @Test
    fun aRiseGoesOnWhileGlucoseStaysNearItsPeak() {
        val start = monday + 15 * minute
        val up = curve(monday, 60) { 100.0 + it }
        val down = curve(monday, 90) { if (it <= 60) 100.0 + it else 160.0 - (it - 60) }

        assertTrue(LearningRules.riseActive(up, start))
        assertFalse(LearningRules.riseActive(down, start), "30 mg/dl under the peak")
    }

    @Test
    fun aRiseIsOverAfterTwoHours() {
        val grid = curve(monday, 150) { 150.0 }

        assertFalse(LearningRules.riseActive(grid, monday + 15 * minute))
    }

    // ---- how a rise ended ----

    /** Up from 100 to [peak] in the first hour, then straight to [end] at four hours. */
    private fun meal(peak: Double, end: Double): GlucoseGrid = curve(monday, 240) {
        if (it <= 60) 100.0 + (peak - 100.0) * it / 60.0 else peak + (end - peak) * (it - 60) / 180.0
    }

    private fun end(grid: GlucoseGrid, iobEnd: Double = 0.0): RiseEnd? =
        LearningRules.outcome(grid, monday + 15 * minute, monday + 4 * hour, iobEnd, 40.0, 100.0)?.end

    @Test
    fun aRiseThatComesBackToTheTargetIsFine() {
        assertEquals(RiseEnd.Fine, end(meal(peak = 170.0, end = 105.0)))
    }

    @Test
    fun aLowAfterTheRiseIsALow() {
        assertEquals(RiseEnd.Low, end(meal(peak = 170.0, end = 65.0)))
        assertEquals(RiseEnd.NearLow, end(meal(peak = 170.0, end = 76.0)))
    }

    @Test
    fun glucoseThatStaysUpIsStillHigh() {
        assertEquals(RiseEnd.StillHigh, end(meal(peak = 170.0, end = 150.0)))
    }

    @Test
    fun insulinThatStillWorksIsCountedIn() {
        // 150 at the end, but 1 U of IOB brings it to 110.
        assertEquals(RiseEnd.Fine, end(meal(peak = 170.0, end = 150.0), iobEnd = 1.0))
    }

    @Test
    fun aLongTimeHighIsLongHighAlsoWhenTheEndIsFine() {
        assertEquals(RiseEnd.LongHigh, end(meal(peak = 260.0, end = 110.0)))
    }

    @Test
    fun theLowestGlucoseIsTheOneAfterThePeak() {
        // The rise starts from 75. That is not a low after it.
        val grid = curve(monday, 240) { if (it <= 60) 75.0 + it else 135.0 - (it - 60) * 0.2 }

        val outcome = assertNotNull(LearningRules.outcome(grid, monday + 15 * minute, monday + 4 * hour, 0.0, 40.0, 100.0))

        assertEquals(RiseEnd.Fine, outcome.end)
        assertNear(135.0, outcome.peakMgdl)
        assertNear(99.0, outcome.lowestMgdl)
    }

    @Test
    fun aRiseWithMissingGlucoseHasNoEnd() {
        val holes = curve(monday, 240) { if (it in 60..150) null else 120.0 }
        val noEnd = curve(monday, 240) { if (it > 220) null else 120.0 }

        assertNull(LearningRules.outcome(holes, monday + 15 * minute, monday + 4 * hour, 0.0, 40.0, 100.0))
        assertNull(LearningRules.outcome(noEnd, monday + 15 * minute, monday + 4 * hour, 0.0, 40.0, 100.0))
    }

    @Test
    fun aLowTakesAwayMoreThanAHighAdds() {
        assertNear(0.80, LearningRules.rightFactor(1.0, RiseEnd.Low))
        assertNear(1.10, LearningRules.rightFactor(1.0, RiseEnd.StillHigh))
        assertNear(1.0, LearningRules.rightFactor(1.0, RiseEnd.Fine))
        // What was right hangs on the factor that worked.
        assertNear(1.188, LearningRules.rightFactor(1.08, RiseEnd.StillHigh))
        assertNear(LearningRules.LABEL_MAX, LearningRules.rightFactor(1.25, RiseEnd.StillHigh))
    }

    // ---- a quiet hour ----

    @Test
    fun aQuietHourSaysWhichPartOfTheBasalWasNeeded() {
        assertNear(0.75, assertNotNull(LearningRules.quietRatio(-0.2, 0.8)))
        assertNear(1.25, assertNotNull(LearningRules.quietRatio(0.2, 0.8)))
        assertNear(LearningRules.RATIO_MIN, assertNotNull(LearningRules.quietRatio(-2.0, 0.8)))
        assertNull(LearningRules.quietRatio(0.2, 0.0))
    }

    @Test
    fun anHourWithMuchInsulinAtWorkCountsLess() {
        assertNear(1.0, assertNotNull(LearningRules.quietWeight(0.0, 0.8)))
        assertNear(0.5, assertNotNull(LearningRules.quietWeight(0.8, 0.8)))
        assertNear(0.5, assertNotNull(LearningRules.quietWeight(-0.8, 0.8)))
        assertNull(LearningRules.quietWeight(2.0, 0.8))
    }

    // ---- the kind of day ----

    @Test
    fun aWeekDayIsAWorkDayAndAWeekendIsNot() {
        assertTrue(LearningRules.workDay(9 * 60, weekday = 3, marked = false, marksInUse = false))
        assertTrue(LearningRules.workDay(15 * 60, weekday = 3, marked = false, marksInUse = false))
        assertFalse(LearningRules.workDay(9 * 60, weekday = 6, marked = false, marksInUse = false))
        assertFalse(LearningRules.workDay(9 * 60, weekday = 7, marked = false, marksInUse = false))
    }

    @Test
    fun withTheActionInUseAWeekDayWithoutItBecomesADayOff() {
        assertTrue(LearningRules.workDay(7 * 60, weekday = 3, marked = false, marksInUse = true), "too early to know")
        assertFalse(LearningRules.workDay(12 * 60, weekday = 3, marked = false, marksInUse = true), "a holiday")
        assertTrue(LearningRules.workDay(12 * 60, weekday = 3, marked = true, marksInUse = true))
        assertTrue(LearningRules.workDay(12 * 60, weekday = 6, marked = true, marksInUse = true), "work on a Saturday")
    }

    // ---- moments like now ----

    @Test
    fun theSameMomentIsFullyAlike() {
        val a = Situation(12 * 60, true, steps3h = 800, steps24h = 6000, effortMinutes = 0, restingPulse = 1.0)

        assertNear(1.0, LearningRules.likeness(a, a, LearningRules.HOURS_WIDTH_RISE))
    }

    @Test
    fun theOtherKindOfDayAndAnotherTimeAreLessAlike() {
        val other = noon.copy(workDay = false)
        val evening = noon.copy(minuteOfDay = 18 * 60)

        assertNear(LearningRules.OTHER_DAY, LearningRules.likeness(noon, other, LearningRules.HOURS_WIDTH_RISE))
        assertTrue(LearningRules.likeness(noon, evening, LearningRules.HOURS_WIDTH_RISE) < 0.01)
    }

    @Test
    fun midnightIsCloseToTheLastMinuteOfTheDay() {
        val late = noon.copy(minuteOfDay = 23 * 60 + 50)
        val early = noon.copy(minuteOfDay = 10)

        assertTrue(LearningRules.likeness(late, early, LearningRules.HOURS_WIDTH_QUIET) > 0.95)
    }

    @Test
    fun aValueThatIsNotKnownIsLeftOut() {
        val withSteps = noon.copy(steps3h = 6000, steps24h = 15000)

        assertNear(1.0, LearningRules.likeness(noon, withSteps, LearningRules.HOURS_WIDTH_RISE))
    }

    @Test
    fun aDayWithMuchMovementIsNotLikeAStillDay() {
        val still = noon.copy(steps3h = 300, steps24h = 4000)
        val moving = noon.copy(steps3h = 6000, steps24h = 16000)

        assertTrue(LearningRules.likeness(still, moving, LearningRules.HOURS_WIDTH_RISE) < LearningRules.SIMILAR)
    }

    @Test
    fun aNewSampleCountsMoreThanAnOldOne() {
        assertNear(1.0, LearningRules.recency(0L))
        assertNear(0.5, LearningRules.recency(21 * day))
        assertNear(0.25, LearningRules.recency(42 * day))
    }

    // ---- SMB in a rise ----

    @Test
    fun fewRisesLikeNowSayNothing() {
        val rises = (1..3).map { rise(it, RiseEnd.StillHigh, tuning = 7) }

        val answer = LearningRules.smb(rises, noon, 12.0, null, now, 7, 1.10)

        assertEquals(1.0, answer.factor)
        assertEquals(Why.TooFew, answer.why)
        assertEquals(3, answer.similar)
    }

    @Test
    fun risesThatStayHighMakeSmbsStrongerUpToTheLimit() {
        val rises = (1..10).map { rise(it, RiseEnd.StillHigh, tuning = 7) }

        val answer = LearningRules.smb(rises, noon, 12.0, null, now, 7, 1.05)

        assertEquals(Why.Used, answer.why)
        assertNear(1.05, answer.factor)
        assertNear(1.10, answer.estimate)
    }

    @Test
    fun risesWithOtherAutoIsfNumbersDoNotMakeSmbsStronger() {
        val rises = (1..10).map { rise(it, RiseEnd.StillHigh, tuning = 3) }

        val answer = LearningRules.smb(rises, noon, 12.0, null, now, 7, 1.10)

        assertEquals(1.0, answer.factor)
        assertEquals(Why.TuningChanged, answer.why)
    }

    @Test
    fun strongerOnlyAsFarAsTheRisesWithTheNumbersOfNowSay() {
        // The old numbers were too weak. With the numbers of now the rises are fine.
        val rises = (1..6).map { rise(it, RiseEnd.Fine, tuning = 7) } + (7..30).map { rise(it, RiseEnd.StillHigh, tuning = 3) }

        val answer = LearningRules.smb(rises, noon, 12.0, null, now, 7, 1.10)

        assertEquals(1.0, answer.factor)
        assertEquals(Why.NoChange, answer.why)
    }

    @Test
    fun lowsAfterRisesMakeSmbsWeakerWithFewRisesAndAnyNumbers() {
        val rises = listOf(rise(1, RiseEnd.Low), rise(2, RiseEnd.Low), rise(3, RiseEnd.Fine), rise(4, RiseEnd.Fine))

        val answer = LearningRules.smb(rises, noon, 12.0, null, now, 7, 1.10)

        assertEquals(Why.Used, answer.why)
        assertTrue(answer.factor < 0.90, "was ${answer.factor}")
        assertTrue(answer.factor >= LearningRules.MIN_FACTOR)
    }

    @Test
    fun aRiseAfterTheGivenTimeIsNotUsed() {
        val rises = (1..10).map { rise(it, RiseEnd.StillHigh, tuning = 7) }

        val answer = LearningRules.smb(rises, noon, 12.0, null, now, 7, 1.10, before = now - 8 * day + 1)

        assertEquals(3, answer.similar)
        assertEquals(Why.TooFew, answer.why)
    }

    @Test
    fun aRiseThatStartsMuchFasterIsNotLikeThisOne() {
        val rises = (1..10).map { rise(it, RiseEnd.StillHigh, tuning = 7) }

        val answer = LearningRules.smb(rises, noon, 40.0, null, now, 7, 1.10)

        assertEquals(0, answer.similar)
        assertEquals(1.0, answer.factor)
    }

    @Test
    fun strongerSmbsNeedAnOpenPartOfTheWeek() {
        val answer = SmbAnswer(1.08, 1.08, 14, Why.Used)
        val bucket = Bucket.of(noon)
        val open = PartRow(bucket, 20, 1.08, Score(), Why.Used)
        val small = PartRow(bucket, 5, 1.08, Score(), Why.PartTooSmall, 7)

        assertNear(1.08, LearningRules.inPart(answer, open).factor)
        assertEquals(1.0, LearningRules.inPart(answer, small).factor)
        assertEquals(Why.PartTooSmall, LearningRules.inPart(answer, small).why)
        assertEquals(Why.PartTooSmall, LearningRules.inPart(answer, null).why)
    }

    @Test
    fun weakerSmbsNeedAPartOfTheWeekThatIsOpenForThem() {
        val answer = SmbAnswer(0.90, 0.90, 5, Why.Used)
        val bucket = Bucket.of(noon)
        val openForWeaker = PartRow(bucket, 5, 0.90, Score(), Why.PartTooSmall, 7, weakerOpen = true)
        // Open for stronger SMBs is not open for weaker ones.
        val openForStronger = PartRow(bucket, 20, 0.90, Score(), Why.Used)

        assertNear(0.90, LearningRules.inPart(answer, openForWeaker).factor)
        assertEquals(1.0, LearningRules.inPart(answer, openForStronger).factor)
        assertEquals(Why.NotBetter, LearningRules.inPart(answer, openForStronger).why)
        assertEquals(1.0, LearningRules.inPart(answer, null).factor)
        assertEquals(Why.NotBetter, LearningRules.inPart(answer, null).why)
    }

    @Test
    fun aPartOpenForWeakerSmbsIsNotOpenForStrongerOnes() {
        val answer = SmbAnswer(1.08, 1.08, 14, Why.Used)
        val openForWeaker = PartRow(Bucket.of(noon), 20, 1.08, Score(), Why.NotBetter, weakerOpen = true)

        assertEquals(1.0, LearningRules.inPart(answer, openForWeaker).factor)
        assertEquals(Why.NotBetter, LearningRules.inPart(answer, openForWeaker).why)
    }

    @Test
    fun lowsThatComeAgainAndAgainOpenAPartForWeakerSmbs() {
        // A low after the rise on each of 20 days: the model guesses weaker SMBs, and it is right.
        val rises = (1..20).map { rise(it, RiseEnd.Low) }

        val scores = LearningRules.riseScores(rises, now, 1.10, ::startOfDay)
        val part = LearningRules.riseParts(rises, scores, now, 7).single()

        assertTrue(part.weakerOpen)
        val answer = LearningRules.smb(rises, noon, 12.0, null, now, 7, 1.10)
        assertNear(0.80, LearningRules.inPart(answer, part).factor)
    }

    @Test
    fun aLowNowAndThenDoesNotOpenAPartForWeakerSmbs() {
        // One low in five rises. After each low the model guesses weaker SMBs for the next rises, but
        // those end fine: the guess was further away than "no change" more often than closer.
        val rises = (1..25).map { rise(it, if (it % 5 == 0) RiseEnd.Low else RiseEnd.Fine) }

        val scores = LearningRules.riseScores(rises, now, 1.10, ::startOfDay)
        val weaker = scores.weaker.values.fold(Score()) { sum, score -> sum + score }
        val part = LearningRules.riseParts(rises, scores, now, 7).single()

        assertTrue(weaker.count > 0, "the model never guessed weaker SMBs")
        assertTrue(weaker.worse > weaker.better, "weaker guesses: ${weaker.better} closer, ${weaker.worse} further away")
        assertFalse(part.weakerOpen)
        // The rises still say "a little weaker", but the part of the week holds that back.
        val answer = LearningRules.smb(rises, noon, 12.0, null, now, 7, 1.10)
        assertEquals(Why.Used, answer.why)
        assertTrue(answer.factor < 1.0)
        assertEquals(1.0, LearningRules.inPart(answer, part).factor)
        assertEquals(Why.NotBetter, LearningRules.inPart(answer, part).why)
    }

    @Test
    fun thePastShowsWhetherTheModelIsBetterThanNoChange() {
        // A rise that stays high on each of 20 days, all with the AutoISF numbers of now.
        val rises = (1..20).map { rise(it, RiseEnd.StillHigh, tuning = 7) }

        val scores = LearningRules.riseScores(rises, now, 1.10, ::startOfDay)
        val total = scores.all.values.fold(Score()) { sum, score -> sum + score }

        assertEquals(20, total.count)
        // The first 8 days have too few rises before them. Their guess is "no change", so they are no better and no worse.
        assertEquals(12, total.better)
        assertEquals(0, total.worse)
        assertTrue(total.good)

        val part = LearningRules.riseParts(rises, scores, now, 7).single()
        assertEquals(Bucket(workDay = true, block = 3), part.bucket)
        assertEquals(20, part.count)
        assertNear(1.10, part.typical)
        assertEquals(Why.Used, part.why)
        // Being right about stronger SMBs says nothing about weaker ones.
        assertFalse(part.weakerOpen)
    }

    @Test
    fun aPartOfTheWeekSaysWhatIsMissing() {
        val few = (1..5).map { rise(it, RiseEnd.StillHigh, tuning = 7) }
        val otherNumbers = (1..20).map { rise(it, RiseEnd.StillHigh, tuning = if (it <= 2) 7 else 3) }
        val noPattern = (1..20).map { rise(it, RiseEnd.Fine, tuning = 7) }

        val small = LearningRules.riseParts(few, RiseScores(), now, 7).single()
        assertEquals(Why.PartTooSmall, small.why)
        assertEquals(LearningRules.MIN_PART_RISES - 5, small.missing)

        val tuning = LearningRules.riseParts(otherNumbers, RiseScores(), now, 7).single()
        assertEquals(Why.TuningChanged, tuning.why)
        assertEquals(LearningRules.MIN_PART_TUNING - 2, tuning.missing)

        val scores = LearningRules.riseScores(noPattern, now, 1.10, ::startOfDay)
        assertEquals(Why.NotBetter, LearningRules.riseParts(noPattern, scores, now, 7).single().why)
    }

    @Test
    fun aPartInWhichTheModelNeverAskedForAChangeStaysClosed() {
        val evening = Situation(minuteOfDay = 20 * 60, workDay = true)
        // At noon rises stay high, and the model guesses that. In the evening every rise is fine: the
        // model asks for nothing there, so it has shown nothing there.
        val rises = (1..20).map { rise(it, RiseEnd.StillHigh, tuning = 7) } +
            (1..20).map { rise(it, RiseEnd.Fine, tuning = 7, at = evening).copy(start = now - it * day + 8 * hour) }

        val scores = LearningRules.riseScores(rises, now, 1.10, ::startOfDay)
        val total = scores.all.values.fold(Score()) { sum, score -> sum + score }
        val parts = LearningRules.riseParts(rises, scores, now, 7)

        assertTrue(total.good)
        assertEquals(Why.Used, parts.first { it.bucket == Bucket.of(noon) }.why)
        assertEquals(Why.NotBetter, parts.first { it.bucket == Bucket.of(evening) }.why)
    }

    @Test
    fun beingRightAboutWeakerSmbsDoesNotOpenAPartForStrongerOnes() {
        // A low after the rise on each of 20 days, none of them in the last week.
        val rises = (8..27).map { rise(it, RiseEnd.Low, tuning = 7) }

        val scores = LearningRules.riseScores(rises, now, 1.10, ::startOfDay)
        val part = LearningRules.riseParts(rises, scores, now, 7).single()

        // The model guessed the lows, so the check on the past is good ...
        assertTrue(scores.all.values.fold(Score()) { sum, score -> sum + score }.good)
        assertEquals(20, part.count)
        assertTrue(part.weakerOpen)
        // ... but it never asked for stronger SMBs here, so it has shown nothing about them.
        assertTrue(scores.stronger.isEmpty())
        assertEquals(Why.NotBetter, part.why)
    }

    @Test
    fun aLowInTheLastDaysClosesThePartOfTheWeek() {
        val rises = (2..20).map { rise(it, RiseEnd.StillHigh, tuning = 7) } + rise(1, RiseEnd.Low, tuning = 7)
        val scores = LearningRules.riseScores(rises, now, 1.10, ::startOfDay)

        assertEquals(Why.AfterLow, LearningRules.riseParts(rises, scores, now, 7).single().why)

        // Ten days later the low is still a sample, but it does not close the part any more.
        val later = now + 10 * day
        val laterScores = LearningRules.riseScores(rises, later, 1.10, ::startOfDay)
        assertTrue(LearningRules.riseParts(rises, laterScores, later, 7).single().why != Why.AfterLow)
    }

    // ---- basal in a quiet time ----

    @Test
    fun quietHoursThatNeededLessLowerBasal() {
        val hours = (1..10).map { quiet(it, 0.85) }

        val answer = LearningRules.basal(hours, noon, now)

        assertEquals(Why.Used, answer.why)
        assertNear(0.85, answer.factor)
        assertEquals(10, answer.similar)
    }

    @Test
    fun basalIsNeverLoweredBelowTheLimit() {
        val hours = (1..10).map { quiet(it, 0.55) }

        assertNear(LearningRules.MIN_FACTOR, LearningRules.basal(hours, noon, now).factor)
    }

    @Test
    fun quietHoursThatNeededMoreAreOnlyShown() {
        val hours = (1..10).map { quiet(it, 1.15) }

        val answer = LearningRules.basal(hours, noon, now)

        assertEquals(1.0, answer.factor)
        assertNear(1.15, answer.estimate)
        assertEquals(Why.OnlyShown, answer.why)
    }

    @Test
    fun aSmallNeedIsNoChange() {
        val hours = (1..10).map { quiet(it, 0.99) }

        val answer = LearningRules.basal(hours, noon, now)

        assertEquals(1.0, answer.factor)
        assertEquals(Why.NoChange, answer.why)
    }

    @Test
    fun fewQuietHoursLikeNowSayNothing() {
        val hours = (1..7).map { quiet(it, 0.80) }

        val answer = LearningRules.basal(hours, noon, now)

        assertEquals(1.0, answer.factor)
        assertEquals(Why.TooFew, answer.why)
    }

    @Test
    fun basalIsLoweredOnlyInAnOpenPartOfTheWeek() {
        val hours = (1..30).map { quiet(it, 0.85) }
        val scores = LearningRules.quietScores(hours, now, ::startOfDay)
        val part = LearningRules.quietParts(hours, scores, now).single()

        assertEquals(Why.Used, part.why)
        assertEquals(30, part.count)
        assertNear(0.85, part.typical)

        val answer = LearningRules.basal(hours, noon, now)
        assertNear(0.85, LearningRules.inPart(answer, part).factor)
        assertEquals(1.0, LearningRules.inPart(answer, null).factor)
        assertEquals(Why.PartTooSmall, LearningRules.inPart(answer, null).why)

        val small = LearningRules.quietParts(hours.take(10), scores, now).single()
        assertEquals(Why.PartTooSmall, small.why)
        assertEquals(1.0, LearningRules.inPart(answer, small).factor)
    }

    @Test
    fun hoursThatPointBothWaysDoNotOpenAPart() {
        // One day less, one day more: the model cannot guess the next day.
        val hours = (1..30).map { quiet(it, if (it % 2 == 0) 0.7 else 1.3) }
        val scores = LearningRules.quietScores(hours, now, ::startOfDay)

        assertEquals(Why.NotBetter, LearningRules.quietParts(hours, scores, now).single().why)
    }

    @Test
    fun aPartWhereNoHourAskedForLessBasalStaysClosed() {
        val night = Situation(minuteOfDay = 2 * 60, workDay = true)
        // At noon hours needed less. In the night they needed what the profile gives: the model asks
        // for nothing there, so it has shown nothing there.
        val hours = (1..30).map { quiet(it, 0.85) } +
            (1..30).map { quiet(it, 1.0, at = night).copy(start = now - it * day - 10 * hour) }

        val scores = LearningRules.quietScores(hours, now, ::startOfDay)
        val parts = LearningRules.quietParts(hours, scores, now)

        assertEquals(Why.Used, parts.first { it.bucket == Bucket.of(noon) }.why)
        assertEquals(Why.NotBetter, parts.first { it.bucket == Bucket.of(night) }.why)
    }

    // ---- the loop side ----

    @Test
    fun theNumberOfTheAutoIsfNumbersChangesWithThem() {
        val a = LearningRules.tuning(listOf(1.0, 2.0, 0.2))
        val b = LearningRules.tuning(listOf(1.0, 2.0, 0.25))

        assertTrue(a != b)
        assertEquals(a, LearningRules.tuning(listOf(1.0, 2.0, 0.2)))
        assertTrue(LearningRules.tuning(emptyList()) != 0)
    }

    @Test
    fun aFactorAboveOneMakesTheIsfSmaller() {
        // AutoISF made 40 of the 60 of the profile: its own factor is 1.5.
        assertNear(36.4, LearningRules.sensWithFactor(40.0, 60.0, 1.10, 0.7, 2.0))
        assertNear(44.4, LearningRules.sensWithFactor(40.0, 60.0, 0.90, 0.7, 2.0))
        assertNear(40.0, LearningRules.sensWithFactor(40.0, 60.0, 1.0, 0.7, 2.0))
    }

    @Test
    fun theIsfStaysInsideTheLimitsOfAutoIsf() {
        // The limit is 1.6: only a part of the factor fits.
        assertNear(37.5, LearningRules.sensWithFactor(40.0, 60.0, 1.10, 0.7, 1.6))
        // AutoISF is over the limit already (a temp target can do that): nothing is added.
        assertNear(27.0, LearningRules.sensWithFactor(27.0, 60.0, 1.10, 0.7, 2.0))
        // Weaker than autoISF_min is not possible either.
        assertNear(75.0, LearningRules.sensWithFactor(70.0, 60.0, 0.80, 0.8, 2.0))
    }

    @Test
    fun aBrokenNumberLeavesTheIsfAlone() {
        assertEquals(40.0, LearningRules.sensWithFactor(40.0, 60.0, Double.NaN, 0.7, 2.0))
        assertEquals(40.0, LearningRules.sensWithFactor(40.0, 0.0, 1.1, 0.7, 2.0))
        assertEquals(0.0, LearningRules.sensWithFactor(0.0, 60.0, 1.1, 0.7, 2.0))
    }
}
