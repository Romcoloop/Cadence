package app.aaps.plugins.aps.openAPSAutoISF.mealDose

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** Why a confirmed meal dose is not given at this moment. */
enum class MealHold {

    None,

    /** No fresh glucose reading, or no profile. */
    NoGlucose,
    BelowTarget,
    Falling,

    /** The step rules saw movement a short time ago. */
    Moving,

    /** Only for a dose that waited: the loop is not closed, or it may not give SMBs. */
    LoopNotClosed,

    /** A bolus is in the queue of the pump or an SMB is being given. */
    PumpBusy
}

enum class MealSuggestionReason {

    /** Glucose went low after a meal with this dose. */
    LowAfterMeal,

    /** The dose is more than the share of the need it should be. */
    NeedIsLower,

    /** The dose is less than the share of the need it should be. */
    NeedIsHigher,

    /** Glucose went up far and early after the meals with this dose: a larger share can be given. */
    RiseIsHigh,

    /** Glucose hardly went up after the meals with this dose: a smaller share is enough. */
    RiseIsLow,

    /** No dose is set yet. */
    FirstDose
}

/** A new dose for one meal. Never used without the user: it is only shown, with an "Apply" button. */
data class MealSuggestion(
    val type: MealType,
    val current: Double,
    val suggested: Double,
    val reason: MealSuggestionReason,
    /** Meals the suggestion comes from. */
    val meals: Int,
    /** Middle value of the insulin need of those meals, in U. 0 for [MealSuggestionReason.LowAfterMeal]. */
    val medianNeed: Double,
    /** Start of the meal with the low. 0 for the other reasons. */
    val lowAt: Long = 0L,
    /** The lowest glucose of that meal, in mg/dl. 0 for the other reasons. */
    val lowMgdl: Double = 0.0,
    /** The kind of day the dose is for. [MealDay.Every] when days are not kept apart. */
    val day: MealDay = MealDay.Every,
    /** The share of the middle need the dose is led to: between [MealDoseRules.SHARE_MIN] and [MealDoseRules.SHARE_MAX]. */
    val share: Double = MealDoseRules.UPFRONT_SHARE,
    /** The rise after the meals with the dose of now, when there are enough of them. Null when not. */
    val rise: MealRise? = null
)

data class MealLearning(
    /** Meals that can be used for the dose so far, at most [MealDoseRules.MEALS_USED]. */
    val usable: Int,
    val suggestion: MealSuggestion?
)

/** How glucose usually goes up after a meal: how far, and how long until it is highest. */
data class MealRise(
    /** Middle value of the rise from the glucose at the button to the highest glucose, in mg/dl. */
    val riseMgdl: Double,
    /** Middle value of the minutes from the button to the highest glucose. Null when no meal has them. */
    val minutes: Int?,
    /** Meals the numbers come from. */
    val meals: Int
)

/**
 * The rules of the meal dose: when a dose may be given, what a meal needed, and which dose to
 * suggest. Plain numbers in, plain numbers out, so every rule can be tested without the app.
 *
 * The numbers here are a careful first guess, not tested dosing.
 */
object MealDoseRules {

    const val MINUTE_MS = 60_000L

    /** Glucose below this is a low: 3.9 mmol/l. */
    const val LOW_MGDL = 70.0

    /** Glucose this far below target still counts as "at target": less than what the screen shows. */
    const val TARGET_TOLERANCE_MGDL = 1.0

    /** A change of less than this in 5 minutes counts as falling: about 0.1 mmol/l. */
    const val FALLING_DELTA_MGDL = -2.0

    /** A glucose reading older than this is not used. */
    const val GLUCOSE_MAX_AGE_MINUTES = 10

    /** How long a confirmed dose waits for glucose. Then it is dropped. */
    const val WAIT_MINUTES = 60

    /** The time after the button that belongs to the meal. */
    const val MEAL_MINUTES = 240

    /** A second "Eating" is refused for this long after the first. */
    const val MINUTES_BETWEEN_MEALS = 90

    /** After movement the dose waits this long. */
    const val ACTIVITY_HOLD_MINUTES = 10

    /** The longest time without a glucose reading a meal may have and still be used. */
    const val MAX_GLUCOSE_GAP_MINUTES = 30

    /** The part of the insulin need of a usual meal that is given at once, before the rise says more. */
    const val UPFRONT_SHARE = 0.6

