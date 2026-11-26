package app.aaps.plugins.aps.openAPSAutoISF.mealDose

/** The newest glucose reading and its change in 5 minutes, both in mg/dl. */
data class GlucoseNow(val mgdl: Double, val deltaMgdl: Double)

/**
 * Everything [MealDoseEngine] needs from the app: settings, the state of the loop and the pump, the
 * bolus, and the history.
 *
 * The app side is [MealDose]. The tests use a fake, so every rule of giving and learning a dose runs
 * without a pump, a database or a screen.
 */
interface MealDosePorts {

    /** The switch in the settings, and a build with a loop of its own. */
    val enabled: Boolean

    fun now(): Long

    /** The user keeps work days and days off apart: lunch and dinner have a second dose for days off. */
    val splitDays: Boolean

    /** The last time the Automation action "Work day" ran. 0 when it never ran. */
    val workDayAt: Long

    /** The midnight before [time], in the time zone of the phone. */
    fun startOfDay(time: Long): Long

    /** The dose of the settings in [slot] for a usual meal, in U. */
    fun dose(slot: DoseSlot): Double

    fun setDose(slot: DoseSlot, units: Double)

    /** The three texts of the store, see [MealDoseCodec]. Empty when nothing is stored. */
    var mealsText: String
    var waitingText: String
    var undoText: String

    /** Null when there is no reading, or the newest one is too old to dose on. */
    fun glucose(now: Long): GlucoseNow?

    /** The target the loop uses at [now], in mg/dl. Null without a profile. */
    suspend fun targetMgdl(now: Long): Double?

    /** The ISF of the profile now, in mg/dl per U. Null without a profile. */
    suspend fun isfMgdl(): Double?

    /** IOB at [time], boluses and basal, in U. Null without a profile. */
    suspend fun iob(time: Long): Double?

    /** The max bolus of AAPS and the pump, in U. */
    fun maxBolus(): Double

    /** True when the loop may give a bolus by itself now: it is closed and SMBs are allowed. */
    suspend fun loopMayBolus(): Boolean

    /** A bolus is in the queue of the pump, or an SMB is being given. */
    fun pumpBusy(): Boolean

    /** The meal the clock points to at [now]. */
    fun mealOfTheClock(now: Long): MealType

    /**
     * Hands a bolus of [units] to AAPS. [automatic] is false when the user confirmed it this moment.
     *
     * [onRefused] is called with the reason when AAPS or the pump does not give the bolus. That can be
     * before this call returns, or much later and from another thread.
     */
    suspend fun bolus(units: Double, type: MealType, size: MealSize, automatic: Boolean, onRefused: (String) -> Unit)

    /** Holds new SMBs back and returns the id of the pause. It ends by itself after a short time. */
    fun pauseSmb(): Long

    /** Ends the pause [id]. [bolusQueued]: the bolus is on its way, and the queue holds SMBs back from here. */
    fun endSmbPause(id: Long, bolusQueued: Boolean)

    /** The valid glucose readings from [from] to [to]. */
    suspend fun glucoseBetween(from: Long, to: Long): List<GlucosePoint>

    /**
     * Boluses plus basal above the profile from [from] to [to], in U. Below zero is possible: the loop
     * held basal back. Null when the profile of that time is not known.
     */
    suspend fun insulinBetween(from: Long, to: Long): Double?

    fun info(message: String)
    fun debug(message: String)
    fun error(message: String, cause: Throwable?)
}
