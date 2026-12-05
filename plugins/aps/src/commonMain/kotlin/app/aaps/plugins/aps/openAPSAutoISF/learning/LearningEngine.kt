package app.aaps.plugins.aps.openAPSAutoISF.learning

import app.aaps.plugins.aps.openAPSAutoISF.basalCheck.BasalCheckRules
import app.aaps.plugins.aps.openAPSAutoISF.basalCheck.HourVerdict
import app.aaps.plugins.aps.openAPSAutoISF.mealDose.GlucosePoint
import app.aaps.plugins.aps.openAPSAutoISF.steps.StepsActivityRules
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.concurrent.Volatile
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** What the learning asks of one loop run. Both factors are 1.0 when it asks for nothing. */
data class LearningRun(
    /** The factor for SMBs in a rise. It is put on the ISF by [LearningEngine.sens]. */
    val smbFactor: Double = 1.0,
    /** In a quiet time: basal and sensitivity of this run may not be above this part of the profile. */
    val basalFactor: Double = 1.0,
    /** One line for the log of the loop. Empty when both switches are off. */
    val log: String = ""
)

/** The samples of the last weeks, and how good the model was on them. Built again after new samples. */
data class LearnedModel(
    val rises: List<RiseSample>,
    val quiet: List<QuietSample>,
    val riseScores: RiseScores,
    val quietScores: Map<Bucket, Score>,
    val riseParts: List<PartRow>,
    val quietParts: List<PartRow>,
    /** The AutoISF numbers [riseParts] was made for. */
    val tuning: Int,
    val builtAt: Long
)

/**
 * Reads steps and heart rate for the learning, and keeps what it read for the next question. Made
 * for times that go forward: each question reads only what is new.
 *
 * Not safe for two callers at once.
 */
internal class ActivityReader(private val ports: LearningPorts) {

    private var rows: List<StepRow> = emptyList()
    private var pulse: List<PulsePoint> = emptyList()
    private var readFrom = 0L
    private var readTo = 0L

    /** Start of a night -> its resting heart rate. An old night without one is kept as null, so it is not read again. */
    private val nights = HashMap<Long, Double?>()

    var sawSteps = false
        private set
    var sawPulse = false
        private set

    suspend fun situation(time: Long, workDay: Boolean): Situation {
        read(time)
        val day = ports.startOfDay(time)
        // Before the night is over, the newest resting heart rate is the one of the night before.
        val night = if (time >= day + ActivitySignals.NIGHT_HOURS * LearningRules.HOUR_MS) day else dayBefore(day, 1)
        val rest = nightRest(night, time)
        val usualOfNight = usualRest(night, time)
        return Situation(
            minuteOfDay = ports.minuteOfDay(time),
            workDay = workDay,
            steps3h = ActivitySignals.steps3h(rows, time),
            steps24h = ActivitySignals.stepsBetween(rows, time - LearningRules.DAY_MS, time),
            effortMinutes = ActivitySignals.effortMinutes(pulse, rows, usualRest(day, time), time),
            restingPulse = if (rest != null && usualOfNight != null) rest - usualOfNight else null
        )
    }

    /** The midnight [days] days before the midnight [day]. Half a day is added so a day of 23 or 25 hours does not matter. */
    private fun dayBefore(day: Long, days: Int): Long = ports.startOfDay(day - days * LearningRules.DAY_MS + LearningRules.DAY_MS / 2)

    private suspend fun read(time: Long) {
        val from = time - LearningRules.DAY_MS - ActivitySignals.ROW_MAX_AGE_MINUTES * LearningRules.MINUTE_MS
        if (readTo == 0L || from < readFrom || time - readTo > KEPT_MS) {
            // Nothing is read yet, or the time is outside of what is kept.
            rows = ports.stepRows(from, time)
            pulse = ports.pulse(from, time)
            readFrom = from
            readTo = time
        } else if (time > readTo) {
            // A watch can bring rows in late, with their own older time. So the newest part is read again.
            val again = max(readFrom, readTo - LATE_MS)
            rows = rows.filter { it.time < again } + ports.stepRows(again, time)
            pulse = pulse.filter { it.time < again } + ports.pulse(again, time)
            readTo = time
            val oldest = time - KEPT_MS
            if (readFrom < oldest) {
                rows = rows.filter { it.time >= oldest }
                pulse = pulse.filter { it.time >= oldest }
                readFrom = oldest
            }
        }
        if (rows.isNotEmpty()) sawSteps = true
        if (pulse.isNotEmpty()) sawPulse = true
    }

