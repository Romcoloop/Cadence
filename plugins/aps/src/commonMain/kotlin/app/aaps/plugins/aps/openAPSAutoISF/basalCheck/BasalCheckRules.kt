package app.aaps.plugins.aps.openAPSAutoISF.basalCheck

import app.aaps.plugins.aps.openAPSAutoISF.mealDose.GlucosePoint
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

/**
 * Why a whole hour of the past says nothing about basal.
 *
 * The order is the order of the checks: an hour is counted under the first reason that applies, and
 * the card lists the reasons in this order.
 */
enum class HourSkip {

    /** A bolus or an SMB in the hour or a short time before it. */
    Bolus,

    /** Carbs in the hour or a short time before it. */
    Carbs,

    /** Glucose was low a short time before the hour: what follows is the way back up, not basal. */
    AfterLow,

    /** Too few glucose readings, or a gap in them. */
    NoData,

    /** Glucose moved faster than basal alone can move it. */
    TooSteep,

    /** No profile is known for that time. */
    NoProfile,

    /** Too much insulin from boluses was still working at the start of the hour. */
    BolusIob,

    /** The basal of the profile was different then. */
    BasalChanged,

    /**
     * Much insulin on top of the profile was still working at the start of the hour, or much was
     * missing: the loop was correcting with temp basals.
     */
    LoopCorrecting
}

/** What the glucose, the boluses and the carbs say about one whole hour. */
sealed interface HourVerdict {

    /** Nothing but basal worked in the hour. [driftMgdl] is the change of glucose in the hour, in mg/dl. */
    data class Quiet(val driftMgdl: Double) : HourVerdict

    /** Glucose went low in the hour with no bolus and no carbs before. */
    data class Low(val time: Long, val mgdl: Double) : HourVerdict

    data class Skip(val why: HourSkip) : HourVerdict
}

/** The numbers of one hour that only the app can work out. */
data class HourInsulin(
    /** IOB at the start and at the end of the hour, boluses and basal, in U. */
    val iobStart: Double,
    val iobEnd: Double,
    /** The part of [iobStart] that comes from boluses, in U. */
    val bolusIobStart: Double,
    /** Boluses plus basal above the profile given in the hour, in U. Below zero: the loop held basal back. */
    val aboveProfile: Double,
    /** The ISF of the profile at that time, in mg/dl per U. */
    val isfMgdl: Double,
    /** The basal of the profile then, in U/h, for the [BasalCheckRules.HOURS_BACK] hours before and for the hour itself. */
    val basalThen: List<Double>
)

/** What one quiet hour showed. */
data class HourNeed(
    /** Start of the hour. */
    val start: Long,
    /** Insulin the basal of the profile was short of in the hour, in U. Below zero: it was too much. */
    val needUnits: Double
)

/** A low in an hour with no bolus and no carbs before. */
data class BasalLow(
    /** Start of the hour with the low. */
    val hourStart: Long,
    val time: Long,
    val mgdl: Double
)

/** What one night said about one hour of the profile. */
data class BasalSample(
    /** Start of that hour of the profile on that day. */
    val hourStart: Long,
    /** Change the basal of the hour needed, in U/h. Below zero: less. */
    val needRate: Double
)

enum class BasalVerdict {

    /** Fewer than [BasalCheckRules.NIGHTS] quiet nights for this hour. */
    TooFewNights,
    Fits,
    Raise,
    Lower,

    /** The nights do not point the same way. */
    NightsDiffer,

    /** Glucose went low on basal alone after this hour. */
    LowOnBasal
}

/** One hour of the profile on the card. */
data class BasalRow(
    /** 0 to 23. */
    val hour: Int,
    /** The basal of the profile now, in U/h. */
    val rate: Double,
    /** The newest samples, newest first, at most [BasalCheckRules.NIGHTS]. */
    val samples: List<BasalSample>,
    val verdict: BasalVerdict,
    /** The basal that is suggested, in U/h. Null when nothing is suggested. */
    val suggested: Double? = null,
    /** The low behind [BasalVerdict.LowOnBasal]. */
    val low: BasalLow? = null
)

