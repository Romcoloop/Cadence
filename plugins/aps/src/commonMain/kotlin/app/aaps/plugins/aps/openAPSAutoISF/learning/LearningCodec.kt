package app.aaps.plugins.aps.openAPSAutoISF.learning

import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** A rise the loop saw, kept until its time is over and it becomes a [RiseSample]. */
data class OpenRise(
    val start: Long,
    /** How much glucose went up in the 15 minutes that showed the rise, in mg/dl. */
    val slopeMgdl: Double,
    /** The sum of the factors that worked in the loop runs of the rise, and how many runs that were. */
    val factorSum: Double = 0.0,
    val runs: Int = 0,
    /** The AutoISF numbers of the newest of those runs, see [LearningRules.tuning]. 0: no run yet. */
    val tuning: Int = 0,
    /** A temp target or the step rules held the loop back in the rise. Such a rise is not learned from. */
    val paused: Boolean = false
) {

    /** The factor that worked in the rise: the mean over its loop runs. */
    val applied: Double get() = if (runs > 0) factorSum / runs else 1.0
}

/** How far the history is read, and what the loop noted on the way. */
data class LearningProgress(
    /** Quiet hours are looked at up to this time. 0: nothing is read yet. */
    val quietDone: Long = 0L,
    /** Rises that started before this time are looked at. */
    val risesDone: Long = 0L,
    /** The first time of the history that was read. */
    val readFrom: Long = 0L,
    /** Start of the newest rise that was looked at, for the rule of [LearningRules.RISE_GAP_MINUTES]. */
    val lastRiseStart: Long = 0L,
    /** Steps, and a heart rate, were found at some time. */
    val hasSteps: Boolean = false,
    val hasPulse: Boolean = false,
    /** The times the Automation action "Work day" ran, oldest first. */
    val workMarks: List<Long> = emptyList(),
    val open: List<OpenRise> = emptyList()
)

/**
 * Turns the samples and the progress of the learning into the text kept in the preferences, and back.
 *
 * Plain text with a version number in front, like `MealDoseCodec`. A line that cannot be read is
 * dropped: a broken store must never stop the loop. A sample that is lost only makes the model know
 * a little less.
 *
 * Numbers are stored as whole numbers to keep the text short: about 900 hours and 200 rises are kept.
 */
object LearningCodec {

    private const val VERSION = "1"
    private const val FIELD = ';'
    private const val LINE = '\n'
    private const val RISE = "R"
    private const val QUIET = "Q"
    private const val PROGRESS = "P"
    private const val WORK = "W"
    private const val OPEN = "O"
    private const val RISE_FIELDS = 15
    private const val QUIET_FIELDS = 10
    private const val PROGRESS_FIELDS = 7
    private const val OPEN_FIELDS = 7

    fun encodeSamples(rises: List<RiseSample>, quiet: List<QuietSample>): String =
        if (rises.isEmpty() && quiet.isEmpty()) ""
        else (listOf(VERSION) + rises.map { encodeRise(it) } + quiet.map { encodeQuiet(it) }).joinToString(LINE.toString())

    /** The rises and the quiet hours of [text], each in the order of time. Nothing for a text of another version. */
    fun decodeSamples(text: String): Pair<List<RiseSample>, List<QuietSample>> {
        val lines = text.split(LINE)
        if (lines.firstOrNull() != VERSION) return emptyList<RiseSample>() to emptyList()
        val rises = mutableListOf<RiseSample>()
        val quiet = mutableListOf<QuietSample>()
        for (line in lines.drop(1)) {
            val f = line.split(FIELD)
            when (f[0]) {
                RISE  -> decodeRise(f)?.let { rises += it }
                QUIET -> decodeQuiet(f)?.let { quiet += it }
            }
        }
        return rises.sortedBy { it.start } to quiet.sortedBy { it.start }
    }

    private fun situationFields(s: Situation): List<String> = listOf(
        s.minuteOfDay.toString(),
        if (s.workDay) "1" else "0",
        s.steps3h?.toString() ?: "",
        s.steps24h?.toString() ?: "",
        s.effortMinutes?.toString() ?: "",
        s.restingPulse?.let { tenths(it) } ?: ""
    )

    /** Reads the six fields of [situationFields] from [f], starting at [at]. */
    private fun situation(f: List<String>, at: Int): Situation? {
        val minute = f[at].toIntOrNull()?.takeIf { it in 0 until 24 * 60 } ?: return null
        return Situation(
            minuteOfDay = minute,
            workDay = f[at + 1] == "1",
            steps3h = f[at + 2].toIntOrNull()?.takeIf { it >= 0 },
            steps24h = f[at + 3].toIntOrNull()?.takeIf { it >= 0 },
            effortMinutes = f[at + 4].toIntOrNull()?.takeIf { it >= 0 },
            restingPulse = f[at + 5].toIntOrNull()?.let { it / 10.0 }
        )
    }