    /** The resting heart rate of the night from [night]. Null when it is not over at [asOf], or has too few readings. */
    private suspend fun nightRest(night: Long, asOf: Long): Double? {
        if (nights.containsKey(night)) return nights[night]
        val end = night + ActivitySignals.NIGHT_HOURS * LearningRules.HOUR_MS
        if (asOf < end) return null
        val rest = ActivitySignals.nightRest(ports.pulse(night, end), night)
        // A night that is just over is asked again while it has no value: its heart rate can still come in.
        if (rest != null || ports.now() - end > LATE_NIGHT_MS) nights[night] = rest
        return rest
    }

    /** The usual resting heart rate before the night from [night]. */
    private suspend fun usualRest(night: Long, asOf: Long): Double? =
        ActivitySignals.usualRest((1..ActivitySignals.USUAL_NIGHTS).mapNotNull { nightRest(dayBefore(night, it), asOf) })

    private companion object {

        /** Steps and heart rate older than this are dropped. The model asks for one day back; the rest is room to step back a little. */
        const val KEPT_MS = 3 * LearningRules.DAY_MS

        /** Steps and heart rate of this long before the newest read are read again, see [read]. */
        const val LATE_MS = 30 * LearningRules.MINUTE_MS

        /** A night without a resting heart rate is asked again until it is over for this long. */
        const val LATE_NIGHT_MS = LearningRules.DAY_MS
    }
}

/**
 * The learning of AutoISF: it reads the history into samples ([catchUp]), builds the model from them,
 * and says for each loop run what the model asks for ([before], [sens]).
 *
 * See [LearningRules] for every rule. This class is the order of things and the store.
 *
 * Two things change dosing, each with its own switch:
 * - In a rise of glucose, a factor on the ISF makes SMBs stronger or weaker.
 * - In a quiet time, a limit makes basal and sensitivity lower. It never raises them.
 */
class LearningEngine(private val ports: LearningPorts) {

    /** Guards the progress text and [pending]: the loop run and [catchUp] both change the progress. */
    private val lock = Mutex()

    /** One [catchUp] at a time. */
    private val readLock = Mutex()

    @Volatile private var model: LearnedModel? = null
    @Volatile private var nowState: LearningNow? = null

    /** The samples, kept between two calls of [catchUp]. Null until the store is read. Only used under [readLock]. */
    private var rises: List<RiseSample>? = null
    private var quiet: List<QuietSample>? = null

    /** The rise of the loop run that is going on, between [before] and [sens]. */
    private var pending: Pending? = null

    private val nowReader = ActivityReader(ports)
    private val pastReader = ActivityReader(ports)

    private class Pending(val start: Long, val factor: Double)

    /**
     * True when [catchUp] has something to do: the model is not built yet, a new hour of history is
     * there, or the AutoISF numbers were changed.
     */
    fun due(): Boolean {
        if (!ports.smbOn && !ports.basalOn) return false
        val known = model ?: return true
        if (known.tuning != ports.tuning()) return true
        val progress = LearningCodec.decodeProgress(ports.progressText)
        return ports.now() - progress.quietDone >= LearningRules.HOUR_MS
    }