/**
 * The rules of the basal check: which hours of the past show basal alone, what the basal was short of
 * in them, and which change to suggest for an hour of the profile.
 *
 * Plain numbers in, plain numbers out, so every rule can be tested without the app. Nothing here
 * changes the profile: a suggestion is only shown.
 *
 * The numbers here are a careful first guess, not tested dosing.
 */
object BasalCheckRules {

    const val MINUTE_MS = 60_000L
    const val HOUR_MS = 60 * MINUTE_MS
    const val DAY_MS = 24 * HOUR_MS

    /** Glucose below this is a low: 3.9 mmol/l. */
    const val LOW_MGDL = 70.0

    /** Older hours are not looked at. */
    const val LOOK_BACK_DAYS = 7

    /** An hour is quiet only when the last bolus, of any kind, is at least this long before its start. */
    const val HOURS_AFTER_BOLUS = 3

    /** The same for carbs. They work longer than IOB shows. */
    const val HOURS_AFTER_CARBS = 4

    /** The same for a low: the way back up is not basal. */
    const val HOURS_AFTER_LOW = 3

    /** IOB from boluses at the start of the hour may be this part of one hour of basal at most. */
    const val MAX_BOLUS_IOB_SHARE = 0.25

    /**
     * IOB of every kind at the start of the hour, boluses and temp basals together, may be this part
     * of one hour of basal at most, above or below zero.
     *
     * More means the loop was correcting, and the hour does not show basal alone. With SMBs off the
     * loop corrects with temp basals. Those are no bolus, so [MAX_BOLUS_IOB_SHARE] does not see them.
     */
    const val MAX_IOB_SHARE = 0.5

    /** A quiet hour needs this many glucose readings: 10 of the 12 of a sensor with a reading every 5 minutes. */
    const val MIN_READINGS = 10

    /** The longest time without a reading inside a quiet hour, and at both of its ends. */
    const val MAX_GLUCOSE_GAP_MINUTES = 15

    /** A change of more than this in one hour is not basal: 2.0 mmol/l. */
    const val MAX_DRIFT_MGDL = 36.0

    /** Basal works late: what an hour was short of is put on this many hours before it. */
    const val HOURS_BACK = 3

    /** Of the [HOURS_BACK] hours after an hour of the profile, this many must be quiet in one night. */
    const val MIN_HOURS = 2

    /** A suggestion comes from this many newest nights. Both must point the same way. */
    const val NIGHTS = 2

    /** A need smaller than this part of the basal counts as "fits". */
    const val FITS_SHARE = 0.05

    /** This part of the smaller need of the nights is suggested. */
    const val DAMPING = 0.5

    /** One suggestion raises the basal of an hour by at most this part. */
    const val RAISE_STEP = 0.10

    /** One suggestion lowers the basal of an hour by at most this part. */
    const val LOWER_STEP = 0.20

    /** A low on basal alone lowers the hours before it by this part. One night is enough for that. */
    const val LOW_STEP = 0.10

    /** A low on basal alone counts for this many days. */
    const val LOW_LOOK_BACK_DAYS = 3

    /** Basal rates are whole steps of this, in U/h. */
    const val RATE_STEP = 0.01

    /** Two basal rates closer than this are the same rate. */
    const val SAME_RATE = 0.005

    /**
     * What the hour from [start] says. [glucose] is in the order of time. [bolusTimes] and [mealTimes]
     * hold every bolus (SMBs too) and all carbs and meals of the time around the hour.
     */
    fun verdict(start: Long, glucose: List<GlucosePoint>, bolusTimes: List<Long>, mealTimes: List<Long>): HourVerdict {
        val end = start + HOUR_MS
        if (bolusTimes.any { it >= start - HOURS_AFTER_BOLUS * HOUR_MS && it < end }) return HourVerdict.Skip(HourSkip.Bolus)
        if (mealTimes.any { it >= start - HOURS_AFTER_CARBS * HOUR_MS && it < end }) return HourVerdict.Skip(HourSkip.Carbs)
        if (glucose.any { it.time >= start - HOURS_AFTER_LOW * HOUR_MS && it.time < start && it.mgdl < LOW_MGDL })
            return HourVerdict.Skip(HourSkip.AfterLow)

        val readings = glucose.filter { it.time >= start && it.time < end }
        val lowest = readings.minByOrNull { it.mgdl }
        if (lowest != null && lowest.mgdl < LOW_MGDL) {
            val first = readings.first { it.mgdl < LOW_MGDL }
            return HourVerdict.Low(first.time, lowest.mgdl)
        }

        if (!covers(readings, start, end)) return HourVerdict.Skip(HourSkip.NoData)
        val drift = slopePerHour(readings, start)
        if (abs(drift) > MAX_DRIFT_MGDL) return HourVerdict.Skip(HourSkip.TooSteep)
        return HourVerdict.Quiet(drift)
    }

