package app.aaps.plugins.aps.openAPSAutoISF.basalCheck

import androidx.compose.runtime.Immutable
import app.aaps.core.interfaces.resources.TextResolver
import app.aaps.core.ui.CoreUiStrings
import app.aaps.plugins.aps.ApsStrings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** One hour of the profile on the card. */
@Immutable
data class BasalRowUi(
    /** The start of the hour as a time of the day: 02:00. */
    val hour: String,
    /** The basal of the profile now, with its unit. */
    val rate: String,
    /** What the nights said, and what follows from it. */
    val notes: List<String> = emptyList(),
    /** The change that is suggested: 0.80 U/h → 0.85 U/h. Empty when nothing is suggested. */
    val change: String = ""
)

@Immutable
data class BasalCheckUiState(
    /** False hides the card: the switch in the settings is off. */
    val enabled: Boolean = false,
    /** The check runs. The button is off meanwhile. */
    val busy: Boolean = false,
    /** When the check ran and how many quiet hours it found. Empty before the first check. */
    val summary: String = "",
    /** The hours of the profile that have a quiet night or a low behind them. */
    val rows: List<BasalRowUi> = emptyList(),
    /** Why there are no rows, or how many hours are not listed. */
    val message: String? = null,
    /** How many hours of the last days were not used and why: a first line, then one line for each reason. */
    val skipped: List<String> = emptyList()
)

