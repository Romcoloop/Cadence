package app.aaps.plugins.aps.openAPSAutoISF.mealDose

import app.aaps.core.data.model.BS
import app.aaps.core.data.model.RM
import app.aaps.core.data.time.SystemTimeZone
import app.aaps.core.data.ue.Sources
import app.aaps.core.interfaces.aps.Loop
import app.aaps.core.interfaces.bolus.MasterActionExecutor
import app.aaps.core.interfaces.configuration.Config
import app.aaps.core.interfaces.constraints.ConstraintsChecker
import app.aaps.core.interfaces.db.PersistenceLayer
import app.aaps.core.interfaces.db.ProcessedTbrEbData
import app.aaps.core.interfaces.iob.GlucoseStatusProvider
import app.aaps.core.interfaces.iob.IobCobCalculator
import app.aaps.core.interfaces.logging.AAPSLogger
import app.aaps.core.interfaces.logging.LTag
import app.aaps.core.interfaces.profile.Profile
import app.aaps.core.interfaces.profile.ProfileFunction
import app.aaps.core.interfaces.profile.ProfileUtil
import app.aaps.core.interfaces.queue.CommandQueue
import app.aaps.core.interfaces.queue.SmbPause
import app.aaps.core.interfaces.resources.TextResolver
import app.aaps.core.interfaces.utils.DateUtil
import app.aaps.core.interfaces.utils.MidnightTime
import app.aaps.core.keys.BooleanKey
import app.aaps.core.keys.DoubleKey
import app.aaps.core.keys.LongNonKey
import app.aaps.core.keys.StringNonKey
import app.aaps.core.keys.interfaces.Preferences
import app.aaps.core.objects.extensions.convertedToAbsolute
import app.aaps.core.objects.extensions.target
import app.aaps.plugins.aps.ApsStrings
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn

/**
 * The meal dose of AutoISF inside the app: the "Eating" button with a dose for each main meal, and a
 * suggestion for that dose from the meals so far.
 *
 * The rules live in [MealDoseEngine] and [MealDoseRules]. This class only connects them to the app:
 * settings, glucose, the loop, the pump and the history.
 *
 * The bolus goes through [MasterActionExecutor], like every other bolus of the user. The max bolus of
 * AAPS and the limits of the pump hold there as well.
 */