    /** The rise after the meals moves that part between these two, by [SHARE_STEP] at a time. */
    const val SHARE_MIN = 0.5
    const val SHARE_MAX = 0.8
    const val SHARE_STEP = 0.1

    /** A typical rise above this is high: 3.0 mmol/l. */
    const val RISE_HIGH_MGDL = 54.0

    /** A typical rise below this is low: 1.0 mmol/l. */
    const val RISE_LOW_MGDL = 18.0

    /** A high rise raises nothing when one of the meals went below this: 4.4 mmol/l. */
    const val RISE_SAFE_LOWEST_MGDL = 80.0

    /** A high rise raises the part only when glucose is highest within this time. */
    const val EARLY_PEAK_MINUTES = 120

    /** With the highest glucose later than this the meal is slow, and the dose does not go up. */
    const val LATE_PEAK_MINUTES = 150

    /** The first suggestion, when no dose is set, is this part of the dose the rule aims at. */
    const val FIRST_DOSE_SHARE = 0.5

    /** One suggestion raises the dose by at most this part. */
    const val RAISE_STEP = 0.10

    /** One suggestion lowers the dose by at most this part. */
    const val LOWER_STEP = 0.20

    /** The newest usable meals that are looked at. */
    const val MEALS_USED = 7

    /** Fewer usable meals than this, and no dose is suggested from the need. */
    const val MEALS_MIN = 5

    /** A raise needs this many usable meals with the dose of now. */
    const val MEALS_AFTER_CHANGE = 3

    /** A low in one of this many newest meals with the dose of now lowers the dose. */
    const val LOW_LOOK_BACK = 3

    /** Doses are whole steps of this, in U. */
    const val DOSE_STEP = 0.05

    /** No meal dose is ever more than this, in U. The settings have the same limit. */
    const val MAX_DOSE = 10.0

    /** A worked out need above this is taken as an error, in U. */
    const val MAX_NEED = 50.0

    /** Older meals are dropped from the store. */
    const val MAX_RECORDS = 60

    /**
     * The kind of day for a meal of [type] at [now].
     *
     * [workDayAt] is the last time the phone said "work day" (the Automation action, for example at
     * the place of work), 0 when it never did. [startOfDay] is the midnight before [now]. A day is a
     * work day from that moment until midnight. A time after [now] comes from a clock that was set
     * back and does not count.
     */
    fun day(type: MealType, splitDays: Boolean, workDayAt: Long, startOfDay: Long, now: Long): MealDay = when {
        !splitDays || !type.splitsDays -> MealDay.Every
        workDayAt in startOfDay..now   -> MealDay.Work
        else                           -> MealDay.Off
    }

    /** End of the time that belongs to the meal [record]. */
    fun end(record: MealRecord): Long = record.start + MEAL_MINUTES * MINUTE_MS

    /**
     * The dose for a meal of [size]: the dose of the settings times the size, as whole steps, and
     * never above [maxBolus] (the max bolus of AAPS) or [MAX_DOSE]. 0 when no dose is set.
     */
    fun units(baseDose: Double, size: MealSize, maxBolus: Double): Double {
        if (!baseDose.isFinite() || baseDose <= 0.0) return 0.0
        if (!maxBolus.isFinite() || maxBolus <= 0.0) return 0.0
        val wanted = roundToStep(baseDose * size.factor)
        val limit = floorToStep(min(MAX_DOSE, maxBolus))
        return max(0.0, min(wanted, limit))
    }

    /**
     * Says if a confirmed dose may be given now. The checks that keep glucose safe come first.
     *
     * [loopClosed] is passed as true for the moment the user confirms the dose: that is a bolus by
     * hand, which needs no closed loop. [bgMgdl], [deltaMgdl] and [targetMgdl] are null when there
     * is no fresh reading or no profile.
     */
    fun hold(bgMgdl: Double?, deltaMgdl: Double?, targetMgdl: Double?, moving: Boolean, loopClosed: Boolean, pumpBusy: Boolean): MealHold = when {
        bgMgdl == null || deltaMgdl == null || targetMgdl == null -> MealHold.NoGlucose
        !bgMgdl.isFinite() || !deltaMgdl.isFinite() || !targetMgdl.isFinite() -> MealHold.NoGlucose
        bgMgdl < targetMgdl - TARGET_TOLERANCE_MGDL -> MealHold.BelowTarget
        deltaMgdl < FALLING_DELTA_MGDL -> MealHold.Falling
        moving -> MealHold.Moving
        !loopClosed -> MealHold.LoopNotClosed
        pumpBusy -> MealHold.PumpBusy
        else -> MealHold.None
    }

