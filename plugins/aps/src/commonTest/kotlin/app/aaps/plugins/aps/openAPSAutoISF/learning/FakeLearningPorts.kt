package app.aaps.plugins.aps.openAPSAutoISF.learning

import app.aaps.plugins.aps.openAPSAutoISF.basalCheck.HourInsulin
import app.aaps.plugins.aps.openAPSAutoISF.mealDose.GlucosePoint

/**
 * The app as [LearningEngine] sees it, with every answer set by the test. UTC is the time zone of the
 * phone, and the history is a rule, not a list: [glucoseAt] says the glucose of any time.
 */
class FakeLearningPorts : LearningPorts {

    override var smbOn = true
    override var basalOn = true
    override var smbMax = 1.10

    /** Noon of day 20001. 1970-01-01 was a Thursday, so that day is a Saturday. */
    var time = 20001 * LearningRules.DAY_MS + 12 * LearningRules.HOUR_MS

    override var workDayAt = 0L

    var tuningNow = 7

    override var samplesText = ""
    override var progressText = ""

    /** Glucose in mg/dl at a time, null for no reading. A reading every 5 minutes is made from it. */
    var glucoseAt: (Long) -> Double? = { 100.0 }

    var carbTimes = listOf<Long>()
    var meals = listOf<MealMark>()

    /** The answer of [hourInsulin]: no IOB, nothing above the profile, ISF 40, basal 0.80. */
    var insulin: (Long) -> HourInsulin? = { HourInsulin(0.0, 0.0, 0.0, 0.0, 40.0, listOf(0.80)) }
    var iobAt: (Long) -> Double? = { 0.0 }
    var isf: Double? = 40.0
    var target: Double? = 100.0
    var tempTarget: (Long) -> Boolean = { false }
    var steps = listOf<StepRow>()
    var heart = listOf<PulsePoint>()

    /** How often the history was read. */
    var historyReads = 0

    val errors = mutableListOf<String>()

    override fun now(): Long = time

    override fun startOfDay(time: Long): Long = time - time % LearningRules.DAY_MS

    override fun minuteOfDay(time: Long): Int = ((time % LearningRules.DAY_MS) / LearningRules.MINUTE_MS).toInt()

    override fun weekday(time: Long): Int = ((time / LearningRules.DAY_MS + 3) % 7).toInt() + 1

    override fun tuning(): Int = tuningNow

    override suspend fun glucoseBetween(from: Long, to: Long): List<GlucosePoint> {
        historyReads++
        val step = LearningRules.GRID_MS
        val points = mutableListOf<GlucosePoint>()
        var at = (from + step - 1) / step * step
        // Nothing is known about the time after now.
        while (at <= to && at <= time) {
            glucoseAt(at)?.let { points += GlucosePoint(at, it) }
            at += step
        }
        return points
    }

    override suspend fun carbTimesBetween(from: Long, to: Long): List<Long> {
        historyReads++
        return carbTimes.filter { it in from..to }
    }

    override suspend fun mealsBetween(from: Long, to: Long): List<MealMark> = meals.filter { it.time in from..to }

    override suspend fun hourInsulin(start: Long): HourInsulin? {
        historyReads++
        return insulin(start)
    }

    override suspend fun iob(time: Long): Double? = iobAt(time)

    override suspend fun isfMgdl(time: Long): Double? = isf

    override suspend fun targetMgdl(time: Long): Double? = target

    /** [tempTarget] is asked for every minute of the time. */
    override suspend fun tempTargetBetween(from: Long, to: Long): Boolean {
        var at = from
        while (at <= to) {
            if (tempTarget(at)) return true
            at += LearningRules.MINUTE_MS
        }
        return false
    }

    override suspend fun stepRows(from: Long, to: Long): List<StepRow> = steps.filter { it.time in from..to }

    override suspend fun pulse(from: Long, to: Long): List<PulsePoint> = heart.filter { it.time in from..to }

    override fun debug(message: String) = Unit

    override fun error(message: String, cause: Throwable?) {
        errors += message
    }
}
