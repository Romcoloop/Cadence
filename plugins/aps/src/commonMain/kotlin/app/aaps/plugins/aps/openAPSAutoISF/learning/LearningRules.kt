package app.aaps.plugins.aps.openAPSAutoISF.learning

import app.aaps.plugins.aps.openAPSAutoISF.mealDose.GlucosePoint
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sqrt

/**
 * Glucose on a grid of 5 minutes. Each value is the mean of the readings of the 5 minutes up to its
 * time, null where there is no reading. A sensor with a reading every minute and one with a reading
 * every 5 minutes look the same after this.
 */
class GlucoseGrid(
    /** Time of the first value. */
    val first: Long,
    val values: List<Double?>
) {

    val size: Int get() = values.size

    fun time(index: Int): Long = first + index * LearningRules.GRID_MS

    /** The index of the value at [time], or of the one before it. Below 0 before the grid. */
    fun indexAt(time: Long): Int = if (time < first) -1 else min(((time - first) / LearningRules.GRID_MS).toInt(), size - 1)

    companion object {

        /**
         * The grid that ends at [anchor] and starts at or before [from]. [glucose] can be in any order.
         */
        fun of(glucose: List<GlucosePoint>, from: Long, anchor: Long): GlucoseGrid {
            val step = LearningRules.GRID_MS
            val count = if (anchor <= from) 1 else ((anchor - from + step - 1) / step).toInt() + 1
            val first = anchor - (count - 1) * step
            val sums = DoubleArray(count)
            val readings = IntArray(count)
            for (point in glucose) {
                val offset = point.time - first
                // The value at a time holds the readings of the 5 minutes up to it.
                val index = when {
                    offset <= -step -> continue
                    offset <= 0     -> 0
                    else            -> ((offset + step - 1) / step).toInt()
                }
                if (index >= count) continue
                sums[index] += point.mgdl
                readings[index]++
            }
            return GlucoseGrid(first, List(count) { if (readings[it] > 0) sums[it] / readings[it] else null })
        }
    }
}

/** The moment a rise of glucose was seen. */
data class RiseStart(
    val time: Long,
    /** How much glucose went up in the 15 minutes before, in mg/dl. */
    val slopeMgdl: Double
)

/** The numbers of a rise when its time is over. */
data class RiseOutcome(
    val end: RiseEnd,
    val peakMgdl: Double,
    /** The lowest glucose after the peak. */
    val lowestMgdl: Double,
    val endMgdl: Double,
    /** Minutes above [LearningRules.HIGH_MGDL]. */
    val highMinutes: Int
)

/**
 * The rules of the learning: what a rise of glucose is and how it ended, what a quiet hour says about
 * basal, which moments of the past are like now, and when the model may change dosing.
 *
 * Plain numbers in, plain numbers out, so every rule can be tested without the app.
 *
 * How it works, in short. Nothing is fitted. For a moment, the model takes the samples of the last
 * weeks, weighs each one by how much it is like the moment ([likeness]) and by how new it is, and
 * takes the weighted mean of what was right for them. Before the model may change dosing it must
 * show on the past of the user that it is better than no change ([riseScores], [quietScores]).
 *
 * The numbers here are a careful first guess, not tested dosing.
 */
object LearningRules {

    const val MINUTE_MS = 60_000L
    const val HOUR_MS = 60 * MINUTE_MS
    const val DAY_MS = 24 * HOUR_MS
    const val GRID_MINUTES = 5
    const val GRID_MS = GRID_MINUTES * MINUTE_MS

    // ---- A rise of glucose -------------------------------------------------------------------

    /** Glucose that goes up by this much in 15 minutes, and never down in them, is a rise: 0.5 mmol/l. */
    const val RISE_MGDL = 9.0

    /** The 15 minutes of [RISE_MGDL], in steps of the grid. */
    const val RISE_STEPS = 3

    /** Glucose below this is a low: 3.9 mmol/l. */
    const val LOW_MGDL = 70.0

    /** Glucose below this is close to a low: 4.4 mmol/l. */
    const val NEAR_LOW_MGDL = 80.0