    /**
     * Start of a loop run: what the learning asks of it.
     *
     * [paused]: a temp target runs, or the step rules are slowing the loop down. Then the learning asks
     * for nothing, so two things never lower insulin for the same reason. A rise with such a run in
     * the hours it is looked at is not learned from later: how it ended says nothing about the factor.
     *
     * [resistance]: autosens sees now that more insulin is needed. Then basal is not lowered: what
     * happens now comes before what moments like this needed in the past.
     */
    suspend fun before(paused: Boolean, resistance: Boolean = false): LearningRun = lock.withLock {
        pending = null
        val smbOn = ports.smbOn
        val basalOn = ports.basalOn
        if (!smbOn && !basalOn) {
            nowState = null
            return@withLock LearningRun()
        }
        val now = ports.now()
        val stored = LearningCodec.decodeProgress(ports.progressText)
        var progress = withWorkMark(stored, now)
        val glucose = ports.glucoseBetween(now - LOOK_BACK_MS, now)
        val newest = glucose.maxOfOrNull { it.time }
        if (newest == null || now - newest > FRESH_MS) {
            if (progress != stored) ports.progressText = LearningCodec.encodeProgress(progress)
            nowState = LearningNow(time = now, smb = SmbAnswer(why = Why.NoData))
            return@withLock LearningRun(log = "learning: no fresh glucose, no change")
        }
        val grid = GlucoseGrid.of(glucose, now - LOOK_BACK_MS, newest)

        // A new rise is noted, so the factor that works in it can be kept with it.
        val lastStart = max(progress.lastRiseStart, progress.open.maxOfOrNull { it.start } ?: 0L)
        val fresh = LearningRules.riseStarts(grid, lastStart, newest - NEW_RISE_MS).firstOrNull()
        if (fresh != null) progress = progress.copy(open = (progress.open + OpenRise(fresh.time, fresh.slopeMgdl)).takeLast(MAX_OPEN))

        // A rise in which the loop is held back says nothing about the factor. How a rise ends is looked
        // at for OUTCOME_HOURS, so for that long a run that is held back is kept with the rise. This is
        // done here and not in sens(): a run that is held back often cannot give an SMB at all.
        val lastOpen = progress.open.lastOrNull()
        if (paused && lastOpen != null && !lastOpen.paused && now - lastOpen.start <= LearningRules.OUTCOME_HOURS * LearningRules.HOUR_MS)
            progress = progress.copy(open = progress.open.dropLast(1) + lastOpen.copy(paused = true))
        if (progress != stored) ports.progressText = LearningCodec.encodeProgress(progress)

        val current = progress.open.lastOrNull()?.takeIf { LearningRules.riseActive(grid, it.start) }
        val situation = nowReader.situation(now, workDay(now, progress.workMarks))
        val known = usedModel()
        val bucket = Bucket.of(situation)

        if (current != null) {
            val answer = when {
                !smbOn        -> SmbAnswer(why = Why.SwitchOff)
                paused        -> SmbAnswer(why = Why.Paused)
                known == null -> SmbAnswer(why = Why.TooFew)

                else          -> {
                    val meal = ports.mealsBetween(current.start - MEAL_BEFORE_MS, now).maxByOrNull { it.time }?.size
                    val raw = LearningRules.smb(known.rises, situation, current.slopeMgdl, meal, now, known.tuning, ports.smbMax)
                    LearningRules.inPart(raw, known.riseParts.firstOrNull { it.bucket == bucket })
                }
            }
            pending = Pending(current.start, answer.factor)
            nowState = LearningNow(now, rising = true, smb = answer, basal = null, situation = situation)
            return@withLock LearningRun(smbFactor = answer.factor, log = "learning: rise, SMB " + text(answer.factor, answer.similar, "rises", answer.why))
        }

        // The basal part works only in a quiet time, like the hours it learned from.
        val quietNow = !LearningRules.surgeBetween(grid, now - LearningRules.QUIET_AFTER_RISE_HOURS * LearningRules.HOUR_MS, now + 1)
        if (!quietNow) {
            nowState = LearningNow(now, rising = false, smb = SmbAnswer(why = Why.NoChange), basal = null, situation = situation)
            return@withLock LearningRun(log = "learning: a rise is not long over, no change")
        }
        val answer = when {
            !basalOn      -> BasalAnswer(why = Why.SwitchOff)
            paused        -> BasalAnswer(why = Why.Paused)
            resistance    -> BasalAnswer(why = Why.Resistance)
            known == null -> BasalAnswer(why = Why.TooFew)

            else          -> {
                val asked = LearningRules.inPart(LearningRules.basal(known.quiet, situation, now), known.quietParts.firstOrNull { it.bucket == bucket })
                // Less basal only while glucose is near the target or under it. Without a target nothing is lowered.
                val glucoseNow = grid.values.last()
                val target = if (asked.why == Why.Used) ports.targetMgdl(now) else null
                if (asked.why == Why.Used && (glucoseNow == null || target == null || !LearningRules.nearTarget(glucoseNow, target)))
                    asked.copy(factor = 1.0, why = Why.GlucoseHigh)
                else asked
            }
        }
        nowState = LearningNow(now, rising = false, smb = SmbAnswer(why = Why.NoChange), basal = answer, situation = situation)
        LearningRun(basalFactor = answer.factor, log = "learning: quiet, basal " + text(answer.factor, answer.similar, "hours", answer.why))
    }

