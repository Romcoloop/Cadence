package app.aaps.plugins.aps.openAPSAutoISF.learning

import kotlin.math.roundToInt

/**
 * One stored step count: the steps taken up to [time], as sums over the last 5, 30, 60 and 180 minutes.
 *
 * A watch and the phone store the same rows, see `StepWindows`. Only the row of 180 minutes is used
 * here: it has all windows with every version of the watch app. The values of 10 and 15 minutes are
 * left out, because an older watch app does not store them as sums.
 */
data class StepRow(val time: Long, val steps5: Int, val steps30: Int, val steps60: Int, val steps180: Int)

/** One heart rate reading: [bpm] beats per minute, measured over [durationMs] up to [time]. */
data class PulsePoint(val time: Long, val bpm: Double, val durationMs: Long)

/**
 * Steps and heart rate as the learning uses them. Plain numbers in, plain numbers out.
 *
 * Every answer is null when the data to work it out is missing. Missing data is never read as
 * "the user sat still".
 */
object ActivitySignals {

    private const val MINUTE_MS = 60_000L

    /** A step row older than this says nothing about now. */
    const val ROW_MAX_AGE_MINUTES = 15

    /** The resting heart rate of a night is read from the hours 0 to this one. */
    const val NIGHT_HOURS = 6

    /** A night needs this many heart rate readings. */
    const val NIGHT_MIN_READINGS = 30

    /** The usual resting heart rate is the middle one of this many nights before. */
    const val USUAL_NIGHTS = 14

    /** The usual resting heart rate needs this many nights. */
    const val USUAL_MIN_NIGHTS = 5

    /** A heart rate from this many times the usual resting one counts as effort. */
    const val EFFORT_PULSE = 1.5

    /** With more steps than this in 5 minutes the heart rate comes from walking. The steps already say that. */
    const val EFFORT_MAX_STEPS5 = 150

    /** Effort is counted over this many minutes before the moment. */
    const val EFFORT_MINUTES = 180

    /** The newest row at or before [time], not older than [maxAgeMs]. [rows] is in the order of time. */
    private fun rowAt(rows: List<StepRow>, time: Long, maxAgeMs: Long): StepRow? {
        var low = 0
        var high = rows.size - 1
        var found = -1
        while (low <= high) {
            val mid = (low + high) / 2
            if (rows[mid].time <= time) {
                found = mid
                low = mid + 1
            } else high = mid - 1
        }
        if (found < 0) return null
        val row = rows[found]
        return if (time - row.time <= maxAgeMs) row else null
    }

    /** Steps in the 3 hours before [time]. [rows] is in the order of time. */
    fun steps3h(rows: List<StepRow>, time: Long): Int? = rowAt(rows, time, ROW_MAX_AGE_MINUTES * MINUTE_MS)?.steps180

    /**
     * Steps from [from] to [to]. [rows] is in the order of time.
     *
     * Each row holds sums up to its own time. So the time is walked backwards: the newest row gives its
     * longest window that still fits, then the newest row before that window, and so on. No step is
     * counted twice. A stretch without rows adds nothing.
     */
    fun stepsBetween(rows: List<StepRow>, from: Long, to: Long): Int? {
        var cursor = to
        var sum = 0
        var found = false
        while (cursor > from) {
            val row = rowAt(rows, cursor, 180 * MINUTE_MS)
            if (row == null || row.time <= from) {
                cursor -= 180 * MINUTE_MS
                continue
            }
            found = true
            val room = row.time - from
            when {
                room >= 180 * MINUTE_MS -> {
                    sum += row.steps180
                    cursor = row.time - 180 * MINUTE_MS
                }

                room >= 60 * MINUTE_MS  -> {
                    sum += row.steps60
                    cursor = row.time - 60 * MINUTE_MS
                }

                room >= 30 * MINUTE_MS  -> {
                    sum += row.steps30
                    cursor = row.time - 30 * MINUTE_MS
                }

                else                    -> {
                    if (room >= 5 * MINUTE_MS) sum += row.steps5
                    cursor = row.time - 5 * MINUTE_MS
                }
            }
        }
        return if (found) sum else null
    }

    /**
     * The resting heart rate of one night: the value that 9 of 10 readings from [nightStart] to
     * [NIGHT_HOURS] hours later are above. Null with too few readings.
     */
    fun nightRest(pulse: List<PulsePoint>, nightStart: Long): Double? {
        val nightEnd = nightStart + NIGHT_HOURS * 60 * MINUTE_MS
        val readings = pulse.filter { it.time >= nightStart && it.time < nightEnd && it.bpm > 0.0 }.map { it.bpm }.sorted()
        if (readings.size < NIGHT_MIN_READINGS) return null
        return readings[readings.size / 10]
    }

    /** The usual resting heart rate: the middle one of the [nights] before. Null with too few nights. */
    fun usualRest(nights: List<Double>): Double? {
        if (nights.size < USUAL_MIN_NIGHTS) return null
        val sorted = nights.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2.0
    }

    /**
     * Minutes with effort that the steps do not show, in the [EFFORT_MINUTES] before [time]: the heart
     * rate is high, and there are few steps. [pulse] and [rows] are in the order of time.
     *
     * Null without heart rate readings in that time, or without a usual resting heart rate.
     */
    fun effortMinutes(pulse: List<PulsePoint>, rows: List<StepRow>, usualRest: Double?, time: Long): Int? {
        if (usualRest == null || usualRest <= 0.0) return null
        val from = time - EFFORT_MINUTES * MINUTE_MS
        val readings = pulse.filter { it.time > from && it.time <= time && it.bpm > 0.0 }
        if (readings.isEmpty()) return null
        var effortMs = 0L
        for (reading in readings) {
            if (reading.bpm < usualRest * EFFORT_PULSE) continue
            // The steps of the 5 minutes around the reading: the row that ends up to 5 minutes after it.
            val steps = rowAt(rows, reading.time + 5 * MINUTE_MS, 10 * MINUTE_MS)?.steps5
            if (steps != null && steps > EFFORT_MAX_STEPS5) continue
            effortMs += reading.durationMs.coerceIn(MINUTE_MS, 5 * MINUTE_MS)
        }
        return (effortMs.toDouble() / MINUTE_MS).roundToInt().coerceAtMost(EFFORT_MINUTES)
    }
}