    /** Glucose above this is high: 10 mmol/l. */
    const val HIGH_MGDL = 180.0

    /** For this long after a low, glucose that goes up is the way back, not a rise. */
    const val AFTER_LOW_MINUTES = 90

    /** A new rise starts at the earliest this long after the one before. Glucose that goes up sooner belongs to the same rise. */
    const val RISE_GAP_MINUTES = 120

    /** The factor of a rise works for this long at most. */
    const val RISE_ACTIVE_MINUTES = 120

    /** With glucose this far under the highest value of the rise, the rise is over for now: 1 mmol/l. */
    const val RISE_DROP_MGDL = 18.0

    /** A rise is looked at for this long, or until the next rise starts. */
    const val OUTCOME_HOURS = 4

    /** This many minutes above [HIGH_MGDL] make a rise [RiseEnd.LongHigh]. */
    const val LONG_HIGH_MINUTES = 60

    /** Glucose that will end this far above the target makes a rise [RiseEnd.StillHigh]: 1.7 mmol/l. */
    const val STILL_HIGH_MGDL = 30.0

    /** The time of a rise needs this part of its glucose values. */
    const val OUTCOME_MIN_COVER = 0.8

    /** True when glucose at [index] has gone up by [RISE_MGDL] in 15 minutes, with no step down and no low before. */
    fun surgeAt(grid: GlucoseGrid, index: Int): Boolean {
        if (index < RISE_STEPS || index >= grid.size) return false
        val now = grid.values[index] ?: return false
        val before1 = grid.values[index - 1] ?: return false
        val before2 = grid.values[index - 2] ?: return false
        val before3 = grid.values[index - 3] ?: return false
        if (now <= before1 || before1 < before2 || before2 < before3) return false
        if (now - before3 < RISE_MGDL) return false
        val back = AFTER_LOW_MINUTES / GRID_MINUTES
        for (i in max(0, index - back)..index) {
            val value = grid.values[i] ?: continue
            if (value < LOW_MGDL) return false
        }
        return true
    }

    /** True when glucose surges at any value of the grid from [from] up to, but not at, [to]. */
    fun surgeBetween(grid: GlucoseGrid, from: Long, to: Long): Boolean {
        for (i in 0 until grid.size) {
            val time = grid.time(i)
            if (time < from) continue
            if (time >= to) break
            if (surgeAt(grid, i)) return true
        }
        return false
    }

    /**
     * The rises that start in the grid from [from] on, in the order of time.
     *
     * [lastStart] is the start of the newest rise before [from], 0 when there is none.
     */
    fun riseStarts(grid: GlucoseGrid, lastStart: Long, from: Long): List<RiseStart> {
        val starts = mutableListOf<RiseStart>()
        var last = lastStart
        for (i in 0 until grid.size) {
            val time = grid.time(i)
            if (time < from) continue
            if (time - last < RISE_GAP_MINUTES * MINUTE_MS) continue
            if (!surgeAt(grid, i)) continue
            starts += RiseStart(time, (grid.values[i] ?: 0.0) - (grid.values[i - RISE_STEPS] ?: 0.0))
            last = time
        }
        return starts
    }

    /**
     * True while the rise from [start] is still going on at the end of the grid: it is not older
     * than [RISE_ACTIVE_MINUTES], and glucose is not far under the highest value since [start].
     */
    fun riseActive(grid: GlucoseGrid, start: Long): Boolean {
        if (grid.size == 0) return false
        val now = grid.time(grid.size - 1)
        if (now < start || now - start > RISE_ACTIVE_MINUTES * MINUTE_MS) return false
        val current = grid.values[grid.size - 1] ?: return false
        var peak = current
        for (i in max(0, grid.indexAt(start)) until grid.size) {
            val value = grid.values[i] ?: continue
            if (value > peak) peak = value
        }
        return current >= peak - RISE_DROP_MGDL
    }

