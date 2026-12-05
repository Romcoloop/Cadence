package app.aaps.plugins.aps.openAPSAutoISF.learning

import app.aaps.core.data.model.iobCalc
import app.aaps.core.data.time.SystemTimeZone
import app.aaps.core.interfaces.configuration.Config
import app.aaps.core.interfaces.db.PersistenceLayer
import app.aaps.core.interfaces.iob.IobCobCalculator
import app.aaps.core.interfaces.logging.AAPSLogger
import app.aaps.core.interfaces.logging.LTag
import app.aaps.core.interfaces.profile.ProfileFunction
import app.aaps.core.interfaces.utils.DateUtil
import app.aaps.core.interfaces.utils.MidnightTime
import app.aaps.core.keys.BooleanKey
import app.aaps.core.keys.DoubleKey
import app.aaps.core.keys.IntKey
import app.aaps.core.keys.LongNonKey
import app.aaps.core.keys.StringNonKey
import app.aaps.core.keys.interfaces.Preferences
import app.aaps.core.objects.extensions.target
import app.aaps.plugins.aps.openAPSAutoISF.AutoIsfValues
import app.aaps.plugins.aps.openAPSAutoISF.InsulinHistory
import app.aaps.plugins.aps.openAPSAutoISF.basalCheck.HourInsulin
import app.aaps.plugins.aps.openAPSAutoISF.mealDose.GlucosePoint
import app.aaps.plugins.aps.openAPSAutoISF.mealDose.MealDoseCodec
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import kotlinx.datetime.toLocalDateTime
import kotlin.concurrent.Volatile
import kotlin.time.Instant

/**
 * The learning of AutoISF inside the app. From the last weeks it learns how strong SMBs should be in a
 * rise of glucose, and how much basal a quiet time needs, for moments like now: the time of the day,
 * the kind of day, steps and heart rate.
 *
 * The rules live in [LearningEngine] and [LearningRules]. This class only connects them to the app:
 * the switches, the store, the profile and the history.
 *
 * It gives no insulin by itself. It hands two numbers to the loop run of AutoISF, see
 * [before] and [sens]. Every limit of the loop holds after them: max IOB, the max SMB minutes, max basal
 * and the limits of AutoISF.
 */