    /**
     * In the loop run, after AutoISF worked out its ISF [sens]: the ISF with the SMB factor of
     * [before] on it. See [LearningRules.sensWithFactor] for the limits.
     *
     * [smbPossible] is false when this run cannot give an SMB: SMBs are off, the target is odd, or the
     * IOB is over its limit. The factor is for SMBs, so the ISF stays as it is then, and the run is not
     * counted for the rise.
     *
     * The factor that really worked is kept with the rise. So a rise in which AutoISF was at its limit
     * is later learned from as "no factor", which is what happened.
     */
    suspend fun sens(sens: Double, profileSens: Double, minFactor: Double, maxFactor: Double, smbPossible: Boolean = true): Double = lock.withLock {
        val rise = pending ?: return@withLock sens
        pending = null
        if (!smbPossible) {
            // Where the learning asked for nothing anyway, the card keeps its own reason for that.
            if (rise.factor != 1.0) nowState = nowState?.let { it.copy(smb = it.smb.copy(factor = 1.0, why = Why.NoSmb)) }
            return@withLock sens
        }
        var changed = if (rise.factor != 1.0) LearningRules.sensWithFactor(sens, profileSens, rise.factor, minFactor, maxFactor) else sens
        var worked = if (changed > 0.0 && sens > 0.0) sens / changed else 1.0
        if (abs(worked - 1.0) < NO_ROOM) {
            // No room inside the limits of AutoISF. What is left is only the rounding of the ISF.
            changed = sens
            worked = 1.0
        }
        if (rise.factor != 1.0) {
            // The card shows what worked, not what was asked for.
            nowState = nowState?.let {
                if (worked == 1.0) it.copy(smb = it.smb.copy(factor = 1.0, why = Why.AtLimit))
                else it.copy(smb = it.smb.copy(factor = worked))
            }
        }
        val progress = LearningCodec.decodeProgress(ports.progressText)
        val tuning = ports.tuning()
        val open = progress.open.map {
            if (it.start != rise.start) it
            else it.copy(factorSum = it.factorSum + worked, runs = it.runs + 1, tuning = tuning)
        }
        ports.progressText = LearningCodec.encodeProgress(progress.copy(open = open))
        changed
    }