    /**
     * How the rise from [start] ended at [until]. Null when too many glucose values are missing.
     *
     * [iobEnd] is the IOB at [until] in U, [isfMgdl] the ISF of the profile and [targetMgdl] the target
     * of that time. Glucose "will end" at the last value minus what the IOB still brings it down.
     */
    fun outcome(grid: GlucoseGrid, start: Long, until: Long, iobEnd: Double, isfMgdl: Double, targetMgdl: Double): RiseOutcome? {
        val from = grid.indexAt(start)
        val to = grid.indexAt(until)
        if (from < 0 || to <= from || grid.time(to) < until - GRID_MS) return null
        var known = 0
        var peak = Double.NEGATIVE_INFINITY
        var peakIndex = from
        var highSteps = 0
        for (i in from..to) {
            val value = grid.values[i] ?: continue
            known++
            if (value > peak) {
                peak = value
                peakIndex = i
            }
            if (value > HIGH_MGDL) highSteps++
        }
        if (known < (to - from + 1) * OUTCOME_MIN_COVER) return null
        // The end must be known: a value in the last 15 minutes.
        val endMgdl = (to downTo max(from, to - RISE_STEPS + 1)).firstNotNullOfOrNull { grid.values[it] } ?: return null
        var lowest = Double.POSITIVE_INFINITY
        for (i in peakIndex..to) {
            val value = grid.values[i] ?: continue
            if (value < lowest) lowest = value
        }
        val willEnd = endMgdl - iobEnd * isfMgdl
        val end = when {
            lowest < LOW_MGDL                            -> RiseEnd.Low
            lowest < NEAR_LOW_MGDL                       -> RiseEnd.NearLow
            willEnd > targetMgdl + STILL_HIGH_MGDL       -> RiseEnd.StillHigh
            highSteps * GRID_MINUTES >= LONG_HIGH_MINUTES -> RiseEnd.LongHigh
            else                                         -> RiseEnd.Fine
        }
        return RiseOutcome(end, peak, lowest, endMgdl, highSteps * GRID_MINUTES)
    }

    /**
     * What the way a rise ended says about its factor: this much of the factor that worked would
     * have been right.
     *
     * A low takes away more than a high adds. So the model backs off fast and adds slowly.
     */
    fun adjust(end: RiseEnd): Double = when (end) {
        RiseEnd.Low       -> 0.80
        RiseEnd.NearLow   -> 0.90
        RiseEnd.Fine      -> 1.00
        RiseEnd.LongHigh  -> 1.05
        RiseEnd.StillHigh -> 1.10
    }

    /** How much a rise counts next to the others. A low counts three times. */
    fun endWeight(end: RiseEnd): Double = when (end) {
        RiseEnd.Low     -> 3.0
        RiseEnd.NearLow -> 2.0
        else            -> 1.0
    }

    /** No rise says that a factor outside these would have been right. */
    const val LABEL_MIN = 0.7
    const val LABEL_MAX = 1.3

    /** The factor that would have been right for a rise that got [applied] and ended with [end]. */
    fun rightFactor(applied: Double, end: RiseEnd): Double = (applied * adjust(end)).coerceIn(LABEL_MIN, LABEL_MAX)

    // ---- A quiet hour ------------------------------------------------------------------------

    /** An hour is quiet only when glucose did not surge in this many hours before it, or in it. */
    const val QUIET_AFTER_RISE_HOURS = 3

    /** No hour says that less or more than this part of the basal was needed. */
    const val RATIO_MIN = 0.5
    const val RATIO_MAX = 1.5

    /** IOB at the start of a quiet hour may be this many hours of basal at most, above or below zero. */
    const val MAX_IOB_HOURS = 2.0

    /** An hour with a low, and no insulin on top of the profile before it, needed this part of the basal at most. */
    const val LOW_HOUR_RATIO = 0.75

    /** Such an hour counts this much. A usual quiet hour counts 1.0 at most. */
    const val LOW_HOUR_WEIGHT = 2.0

    /** IOB at the start of an hour with a low may be this part of one hour of basal at most. */
    const val LOW_HOUR_MAX_IOB = 0.5

