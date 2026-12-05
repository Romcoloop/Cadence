package app.aaps.plugins.aps.openAPSAutoISF.learning

import androidx.compose.runtime.Immutable
import app.aaps.core.interfaces.resources.TextResolver
import app.aaps.core.interfaces.rx.bus.RxBus
import app.aaps.core.keys.interfaces.TextRef
import app.aaps.plugins.aps.ApsStrings
import app.aaps.plugins.aps.events.EventOpenAPSUpdateGui
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** One part of the week on the card. */
@Immutable
data class LearningPartUi(
    /** The kind of day and the hours: Work day, 12:00 to 16:00. */
    val title: String,
    /** What the samples of the part say on average, in percent. */
    val value: String,
    /**
     * One line each: how many samples there are and how the check on the past went, and whether the
     * part is open. A part of rises has a line for stronger SMBs and one for weaker SMBs.
     */
    val notes: List<String>
)

/** One of the two parts of the learning on the card: SMB in a rise, or basal in a quiet time. */
@Immutable
data class LearningSectionUi(
    val title: String,
    /** The limits of this part, in one sentence. */
    val info: String,
    /** True when the switch of this part is off. It is then only shown. */
    val off: Boolean,
    /** How the model did on the past, over all parts of the week. */
    val score: String,
    val rows: List<LearningPartUi>
)

@Immutable
data class LearningUiState(
    /** False hides the card: both switches in the settings are off. */
    val enabled: Boolean = false,
    /** How far the history is read, or when the model was built. */
    val status: String = "",
    /** What the learning did in the newest loop run. */
    val now: String = "",
    val smb: LearningSectionUi? = null,
    val basal: LearningSectionUi? = null,
    /** What is missing: no steps, no heart rate. */
    val notes: List<String> = emptyList()
)