    /**
     * What happened in the time of the meal [record], which ends at [end].
     *
     * The need is the insulin that would have brought glucose back to where it started:
     * the insulin that worked in that time ([insulinUnits] given, plus the IOB at the start, minus
     * [iobEnd] that is still to work), plus the insulin for the glucose change left at the end.
     *
     * [insulinUnits] and [iobEnd] are null when they could not be worked out.
     * [nextMealStart] is the start of the next meal, if there is one.
     */
    fun result(record: MealRecord, end: Long, glucose: List<GlucosePoint>, insulinUnits: Double?, iobEnd: Double?, nextMealStart: Long?): MealResult {
        val points = glucose.filter { it.time in record.start..end && it.mgdl.isFinite() && it.mgdl > 0.0 }.sortedBy { it.time }
        // The first of the highest readings, so a flat top counts from where it starts.
        val peakPoint = points.maxByOrNull { it.mgdl }
        val peak = peakPoint?.mgdl ?: 0.0
        val peakMinutes = peakPoint?.let { ((it.time - record.start) / MINUTE_MS).toInt() }
        val lowest = points.minOfOrNull { it.mgdl } ?: 0.0
        val last = points.lastOrNull()?.mgdl ?: 0.0
        val insulin = insulinUnits?.takeIf { it.isFinite() } ?: 0.0
        if (!complete(points, record.start, end) || insulinUnits == null || iobEnd == null || !insulinUnits.isFinite() || !iobEnd.isFinite())
            return MealResult(MealExclusion.NoData, 0.0, insulin, peak, lowest, last, peakMinutes)

        val startBg = if (record.startBgMgdl > 0.0) record.startBgMgdl else points.first().mgdl
        val need = if (record.isfMgdl > 0.0) insulin + record.iobStart - iobEnd + (last - startBg) / record.isfMgdl else Double.NaN
        val plausible = need.isFinite() && need > 0.0 && need <= MAX_NEED
        val exclusion = when {
            nextMealStart != null && nextMealStart > record.start && nextMealStart < end -> MealExclusion.NextMeal
            record.activity -> MealExclusion.Activity
            !plausible -> MealExclusion.Implausible
            else -> MealExclusion.None
        }
        return MealResult(exclusion, if (plausible) need else 0.0, insulin, peak, lowest, last, peakMinutes)
    }

    /** True when the readings cover the time from [start] to [end] with no long gap. */
    private fun complete(points: List<GlucosePoint>, start: Long, end: Long): Boolean {
        if (points.isEmpty()) return false
        val maxGap = MAX_GLUCOSE_GAP_MINUTES * MINUTE_MS
        var previous = start
        for (point in points) {
            if (point.time - previous > maxGap) return false
            previous = point.time
        }
        return end - previous <= maxGap
    }