    /**
     * The insulin a quiet hour needed, as a part of the basal of the profile. [needUnits] is the insulin
     * the basal was short of in the hour (below zero: too much), [basal] the basal of the profile in U/h.
     */
    fun quietRatio(needUnits: Double, basal: Double): Double? {
        if (basal <= 0.0 || !needUnits.isFinite()) return null
        return (1.0 + needUnits / basal).coerceIn(RATIO_MIN, RATIO_MAX)
    }

    /**
     * How much a quiet hour counts, 0 to 1. Null when too much insulin was working at its start.
     *
     * The more IOB, the more the answer of the hour hangs on how well IOB is worked out, so the less
     * it counts.
     */
    fun quietWeight(iobStart: Double, basal: Double): Double? {
        if (basal <= 0.0) return null
        val hours = iobStart / basal
        if (abs(hours) > MAX_IOB_HOURS) return null
        return 1.0 / (1.0 + hours * hours)
    }

    // ---- The kind of day -----------------------------------------------------------------------

    /** On a week day without the Automation action "Work day", the day counts as a day off from this minute on. */
    const val WORK_KNOWN_BY_MINUTE = 11 * 60

    /**
     * True when the moment is on a work day.
     *
     * [marked]: the Automation action "Work day" ran on that day, before the moment. Then it is a
     * work day, also on a weekend. Without it, Saturday and Sunday are days off, and a week day is a
     * work day. With [marksInUse] (the action ran at some time), a week day with no mark by
     * [WORK_KNOWN_BY_MINUTE] is a day off: a holiday, or a day at home.
     *
     * @param weekday 1 = Monday to 7 = Sunday
     */
    fun workDay(minuteOfDay: Int, weekday: Int, marked: Boolean, marksInUse: Boolean): Boolean = when {
        marked                                           -> true
        weekday >= 6                                     -> false
        marksInUse && minuteOfDay >= WORK_KNOWN_BY_MINUTE -> false
        else                                             -> true
    }

    // ---- Moments like now ----------------------------------------------------------------------

    /** How far two times of the day may be apart and still be alike, in hours: for rises, and for quiet hours. */
    const val HOURS_WIDTH_RISE = 1.5
    const val HOURS_WIDTH_QUIET = 2.0

    /** A moment on the other kind of day counts this much. */
    const val OTHER_DAY = 0.4

    /** Widths for steps. Steps are compared by their square root, so 0 and 1000 are further apart than 9000 and 10000. */
    const val STEPS3H_WIDTH = 20.0
    const val STEPS24H_WIDTH = 25.0

    /** Width for the minutes of effort without steps. */
    const val EFFORT_WIDTH = 20.0

    /** Width for the resting heart rate, in beats per minute. */
    const val PULSE_WIDTH = 5.0

    /** Width for how fast a rise started, in mg/dl in 15 minutes. */
    const val SLOPE_WIDTH = 8.0

    /** A rise with another size of meal ("Eating" button) counts this much. */
    const val OTHER_MEAL_SIZE = 0.5

    /** A rise from a time with other AutoISF numbers counts this much. */
    const val OTHER_TUNING = 0.3

    /** From this likeness on a sample is "like now". */
    const val SIMILAR = 0.3

    /** A sample of this age counts half. */
    const val HALF_LIFE_DAYS = 21.0

    /** Older samples are not used, and not kept. */
    const val KEEP_DAYS = 56

    private fun bell(distance: Double, width: Double): Double {
        val x = distance / width
        return exp(-0.5 * x * x)
    }

    private fun bellOf(a: Double?, b: Double?, width: Double): Double = if (a == null || b == null) 1.0 else bell(a - b, width)

    private fun root(steps: Int?): Double? = steps?.let { sqrt(max(it, 0).toDouble()) }

    /**
     * How much two moments are alike, above 0 and up to 1. 1 = the same time of the day, the same kind
     * of day and the same movement. A value one of them does not know is left out.
     */
    fun likeness(a: Situation, b: Situation, hoursWidth: Double): Double {
        val apart = abs(a.minuteOfDay - b.minuteOfDay)
        val minutes = min(apart, 24 * 60 - apart)
        var k = bell(minutes / 60.0, hoursWidth)
        if (a.workDay != b.workDay) k *= OTHER_DAY
        k *= bellOf(root(a.steps3h), root(b.steps3h), STEPS3H_WIDTH)
        k *= bellOf(root(a.steps24h), root(b.steps24h), STEPS24H_WIDTH)
        k *= bellOf(a.effortMinutes?.toDouble(), b.effortMinutes?.toDouble(), EFFORT_WIDTH)
        k *= bellOf(a.restingPulse, b.restingPulse, PULSE_WIDTH)
        return k
    }