class LearningViewModel(
    private val learning: Learning,
    rxBus: RxBus,
    private val rh: TextResolver,
    private val scope: CoroutineScope
) {

    private val _uiState = MutableStateFlow(LearningUiState())
    val uiState: StateFlow<LearningUiState> = _uiState.asStateFlow()

    /** True while a look at the progress of the reading is on its way. */
    private var polling = false

    init {
        // Each loop run may have changed what the learning does.
        rxBus.toFlow(EventOpenAPSUpdateGui::class)
            .onEach { reload() }
            .launchIn(scope)
        reload()
    }

    private fun reload() {
        val state = learning.state()
        _uiState.value = ui(state)
        // While the history is read, no loop run tells the card to look again.
        val reading = (state.smbOn || state.basalOn) && state.builtAt == 0L
        if (reading && !polling) {
            polling = true
            scope.launch {
                delay(POLL_MS)
                polling = false
                reload()
            }
        }
    }

    private fun ui(state: LearningState): LearningUiState {
        if (!state.smbOn && !state.basalOn) return LearningUiState(enabled = false)
        val status =
            if (state.builtAt == 0L) rh.gs(ApsStrings.autoisf_learning_reading, state.daysRead, state.daysToRead)
            else rh.gs(ApsStrings.autoisf_learning_built, learning.dateUtil.timeString(state.builtAt), state.rises, state.quietHours)
        return LearningUiState(
            enabled = true,
            status = status,
            now = nowLine(state.now),
            smb = LearningSectionUi(
                title = rh.gs(ApsStrings.autoisf_learning_smb_title),
                info = rh.gs(ApsStrings.autoisf_learning_smb_info, percent(LearningRules.MIN_FACTOR), percent(state.smbMax)),
                off = !state.smbOn,
                score = scoreLine(state.riseScore, ApsStrings.autoisf_learning_score_rises),
                rows = state.riseRows.map { risePartUi(it) }
            ),
            basal = LearningSectionUi(
                title = rh.gs(ApsStrings.autoisf_learning_basal_title),
                info = rh.gs(ApsStrings.autoisf_learning_basal_info, percent(LearningRules.MIN_FACTOR), LearningRules.QUIET_AFTER_RISE_HOURS),
                off = !state.basalOn,
                score = scoreLine(state.quietScore, ApsStrings.autoisf_learning_score_hours),
                rows = state.quietRows.map { quietPartUi(it) }
            ),
            notes = listOfNotNull(
                rh.gs(ApsStrings.autoisf_learning_no_steps).takeIf { state.builtAt != 0L && !state.hasSteps },
                rh.gs(ApsStrings.autoisf_learning_no_pulse).takeIf { state.builtAt != 0L && !state.hasPulse }
            )
        )
    }

    /** One sentence about the newest loop run. */
    private fun nowLine(now: LearningNow?): String {
        if (now == null) return rh.gs(ApsStrings.autoisf_learning_no_run)
        if (now.smb.why == Why.NoData) return rh.gs(ApsStrings.autoisf_learning_now_no_data)
        if (now.rising) {
            return if (now.smb.why == Why.Used) rh.gs(ApsStrings.autoisf_learning_now_rise_used, percent(now.smb.factor), now.smb.similar)
            else rh.gs(ApsStrings.autoisf_learning_now_rise_same, why(now.smb.why))
        }
        val basal = now.basal ?: return rh.gs(ApsStrings.autoisf_learning_now_after_rise, LearningRules.QUIET_AFTER_RISE_HOURS)
        return when (basal.why) {
            Why.Used      -> rh.gs(ApsStrings.autoisf_learning_now_quiet_used, percent(basal.factor), basal.similar)
            Why.OnlyShown -> rh.gs(ApsStrings.autoisf_learning_now_quiet_more, percent(basal.estimate))
            else          -> rh.gs(ApsStrings.autoisf_learning_now_quiet_same, why(basal.why))
        }
    }

    /** One sentence that says why nothing is changed. */
    private fun why(why: Why): String = when (why) {
        Why.SwitchOff     -> rh.gs(ApsStrings.autoisf_learning_why_switch)
        Why.NoChange      -> rh.gs(ApsStrings.autoisf_learning_why_no_change)
        Why.TooFew        -> rh.gs(ApsStrings.autoisf_learning_why_too_few)
        Why.PartTooSmall  -> rh.gs(ApsStrings.autoisf_learning_why_part_small)
        Why.NotBetter     -> rh.gs(ApsStrings.autoisf_learning_why_not_better)
        Why.AfterLow      -> rh.gs(ApsStrings.autoisf_learning_why_after_low, LearningRules.LOW_PAUSE_DAYS)
        Why.TuningChanged -> rh.gs(ApsStrings.autoisf_learning_why_tuning)
        Why.Paused        -> rh.gs(ApsStrings.autoisf_learning_why_paused)
        Why.NoSmb         -> rh.gs(ApsStrings.autoisf_learning_why_no_smb)
        Why.AtLimit       -> rh.gs(ApsStrings.autoisf_learning_why_at_limit)
        Why.Resistance    -> rh.gs(ApsStrings.autoisf_learning_why_resistance)
        Why.GlucoseHigh   -> rh.gs(ApsStrings.autoisf_learning_why_glucose_high)
        Why.NoData        -> rh.gs(ApsStrings.autoisf_learning_why_no_data)
        // These two have a sentence of their own in nowLine.
        Why.Used, Why.OnlyShown -> ""
    }

    private fun scoreLine(score: Score, text: TextRef): String =
        if (score.count == 0) rh.gs(ApsStrings.autoisf_learning_score_none)
        else rh.gs(text, LearningRules.SCORE_DAYS, score.better, score.count, score.worse)

    /** The kind of day and the hours of a part of the week: Work day, 12:00 to 16:00. */
    private fun partTitle(row: PartRow): String {
        val day = rh.gs(if (row.bucket.workDay) ApsStrings.autoisf_learning_work_day else ApsStrings.autoisf_learning_day_off)
        val from = row.bucket.block * Bucket.BLOCK_MINUTES * SECONDS_PER_MINUTE
        val to = ((row.bucket.block + 1) % Bucket.BLOCKS) * Bucket.BLOCK_MINUTES * SECONDS_PER_MINUTE
        return rh.gs(ApsStrings.autoisf_learning_part, day, learning.dateUtil.timeStringFromSeconds(from), learning.dateUtil.timeStringFromSeconds(to))
    }

    /** A part of rises: SMBs can be opened two ways, so it has a line for each. */
    private fun risePartUi(row: PartRow): LearningPartUi = LearningPartUi(
        title = partTitle(row),
        value = rh.gs(ApsStrings.autoisf_learning_part_value, percent(row.typical)),
        notes = listOf(
            rh.gs(ApsStrings.autoisf_learning_part_rises, row.count, row.score.better, row.score.count),
            strongerState(row),
            rh.gs(if (row.weakerOpen) ApsStrings.autoisf_learning_weaker_open else ApsStrings.autoisf_learning_weaker_not_shown)
        )
    )

    /** A part of quiet hours: basal is only ever lowered, so one line is enough. */
    private fun quietPartUi(row: PartRow): LearningPartUi = LearningPartUi(
        title = partTitle(row),
        value = rh.gs(ApsStrings.autoisf_learning_part_value, percent(row.typical)),
        notes = listOf(rh.gs(ApsStrings.autoisf_learning_part_hours, row.count, row.score.better, row.score.count, quietState(row)))
    )

    /** One sentence that says whether the part of the week is open for stronger SMBs, and what it waits for. */
    private fun strongerState(row: PartRow): String = when (row.why) {
        Why.Used          -> rh.gs(ApsStrings.autoisf_learning_stronger_open)
        Why.PartTooSmall  -> rh.gs(ApsStrings.autoisf_learning_stronger_missing, row.missing)
        Why.TuningChanged -> rh.gs(ApsStrings.autoisf_learning_stronger_tuning, row.missing)
        Why.AfterLow      -> rh.gs(ApsStrings.autoisf_learning_stronger_after_low, LearningRules.LOW_PAUSE_DAYS)
        else              -> rh.gs(ApsStrings.autoisf_learning_stronger_not_shown)
    }

    /** One sentence that says whether the part of the week is open for less basal, and what it waits for. */
    private fun quietState(row: PartRow): String = when (row.why) {
        Why.Used         -> rh.gs(ApsStrings.autoisf_learning_part_open)
        Why.PartTooSmall -> rh.gs(ApsStrings.autoisf_learning_part_missing, row.missing)
        else             -> rh.gs(ApsStrings.autoisf_learning_part_not_shown_basal)
    }

    private fun percent(factor: Double): Int = (factor * PERCENT).roundToInt()

    private companion object {

        const val PERCENT = 100
        const val SECONDS_PER_MINUTE = 60

        /** While the history is read the card looks at the progress this often. */
        const val POLL_MS = 2_000L
    }
}