    /**
     * The dose to suggest for the meal [type], from the meals in [records]. [current] is the dose
     * of the settings now.
     *
     * 1. A low after one of the newest meals with this dose: lower the dose by [LOWER_STEP].
     * 2. Else, with at least [MEALS_MIN] usable meals: aim at a share of the middle need, but never
     *    above the smallest need. Go there in steps: up by at most [RAISE_STEP] and only after
     *    [MEALS_AFTER_CHANGE] usable meals with the dose of now, down by at most [LOWER_STEP].
     *
     * The share is [UPFRONT_SHARE] at first. The rise of glucose after the usable meals with the
     * dose of now (at least [MEALS_AFTER_CHANGE]) moves it between [SHARE_MIN] and [SHARE_MAX]:
     * - a high rise ([RISE_HIGH_MGDL]) with the highest glucose within [EARLY_PEAK_MINUTES], and no
     *   meal below [RISE_SAFE_LOWEST_MGDL]: [SHARE_STEP] more than the dose is now;
     * - a low rise ([RISE_LOW_MGDL]): [SHARE_STEP] less than the dose is now, and no way up;
     * - the highest glucose later than [LATE_PEAK_MINUTES]: a slow meal, the dose does not go up;
     * - anything else: the dose stays where it is between [UPFRONT_SHARE] and [SHARE_MAX], so a
     *   share the rise has earned is not taken back by the next meal.
     *
     * A meal is usable when it was "usual", its result has no exclusion and glucose did not go low.
     *
     * [day]: with [MealDay.Work] or [MealDay.Off] only the meals of that kind of day count. With
     * [MealDay.Every] all meals of the type count.
     */
    fun learn(type: MealType, current: Double, records: List<MealRecord>, day: MealDay = MealDay.Every): MealLearning {
        val dose = if (current.isFinite() && current > 0.0) current else 0.0
        val done = records.filter { ofDay(it, type, day) && it.result != null }.sortedByDescending { it.start }
        val withThisDose = done.takeWhile { sameDose(it.baseDose, dose) }
        val usable = done.filter { usable(it) }.take(MEALS_USED)

        if (dose > 0.0) {
            val low = withThisDose.take(LOW_LOOK_BACK).firstOrNull { hadLow(it) }
            if (low != null) {
                val lower = max(0.0, roundToStep(min(dose * (1.0 - LOWER_STEP), dose - DOSE_STEP)))
                return MealLearning(usable.size, MealSuggestion(type, dose, lower, MealSuggestionReason.LowAfterMeal, 1, 0.0, low.start, low.result?.lowestMgdl ?: 0.0, day))
            }
        }
        if (usable.size < MEALS_MIN) return MealLearning(usable.size, null)

        val needs = usable.mapNotNull { it.result?.needUnits }
        val middle = median(needs)
        val smallest = needs.min()

        // The rise after the meals with the dose of now moves the share. With no dose there is nothing to tell yet.
        val own = withThisDose.filter { usable(it) }.take(MEALS_USED)
        val rise = if (dose > 0.0 && own.count { rise(it) != null } >= MEALS_AFTER_CHANGE) riseOf(own, MEALS_AFTER_CHANGE) else null
        val signal = riseSignal(rise, withThisDose.take(MEALS_USED))
        val shareNow = dose / middle
        val share = when {
            dose <= 0.0               -> UPFRONT_SHARE
            signal == RiseSignal.Low  -> if (shareNow > SHARE_MIN) max(SHARE_MIN, shareNow - SHARE_STEP) else shareNow
            signal == RiseSignal.Late -> min(shareNow, SHARE_MAX)
            signal == RiseSignal.High -> min(SHARE_MAX, max(UPFRONT_SHARE, shareNow) + SHARE_STEP)
            else                      -> min(SHARE_MAX, max(UPFRONT_SHARE, shareNow))
        }
        val target = min(share * middle, smallest)
        val reason: MealSuggestionReason
        val raw: Double
        when {
            dose <= 0.0 -> {
                reason = MealSuggestionReason.FirstDose
                raw = target * FIRST_DOSE_SHARE
            }

            target > dose -> {
                if (own.size < MEALS_AFTER_CHANGE) return MealLearning(usable.size, null)
                reason = if (signal == RiseSignal.High) MealSuggestionReason.RiseIsHigh else MealSuggestionReason.NeedIsHigher
                raw = min(target, max(dose * (1.0 + RAISE_STEP), dose + DOSE_STEP))
            }

            else -> {
                // The smallest need comes first: when it is the limit, the rise is not the reason.
                reason = if (signal == RiseSignal.Low && share * middle <= smallest) MealSuggestionReason.RiseIsLow else MealSuggestionReason.NeedIsLower
                raw = max(target, min(dose * (1.0 - LOWER_STEP), dose - DOSE_STEP))
            }
        }
        val suggested = min(MAX_DOSE, max(0.0, roundToStep(raw)))
        if (sameDose(suggested, dose)) return MealLearning(usable.size, null)
        return MealLearning(usable.size, MealSuggestion(type, dose, suggested, reason, usable.size, middle, day = day, share = share, rise = rise))
    }

    /** What the rise after the meals with the dose of now says about the share given at the start. */
    private enum class RiseSignal {

        /** Nothing to change: too few meals, no time of the highest glucose, or a rise in between. */
        None,

        /** Glucose hardly went up: less can be given at the start. */
        Low,

        /** Glucose was highest late: a slow meal, so the dose does not go up. */
        Late,

        /** Glucose went up far and early, and never came near low: more can be given at the start. */
        High
    }