    /** How much a sample of [ageMs] counts: 1 for now, a half after [HALF_LIFE_DAYS]. */
    fun recency(ageMs: Long): Double = 0.5.pow(max(ageMs, 0L).toDouble() / DAY_MS / HALF_LIFE_DAYS)

    // ---- SMB in a rise -------------------------------------------------------------------------

    /** The lowest factor for SMBs, and the lowest for basal. */
    const val MIN_FACTOR = 0.8

    /** A factor this close to 1 is "no change". */
    const val DEAD_BAND = 0.02

    /** Rises like now the model needs to make SMBs weaker. */
    const val MIN_SIMILAR_LESS = 4

    /** Rises like now the model needs to make SMBs stronger. */
    const val MIN_SIMILAR_MORE = 8

    /** Of those, this many must have the AutoISF numbers of now. */
    const val MIN_SIMILAR_TUNING = 5

    /** A part of the week needs this many rises before SMBs are made stronger in it. */
    const val MIN_PART_RISES = 12

    /** Of those, this many must have the AutoISF numbers of now. */
    const val MIN_PART_TUNING = 6

    /** After a low that follows a rise, SMBs are not made stronger in that part of the week for this many days. */
    const val LOW_PAUSE_DAYS = 7

    /** The past is checked over this many newest days. */
    const val SCORE_DAYS = 28

    private fun round2(value: Double): Double = (value * 100.0).roundToLong() / 100.0

    /**
     * What the rises of the past say for a rise that starts now.
     *
     * Only rises before [before] and not older than [KEEP_DAYS] are used. [tuning] are the AutoISF
     * numbers of now: to make SMBs stronger, rises with these numbers must agree. [maxFactor] is the
     * limit of the user.
     *
     * The limits of the part of the week are not looked at here, see [inPart].
     */
    fun smb(
        rises: List<RiseSample>, at: Situation, slopeMgdl: Double, mealSize: Char?, now: Long, tuning: Int, maxFactor: Double, before: Long = now
    ): SmbAnswer {
        var sumAll = 0.0
        var weightAll = 0.0
        var similarAll = 0
        var sumSame = 0.0
        var weightSame = 0.0
        var similarSame = 0
        for (rise in rises) {
            if (rise.start >= before || now - rise.start > KEEP_DAYS * DAY_MS) continue
            var k = likeness(at, rise.situation, HOURS_WIDTH_RISE) * bell(slopeMgdl - rise.slopeMgdl, SLOPE_WIDTH)
            if (mealSize != null && rise.mealSize != null && mealSize != rise.mealSize) k *= OTHER_MEAL_SIZE
            val same = tuning != 0 && rise.tuning == tuning
            val base = k * recency(now - rise.start) * endWeight(rise.end)
            val weight = if (same) base else base * OTHER_TUNING
            sumAll += weight * rise.label
            weightAll += weight
            if (k >= SIMILAR) similarAll++
            if (same) {
                sumSame += base * rise.label
                weightSame += base
                if (k >= SIMILAR) similarSame++
            }
        }
        if (weightAll <= 0.0 || similarAll < MIN_SIMILAR_LESS) return SmbAnswer(1.0, 1.0, similarAll, Why.TooFew)
        var estimate = sumAll / weightAll
        if (estimate > 1.0) {
            if (similarAll < MIN_SIMILAR_MORE) return SmbAnswer(1.0, round2(estimate), similarAll, Why.TooFew)
            if (weightSame <= 0.0 || similarSame < MIN_SIMILAR_TUNING) return SmbAnswer(1.0, round2(estimate), similarAll, Why.TuningChanged)
            // Stronger only as far as the rises with the numbers of now say too.
            estimate = min(estimate, sumSame / weightSame)
        }
        val factor = round2(estimate.coerceIn(MIN_FACTOR, max(1.0, maxFactor)))
        return if (abs(factor - 1.0) < DEAD_BAND) SmbAnswer(1.0, round2(estimate), similarAll, Why.NoChange)
        else SmbAnswer(factor, round2(estimate), similarAll, Why.Used)
    }