    /**
     * Reads the next part of the history into samples: one day at most, so a long history is read in
     * steps and the caller can let other work in between. Returns true when nothing is left to read.
     * The model is built again then.
     */
    suspend fun catchUp(): Boolean = readLock.withLock {
        if (!ports.smbOn && !ports.basalOn) return@withLock true
        val now = ports.now()
        val keepFrom = ports.startOfDay(now - LearningRules.KEEP_DAYS * LearningRules.DAY_MS)
        var progress = lock.withLock {
            val stored = LearningCodec.decodeProgress(ports.progressText)
            withWorkMark(stored, now).also { if (it != stored) ports.progressText = LearningCodec.encodeProgress(it) }
        }
        val keptRises = rises
        val keptQuiet = quiet
        var knownRises: List<RiseSample>
        var knownQuiet: List<QuietSample>
        if (keptRises != null && keptQuiet != null) {
            knownRises = keptRises
            knownQuiet = keptQuiet
        } else {
            val stored = LearningCodec.decodeSamples(ports.samplesText)
            knownRises = stored.first
            knownQuiet = stored.second
        }
        if (progress.readFrom == 0L || progress.quietDone == 0L) {
            // Nothing is read yet, or the progress was lost: start from the oldest day that is kept.
            progress = progress.copy(quietDone = keepFrom, risesDone = keepFrom, readFrom = keepFrom, lastRiseStart = 0L)
            knownRises = emptyList()
            knownQuiet = emptyList()
        }
        // The app was off for longer than samples are kept.
        if (progress.quietDone < keepFrom) progress = progress.copy(quietDone = keepFrom)
        if (progress.risesDone < keepFrom) progress = progress.copy(risesDone = keepFrom)

        val hour = LearningRules.HOUR_MS
        val quietTarget = progress.quietDone + max(0L, (now - progress.quietDone) / hour) * hour
        val risesTarget = (now - LearningRules.OUTCOME_HOURS * hour) / LearningRules.GRID_MS * LearningRules.GRID_MS
        val quietTo = min(quietTarget, progress.quietDone + LearningRules.DAY_MS)
        val risesTo = max(progress.risesDone, min(risesTarget, progress.risesDone + LearningRules.DAY_MS))
        var changed = false
        var newRises: List<RiseSample> = knownRises
        var newQuiet: List<QuietSample> = knownQuiet
        var lastRiseStart = progress.lastRiseStart

        if (quietTo > progress.quietDone) {
            val found = readQuiet(progress.quietDone, quietTo, progress.workMarks)
            newQuiet = (knownQuiet.filter { it.start < progress.quietDone } + found)
            changed = true
        }
        if (risesTo > progress.risesDone) {
            val (found, last) = readRises(progress.risesDone, risesTo, progress)
            newRises = (knownRises.filter { it.start < progress.risesDone } + found)
            lastRiseStart = last
            changed = true
        }
        newQuiet = newQuiet.filter { it.start >= keepFrom }
        newRises = newRises.filter { it.start >= keepFrom }
        rises = newRises
        quiet = newQuiet

        if (changed) {
            ports.samplesText = LearningCodec.encodeSamples(newRises, newQuiet)
            lock.withLock {
                // The loop may have noted a rise or a work day in the meantime: those parts are read again.
                val fresh = LearningCodec.decodeProgress(ports.progressText)
                ports.progressText = LearningCodec.encodeProgress(
                    fresh.copy(
                        quietDone = quietTo,
                        risesDone = risesTo,
                        readFrom = progress.readFrom,
                        lastRiseStart = lastRiseStart,
                        hasSteps = fresh.hasSteps || pastReader.sawSteps,
                        hasPulse = fresh.hasPulse || pastReader.sawPulse,
                        open = fresh.open.filter { it.start >= risesTo - MATCH_MS }
                    )
                )
            }
        }
        val done = quietTo >= quietTarget && risesTo >= risesTarget
        if (done && (changed || model?.tuning != ports.tuning())) {
            model = build(newRises, newQuiet, now)
            ports.debug("Learning: model built from ${newRises.size} rises and ${newQuiet.size} quiet hours")
        }
        done
    }