    /** [rise] is of the usable meals with the dose of now, [newest] are all newest meals with that dose. */
    private fun riseSignal(rise: MealRise?, newest: List<MealRecord>): RiseSignal {
        if (rise == null) return RiseSignal.None
        val minutes = rise.minutes
        val nearLow = newest.any { record -> record.result?.lowestMgdl?.let { it > 0.0 && it < RISE_SAFE_LOWEST_MGDL } == true }
        return when {
            rise.riseMgdl < RISE_LOW_MGDL                                                             -> RiseSignal.Low
            minutes != null && minutes > LATE_PEAK_MINUTES                                            -> RiseSignal.Late
            rise.riseMgdl > RISE_HIGH_MGDL && minutes != null && minutes <= EARLY_PEAK_MINUTES && !nearLow -> RiseSignal.High
            else                                                                                      -> RiseSignal.None
        }
    }

    /**
     * How far glucose went up in the meal [record]: from the glucose at the button to the highest
     * one, in mg/dl. Null when one of the two is not known.
     */
    fun rise(record: MealRecord): Double? {
        val result = record.result ?: return null
        if (record.startBgMgdl <= 0.0 || result.peakMgdl <= 0.0) return null
        return max(0.0, result.peakMgdl - record.startBgMgdl)
    }

    /**
     * How glucose usually goes up after the meal [type]: the middle values of the meals the dose is
     * learned from (usable, the newest [MEALS_USED], of the kind of [day]). Null when none of them
     * has a rise.
     *
     * This is the line the card shows for the meal. The suggestion looks at the meals with the dose
     * of now only, see [learn].
     */
    fun typicalRise(type: MealType, records: List<MealRecord>, day: MealDay = MealDay.Every): MealRise? =
        riseOf(records.filter { ofDay(it, type, day) && usable(it) }.sortedByDescending { it.start }.take(MEALS_USED))

    /**
     * The middle rise of [meals] and the middle time to the highest glucose. Null when none of them
     * has a rise. The time is null when fewer than [timedMeals] of them have one.
     */
    private fun riseOf(meals: List<MealRecord>, timedMeals: Int = 1): MealRise? {
        val withRise = meals.filter { rise(it) != null }
        if (withRise.isEmpty()) return null
        val minutes = withRise.mapNotNull { it.result?.peakMinutes }
        return MealRise(
            riseMgdl = median(withRise.mapNotNull { rise(it) }),
            minutes = if (minutes.size < timedMeals) null else median(minutes.map { it.toDouble() }).roundToInt(),
            meals = withRise.size
        )
    }

    /** True for a meal of [type] that counts for [day]. */
    fun ofDay(record: MealRecord, type: MealType, day: MealDay): Boolean =
        record.type == type && (day == MealDay.Every || record.day == day)

    /** A meal the need-rule may use. */
    fun usable(record: MealRecord): Boolean {
        val result = record.result ?: return false
        return record.size == MealSize.Usual &&
            result.exclusion == MealExclusion.None &&
            result.needUnits > 0.0 &&
            result.lowestMgdl >= LOW_MGDL
    }

    /** Glucose went low after a meal whose dose was given, and nothing else explains the low. */
    fun hadLow(record: MealRecord): Boolean {
        val result = record.result ?: return false
        return record.given > 0.0 &&
            result.exclusion == MealExclusion.None &&
            result.lowestMgdl > 0.0 &&
            result.lowestMgdl < LOW_MGDL
    }

    fun sameDose(a: Double, b: Double): Boolean = abs(a - b) < DOSE_STEP / 2.0

    fun median(values: List<Double>): Double {
        if (values.isEmpty()) return 0.0
        val sorted = values.sorted()
        val half = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[half] else (sorted[half - 1] + sorted[half]) / 2.0
    }

    /** The nearest whole step of [DOSE_STEP]. */
    fun roundToStep(units: Double): Double = (units / DOSE_STEP).roundToLong() * DOSE_STEP_HUNDREDTHS / 100.0

    /** The whole step of [DOSE_STEP] at or below [units]. */
    fun floorToStep(units: Double): Double = floor(units / DOSE_STEP + 1e-9).toLong() * DOSE_STEP_HUNDREDTHS / 100.0

    /** [DOSE_STEP] as whole hundredths, so a rounded dose is exact: 2.2, not 2.2000000000000006. */
    private const val DOSE_STEP_HUNDREDTHS = 5L
}