    /**
     * The limits of the part of the week on [answer], see [riseParts]. Both ways need a part of the
     * week that is open for them: stronger SMBs one that is open for stronger SMBs, weaker SMBs one
     * that is open for weaker SMBs.
     *
     * Weaker SMBs wait too. A low after a rise is often chance: on the first real data, the guesses
     * for weaker SMBs were further away than "no change" in 8 of 9 rises.
     */
    fun inPart(answer: SmbAnswer, part: PartRow?): SmbAnswer = when {
        answer.why != Why.Used -> answer
        answer.factor < 1.0    -> if (part?.weakerOpen == true) answer else answer.copy(factor = 1.0, why = Why.NotBetter)
        part == null           -> answer.copy(factor = 1.0, why = Why.PartTooSmall)
        part.why != Why.Used   -> answer.copy(factor = 1.0, why = part.why)
        else                   -> answer
    }

    /**
     * How good [smb] was on the newest [SCORE_DAYS] days, for each part of the week: each rise is
     * guessed from the rises before its own day. [startOfDay] gives the midnight before a time.
     *
     * The guesses for stronger SMBs and the ones for weaker SMBs are also counted on their own, see
     * [RiseScores.stronger] and [RiseScores.weaker]. The guess is what [smb] says alone, without the
     * limits of the part of the week: so a part that is closed can still show that it should be open.
     */
    fun riseScores(rises: List<RiseSample>, now: Long, maxFactor: Double, startOfDay: (Long) -> Long): RiseScores {
        val all = HashMap<Bucket, Score>()
        val stronger = HashMap<Bucket, Score>()
        val weaker = HashMap<Bucket, Score>()
        for (rise in rises) {
            if (now - rise.start > SCORE_DAYS * DAY_MS) continue
            val guess = smb(rises, rise.situation, rise.slopeMgdl, rise.mealSize, rise.start, rise.tuning, maxFactor, startOfDay(rise.start)).factor
            val bucket = Bucket.of(rise.situation)
            val score = scoreOf(guess, rise.label, 1.0)
            all[bucket] = (all[bucket] ?: Score()) + score
            if (guess > 1.0) stronger[bucket] = (stronger[bucket] ?: Score()) + score
            if (guess < 1.0) weaker[bucket] = (weaker[bucket] ?: Score()) + score
        }
        return RiseScores(all, stronger, weaker)
    }

    /** A guess must be this much closer, or further away, than "no change" to count as better or worse. */
    private const val SCORE_STEP = 0.005

    private fun scoreOf(guess: Double, right: Double, weight: Double): Score {
        val errorModel = abs(guess - right)
        val errorNoChange = abs(1.0 - right)
        return Score(
            count = 1,
            better = if (errorModel < errorNoChange - SCORE_STEP) 1 else 0,
            worse = if (errorModel > errorNoChange + SCORE_STEP) 1 else 0,
            errorModel = errorModel * weight,
            errorNoChange = errorNoChange * weight
        )
    }

    /**
     * True when the model was closer than "no change" over the samples of one part of the week.
     *
     * The same is not enough. A part in which the model never asked for a change has shown nothing,
     * so it stays closed until the model has asked for one there and was right.
     */
    private fun closer(score: Score): Boolean = score.errorModel < score.errorNoChange

