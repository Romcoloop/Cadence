package app.aaps.plugins.aps.openAPSAutoISF.mealDose

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.concurrent.Volatile
import kotlin.math.max
import kotlin.math.min

/** Why the "Eating" button does nothing. */
enum class MealRefusal {

    /** The switch in the settings is off. */
    Off,

    /** A confirmed dose waits already. */
    DoseWaits,

    /** The last meal was started a short time ago. */
    TooSoon
}

/** What the "Eating" button would do now. Shown to the user before the dose is confirmed. */
data class MealPreview(
    val type: MealType,
    val size: MealSize,
    /** The kind of day the dose is taken from. [MealDay.Every] when days are not kept apart for this meal. */
    val day: MealDay,
    /** The dose for this meal, day and size, in U. 0 when no dose is set. */
    val units: Double,
    val refusal: MealRefusal?,
    /** Why the dose would wait. [MealHold.None] when it would be given at once. */
    val hold: MealHold,
    val bgMgdl: Double?,
    val iob: Double?,
    /** For [MealRefusal.TooSoon]. */
    val minutesSinceLastMeal: Int
)

/** What the "Eating" button did. */
sealed interface MealStart {

    /** The dose was handed to the pump. */
    data class Given(val units: Double) : MealStart

    /** The dose waits until [until], because of [hold]. */
    data class Waits(val units: Double, val hold: MealHold, val until: Long) : MealStart

    /** No dose is set for this meal. The meal is only noted. */
    data object Noted : MealStart

    data class Refused(val refusal: MealRefusal, val minutesSinceLastMeal: Int) : MealStart

    /** AAPS did not take the bolus. [message] is the reason it gave. */
    data class Failed(val message: String) : MealStart
}

/** One dose on the card: a meal, and with days kept apart also the kind of day. */
data class MealDoseInfo(
    val type: MealType,
    /** [MealDay.Every] when days are not kept apart for this meal. */
    val day: MealDay,
    /** The dose of the settings for a usual meal, in U. */
    val dose: Double,
    val learning: MealLearning,
    /** The dose before the last "Apply", when it can be put back. */
    val undoTo: Double?,
    /** The newest meal of this type that has its result. */
    val last: MealRecord?,
    /**
     * How glucose usually goes up after this meal, for the line on the card. Null when no usable
     * meal has it. A suggestion carries its own, of the meals with the dose of now.
     */
    val rise: MealRise? = null
)

/** All the card shows. */
data class MealDoseState(
    val enabled: Boolean = false,
    val waiting: WaitingDose? = null,
    /** Why the dose in [waiting] is not given now. */
    val waitingHold: MealHold = MealHold.None,
    val meals: List<MealDoseInfo> = emptyList(),
    /** The meal the clock points to. */
    val mealNow: MealType = MealType.Lunch,
    /** The user keeps work days and days off apart. */
    val splitDays: Boolean = false,
    /** What today is so far: [MealDay.Work] or [MealDay.Off]. [MealDay.Every] when days are not kept apart. */
    val dayNow: MealDay = MealDay.Every,
    /** The max bolus of AAPS, in U. */
    val maxBolus: Double = 0.0,
    /** Why the last dose was not given, when AAPS or the pump refused it. */
    val failure: String? = null
)

/**
 * The meal dose: a dose for each main meal that the user starts with the "Eating" button.
 *
 * **Giving the dose.** The button asks first. After the user confirms, the dose is given at once when
 * glucose is at or above target and does not fall ([MealDoseRules.hold]). If not, it is kept and
 * checked again after every loop run, for [MealDoseRules.WAIT_MINUTES] at most. A dose is taken out of
 * the store before it goes to the pump, so it can never be given twice. While a dose waits the loop
 * gives no SMB ([holdsSmb]): the SMB would be worked out without the dose that is about to come.
 * A dose that waited is given only when the loop may give a bolus by itself.
 *
 * **Learning the dose.** Each meal is kept with what happened in the [MealDoseRules.MEAL_MINUTES]
 * after it. From these meals [MealDoseRules.learn] suggests a dose. A suggestion is only shown:
 * [apply] writes it to the settings, and only from a button after a confirmation.
 *
 * **Work days and days off.** When the user keeps them apart, lunch and dinner have a second dose
 * for days off, and each kind of day learns from its own meals ([MealDoseRules.day]).
 */
class MealDoseEngine(private val ports: MealDosePorts) {