    /** Everything the card shows. */
    fun state(): LearningState {
        val smbOn = ports.smbOn
        val basalOn = ports.basalOn
        if (!smbOn && !basalOn) return LearningState()
        val progress = LearningCodec.decodeProgress(ports.progressText)
        val known = model
        val daysRead =
            if (known != null) LearningRules.KEEP_DAYS
            else if (progress.readFrom == 0L) 0
            else ((min(progress.quietDone, progress.risesDone) - progress.readFrom) / LearningRules.DAY_MS).toInt().coerceIn(0, LearningRules.KEEP_DAYS - 1)
        return LearningState(
            smbOn = smbOn,
            basalOn = basalOn,
            smbMax = ports.smbMax,
            daysRead = daysRead,
            daysToRead = LearningRules.KEEP_DAYS,
            rises = known?.rises?.size ?: 0,
            quietHours = known?.quiet?.size ?: 0,
            builtAt = known?.builtAt ?: 0L,
            riseRows = known?.riseParts ?: emptyList(),
            quietRows = known?.quietParts ?: emptyList(),
            riseScore = known?.riseScores?.all?.values?.fold(Score()) { sum, score -> sum + score } ?: Score(),
            quietScore = known?.quietScores?.values?.fold(Score()) { sum, score -> sum + score } ?: Score(),
            hasSteps = progress.hasSteps || nowReader.sawSteps,
            hasPulse = progress.hasPulse || nowReader.sawPulse,
            now = nowState
        )
    }

    /**
     * The model for this run. After a change of the AutoISF numbers the parts of the week are worked
     * out for the new numbers at once: the run must not make SMBs stronger on what the old numbers
     * showed. The model itself is built again by the next [catchUp], see [due].
     */
    private fun usedModel(): LearnedModel? {
        val known = model ?: return null
        val tuning = ports.tuning()
        if (known.tuning == tuning) return known
        return known.copy(riseParts = LearningRules.riseParts(known.rises, known.riseScores, known.builtAt, tuning), tuning = tuning)
    }

    private fun build(rises: List<RiseSample>, quiet: List<QuietSample>, now: Long): LearnedModel {
        val tuning = ports.tuning()
        val riseScores = LearningRules.riseScores(rises, now, ports.smbMax, ports::startOfDay)
        val quietScores = LearningRules.quietScores(quiet, now, ports::startOfDay)
        return LearnedModel(
            rises = rises,
            quiet = quiet,
            riseScores = riseScores,
            quietScores = quietScores,
            riseParts = LearningRules.riseParts(rises, riseScores, now, tuning),
            quietParts = LearningRules.quietParts(quiet, quietScores, now),
            tuning = tuning,
            builtAt = now
        )
    }

    /** [progress] with the newest run of the Automation action "Work day" in it, and without marks that are too old. */
    private fun withWorkMark(progress: LearningProgress, now: Long): LearningProgress {
        val at = ports.workDayAt
        val oldest = now - (LearningRules.KEEP_DAYS + MARK_EXTRA_DAYS) * LearningRules.DAY_MS
        var marks = progress.workMarks
        if (at > 0L && at <= now && at !in marks) marks = (marks + at).sorted()
        if (marks.any { it < oldest }) marks = marks.filter { it >= oldest }
        return if (marks == progress.workMarks) progress else progress.copy(workMarks = marks)
    }

    private fun workDay(time: Long, marks: List<Long>): Boolean {
        val day = ports.startOfDay(time)
        val marked = marks.any { it in day..time }
        // Before the first mark that is known, nobody says whether the action was in use.
        val inUse = marks.isNotEmpty() && time >= ports.startOfDay(marks.first())
        return LearningRules.workDay(ports.minuteOfDay(time), ports.weekday(time), marked, inUse)
    }

    /** The quiet hours from [from] to [to], see [quietSample]. */
    private suspend fun readQuiet(from: Long, to: Long, marks: List<Long>): List<QuietSample> {
        val hour = LearningRules.HOUR_MS
        val lead = QUIET_LEAD_HOURS * hour
        val glucose = ports.glucoseBetween(from - lead, to).sortedBy { it.time }
        if (glucose.isEmpty()) return emptyList()
        val grid = GlucoseGrid.of(glucose, from - lead, to)
        val meals = ports.carbTimesBetween(from - lead, to) + ports.mealsBetween(from - lead, to).map { it.time }
        val found = mutableListOf<QuietSample>()
        var start = from
        while (start + hour <= to) {
            try {
                quietSample(start, glucose, grid, meals, marks)?.let { found += it }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // One hour that cannot be worked out must not stop the others.
                ports.error("Learning: hour $start not read", e)
            }
            start += hour
        }
        return found
    }