    /**
     * One line for each part of the week that has rises, and whether SMBs may be made stronger in it
     * ([PartRow.why]) or weaker ([PartRow.weakerOpen]).
     *
     * A part is opened for stronger SMBs by the guesses for stronger SMBs alone
     * ([RiseScores.stronger]): there the model must have asked for stronger SMBs before, and must have
     * been closer than "no change" with it. The same holds for weaker SMBs with [RiseScores.weaker].
     * Weaker SMBs do not need rises with the AutoISF numbers of now, and a low does not close the part
     * for them.
     */
    fun riseParts(rises: List<RiseSample>, scores: RiseScores, now: Long, tuning: Int): List<PartRow> {
        val total = scores.all.values.fold(Score()) { sum, score -> sum + score }
        val kept = rises.filter { now - it.start <= KEEP_DAYS * DAY_MS && it.start <= now }
        return kept.groupBy { Bucket.of(it.situation) }.map { (bucket, samples) ->
            var sum = 0.0
            var weight = 0.0
            for (sample in samples) {
                val w = recency(now - sample.start) * endWeight(sample.end)
                sum += w * sample.label
                weight += w
            }
            val score = scores.all[bucket] ?: Score()
            val stronger = scores.stronger[bucket] ?: Score()
            val withTuning = samples.count { tuning != 0 && it.tuning == tuning }
            val lowLately = samples.any { it.end == RiseEnd.Low && now - it.start <= LOW_PAUSE_DAYS * DAY_MS }
            val (why, missing) = when {
                lowLately                        -> Why.AfterLow to 0
                samples.size < MIN_PART_RISES    -> Why.PartTooSmall to MIN_PART_RISES - samples.size
                withTuning < MIN_PART_TUNING     -> Why.TuningChanged to MIN_PART_TUNING - withTuning
                !total.good || !closer(stronger) -> Why.NotBetter to 0
                else                             -> Why.Used to 0
            }
            val weakerOpen = total.good && closer(scores.weaker[bucket] ?: Score())
            PartRow(bucket, samples.size, if (weight > 0.0) round2(sum / weight) else 1.0, score, why, missing, weakerOpen)
        }.sortedWith(compareBy({ !it.bucket.workDay }, { it.bucket.block }))
    }

    // ---- Basal in a quiet time -----------------------------------------------------------------

    /** The highest value the card shows for basal. It is never used: the basal part only lowers. */
    const val BASAL_SHOW_MAX = 1.2

    /** Hours like now the model needs to say something about basal. */
    const val MIN_SIMILAR_HOURS = 8

    /** A part of the week needs this many quiet hours before basal is lowered in it. */
    const val MIN_PART_HOURS = 20

    /** Basal is lowered only while glucose is not more than this above the target: 1.5 mmol/l. */
    const val BASAL_MAX_ABOVE_TARGET_MGDL = 27.0

    /** True when glucose is low enough for the basal part to lower basal, see [BASAL_MAX_ABOVE_TARGET_MGDL]. */
    fun nearTarget(glucoseMgdl: Double, targetMgdl: Double): Boolean = glucoseMgdl <= targetMgdl + BASAL_MAX_ABOVE_TARGET_MGDL

    /**
     * What the quiet hours of the past say about basal for a quiet time now.
     *
     * Only hours before [before] and not older than [KEEP_DAYS] are used. The limits of the part of
     * the week are not looked at here, see [inPart].
     */
    fun basal(quiet: List<QuietSample>, at: Situation, now: Long, before: Long = now): BasalAnswer {
        var sum = 0.0
        var weight = 0.0
        var similar = 0
        for (hour in quiet) {
            if (hour.start >= before || now - hour.start > KEEP_DAYS * DAY_MS) continue
            val k = likeness(at, hour.situation, HOURS_WIDTH_QUIET)
            val w = k * recency(now - hour.start) * hour.weight
            sum += w * hour.ratio
            weight += w
            if (k >= SIMILAR) similar++
        }
        if (weight <= 0.0 || similar < MIN_SIMILAR_HOURS) return BasalAnswer(1.0, 1.0, similar, Why.TooFew)
        val estimate = round2((sum / weight).coerceIn(MIN_FACTOR, BASAL_SHOW_MAX))
        return when {
            abs(estimate - 1.0) < DEAD_BAND -> BasalAnswer(1.0, estimate, similar, Why.NoChange)
            estimate > 1.0                  -> BasalAnswer(1.0, estimate, similar, Why.OnlyShown)
            else                            -> BasalAnswer(estimate, estimate, similar, Why.Used)
        }
    }

