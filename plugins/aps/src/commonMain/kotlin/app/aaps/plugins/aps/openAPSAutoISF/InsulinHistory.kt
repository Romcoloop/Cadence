package app.aaps.plugins.aps.openAPSAutoISF

import app.aaps.core.data.model.BS
import app.aaps.core.interfaces.db.PersistenceLayer
import app.aaps.core.interfaces.db.ProcessedTbrEbData
import app.aaps.core.interfaces.profile.Profile
import app.aaps.core.objects.extensions.convertedToAbsolute
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn

/**
 * Insulin of a time in the past, as the meal dose and the basal check count it: the boluses, and the
 * basal the loop gave above or below the profile.
 */
@SingleIn(AppScope::class)
@Inject
class InsulinHistory(
    private val persistenceLayer: PersistenceLayer,
    private val processedTbrEbData: ProcessedTbrEbData
) {

    /** Every bolus in the time, the SMBs and the meal dose too. Priming and basal insulin by pen are no boluses. */
    suspend fun bolusesBetween(from: Long, to: Long): List<BS> =
        persistenceLayer.getBolusesFromTimeToTime(from, to, true)
            .filter { it.isValid && it.type != BS.Type.PRIMING && !it.isBasalInsulin }

    /** The sum of [bolusesBetween], in U. */
    suspend fun boluses(from: Long, to: Long): Double = bolusesBetween(from, to).sumOf { it.amount }

    /** Basal given above the profile in the time, in U. Below zero when the loop held basal back. */
    suspend fun basalAboveProfile(from: Long, to: Long, profile: Profile): Double {
        val temps = processedTbrEbData.getTempBasalsIncludingConvertedExtended(from, to)
        var units = 0.0
        var time = from
        while (time < to) {
            val base = profile.getBasal(time)
            val rate = temps.at(time)?.convertedToAbsolute(time, profile) ?: base
            units += (rate - base) * BASAL_STEP_MINUTES / 60.0
            time += BASAL_STEP_MINUTES * MINUTE_MS
        }
        return units
    }

    companion object {

        /** The basal of a time is added up in steps of this. */
        private const val BASAL_STEP_MINUTES = 5
        private const val MINUTE_MS = 60_000L
    }
}