@SingleIn(AppScope::class)
@Inject
class MealDose(
    private val preferences: Preferences,
    private val aapsLogger: AAPSLogger,
    private val config: Config,
    private val rh: TextResolver,
    /** For the screen. */
    val dateUtil: DateUtil,
    /** For the screen: glucose in the units the user chose. */
    val profileUtil: ProfileUtil,
    private val profileFunction: ProfileFunction,
    private val glucoseStatusProvider: GlucoseStatusProvider,
    private val persistenceLayer: PersistenceLayer,
    private val processedTbrEbData: ProcessedTbrEbData,
    private val iobCobCalculator: IobCobCalculator,
    private val constraintsChecker: ConstraintsChecker,
    private val commandQueue: CommandQueue,
    private val smbPause: SmbPause,
    // Providers, not the objects: both are built from many parts of the app, and this class is a part
    // of an APS plugin they may reach.
    private val loop: () -> Loop,
    private val masterActionExecutor: () -> MasterActionExecutor
) {

    private val engine = MealDoseEngine(AppPorts())

    /** False in a build that has no loop of its own. Then the card must not be shown. */
    val available: Boolean get() = config.APS

    /** See [MealDoseEngine.holdsSmb]. */
    fun holdsSmb(now: Long): Boolean = available && engine.holdsSmb(now)

    /** See [MealDoseEngine.afterRun]. */
    suspend fun afterRun(now: Long, activity: Boolean) {
        if (available) engine.afterRun(now, activity)
    }

    suspend fun state(): MealDoseState = engine.state()
    suspend fun preview(type: MealType, size: MealSize, chosenDay: MealDay?): MealPreview = engine.preview(type, size, chosenDay)
    suspend fun start(type: MealType, size: MealSize, chosenDay: MealDay?): MealStart = engine.start(type, size, chosenDay)
    suspend fun cancelWaiting(): Boolean = engine.cancelWaiting()
    suspend fun apply(suggestion: MealSuggestion): Boolean = engine.apply(suggestion)
    suspend fun undo(type: MealType, day: MealDay): Boolean = engine.undo(type, day)

    private fun doseKey(slot: DoseSlot): DoubleKey = when (slot) {
        DoseSlot.Breakfast -> DoubleKey.ApsAutoIsfMealDoseBreakfast
        DoseSlot.Lunch     -> DoubleKey.ApsAutoIsfMealDoseLunch
        DoseSlot.LunchOff  -> DoubleKey.ApsAutoIsfMealDoseLunchOff
        DoseSlot.Dinner    -> DoubleKey.ApsAutoIsfMealDoseDinner
        DoseSlot.DinnerOff -> DoubleKey.ApsAutoIsfMealDoseDinnerOff
    }

    /** Every bolus in the time, the SMBs and the meal dose too. Priming and basal insulin by pen are no boluses. */
    private suspend fun boluses(from: Long, to: Long): Double =
        persistenceLayer.getBolusesFromTimeToTime(from, to, true)
            .filter { it.isValid && it.type != BS.Type.PRIMING && !it.isBasalInsulin }
            .sumOf { it.amount }

    /** Basal given above the profile in the time, in U. Below zero when the loop held basal back. */
    private suspend fun basalAboveProfile(from: Long, to: Long, profile: Profile): Double {
        val temps = processedTbrEbData.getTempBasalsIncludingConvertedExtended(from, to)
        var units = 0.0
        var time = from
        while (time < to) {
            val base = profile.getBasal(time)
            val rate = temps.at(time)?.convertedToAbsolute(time, profile) ?: base
            units += (rate - base) * BASAL_STEP_MINUTES / 60.0
            time += BASAL_STEP_MINUTES * MealDoseRules.MINUTE_MS
        }
        return units
    }

    private inner class AppPorts : MealDosePorts {

        override val enabled: Boolean get() = available && preferences.get(BooleanKey.ApsAutoIsfMealDose)

        override fun now(): Long = dateUtil.now()

        override val splitDays: Boolean get() = preferences.get(BooleanKey.ApsAutoIsfMealDoseDays)

        override val workDayAt: Long get() = preferences.get(LongNonKey.ApsAutoIsfMealDoseWorkDayAt)

        override fun startOfDay(time: Long): Long = MidnightTime.before(time, SystemTimeZone.current())

        override fun dose(slot: DoseSlot): Double = preferences.get(doseKey(slot))

        override fun setDose(slot: DoseSlot, units: Double) = preferences.put(doseKey(slot), units)

        override var mealsText: String
            get() = preferences.get(StringNonKey.ApsAutoIsfMealDoseMeals)
            set(value) = preferences.put(StringNonKey.ApsAutoIsfMealDoseMeals, value)

        override var waitingText: String
            get() = preferences.get(StringNonKey.ApsAutoIsfMealDoseWaiting)
            set(value) = preferences.put(StringNonKey.ApsAutoIsfMealDoseWaiting, value)

        override var undoText: String
            get() = preferences.get(StringNonKey.ApsAutoIsfMealDoseUndo)
            set(value) = preferences.put(StringNonKey.ApsAutoIsfMealDoseUndo, value)

        override fun glucose(now: Long): GlucoseNow? =
            glucoseStatusProvider.glucoseStatusData
                ?.takeIf { now - it.date <= MealDoseRules.GLUCOSE_MAX_AGE_MINUTES * MealDoseRules.MINUTE_MS }
                ?.let { GlucoseNow(it.glucose, it.delta) }

        /** The temp target if one runs, else the target of the profile. */
        override suspend fun targetMgdl(now: Long): Double? =
            persistenceLayer.getTemporaryTargetActiveAt(now)?.target() ?: profileFunction.getProfile()?.getTargetMgdl()

        override suspend fun isfMgdl(): Double? = profileFunction.getProfile()?.getProfileIsfMgdl()

        override suspend fun iob(time: Long): Double? =
            profileFunction.getProfile(time)?.let { iobCobCalculator.calculateFromTreatmentsAndTemps(time, it).iob }

        override fun maxBolus(): Double = constraintsChecker.getMaxBolusAllowed().value()

        override suspend fun loopMayBolus(): Boolean =
            loop().runningMode() == RM.Mode.CLOSED_LOOP && constraintsChecker.isSMBModeEnabled().value()

        override fun pumpBusy(): Boolean = commandQueue.bolusInQueue() || commandQueue.smbBeingDelivered.value

        override fun mealOfTheClock(now: Long): MealType =
            MealType.atMinuteOfDay(MidnightTime.secondsFromMidnight(now, SystemTimeZone.current()) / 60)

        override suspend fun bolus(units: Double, type: MealType, size: MealSize, automatic: Boolean, onRefused: (String) -> Unit) {
            val note = rh.gs(ApsStrings.autoisf_meal_note, rh.gs(type.title()), rh.gs(size.title()))
            masterActionExecutor().deliverInsulin(
                insulin = units,
                note = note,
                source = if (automatic) Sources.Loop else Sources.Aaps,
                onError = { failure -> onRefused(failure.comment) },
                treatmentNote = note
            )
        }

        override fun pauseSmb(): Long = smbPause.begin()

        override fun endSmbPause(id: Long, bolusQueued: Boolean) {
            if (bolusQueued) smbPause.handOver(id) else smbPause.end(id)
        }

        override suspend fun glucoseBetween(from: Long, to: Long): List<GlucosePoint> =
            persistenceLayer.getBgReadingsDataFromTimeToTime(from, to, true)
                .filter { it.isValid }
                .map { GlucosePoint(it.timestamp, it.value) }

        override suspend fun insulinBetween(from: Long, to: Long): Double? =
            profileFunction.getProfile(from)?.let { boluses(from, to) + basalAboveProfile(from, to, it) }

        override fun info(message: String) = aapsLogger.info(LTag.APS, message)

        override fun debug(message: String) = aapsLogger.debug(LTag.APS, message)

        override fun error(message: String, cause: Throwable?) {
            if (cause != null) aapsLogger.error(LTag.APS, message, cause) else aapsLogger.error(LTag.APS, message)
        }
    }

    companion object {

        /** The basal of the time of a meal is added up in steps of this. */
        private const val BASAL_STEP_MINUTES = 5
    }
}
