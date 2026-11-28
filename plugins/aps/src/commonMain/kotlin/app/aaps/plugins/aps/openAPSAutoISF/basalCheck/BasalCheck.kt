package app.aaps.plugins.aps.openAPSAutoISF.basalCheck

import app.aaps.core.data.time.SystemTimeZone
import app.aaps.core.interfaces.configuration.Config
import app.aaps.core.interfaces.db.PersistenceLayer
import app.aaps.core.interfaces.iob.IobCobCalculator
import app.aaps.core.interfaces.logging.AAPSLogger
import app.aaps.core.interfaces.logging.LTag
import app.aaps.core.interfaces.profile.ProfileFunction
import app.aaps.core.interfaces.profile.ProfileUtil
import app.aaps.core.interfaces.utils.DateUtil
import app.aaps.core.interfaces.utils.MidnightTime
import app.aaps.core.keys.BooleanKey
import app.aaps.core.keys.StringNonKey
import app.aaps.core.keys.interfaces.Preferences
import app.aaps.plugins.aps.openAPSAutoISF.InsulinHistory
import app.aaps.plugins.aps.openAPSAutoISF.mealDose.GlucosePoint
import app.aaps.plugins.aps.openAPSAutoISF.mealDose.MealDoseCodec
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The basal check of AutoISF inside the app: it looks through the last days for hours in which
 * nothing but basal worked, and shows for each hour of the profile whether its basal fits.
 *
 * The rules live in [BasalCheckEngine] and [BasalCheckRules]. This class only connects them to the
 * app: the switch, the profile and the history.
 *
 * It only reads. The loop does not know about it, and the profile is never changed from here.
 */
@SingleIn(AppScope::class)
@Inject
class BasalCheck(
    private val preferences: Preferences,
    private val aapsLogger: AAPSLogger,
    private val config: Config,
    /** For the screen. */
    val dateUtil: DateUtil,
    /** For the screen: glucose in the units the user chose. */
    val profileUtil: ProfileUtil,
    private val profileFunction: ProfileFunction,
    private val persistenceLayer: PersistenceLayer,
    private val iobCobCalculator: IobCobCalculator,
    private val insulinHistory: InsulinHistory
) {

    private val engine = BasalCheckEngine(AppPorts())

    /** False in a build that has no loop of its own. Then the card must not be shown. */
    val available: Boolean get() = config.APS

    /** The switch in the settings. */
    val enabled: Boolean get() = available && preferences.get(BooleanKey.ApsAutoIsfBasalCheck)

    /** Runs the check. It reads some days of history, so it does not run on the thread of the screen. */
    suspend fun check(): BasalCheckState = withContext(Dispatchers.Default) { engine.check() }

    private inner class AppPorts : BasalCheckPorts {

        override val enabled: Boolean get() = this@BasalCheck.enabled

        override fun now(): Long = dateUtil.now()

        override fun startOfDay(time: Long): Long = MidnightTime.before(time, SystemTimeZone.current())

        override fun hourOfDay(time: Long): Int = MidnightTime.secondsFromMidnight(time, SystemTimeZone.current()) / SECONDS_PER_HOUR

        override suspend fun basalNow(): List<Double>? =
            profileFunction.getProfile()?.let { profile ->
                (0 until BasalCheckEngine.HOURS_OF_DAY).map { profile.getBasalTimeFromMidnight(it * SECONDS_PER_HOUR) }
            }

        override suspend fun glucoseBetween(from: Long, to: Long): List<GlucosePoint> =
            persistenceLayer.getBgReadingsDataFromTimeToTime(from, to, true)
                .filter { it.isValid }
                .map { GlucosePoint(it.timestamp, it.value) }

        override suspend fun bolusTimesBetween(from: Long, to: Long): List<Long> =
            insulinHistory.bolusesBetween(from, to).filter { it.amount > 0.0 }.map { it.timestamp }

        /** Carbs of the treatments, and the meals of the "Eating" button: those have no carbs entry. */
        override suspend fun mealTimesBetween(from: Long, to: Long): List<Long> {
            val carbs = persistenceLayer.getCarbsFromTimeToTimeExpanded(from, to, true)
                .filter { it.isValid && it.amount > 0.0 }
                .map { it.timestamp }
            val meals = MealDoseCodec.decodeRecords(preferences.get(StringNonKey.ApsAutoIsfMealDoseMeals))
                .map { it.start }
                .filter { it in from..to }
            return carbs + meals
        }

        override suspend fun hourInsulin(start: Long): HourInsulin? {
            val end = start + BasalCheckRules.HOUR_MS
            val profile = profileFunction.getProfile(start) ?: return null
            val profileAtEnd = profileFunction.getProfile(end) ?: return null
            val basalThen = (BasalCheckRules.HOURS_BACK downTo 0).map { back ->
                val time = start - back * BasalCheckRules.HOUR_MS
                (profileFunction.getProfile(time) ?: return null).getBasal(time)
            }
            val iobStart = iobCobCalculator.calculateFromTreatmentsAndTemps(start, profile)
            val iobEnd = iobCobCalculator.calculateFromTreatmentsAndTemps(end, profileAtEnd)
            return HourInsulin(
                iobStart = iobStart.iob,
                iobEnd = iobEnd.iob,
                // IOB is boluses plus basal above the profile. What is left without the basal part is the boluses.
                bolusIobStart = iobStart.iob - iobStart.basaliob,
                aboveProfile = insulinHistory.boluses(start, end) + insulinHistory.basalAboveProfile(start, end, profile),
                isfMgdl = profile.getIsfMgdlTimeFromMidnight(MidnightTime.secondsFromMidnight(start, SystemTimeZone.current())),
                basalThen = basalThen
            )
        }

        override fun debug(message: String) = aapsLogger.debug(LTag.APS, message)
    }

    companion object {

        private const val SECONDS_PER_HOUR = 3600
    }
}