    private fun encodeRise(r: RiseSample): String = (
        listOf(RISE, r.start.toString()) + situationFields(r.situation) + listOf(
            tenths(r.slopeMgdl),
            r.mealSize?.toString() ?: "",
            thousandths(r.applied),
            r.tuning.toString(),
            r.end.code.toString(),
            r.peakMgdl.roundToInt().toString(),
            r.lowestMgdl.roundToInt().toString()
        )
        ).joinToString(FIELD.toString())

    private fun decodeRise(f: List<String>): RiseSample? {
        if (f.size < RISE_FIELDS) return null
        val applied = f[10].toIntOrNull()?.let { it / 1000.0 } ?: return null
        if (applied < LearningRules.LABEL_MIN || applied > LearningRules.LABEL_MAX) return null
        return RiseSample(
            start = f[1].toLongOrNull() ?: return null,
            situation = situation(f, 2) ?: return null,
            slopeMgdl = f[8].toIntOrNull()?.let { it / 10.0 } ?: return null,
            mealSize = f[9].singleOrNull(),
            applied = applied,
            tuning = f[11].toIntOrNull() ?: return null,
            end = f[12].singleOrNull()?.let { RiseEnd.fromCode(it) } ?: return null,
            peakMgdl = f[13].toIntOrNull()?.toDouble() ?: return null,
            lowestMgdl = f[14].toIntOrNull()?.toDouble() ?: return null
        )
    }

    private fun encodeQuiet(q: QuietSample): String =
        (listOf(QUIET, q.start.toString()) + situationFields(q.situation) + listOf(thousandths(q.ratio), thousandths(q.weight))).joinToString(FIELD.toString())

    private fun decodeQuiet(f: List<String>): QuietSample? {
        if (f.size < QUIET_FIELDS) return null
        val ratio = f[8].toIntOrNull()?.let { it / 1000.0 } ?: return null
        val weight = f[9].toIntOrNull()?.let { it / 1000.0 } ?: return null
        if (ratio < LearningRules.RATIO_MIN || ratio > LearningRules.RATIO_MAX) return null
        if (weight <= 0.0 || weight > LearningRules.LOW_HOUR_WEIGHT) return null
        return QuietSample(
            start = f[1].toLongOrNull() ?: return null,
            situation = situation(f, 2) ?: return null,
            ratio = ratio,
            weight = weight
        )
    }

    fun encodeProgress(p: LearningProgress): String {
        val lines = mutableListOf(
            VERSION,
            listOf(
                PROGRESS,
                p.quietDone.toString(),
                p.risesDone.toString(),
                p.readFrom.toString(),
                p.lastRiseStart.toString(),
                if (p.hasSteps) "1" else "0",
                if (p.hasPulse) "1" else "0"
            ).joinToString(FIELD.toString())
        )
        p.workMarks.forEach { lines += WORK + FIELD + it }
        p.open.forEach { rise ->
            lines += listOf(
                OPEN,
                rise.start.toString(),
                tenths(rise.slopeMgdl),
                thousandths(rise.factorSum),
                rise.runs.toString(),
                rise.tuning.toString(),
                if (rise.paused) "1" else "0"
            ).joinToString(FIELD.toString())
        }
        return lines.joinToString(LINE.toString())
    }

    /** A text that cannot be read gives the empty progress: the history is then read again from the start. */
    fun decodeProgress(text: String): LearningProgress {
        val lines = text.split(LINE)
        if (lines.firstOrNull() != VERSION) return LearningProgress()
        var progress = LearningProgress()
        val marks = mutableListOf<Long>()
        val open = mutableListOf<OpenRise>()
        for (line in lines.drop(1)) {
            val f = line.split(FIELD)
            when (f[0]) {
                PROGRESS -> if (f.size >= PROGRESS_FIELDS) {
                    progress = LearningProgress(
                        quietDone = f[1].toLongOrNull() ?: return LearningProgress(),
                        risesDone = f[2].toLongOrNull() ?: return LearningProgress(),
                        readFrom = f[3].toLongOrNull() ?: return LearningProgress(),
                        lastRiseStart = f[4].toLongOrNull() ?: return LearningProgress(),
                        hasSteps = f[5] == "1",
                        hasPulse = f[6] == "1"
                    )
                }

                WORK     -> f.getOrNull(1)?.toLongOrNull()?.let { marks += it }

                OPEN     -> if (f.size >= OPEN_FIELDS) {
                    val start = f[1].toLongOrNull()
                    val slope = f[2].toIntOrNull()
                    val sum = f[3].toLongOrNull()
                    val runs = f[4].toIntOrNull()
                    val tuning = f[5].toIntOrNull()
                    if (start != null && slope != null && sum != null && runs != null && runs >= 0 && tuning != null)
                        open += OpenRise(start, slope / 10.0, sum / 1000.0, runs, tuning, f[6] == "1")
                }
            }
        }
        return progress.copy(workMarks = marks.sorted(), open = open.sortedBy { it.start })
    }

    private fun tenths(value: Double): String = if (value.isFinite()) (value * 10.0).roundToLong().toString() else "0"

    private fun thousandths(value: Double): String = if (value.isFinite()) (value * 1000.0).roundToLong().toString() else "0"
}