    /**
     * What the hour from [start] says about basal. Null when it says nothing: a meal or a rise before
     * it, a low before it, missing glucose, a fast change, or too much insulin at work.
     *
     * The first checks are the ones of the basal check (`BasalCheckRules.verdict`). An SMB before the
     * hour is allowed here, other than there: the insulin that still works is counted in.
     */
    private suspend fun quietSample(start: Long, glucose: List<GlucosePoint>, grid: GlucoseGrid, meals: List<Long>, marks: List<Long>): QuietSample? {
        val hour = LearningRules.HOUR_MS
        val verdict = BasalCheckRules.verdict(start, glucose, emptyList(), meals)
        if (verdict is HourVerdict.Skip) return null
        if (LearningRules.surgeBetween(grid, start - LearningRules.QUIET_AFTER_RISE_HOURS * hour, start + hour)) return null
        val insulin = ports.hourInsulin(start) ?: return null
        val basal = insulin.basalThen.lastOrNull() ?: return null
        if (basal <= 0.0) return null
        return when (verdict) {
            is HourVerdict.Low   ->
                if (insulin.iobStart <= LearningRules.LOW_HOUR_MAX_IOB * basal)
                    QuietSample(start, pastReader.situation(start, workDay(start, marks)), LearningRules.LOW_HOUR_RATIO, LearningRules.LOW_HOUR_WEIGHT)
                else null

            is HourVerdict.Quiet -> {
                val weight = LearningRules.quietWeight(insulin.iobStart, basal) ?: return null
                val need = BasalCheckRules.need(verdict.driftMgdl, insulin) ?: return null
                val ratio = LearningRules.quietRatio(need, basal) ?: return null
                QuietSample(start, pastReader.situation(start, workDay(start, marks)), ratio, weight)
            }

            is HourVerdict.Skip  -> null
        }
    }

    /**
     * The rises that started from [from] up to, but not at, [to], with how they ended. Also returns
     * the start of the newest rise that was seen, for the next call.
     */
    private suspend fun readRises(from: Long, to: Long, progress: LearningProgress): Pair<List<RiseSample>, Long> {
        val hour = LearningRules.HOUR_MS
        val gridFrom = from - RISE_LEAD_HOURS * hour
        val gridTo = to + LearningRules.OUTCOME_HOURS * hour
        val grid = GlucoseGrid.of(ports.glucoseBetween(gridFrom, gridTo), gridFrom, gridTo)
        val starts = LearningRules.riseStarts(grid, progress.lastRiseStart, from)
        val meals = ports.mealsBetween(from - hour, to + hour)
        val found = mutableListOf<RiseSample>()
        var last = progress.lastRiseStart
        for ((index, start) in starts.withIndex()) {
            if (start.time >= to) break
            last = start.time
            val next = starts.getOrNull(index + 1)?.time ?: Long.MAX_VALUE
            val until = min(start.time + LearningRules.OUTCOME_HOURS * hour, next)
            try {
                riseSample(start, until, grid, meals, progress)?.let { found += it }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // One rise that cannot be worked out must not stop the others.
                ports.error("Learning: rise ${start.time} not read", e)
            }
        }
        return found to last
    }

