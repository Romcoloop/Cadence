package app.aaps.plugins.aps.openAPSAutoISF.mealDose

import kotlinx.coroutines.yield

/**
 * The app as [MealDoseEngine] sees it, with every value set by the test.
 *
 * The suspend functions call `yield()`, as the real ones wait for the database: a cancelled caller is
 * noticed there.
 */
class FakeMealDosePorts : MealDosePorts {

    data class Bolus(val units: Double, val type: MealType, val size: MealSize, val automatic: Boolean)

    override var enabled = true

    var time = 1_795_000_000_000L
    override fun now(): Long = time

    override var splitDays = false
    override var workDayAt = 0L

    /** Days of the test start at midnight UTC. The first "now" is about 11 hours into its day. */
    override fun startOfDay(time: Long): Long = time - time % DAY_MS

    val doses = mutableMapOf(
        DoseSlot.Breakfast to 0.0,
        DoseSlot.Lunch to 2.0,
        DoseSlot.LunchOff to 1.0,
        DoseSlot.Dinner to 3.0,
        DoseSlot.DinnerOff to 1.5
    )

    override fun dose(slot: DoseSlot): Double = doses[slot] ?: 0.0
    override fun setDose(slot: DoseSlot, units: Double) {
        doses[slot] = units
    }

    /** Set to make the store fail, as a broken preference file would. */
    var storeFails = false
    private var meals = ""
    private var waiting = ""
    override var mealsText: String
        get() = if (storeFails) throw IllegalStateException("store") else meals
        set(value) {
            meals = value
        }
    override var waitingText: String
        get() = if (storeFails) throw IllegalStateException("store") else waiting
        set(value) {
            waiting = value
        }
    override var undoText = ""

    /** Above target and rising a little: the dose may be given. */
    var glucose: GlucoseNow? = GlucoseNow(120.0, 1.0)
    var glucoseFails = false
    override fun glucose(now: Long): GlucoseNow? = if (glucoseFails) throw IllegalStateException("glucose") else glucose

    var target: Double? = 110.0
    var targetFails = false
    override suspend fun targetMgdl(now: Long): Double? {
        yield()
        return if (targetFails) throw IllegalStateException("target") else target
    }

    var isf: Double? = 40.0

    /** Runs while a meal is being started, before anything is stored. */
    var whileStarting: (() -> Unit)? = null
    override suspend fun isfMgdl(): Double? {
        whileStarting?.invoke()
        yield()
        return isf
    }

    var iobNow: Double? = 0.5
    override suspend fun iob(time: Long): Double? {
        yield()
        return iobNow
    }

    var maxBolusUnits = 10.0
    override fun maxBolus(): Double = maxBolusUnits

    var loopMayBolus = true
    override suspend fun loopMayBolus(): Boolean = loopMayBolus

    var pumpBusy = false
    override fun pumpBusy(): Boolean = pumpBusy

    var mealOfTheClock = MealType.Lunch
    override fun mealOfTheClock(now: Long): MealType = mealOfTheClock

    val boluses = mutableListOf<Bolus>()

    /** Set to make AAPS refuse the next bolus before the call returns. */
    var refuseWith: String? = null

    /** The callback of the last bolus, to report a failure of the pump later. */
    var lastOnRefused: ((String) -> Unit)? = null

    override suspend fun bolus(units: Double, type: MealType, size: MealSize, automatic: Boolean, onRefused: (String) -> Unit) {
        yield()
        lastOnRefused = onRefused
        val refusal = refuseWith
        if (refusal != null) onRefused(refusal) else boluses.add(Bolus(units, type, size, automatic))
    }

    private var pauseId = 0L
    val pausesBegun = mutableListOf<Long>()

    /** Id of the pause and whether the bolus was queued. */
    val pausesEnded = mutableListOf<Pair<Long, Boolean>>()

    override fun pauseSmb(): Long = (++pauseId).also { pausesBegun.add(it) }
    override fun endSmbPause(id: Long, bolusQueued: Boolean) {
        pausesEnded.add(id to bolusQueued)
    }

    /** Readings every 5 minutes from [from] to [to], all the same value. */
    var glucoseValue = 120.0
    var historyFails = false
    var historyReads = 0

    override suspend fun glucoseBetween(from: Long, to: Long): List<GlucosePoint> {
        historyReads++
        if (historyFails) throw IllegalStateException("history")
        return (from..to step 5 * MealDoseRules.MINUTE_MS).map { GlucosePoint(it, glucoseValue) }
    }

    var insulin: Double? = 6.0
    override suspend fun insulinBetween(from: Long, to: Long): Double? = insulin

    val errors = mutableListOf<String>()
    override fun info(message: String) = Unit
    override fun debug(message: String) = Unit
    override fun error(message: String, cause: Throwable?) {
        errors.add(message)
    }

    fun passMinutes(minutes: Int) {
        time += minutes * MealDoseRules.MINUTE_MS
    }

    fun records(): List<MealRecord> = MealDoseCodec.decodeRecords(meals)

    companion object {

        const val DAY_MS = 24 * 60 * MealDoseRules.MINUTE_MS
    }
}