class BasalCheckViewModel(
    private val basalCheck: BasalCheck,
    private val rh: TextResolver,
    private val scope: CoroutineScope
) {

    private val _uiState = MutableStateFlow(BasalCheckUiState(enabled = basalCheck.enabled))
    val uiState: StateFlow<BasalCheckUiState> = _uiState.asStateFlow()

    /** Runs the check. It reads some days of history, so it only runs when the user asks for it. */
    fun onCheck() {
        if (_uiState.value.busy) return
        _uiState.update { it.copy(busy = true) }
        scope.launch {
            try {
                show(basalCheck.check())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(message = e.message ?: e.toString()) }
            } finally {
                _uiState.update { it.copy(busy = false) }
            }
        }
    }

    private fun show(state: BasalCheckState) {
        if (!state.enabled) {
            _uiState.update { BasalCheckUiState(enabled = false) }
            return
        }
        if (!state.hasProfile) {
            _uiState.update {
                it.copy(enabled = true, summary = "", rows = emptyList(), message = rh.gs(ApsStrings.autoisf_basal_no_profile), skipped = emptyList())
            }
            return
        }
        // Only hours the nights said something about. The other hours would be 24 lines of "nothing known".
        val shown = state.rows.filter { it.samples.isNotEmpty() || it.low != null }
        val message = when {
            shown.isEmpty()                -> rh.gs(ApsStrings.autoisf_basal_nothing)
            shown.size < state.rows.size   -> rh.gs(ApsStrings.autoisf_basal_others, state.rows.size - shown.size)
            else                           -> null
        }
        _uiState.update {
            it.copy(
                enabled = true,
                summary = rh.gs(ApsStrings.autoisf_basal_checked, basalCheck.dateUtil.timeString(state.checkedAt), state.quietHours),
                rows = shown.map { rowUi(it) },
                message = message,
                skipped = skippedLines(state)
            )
        }
    }

    /** How many hours were not used and why. Empty when every hour was used. */
    private fun skippedLines(state: BasalCheckState): List<String> {
        val notUsed = state.skipped.values.sum()
        if (notUsed == 0) return emptyList()
        val reasons = HourSkip.entries.mapNotNull { why ->
            state.skipped[why]?.takeIf { it > 0 }?.let { hours -> skipLine(why, hours) }
        }
        return listOf(rh.gs(ApsStrings.autoisf_basal_skipped, notUsed, state.hours)) + reasons
    }

    private fun skipLine(why: HourSkip, hours: Int): String = when (why) {
        HourSkip.Bolus          -> rh.gs(ApsStrings.autoisf_basal_skip_bolus, hours, BasalCheckRules.HOURS_AFTER_BOLUS)
        HourSkip.Carbs          -> rh.gs(ApsStrings.autoisf_basal_skip_carbs, hours, BasalCheckRules.HOURS_AFTER_CARBS)
        HourSkip.AfterLow       -> rh.gs(ApsStrings.autoisf_basal_skip_after_low, hours, BasalCheckRules.HOURS_AFTER_LOW)
        HourSkip.NoData         -> rh.gs(ApsStrings.autoisf_basal_skip_no_data, hours)
        HourSkip.TooSteep       -> rh.gs(ApsStrings.autoisf_basal_skip_too_steep, hours)
        HourSkip.NoProfile      -> rh.gs(ApsStrings.autoisf_basal_skip_no_profile, hours)
        HourSkip.BolusIob       -> rh.gs(ApsStrings.autoisf_basal_skip_bolus_iob, hours)
        HourSkip.BasalChanged   -> rh.gs(ApsStrings.autoisf_basal_skip_basal_changed, hours)
        HourSkip.LoopCorrecting -> rh.gs(ApsStrings.autoisf_basal_skip_loop, hours)
    }

    private fun rowUi(row: BasalRow): BasalRowUi {
        val suggested = row.suggested
        return BasalRowUi(
            hour = basalCheck.dateUtil.timeStringFromSeconds(row.hour * SECONDS_PER_HOUR),
            rate = rate(row.rate),
            notes = listOfNotNull(nights(row.samples), verdict(row)),
            change = if (suggested == null) "" else rh.gs(ApsStrings.autoisf_log_change, rate(row.rate), rate(suggested))
        )
    }

    /** One line with what each night said. Null when no night said anything. */
    private fun nights(samples: List<BasalSample>): String? = when (samples.size) {
        0    -> null
        1    -> rh.gs(ApsStrings.autoisf_basal_one_night, date(samples[0]), need(samples[0]))
        else -> rh.gs(ApsStrings.autoisf_basal_two_nights, date(samples[0]), need(samples[0]), date(samples[1]), need(samples[1]))
    }

    /** One line with what follows for the hour. Null when the line of the nights says it all. */
    private fun verdict(row: BasalRow): String? = when (row.verdict) {
        BasalVerdict.TooFewNights -> null
        BasalVerdict.Fits         -> rh.gs(ApsStrings.autoisf_basal_fits)
        BasalVerdict.Raise        -> rh.gs(ApsStrings.autoisf_basal_raise, percent(BasalCheckRules.RAISE_STEP))
        BasalVerdict.Lower        -> rh.gs(ApsStrings.autoisf_basal_lower, percent(BasalCheckRules.LOWER_STEP))
        BasalVerdict.NightsDiffer -> rh.gs(ApsStrings.autoisf_basal_differ)

        BasalVerdict.LowOnBasal   -> row.low?.let { low ->
            val glucose = basalCheck.profileUtil.fromMgdlToStringWithUnits(low.mgdl)
            val time = basalCheck.dateUtil.timeString(low.time)
            val date = basalCheck.dateUtil.dateStringShort(low.time)
            if (row.suggested == null) rh.gs(ApsStrings.autoisf_basal_low_no_change, glucose, time, date)
            else rh.gs(ApsStrings.autoisf_basal_low, glucose, time, date, percent(BasalCheckRules.LOW_STEP))
        }
    }

    private fun date(sample: BasalSample): String = basalCheck.dateUtil.dateStringShort(sample.hourStart)

    /** What a night said about the hour: more basal, less basal, or no change. */
    private fun need(sample: BasalSample): String = when {
        abs(sample.needRate) < BasalCheckRules.SAME_RATE -> rh.gs(ApsStrings.autoisf_basal_need_none)
        sample.needRate > 0.0                            -> rh.gs(ApsStrings.autoisf_basal_need_more, sample.needRate)
        else                                             -> rh.gs(ApsStrings.autoisf_basal_need_less, -sample.needRate)
    }

    private fun rate(unitsPerHour: Double): String = rh.gs(CoreUiStrings.pump_base_basal_rate, unitsPerHour)

    private fun percent(share: Double): Int = (share * 100).roundToInt()

    private companion object {

        const val SECONDS_PER_HOUR = 3600
    }
}
