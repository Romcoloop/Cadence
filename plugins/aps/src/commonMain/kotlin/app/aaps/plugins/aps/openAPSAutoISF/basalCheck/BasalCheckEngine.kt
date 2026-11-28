package app.aaps.plugins.aps.openAPSAutoISF.basalCheck

import app.aaps.plugins.aps.openAPSAutoISF.mealDose.GlucosePoint
import kotlin.math.max

/**
 * Everything [BasalCheckEngine] needs from the app: the switch, the clock, the profile and the history.
 *
 * The app side is [BasalCheck]. The tests use a fake, so the whole check runs without a database.
 */
interface BasalCheckPorts {

    /** The switch in the settings, and a build with a loop of its own. */
    val enabled: Boolean

    fun now(): Long

    /** The midnight before [time], in the time zone of the phone. */
    fun startOfDay(time: Long): Long

    /** The hour of the day of [time], 0 to 23, in the time zone of the phone. */
    fun hourOfDay(time: Long): Int

    /** The basal of the profile now for the hours 0 to 23, in U/h. Null without a profile. */
    suspend fun basalNow(): List<Double>?

    /** The valid glucose readings from [from] to [to]. */
    suspend fun glucoseBetween(from: Long, to: Long): List<GlucosePoint>

    /** The time of every bolus from [from] to [to], the SMBs and the meal doses too. */
    suspend fun bolusTimesBetween(from: Long, to: Long): List<Long>

    /** The time of all carbs from [from] to [to], and of every meal started with the "Eating" button. */
    suspend fun mealTimesBetween(from: Long, to: Long): List<Long>

    /** IOB, insulin and profile of the hour from [start]. Null when the profile of that time is not known. */
    suspend fun hourInsulin(start: Long): HourInsulin?

    fun debug(message: String)
}

/** What the basal check found. */
data class BasalCheckState(
    /** False: the switch in the settings is off. */
    val enabled: Boolean = false,
    /** False: there is no profile, so nothing could be checked. */
    val hasProfile: Boolean = true,
    /** One row for each hour of the profile, 0 to 23. Empty when nothing was checked. */
    val rows: List<BasalRow> = emptyList(),
    /** Hours of the last days in which nothing but basal worked. */
    val quietHours: Int = 0,
    /** All whole hours that were looked at. */
    val hours: Int = 0,
    /** How many hours were not used, for each reason. An hour is counted under the first reason that applies. */
    val skipped: Map<HourSkip, Int> = emptyMap(),
    val checkedAt: Long = 0L
)

/**
 * Looks through the last days for hours in which nothing but basal worked, and works out a
 * suggestion for each hour of the profile from them. See [BasalCheckRules] for every rule.
 *
 * It only reads. Nothing is given, and the profile is not changed.
 */
class BasalCheckEngine(private val ports: BasalCheckPorts) {

    suspend fun check(): BasalCheckState {
        if (!ports.enabled) return BasalCheckState(enabled = false)
        val now = ports.now()
        val basalNow = ports.basalNow()
        if (basalNow == null || basalNow.size != HOURS_OF_DAY)
            return BasalCheckState(enabled = true, hasProfile = false, checkedAt = now)

        val hour = BasalCheckRules.HOUR_MS
        val first = ports.startOfDay(now - BasalCheckRules.LOOK_BACK_DAYS * BasalCheckRules.DAY_MS)
        val before = max(BasalCheckRules.HOURS_AFTER_CARBS, max(BasalCheckRules.HOURS_AFTER_BOLUS, BasalCheckRules.HOURS_AFTER_LOW))
        val from = first - before * hour
        val glucose = ports.glucoseBetween(from, now).sortedBy { it.time }
        val bolusTimes = ports.bolusTimesBetween(from, now)
        val mealTimes = ports.mealTimesBetween(from, now)

        val needs = mutableListOf<HourNeed>()
        val lows = mutableListOf<BasalLow>()
        val skipped = HashMap<HourSkip, Int>()
        var hours = 0
        var start = first
        while (start + hour <= now) {
            hours++
            val verdict = BasalCheckRules.verdict(start, glucose, bolusTimes, mealTimes)
            if (verdict is HourVerdict.Skip) {
                count(skipped, verdict.why)
            } else {
                // Only now the slow part: IOB and the profile of that time.
                val insulin = ports.hourInsulin(start)
                val basalOfNow = (BasalCheckRules.HOURS_BACK downTo 0).map { basalNow[ports.hourOfDay(start - it * hour)] }
                when {
                    insulin == null                                      -> count(skipped, HourSkip.NoProfile)
                    !BasalCheckRules.bolusIobSmall(insulin)              -> count(skipped, HourSkip.BolusIob)
                    !BasalCheckRules.basalAsNow(insulin, basalOfNow)     -> count(skipped, HourSkip.BasalChanged)
                    // A low counts as long as no insulin on top of the profile caused it.
                    verdict is HourVerdict.Low                           ->
                        if (BasalCheckRules.noExtraInsulin(insulin)) lows += BasalLow(start, verdict.time, verdict.mgdl)
                        else count(skipped, HourSkip.LoopCorrecting)

                    !BasalCheckRules.loopWasQuiet(insulin)               -> count(skipped, HourSkip.LoopCorrecting)

                    verdict is HourVerdict.Quiet                         -> {
                        val need = BasalCheckRules.need(verdict.driftMgdl, insulin)
                        if (need == null) count(skipped, HourSkip.NoProfile) else needs += HourNeed(start, need)
                    }
                }
            }
            start += hour
        }
        ports.debug("Basal check: ${needs.size} quiet hours, ${lows.size} lows on basal alone, not used: $skipped")

        return BasalCheckState(
            enabled = true,
            rows = BasalCheckRules.rows(needs, lows, basalNow, ports::hourOfDay, now),
            quietHours = needs.size,
            hours = hours,
            skipped = skipped.toMap(),
            checkedAt = now
        )
    }

    private fun count(skipped: HashMap<HourSkip, Int>, why: HourSkip) {
        skipped[why] = (skipped[why] ?: 0) + 1
    }

    companion object {

        const val HOURS_OF_DAY = 24
    }
}