    /** True when the readings fill the hour: enough of them, and no long gap inside or at an end. */
    private fun covers(readings: List<GlucosePoint>, start: Long, end: Long): Boolean {
        if (readings.size < MIN_READINGS) return false
        val gap = MAX_GLUCOSE_GAP_MINUTES * MINUTE_MS
        if (readings.first().time - start > gap || end - readings.last().time > gap) return false
        return readings.zipWithNext().all { (a, b) -> b.time - a.time <= gap }
    }

    /**
     * The change of glucose in one hour, in mg/dl: the slope of the straight line through all readings.
     * A line through all of them is steadier than the last reading minus the first.
     */
    private fun slopePerHour(readings: List<GlucosePoint>, start: Long): Double {
        val xs = readings.map { (it.time - start).toDouble() / HOUR_MS }
        val ys = readings.map { it.mgdl }
        val meanX = xs.average()
        val meanY = ys.average()
        var top = 0.0
        var bottom = 0.0
        for (i in xs.indices) {
            top += (xs[i] - meanX) * (ys[i] - meanY)
            bottom += (xs[i] - meanX) * (xs[i] - meanX)
        }
        return if (bottom > 0.0) top / bottom else 0.0
    }

    /** True when so little bolus insulin still worked at the start of the hour that the hour shows basal. */
    fun bolusIobSmall(insulin: HourInsulin): Boolean {
        val basal = insulin.basalThen.lastOrNull() ?: return false
        return insulin.bolusIobStart <= MAX_BOLUS_IOB_SHARE * basal
    }

    /**
     * True when the loop was not correcting at the start of the hour: little IOB of any kind, above
     * or below zero.
     */
    fun loopWasQuiet(insulin: HourInsulin): Boolean {
        val basal = insulin.basalThen.lastOrNull() ?: return false
        return abs(insulin.iobStart) <= MAX_IOB_SHARE * basal
    }

    /**
     * For an hour with a low: true when no insulin on top of the profile pushed glucose down.
     *
     * IOB below zero is fine here. A low while the loop already held basal back says even more
     * clearly that the basal of the profile is too high.
     */
    fun noExtraInsulin(insulin: HourInsulin): Boolean {
        val basal = insulin.basalThen.lastOrNull() ?: return false
        return insulin.iobStart <= MAX_IOB_SHARE * basal
    }

    /**
     * True when the basal of the profile then is the basal of now, for the hours before the hour and
     * for the hour itself. [basalNow] holds the same hours of the profile of now, in the same order.
     *
     * After a change of the profile the hours behind it show the old basal, and are not used.
     */
    fun basalAsNow(insulin: HourInsulin, basalNow: List<Double>): Boolean =
        insulin.basalThen.size == basalNow.size &&
            insulin.basalThen.indices.all { abs(insulin.basalThen[it] - basalNow[it]) < SAME_RATE }

    /**
     * Insulin the basal of the profile was short of in a quiet hour, in U. Below zero: it was too much.
     *
     * [driftMgdl] over the ISF is the insulin that would have held glucose level. To that comes the
     * insulin that worked in the hour on top of the profile: what the loop gave above it, plus the IOB
     * that was used up. With a loop that held basal back, that part is below zero.
     */
    fun need(driftMgdl: Double, insulin: HourInsulin): Double? {
        if (insulin.isfMgdl <= 0.0) return null
        return driftMgdl / insulin.isfMgdl + insulin.aboveProfile + insulin.iobStart - insulin.iobEnd
    }