    /** The limits of the part of the week on [answer]: basal is lowered only in a part that is open, see [quietParts]. */
    fun inPart(answer: BasalAnswer, part: PartRow?): BasalAnswer = when {
        answer.why != Why.Used -> answer
        part == null           -> answer.copy(factor = 1.0, why = Why.PartTooSmall)
        part.why != Why.Used   -> answer.copy(factor = 1.0, why = part.why)
        else                   -> answer
    }

    /** How good [basal] was on the newest [SCORE_DAYS] days, see [riseScores]. Only what would be used is checked: lowering. */
    fun quietScores(quiet: List<QuietSample>, now: Long, startOfDay: (Long) -> Long): Map<Bucket, Score> {
        val scores = HashMap<Bucket, Score>()
        for (hour in quiet) {
            if (now - hour.start > SCORE_DAYS * DAY_MS) continue
            val guess = basal(quiet, hour.situation, hour.start, startOfDay(hour.start)).factor
            val bucket = Bucket.of(hour.situation)
            scores[bucket] = (scores[bucket] ?: Score()) + scoreOf(guess, hour.ratio, hour.weight)
        }
        return scores
    }

    /** One line for each part of the week that has quiet hours, and whether basal may be lowered in it. */
    fun quietParts(quiet: List<QuietSample>, scores: Map<Bucket, Score>, now: Long): List<PartRow> {
        val total = scores.values.fold(Score()) { sum, score -> sum + score }
        val kept = quiet.filter { now - it.start <= KEEP_DAYS * DAY_MS && it.start <= now }
        return kept.groupBy { Bucket.of(it.situation) }.map { (bucket, samples) ->
            var sum = 0.0
            var weight = 0.0
            for (sample in samples) {
                val w = recency(now - sample.start) * sample.weight
                sum += w * sample.ratio
                weight += w
            }
            val score = scores[bucket] ?: Score()
            val (why, missing) = when {
                samples.size < MIN_PART_HOURS -> Why.PartTooSmall to MIN_PART_HOURS - samples.size
                !total.good || !closer(score) -> Why.NotBetter to 0
                else                          -> Why.Used to 0
            }
            PartRow(bucket, samples.size, if (weight > 0.0) round2(sum / weight) else 1.0, score, why, missing)
        }.sortedWith(compareBy({ !it.bucket.workDay }, { it.bucket.block }))
    }

    // ---- The loop side -------------------------------------------------------------------------

    /**
     * One number for the AutoISF numbers the loop uses now, never 0. Rises are only compared across
     * the same number: a rise with weaker AutoISF numbers says nothing about a factor on top of
     * stronger ones.
     */
    fun tuning(values: List<Double>): Int {
        var hash = 17
        for (value in values) hash = hash * 31 + (if (value.isFinite()) (value * 1000.0).roundToInt() else 0)
        return if (hash == 0) 1 else hash
    }

    /**
     * The ISF for the loop with the SMB factor of the learning on it, in mg/dl per U.
     *
     * [sens] is the ISF AutoISF worked out and [profileSens] the one of the profile. A factor above 1
     * makes the ISF smaller, so the loop gives more. The ISF never leaves the limits AutoISF has
     * itself, [minFactor] and [maxFactor] (autoISF_min and autoISF_max): where AutoISF is at its limit
     * already, the learning adds nothing.
     */
    fun sensWithFactor(sens: Double, profileSens: Double, factor: Double, minFactor: Double, maxFactor: Double): Double {
        if (!sens.isFinite() || sens <= 0.0 || !profileSens.isFinite() || profileSens <= 0.0 || !factor.isFinite() || factor <= 0.0) return sens
        val own = profileSens / sens
        val wanted = own * factor
        val limited = if (factor > 1.0) min(wanted, max(own, maxFactor)) else max(wanted, min(own, minFactor))
        if (limited <= 0.0) return sens
        return (profileSens / limited * 10.0).roundToLong() / 10.0
    }
}