    /**
     * The rise from [start] as a sample. Null when it says nothing about the factor: the loop was held
     * back in it, a temp target ran, or glucose or the profile of its time are missing.
     */
    private suspend fun riseSample(start: RiseStart, until: Long, grid: GlucoseGrid, meals: List<MealMark>, progress: LearningProgress): RiseSample? {
        val open = progress.open.filter { abs(it.start - start.time) <= MATCH_MS }.minByOrNull { abs(it.start - start.time) }
        // The history is asked for the temp target, so this also holds for a rise the loop did not note.
        if (open?.paused == true || ports.tempTargetBetween(start.time, until)) return null
        val iobEnd = ports.iob(until) ?: return null
        val isf = ports.isfMgdl(until) ?: return null
        val target = ports.targetMgdl(until) ?: return null
        val outcome = LearningRules.outcome(grid, start.time, until, iobEnd, isf, target) ?: return null
        val meal = meals.filter { it.time >= start.time - MEAL_BEFORE_MS && it.time <= start.time + MEAL_AFTER_MS }.maxByOrNull { it.time }?.size
        // A rise the loop did not run in has no factor and no AutoISF numbers of its own.
        val noted = open?.takeIf { it.runs > 0 }
        return RiseSample(
            start = start.time,
            situation = pastReader.situation(start.time, workDay(start.time, progress.workMarks)),
            slopeMgdl = start.slopeMgdl,
            mealSize = meal,
            applied = noted?.applied ?: 1.0,
            tuning = noted?.tuning ?: 0,
            end = outcome.end,
            peakMgdl = outcome.peakMgdl,
            lowestMgdl = outcome.lowestMgdl
        )
    }

    /** "x1.06 (14 rises like this)" or "no change (...)", for the log of the loop. */
    private fun text(factor: Double, similar: Int, unit: String, why: Why): String {
        val reason = when (why) {
            Why.Used          -> "$similar $unit like this"
            Why.SwitchOff     -> "switch is off"
            Why.NoChange      -> "$similar $unit like this say so"
            Why.TooFew        -> "only $similar $unit like this"
            Why.PartTooSmall  -> "too few $unit in this part of the week"
            Why.NotBetter     -> "not better than no change on the past"
            Why.AfterLow      -> "a low after a rise in the last days"
            Why.TuningChanged -> "too few rises with the AutoISF numbers of now"
            Why.OnlyShown     -> "more basal is only shown"
            Why.Paused        -> "temp target or step rules"
            Why.NoSmb         -> "no SMB in this run"
            Why.AtLimit       -> "AutoISF is at its limit"
            Why.Resistance    -> "autosens sees resistance now"
            Why.GlucoseHigh   -> "glucose is well above the target"
            Why.NoData        -> "no fresh glucose"
        }
        return if (factor != 1.0) "x${StepsActivityRules.formatFactor(factor)} ($reason)" else "no change ($reason)"
    }

    companion object {

        /** Glucose of this long is read for one loop run: the 3 hours a quiet time looks back, and the lead of a rise. */
        private const val LOOK_BACK_MS = 5 * LearningRules.HOUR_MS

        /** Glucose older than this is not fresh. */
        private const val FRESH_MS = 12 * LearningRules.MINUTE_MS

        /** A rise the loop missed is still noted when it started in this time before now. */
        private const val NEW_RISE_MS = 30 * LearningRules.MINUTE_MS

        /** Rises the loop keeps until they are looked at. */
        private const val MAX_OPEN = 8

        /** A factor that changes the ISF by less than this did not work: 0.5 %. */
        private const val NO_ROOM = 0.005

        /** A rise found in the history and one the loop noted are the same rise when their starts are this close. */
        private const val MATCH_MS = 20 * LearningRules.MINUTE_MS

        /** The "Eating" button belongs to a rise when it was used this long before its start, or this long after. */
        private const val MEAL_BEFORE_MS = 45 * LearningRules.MINUTE_MS
        private const val MEAL_AFTER_MS = 15 * LearningRules.MINUTE_MS

        /** Glucose and meals are read this many hours before the first quiet hour: the longest look back of the checks. */
        private const val QUIET_LEAD_HOURS = 5

        /** Glucose is read this many hours before the first rise, for the low before it. */
        private const val RISE_LEAD_HOURS = 2

        /** Work day marks are kept this many days longer than samples. */
        private const val MARK_EXTRA_DAYS = 14
    }
}
