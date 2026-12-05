package app.aaps.plugins.aps.openAPSAutoISF.learning

import app.aaps.plugins.aps.openAPSAutoISF.basalCheck.HourInsulin
import app.aaps.plugins.aps.openAPSAutoISF.mealDose.GlucosePoint

/** A meal the user started with the "Eating" button: the time, and the code of its size (L, U or M). */
data class MealMark(val time: Long, val size: Char)

/**
 * Everything [LearningEngine] needs from the app: the switches, the clock, the store and the history.
 *
 * The app side is [Learning]. The tests use a fake, so the whole learning runs without a database.
 */
interface LearningPorts {

    /** The switch "Learning adjusts SMB", and a build with a loop of its own. */
    val smbOn: Boolean

    /** The switch "Learning lowers basal", and a build with a loop of its own. */
    val basalOn: Boolean

    /** The highest factor for SMBs the user allows, 1.0 to 1.2. */
    val smbMax: Double

    fun now(): Long

    /** The midnight before [time], in the time zone of the phone. */
    fun startOfDay(time: Long): Long

    /** The minute of the day of [time], 0 to 1439, in the time zone of the phone. */
    fun minuteOfDay(time: Long): Int

    /** The day of the week of [time], 1 = Monday to 7 = Sunday, in the time zone of the phone. */
    fun weekday(time: Long): Int

    /** The last time the Automation action "Work day" ran. 0 when it never ran. */
    val workDayAt: Long

    /** One number for the AutoISF numbers the loop uses now, see [LearningRules.tuning]. */
    fun tuning(): Int

    /** The two texts of the store, see [LearningCodec]. Empty when nothing is stored. */
    var samplesText: String
    var progressText: String

    /** The valid glucose readings from [from] to [to]. */
    suspend fun glucoseBetween(from: Long, to: Long): List<GlucosePoint>

    /** The time of all carbs the user entered from [from] to [to]. */
    suspend fun carbTimesBetween(from: Long, to: Long): List<Long>

    /** The meals started with the "Eating" button from [from] to [to]. */
    suspend fun mealsBetween(from: Long, to: Long): List<MealMark>

    /** IOB, insulin and profile of the hour from [start]. Null when the profile of that time is not known. */
    suspend fun hourInsulin(start: Long): HourInsulin?

    /** IOB at [time], boluses and basal, in U. Null when the profile of that time is not known. */
    suspend fun iob(time: Long): Double?

    /** The ISF of the profile at [time], in mg/dl per U. Null when the profile of that time is not known. */
    suspend fun isfMgdl(time: Long): Double?

    /** The target the loop had at [time], in mg/dl: the temp target if one ran, else the one of the profile. */
    suspend fun targetMgdl(time: Long): Double?

    /** True when a temp target ran at some time from [from] to [to], however short it was. */
    suspend fun tempTargetBetween(from: Long, to: Long): Boolean

    /** The stored step counts from [from] to [to], in the order of time, one for each moment. */
    suspend fun stepRows(from: Long, to: Long): List<StepRow>

    /** The heart rate readings from [from] to [to], in the order of time. */
    suspend fun pulse(from: Long, to: Long): List<PulsePoint>

    fun debug(message: String)
    fun error(message: String, cause: Throwable?)
}