@SingleIn(AppScope::class)
@Inject
class Learning(
    private val preferences: Preferences,
    private val aapsLogger: AAPSLogger,
    private val config: Config,
    /** For the screen. */
    val dateUtil: DateUtil,
    private val profileFunction: ProfileFunction,
    private val persistenceLayer: PersistenceLayer,
    private val iobCobCalculator: IobCobCalculator,
    private val insulinHistory: InsulinHistory
) {

    private val autoIsfValues = AutoIsfValues(preferences)
    private val engine = LearningEngine(AppPorts())

    /** The history is read here, off the thread of the loop. */
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    @Volatile private var reading: Job? = null

    /** False in a build that has no loop of its own. Then the card must not be shown. */
    val available: Boolean get() = config.APS

    /** One of the two switches in the settings is on. */
    val enabled: Boolean
        get() = available && (preferences.get(BooleanKey.ApsAutoIsfLearningSmb) || preferences.get(BooleanKey.ApsAutoIsfLearningBasal))

    /**
     * See [LearningEngine.before]. An error in the learning must never stop a loop run: it is logged,
     * and the run goes on as if the learning was off.
     */
    suspend fun before(paused: Boolean, resistance: Boolean): LearningRun {
        if (!enabled) return LearningRun()
        return try {
            engine.before(paused, resistance)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            aapsLogger.error(LTag.APS, "Learning: no answer for this run", e)
            LearningRun(log = "learning: error, no change")
        }
    }

    /** See [LearningEngine.sens]. After an error the ISF stays as AutoISF made it. */
    suspend fun sens(sens: Double, profileSens: Double, minFactor: Double, maxFactor: Double, smbPossible: Boolean): Double {
        if (!enabled) return sens
        return try {
            engine.sens(sens, profileSens, minFactor, maxFactor, smbPossible)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            aapsLogger.error(LTag.APS, "Learning: the SMB factor was not used", e)
            sens
        }
    }

    /**
     * After a loop run: reads new history into samples and builds the model again, when there is
     * something new. That runs in the background, so the loop does not wait for it. The first time it
     * reads [LearningRules.KEEP_DAYS] days, which takes a while.
     */
    fun afterRun() {
        if (!enabled || reading?.isActive == true) return
        try {
            if (!engine.due()) return
        } catch (e: Exception) {
            aapsLogger.error(LTag.APS, "Learning: the store cannot be read", e)
            return
        }
        reading = scope.launch {
            try {
                // One day at a time, with room for other work in between.
                while (isActive && !engine.catchUp()) yield()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                aapsLogger.error(LTag.APS, "Learning: the history was not read", e)
            }
        }
    }

    /** Everything the card shows. After an error the card is hidden: it must not take the screen down. */
    fun state(): LearningState =
        try {
            if (enabled) engine.state() else LearningState()
        } catch (e: Exception) {
            aapsLogger.error(LTag.APS, "Learning: the card cannot be filled", e)
            LearningState()
        }

    /** IOB at one time: all of it, and the part that comes from boluses, in U. */
    private class IobParts(val total: Double, val bolus: Double)

    /**
     * IOB at [time]. Null when the profile of that time is not known.
     *
     * `IobCobCalculator.calculateFromTreatmentsAndTemps` is not used for this: for a time weeks ago it
     * reads every bolus from that time until now, and the learning asks for more than a thousand such
     * times. Here only the boluses that can still work at [time] are read.
     */
    private suspend fun iobAt(time: Long): IobParts? {
        val profile = profileFunction.getProfile(time) ?: return null
        val from = time - ((profile.iCfg.dia + 1.0) * LearningRules.HOUR_MS).toLong()
        val bolus = insulinHistory.bolusesBetween(from, time).filter { it.timestamp < time }.sumOf { it.iobCalc(time).iobContrib }
        val basal = iobCobCalculator.calculateIobToTimeFromTempBasalsIncludingConvertedExtended(time).basaliob
        return IobParts(bolus + basal, bolus)
    }

    private inner class AppPorts : LearningPorts {

        override val smbOn: Boolean get() = available && preferences.get(BooleanKey.ApsAutoIsfLearningSmb)

        override val basalOn: Boolean get() = available && preferences.get(BooleanKey.ApsAutoIsfLearningBasal)

        override val smbMax: Double get() = preferences.get(IntKey.ApsAutoIsfLearningSmbMax) / PERCENT

        override fun now(): Long = dateUtil.now()

        override fun startOfDay(time: Long): Long = MidnightTime.before(time, SystemTimeZone.current())

        override fun minuteOfDay(time: Long): Int = MidnightTime.secondsFromMidnight(time, SystemTimeZone.current()) / SECONDS_PER_MINUTE

        /** Monday is the first day of the list of days, so its place in the list plus one is the number of the day. */
        override fun weekday(time: Long): Int =
            Instant.fromEpochMilliseconds(time).toLocalDateTime(SystemTimeZone.current()).dayOfWeek.ordinal + 1

        override val workDayAt: Long get() = preferences.get(LongNonKey.ApsAutoIsfMealDoseWorkDayAt)

        /**
         * The numbers that decide how strong the loop is in a rise: the 15 of AutoISF (from the settings
         * or from easy tuning), whether the AutoISF weights are on, max IOB and the max SMB minutes.
         */
        override fun tuning(): Int = LearningRules.tuning(
            AutoIsfValues.DOUBLE_KEYS.map { autoIsfValues.get(it) } +
                AutoIsfValues.INT_KEYS.map { autoIsfValues.get(it).toDouble() } +
                listOf(
                    if (autoIsfValues.weightsOn) 1.0 else 0.0,
                    preferences.get(DoubleKey.ApsSmbMaxIob),
                    preferences.get(IntKey.ApsMaxMinutesOfBasalToLimitSmb).toDouble(),
                    preferences.get(IntKey.ApsUamMaxMinutesOfBasalToLimitSmb).toDouble()
                )
        )

        override var samplesText: String
            get() = preferences.get(StringNonKey.ApsAutoIsfLearningSamples)
            set(value) = preferences.put(StringNonKey.ApsAutoIsfLearningSamples, value)

        override var progressText: String
            get() = preferences.get(StringNonKey.ApsAutoIsfLearningProgress)
            set(value) = preferences.put(StringNonKey.ApsAutoIsfLearningProgress, value)

        override suspend fun glucoseBetween(from: Long, to: Long): List<GlucosePoint> =
            persistenceLayer.getBgReadingsDataFromTimeToTime(from, to, true)
                .filter { it.isValid }
                .map { GlucosePoint(it.timestamp, it.value) }

        override suspend fun carbTimesBetween(from: Long, to: Long): List<Long> =
            persistenceLayer.getCarbsFromTimeToTimeExpanded(from, to, true)
                .filter { it.isValid && it.amount > 0.0 }
                .map { it.timestamp }

        override suspend fun mealsBetween(from: Long, to: Long): List<MealMark> =
            MealDoseCodec.decodeRecords(preferences.get(StringNonKey.ApsAutoIsfMealDoseMeals))
                .filter { it.start in from..to }
                .map { MealMark(it.start, it.size.code) }

        override suspend fun hourInsulin(start: Long): HourInsulin? {
            val end = start + LearningRules.HOUR_MS
            val profile = profileFunction.getProfile(start) ?: return null
            val iobStart = iobAt(start) ?: return null
            val iobEnd = iobAt(end) ?: return null
            return HourInsulin(
                iobStart = iobStart.total,
                iobEnd = iobEnd.total,
                bolusIobStart = iobStart.bolus,
                aboveProfile = insulinHistory.boluses(start, end) + insulinHistory.basalAboveProfile(start, end, profile),
                isfMgdl = profile.getIsfMgdlTimeFromMidnight(MidnightTime.secondsFromMidnight(start, SystemTimeZone.current())),
                // The learning needs the basal of the hour itself only.
                basalThen = listOf(profile.getBasal(start))
            )
        }

        override suspend fun iob(time: Long): Double? = iobAt(time)?.total

        override suspend fun isfMgdl(time: Long): Double? =
            profileFunction.getProfile(time)?.getIsfMgdlTimeFromMidnight(MidnightTime.secondsFromMidnight(time, SystemTimeZone.current()))

        override suspend fun targetMgdl(time: Long): Double? {
            persistenceLayer.getTemporaryTargetActiveAt(time)?.let { return it.target() }
            val profile = profileFunction.getProfile(time) ?: return null
            val seconds = MidnightTime.secondsFromMidnight(time, SystemTimeZone.current())
            return (profile.getTargetLowMgdlTimeFromMidnight(seconds) + profile.getTargetHighMgdlTimeFromMidnight(seconds)) / 2.0
        }

        /**
         * A temp target that runs at [from], or one that starts up to [to]. The second read gives every
         * temp target from [from] on, so only the ones that start in time are counted.
         */
        override suspend fun tempTargetBetween(from: Long, to: Long): Boolean =
            persistenceLayer.getTemporaryTargetsActiveAt(from).isNotEmpty() ||
                persistenceLayer.getTemporaryTargetDataFromTime(from, true).any { it.timestamp <= to && it.duration > 0L }

        /**
         * The rows of 180 minutes: they hold all windows with every version of the watch app. When the
         * phone and a watch both stored a row for the same minute, the one with more steps is taken, so
         * no step is counted twice.
         */
        override suspend fun stepRows(from: Long, to: Long): List<StepRow> =
            persistenceLayer.getStepsCountFromTimeToTime(from, to)
                .filter { it.isValid && it.duration == LONGEST_STEP_WINDOW_MS }
                .groupBy { it.timestamp / LearningRules.MINUTE_MS }
                .map { (_, rows) -> rows.maxBy { it.steps180min } }
                .sortedBy { it.timestamp }
                .map { StepRow(it.timestamp, it.steps5min, it.steps30min, it.steps60min, it.steps180min) }

        override suspend fun pulse(from: Long, to: Long): List<PulsePoint> =
            persistenceLayer.getHeartRatesFromTimeToTime(from, to)
                .filter { it.isValid }
                .map { PulsePoint(it.timestamp, it.beatsPerMinute, it.duration) }
                .sortedBy { it.time }

        override fun debug(message: String) = aapsLogger.debug(LTag.APS, message)

        override fun error(message: String, cause: Throwable?) {
            if (cause != null) aapsLogger.error(LTag.APS, message, cause) else aapsLogger.error(LTag.APS, message)
        }
    }

    companion object {

        private const val PERCENT = 100.0
        private const val SECONDS_PER_MINUTE = 60

        /** The length of the longest step window, the one of the row that has all the windows. */
        private const val LONGEST_STEP_WINDOW_MS = 180 * 60 * 1000L
    }
}