    /**
     * One row for each hour of the profile.
     *
     * [basalNow] is the basal of the profile now for the hours 0 to 23, in U/h. [hourOfDay] gives the
     * hour of the day of a time, in the time zone of the phone. [needs] and [lows] hold only hours with
     * the basal of now, little IOB from boluses and a loop that was not correcting.
     *
     * The need of a quiet hour belongs to the [HOURS_BACK] hours before it, because basal works late.
     * So an hour of the profile gets, for each night, the middle of the needs of the hours after it.
     */
    fun rows(needs: List<HourNeed>, lows: List<BasalLow>, basalNow: List<Double>, hourOfDay: (Long) -> Int, now: Long): List<BasalRow> {
        val oldest = now - LOOK_BACK_DAYS * DAY_MS

        // Start of an hour of the profile on one day -> the needs of the quiet hours after it.
        val byHour = HashMap<Long, MutableList<Double>>()
        for (need in needs) {
            for (back in 1..HOURS_BACK) {
                val hourStart = need.start - back * HOUR_MS
                if (hourStart >= oldest) byHour.getOrPut(hourStart) { mutableListOf() }.add(need.needUnits)
            }
        }
        val samples = byHour
            .filter { it.value.size >= MIN_HOURS }
            .map { BasalSample(it.key, it.value.average()) }
            .sortedByDescending { it.hourStart }

        val oldestLow = now - LOW_LOOK_BACK_DAYS * DAY_MS
        val newestLows = lows.filter { it.time >= oldestLow }.sortedByDescending { it.time }

        return basalNow.indices.map { hour ->
            val rate = basalNow[hour]
            val ofHour = samples.filter { hourOfDay(it.hourStart) == hour }.take(NIGHTS)
            val low = newestLows.firstOrNull { low -> (1..HOURS_BACK).any { hourOfDay(low.hourStart - it * HOUR_MS) == hour } }
            row(hour, rate, ofHour, low)
        }
    }

    /** The suggestion for one hour of the profile from its newest [samples] and a [low] behind it, if there is one. */
    fun row(hour: Int, rate: Double, samples: List<BasalSample>, low: BasalLow?): BasalRow {
        // A basal of zero is a choice of the user. No part of it can be suggested.
        if (rate <= 0.0) return BasalRow(hour, rate, samples, BasalVerdict.TooFewNights)

        // A low comes first, whatever the other nights say.
        if (low != null) {
            val lowered = roundRate(rate * (1.0 - LOW_STEP))
            return BasalRow(hour, rate, samples, BasalVerdict.LowOnBasal, lowered.takeIf { it < rate - SAME_RATE }, low)
        }

        if (samples.size < NIGHTS) return BasalRow(hour, rate, samples, BasalVerdict.TooFewNights)

        val fits = FITS_SHARE * rate
        val allMore = samples.all { it.needRate > fits }
        val allLess = samples.all { it.needRate < -fits }
        val allFit = samples.all { abs(it.needRate) <= fits }
        val change = when {
            // The smaller need of the nights, and only a part of it: one odd night must not move the profile far.
            allMore -> min(samples.minOf { it.needRate } * DAMPING, rate * RAISE_STEP)
            allLess -> max(samples.maxOf { it.needRate } * DAMPING, -rate * LOWER_STEP)
            allFit  -> return BasalRow(hour, rate, samples, BasalVerdict.Fits)
            else    -> return BasalRow(hour, rate, samples, BasalVerdict.NightsDiffer)
        }
        val suggested = max(roundRate(rate + change), RATE_STEP)
        return when {
            suggested > rate + SAME_RATE -> BasalRow(hour, rate, samples, BasalVerdict.Raise, suggested)
            suggested < rate - SAME_RATE -> BasalRow(hour, rate, samples, BasalVerdict.Lower, suggested)
            // The change is smaller than one step of the pump.
            else                         -> BasalRow(hour, rate, samples, BasalVerdict.Fits)
        }
    }

    private fun roundRate(rate: Double): Double = (rate / RATE_STEP).roundToLong() * RATE_STEP
}