    private class RefusedBolus(val mealStart: Long, val message: String)

    /** One at a time: the button, the check after a loop run and the card all read and write the same store. */
    private val mutex = Mutex()

    /** Boluses AAPS refused or the pump failed. Filled from a callback, read under [mutex]. */
    private val refusedBoluses = Channel<RefusedBolus>(Channel.UNLIMITED)

    /** The last time the step rules slowed the loop down. Kept in memory only. */
    @Volatile private var lastActivityAt = 0L

    @Volatile private var lastFailure: String? = null

    /**
     * True while a confirmed dose waits. The loop gives no SMB then.
     *
     * Read by the loop at every run, so it must not fail and must end by itself: the time of the dose
     * is checked here as well, and a dose from a clock that was set back does not count.
     */
    fun holdsSmb(now: Long): Boolean =
        try {
            ports.enabled && waiting()?.let { alive(it, now) } == true
        } catch (e: Exception) {
            ports.error("Meal dose: could not read the waiting dose", e)
            false
        }

    /**
     * Called at the end of every loop run. Gives a waiting dose when it may be given now, and works
     * out the result of meals whose time is over. [activity]: the step rules slowed the loop down at
     * this run. Never throws: a fault here must not stop the loop.
     */
    suspend fun afterRun(now: Long, activity: Boolean) {
        try {
            if (activity) lastActivityAt = now
            mutex.withLock { check(now, activity, give = true) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ports.error("Meal dose: the check after the loop run failed", e)
        }
    }

    /**
     * What the card shows. Tidies the store first, like [afterRun], so the card is never behind. It
     * does not give a waiting dose: a bolus must not start because a screen was opened.
     */
    suspend fun state(): MealDoseState = mutex.withLock {
        val now = ports.now()
        try {
            check(now, activity = false, give = false)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ports.error("Meal dose: the check for the card failed", e)
        }
        val records = records()
        val previous = previousDoses()
        val waiting = waiting()?.takeIf { alive(it, now) }
        MealDoseState(
            enabled = ports.enabled,
            waiting = waiting,
            waitingHold = if (waiting != null) holdForTheCard(now) else MealHold.None,
            meals = rows().map { (type, day) ->
                val slot = DoseSlot.of(type, day)
                val dose = dose(slot)
                MealDoseInfo(
                    type = type,
                    day = day,
                    dose = dose,
                    learning = MealDoseRules.learn(type, dose, records, day),
                    undoTo = previous[slot]?.takeIf { !MealDoseRules.sameDose(it, dose) },
                    last = records.filter { MealDoseRules.ofDay(it, type, day) && it.result != null }.maxByOrNull { it.start },
                    rise = MealDoseRules.typicalRise(type, records, day)
                )
            },
            mealNow = ports.mealOfTheClock(now),
            splitDays = ports.splitDays,
            // Lunch stands for every meal that has two doses: they all take the same kind of day.
            dayNow = dayOf(MealType.Lunch, null, now),
            maxBolus = ports.maxBolus(),
            failure = lastFailure
        )
    }

    /**
     * What "Eating" would do now, for the confirmation. Changes nothing.
     *
     * [chosenDay] is the kind of day the user picked on the card, null to take what the phone found out.
     */
    suspend fun preview(type: MealType, size: MealSize, chosenDay: MealDay? = null): MealPreview = mutex.withLock {
        val now = ports.now()
        val day = dayOf(type, chosenDay, now)
        val units = units(type, size, day)
        MealPreview(
            type = type,
            size = size,
            day = day,
            units = units,
            refusal = refusal(now),
            hold = if (units > 0.0) hold(now, automatic = false) else MealHold.None,
            bgMgdl = ports.glucose(now)?.mgdl,
            iob = ports.iob(now),
            minutesSinceLastMeal = minutesSinceLastMeal(now) ?: 0
        )
    }

    /**
     * The user confirmed "Eating". Notes the meal, then gives its dose or keeps it waiting.
     * Everything is checked again here: the confirmation may be minutes old.
     *
     * Runs to its end even when the caller is cancelled: the user confirmed a dose, and closing the
     * screen a moment later must not drop it half way.
     */
    suspend fun start(type: MealType, size: MealSize, chosenDay: MealDay? = null): MealStart = mutex.withLock {
        withContext(NonCancellable) { startNow(type, size, chosenDay) }
    }

    private suspend fun startNow(type: MealType, size: MealSize, chosenDay: MealDay?): MealStart {
        val now = ports.now()
        takeRefusedBoluses()
        refusal(now)?.let { return MealStart.Refused(it, minutesSinceLastMeal(now) ?: 0) }
        lastFailure = null
        val day = dayOf(type, chosenDay, now)
        val units = units(type, size, day)
        val record = MealRecord(
            start = now,
            type = type,
            size = size,
            baseDose = dose(DoseSlot.of(type, day)),
            given = 0.0,
            givenAt = 0L,
            startBgMgdl = ports.glucose(now)?.mgdl ?: 0.0,
            isfMgdl = ports.isfMgdl() ?: 0.0,
            iobStart = ports.iob(now) ?: 0.0,
            day = day
        )
        saveRecords(records() + record)
        if (units <= 0.0) {
            ports.info("Meal dose: $type ($size, $day) noted, no dose is set")
            return MealStart.Noted
        }
        val until = now + MealDoseRules.WAIT_MINUTES * MealDoseRules.MINUTE_MS
        saveWaiting(WaitingDose(type, size, units, now, until))
        return try {
            giveWaiting(now, automatic = false) ?: MealStart.Noted
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ports.error("Meal dose: the first check of the dose failed", e)
            // Still in the store: it is checked again after the next loop run. Not in the store: it was
            // taken out for the pump, and nothing more is known.
            if (waiting() != null) MealStart.Waits(units, MealHold.NoGlucose, until) else MealStart.Failed(e.message ?: e.toString())
        }
    }

    /** The user does not want the waiting dose. Its meal is dropped too: it was not eaten, or tapped by mistake. */
    suspend fun cancelWaiting(): Boolean = mutex.withLock {
        val waiting = waiting() ?: return@withLock false
        saveWaiting(null)
        saveRecords(records().filterNot { it.start == waiting.since })
        ports.info("Meal dose: ${waiting.units} U for ${waiting.type} cancelled by the user")
        true
    }

    /**
     * Writes the suggested dose to the settings. False when the dose was changed after the suggestion
     * was made: then nothing is written.
     */
    suspend fun apply(suggestion: MealSuggestion): Boolean = mutex.withLock {
        val slot = DoseSlot.of(suggestion.type, suggestion.day)
        val current = dose(slot)
        if (!MealDoseRules.sameDose(current, suggestion.current)) return@withLock false
        val value = min(MealDoseRules.MAX_DOSE, max(0.0, MealDoseRules.roundToStep(suggestion.suggested)))
        ports.setDose(slot, value)
        savePreviousDoses(previousDoses() + (slot to current))
        ports.info("Meal dose: dose $slot changed by user from $current to $value (${suggestion.reason})")
        true
    }

    /** Puts back the dose the meal had on this kind of day before the last [apply]. */
    suspend fun undo(type: MealType, day: MealDay): Boolean = mutex.withLock {
        val slot = DoseSlot.of(type, day)
        val previous = previousDoses()
        val value = previous[slot] ?: return@withLock false
        val current = dose(slot)
        ports.setDose(slot, min(MealDoseRules.MAX_DOSE, max(0.0, value)))
        savePreviousDoses(previous - slot)
        ports.info("Meal dose: dose $slot put back by user from $current to $value")
        true
    }

    // ---- under the mutex

    private suspend fun check(now: Long, activity: Boolean, give: Boolean) {
        takeRefusedBoluses()
        if (!ports.enabled) {
            // Switched off while a dose waited: it must not come back when the switch goes on again.
            if (ports.waitingText.isNotEmpty()) saveWaiting(null)
            return
        }
        if (activity) markActivity(now)
        if (give) giveWaiting(now, automatic = true) else liveWaiting(now)
        closeFinished(now)
    }

    /** The dose that waits now. One whose time ran out, or that cannot be read, is cleared from the store. */
    private fun liveWaiting(now: Long): WaitingDose? {
        val waiting = waiting()
        if (waiting == null) {
            // A text that cannot be read is no dose. It is cleared, so it is not read again at every run.
            if (ports.waitingText.isNotEmpty()) saveWaiting(null)
            return null
        }
        if (!alive(waiting, now)) {
            saveWaiting(null)
            ports.info("Meal dose: ${waiting.units} U for ${waiting.type} was not given, its time ran out")
            return null
        }
        return waiting
    }

    /**
     * Gives the waiting dose if it may be given now. Null when no dose waits.
     *
     * [automatic] is false only for the moment the user confirms the dose.
     */
    private suspend fun giveWaiting(now: Long, automatic: Boolean): MealStart? {
        val waiting = liveWaiting(now) ?: return null
        val hold = hold(now, automatic)
        if (hold != MealHold.None) {
            ports.debug("Meal dose: ${waiting.units} U for ${waiting.type} waits ($hold)")
            return MealStart.Waits(waiting.units, hold, waiting.until)
        }
        // Out of the store before it goes to the pump: whatever happens next, it is not given twice.
        // And in one piece: a cancelled caller must not leave a dose that is out of the store but was
        // never handed to the pump.
        return withContext(NonCancellable) {
            saveWaiting(null)
            give(waiting, now, automatic)
        }
    }

    private suspend fun give(waiting: WaitingDose, now: Long, automatic: Boolean): MealStart {
        updateRecord(waiting.since) { it.copy(given = waiting.units, givenAt = now) }
        // No new SMB until the bolus is in the queue of the pump. From there the queue holds SMBs back.
        val pause = ports.pauseSmb()
        try {
            ports.bolus(waiting.units, waiting.type, waiting.size, automatic) { message ->
                refusedBoluses.trySend(RefusedBolus(waiting.since, message))
            }
        } catch (e: CancellationException) {
            ports.endSmbPause(pause, bolusQueued = false)
            throw e
        } catch (e: Exception) {
            ports.error("Meal dose: the bolus could not be started", e)
            refusedBoluses.trySend(RefusedBolus(waiting.since, e.message ?: e.toString()))
        }
        // A bolus AAPS refuses (pump disconnected, loop suspended) is reported before the call returns.
        val refused = takeRefusedBoluses().firstOrNull { it.mealStart == waiting.since }
        if (refused != null) {
            ports.endSmbPause(pause, bolusQueued = false)
            // Confirmed this moment and refused at once: the meal is dropped, so the user can tap again
            // when the cause is gone. A meal whose dose waited stays noted, without a dose.
            if (!automatic) saveRecords(records().filterNot { it.start == waiting.since })
            return MealStart.Failed(refused.message)
        }
        ports.endSmbPause(pause, bolusQueued = true)
        ports.info(
            "Meal dose: ${waiting.units} U for ${waiting.type} (${waiting.size}) handed to the pump, " +
                if (automatic) "after waiting" else "confirmed by the user"
        )
        return MealStart.Given(waiting.units)
    }

    /** Reads the boluses that were refused since the last look and marks their meals as not given. */
    private fun takeRefusedBoluses(): List<RefusedBolus> {
        val taken = mutableListOf<RefusedBolus>()
        while (true) taken.add(refusedBoluses.tryReceive().getOrNull() ?: break)
        taken.forEach { refused ->
            updateRecord(refused.mealStart) { it.copy(given = 0.0, givenAt = 0L) }
            lastFailure = refused.message
            ports.error("Meal dose: the dose was not given: ${refused.message}", null)
        }
        return taken
    }

    /** Why the waiting dose is not given now. A fault while finding out is shown as "no glucose". */
    private suspend fun holdForTheCard(now: Long): MealHold =
        try {
            hold(now, automatic = true)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ports.error("Meal dose: could not work out why the dose waits", e)
            MealHold.NoGlucose
        }

    private suspend fun hold(now: Long, automatic: Boolean): MealHold {
        val glucose = ports.glucose(now)
        val moving = lastActivityAt in 1..now && now - lastActivityAt < MealDoseRules.ACTIVITY_HOLD_MINUTES * MealDoseRules.MINUTE_MS
        val loopClosed = !automatic || ports.loopMayBolus()
        return MealDoseRules.hold(glucose?.mgdl, glucose?.deltaMgdl, ports.targetMgdl(now), moving, loopClosed, ports.pumpBusy())
    }

    /** The dose of the settings in [slot] for a usual meal, in U. Never below zero. */
    private fun dose(slot: DoseSlot): Double = ports.dose(slot).let { if (it.isFinite() && it > 0.0) it else 0.0 }

    private fun units(type: MealType, size: MealSize, day: MealDay): Double =
        MealDoseRules.units(dose(DoseSlot.of(type, day)), size, ports.maxBolus())

    /**
     * The kind of day for a meal of [type] now. What the user picked on the card comes first: the
     * phone can be wrong, for example with no location on a work day.
     */
    private fun dayOf(type: MealType, chosen: MealDay?, now: Long): MealDay {
        val found = MealDoseRules.day(type, ports.splitDays, ports.workDayAt, ports.startOfDay(now), now)
        return if (found == MealDay.Every || chosen == null || chosen == MealDay.Every) found else chosen
    }

    /** The doses the card shows: one for each meal, or two for lunch and dinner when days are kept apart. */
    private fun rows(): List<Pair<MealType, MealDay>> = MealType.entries.flatMap { type ->
        if (ports.splitDays && type.splitsDays) listOf(type to MealDay.Work, type to MealDay.Off) else listOf(type to MealDay.Every)
    }

    private fun refusal(now: Long): MealRefusal? {
        if (!ports.enabled) return MealRefusal.Off
        if (waiting()?.let { alive(it, now) } == true) return MealRefusal.DoseWaits
        val minutes = minutesSinceLastMeal(now)
        if (minutes != null && minutes < MealDoseRules.MINUTES_BETWEEN_MEALS) return MealRefusal.TooSoon
        return null
    }

    /** Null when no meal was started yet. A meal from a clock that ran ahead does not count. */
    private fun minutesSinceLastMeal(now: Long): Int? =
        records().filter { it.start <= now }.maxOfOrNull { it.start }?.let { ((now - it) / MealDoseRules.MINUTE_MS).toInt() }

    /** A waiting dose counts only inside its own time. This also ends it when the clock was set back. */
    private fun alive(waiting: WaitingDose, now: Long): Boolean =
        now >= waiting.since - MealDoseRules.MINUTE_MS &&
            now <= waiting.until &&
            waiting.until - waiting.since <= MealDoseRules.WAIT_MINUTES * MealDoseRules.MINUTE_MS

    private fun markActivity(now: Long) {
        val records = records()
        val marked = records.map { if (it.result == null && !it.activity && now in it.start..MealDoseRules.end(it)) it.copy(activity = true) else it }
        if (marked != records) saveRecords(marked)
    }

    /** Works out the result of every meal whose time is over. */
    private suspend fun closeFinished(now: Long) {
        val records = records()
        val finished = records.filter { it.result == null && now >= MealDoseRules.end(it) }
        if (finished.isEmpty()) return
        val results = finished.associate { record ->
            val result = try {
                resultOf(record, records)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Marked as not usable, so it is not tried again at every loop run.
                ports.error("Meal dose: the result of the meal could not be worked out", e)
                MealResult(MealExclusion.NoData, 0.0, 0.0, 0.0, 0.0, 0.0)
            }
            ports.info("Meal dose: ${record.type} (${record.size}) started at ${record.start}: $result")
            record.start to result
        }
        saveRecords(records.map { record -> results[record.start]?.let { record.copy(result = it) } ?: record })
    }

    private suspend fun resultOf(record: MealRecord, all: List<MealRecord>): MealResult {
        val end = MealDoseRules.end(record)
        val nextMeal = all.filter { it.start > record.start }.minOfOrNull { it.start }
        return MealDoseRules.result(
            record = record,
            end = end,
            glucose = ports.glucoseBetween(record.start, end),
            insulinUnits = ports.insulinBetween(record.start, end),
            iobEnd = ports.iob(end),
            nextMealStart = nextMeal
        )
    }

    private fun updateRecord(start: Long, change: (MealRecord) -> MealRecord) {
        val records = records()
        val changed = records.map { if (it.start == start) change(it) else it }
        if (changed != records) saveRecords(changed)
    }

    // ---- the store

    private fun records(): List<MealRecord> = MealDoseCodec.decodeRecords(ports.mealsText)

    private fun saveRecords(records: List<MealRecord>) {
        ports.mealsText = MealDoseCodec.encodeRecords(records.sortedBy { it.start }.takeLast(MealDoseRules.MAX_RECORDS))
    }

    private fun waiting(): WaitingDose? = MealDoseCodec.decodeWaiting(ports.waitingText)

    private fun saveWaiting(waiting: WaitingDose?) {
        ports.waitingText = MealDoseCodec.encodeWaiting(waiting)
    }

    private fun previousDoses(): Map<DoseSlot, Double> = MealDoseCodec.decodeUndo(ports.undoText)

    private fun savePreviousDoses(previous: Map<DoseSlot, Double>) {
        ports.undoText = MealDoseCodec.encodeUndo(previous)
    }
}
