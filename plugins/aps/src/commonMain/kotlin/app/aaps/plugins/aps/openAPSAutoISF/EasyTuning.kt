package app.aaps.plugins.aps.openAPSAutoISF

import androidx.compose.runtime.Immutable
import app.aaps.core.keys.BooleanKey
import app.aaps.core.keys.IntKey
import app.aaps.core.keys.interfaces.Preferences
import app.aaps.plugins.aps.openAPSAutoISF.logAnalysis.AutoIsfEasySlider
import app.aaps.plugins.aps.openAPSAutoISF.mealButtons.MealButtons
import app.aaps.plugins.aps.openAPSAutoISF.mealButtons.MealHold
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** What the sliders of easy tuning say now. */
@Immutable
data class EasyTuningState(
    /** Easy tuning is on. With it off the loop does not read the sliders. */
    val on: Boolean = false,
    /** Step of the slider "Rise", from [AutoIsfEasy.MIN_STEP] to [AutoIsfEasy.MAX_STEP]. */
    val rise: Int = 0,
    /** Step of the slider "Plateau", from [AutoIsfEasy.MIN_STEP] to [AutoIsfEasy.MAX_STEP]. */
    val plateau: Int = 0,
    /**
     * The meal button in force now, or null. While it is in force, the loop uses its steps and not
     * [rise] and [plateau].
     */
    val meal: MealHold? = null
)

/**
 * The two sliders of easy tuning for the card on the AutoISF screen. It reads and writes the same
 * settings as the settings screen: the card is a shortcut, not a second copy of the values. The loop
 * takes the new step at its next run, see [AutoIsfValues].
 */
class EasyTuning(
    private val preferences: Preferences,
    /** Null where there are no meal buttons. */
    private val mealButtons: MealButtons? = null
) {

    /**
     * True when a meal button can start or end with no change of a setting. It ends by the clock,
     * and a bolus from the Insulin dialog starts it. Then the card must call [refresh] and read the
     * state again from time to time.
     */
    val changesWithTime: Boolean get() = mealButtons != null

    /**
     * Reads what only the database has: a bolus from the Insulin dialog, see [MealButtons.refresh].
     * The card calls it before [read]. The loop does its own read at the start of each run.
     */
    suspend fun refresh() {
        mealButtons?.refresh()
    }

    /**
     * The state as the loop sees it. In Simple mode of AAPS easy tuning is off whatever is stored, and
     * `preferences.get` already says so.
     */
    fun read(): EasyTuningState {
        val on = preferences.get(BooleanKey.ApsAutoIsfEasyMode)
        return EasyTuningState(
            on = on,
            rise = preferences.get(IntKey.ApsAutoIsfEasyRise).coerceIn(AutoIsfEasy.MIN_STEP, AutoIsfEasy.MAX_STEP),
            plateau = preferences.get(IntKey.ApsAutoIsfEasyPlateau).coerceIn(AutoIsfEasy.MIN_STEP, AutoIsfEasy.MAX_STEP),
            meal = if (on) mealButtons?.hold() else null
        )
    }

    /**
     * Every change of the switch or of a slider, from here or from the settings screen. Also every
     * change of the meal buttons: a use of a QuickWizard button, or a new setting of theirs. A bolus
     * from the Insulin dialog does not emit here, see [refresh].
     */
    fun changes(): Flow<EasyTuningState> {
        val sliders = combine(
            preferences.observe(BooleanKey.ApsAutoIsfEasyMode),
            preferences.observe(IntKey.ApsAutoIsfEasyRise),
            preferences.observe(IntKey.ApsAutoIsfEasyPlateau)
        ) { _, _, _ -> read() }
        return if (mealButtons == null) sliders else combine(sliders, mealButtons.changes()) { _, _ -> read() }
    }

    /**
     * Puts [slider] on [step]. A step outside the table counts as the nearest end.
     *
     * A meal button in force ends: the user moved a slider, so the loop must use that step at once.
     */
    fun set(slider: AutoIsfEasySlider, step: Int) {
        preferences.put(slider.key, step.coerceIn(AutoIsfEasy.MIN_STEP, AutoIsfEasy.MAX_STEP))
        mealButtons?.endNow()
    }

    /** Both sliders back to the middle. */
    fun reset() {
        AutoIsfEasySlider.entries.forEach { set(it, 0) }
    }

    /** Ends the meal button in force. The sliders apply again from the next loop run. */
    fun endMeal() {
        mealButtons?.endNow()
    }
}

class EasyTuningViewModel(
    private val easyTuning: EasyTuning,
    scope: CoroutineScope
) {

    private val _uiState = MutableStateFlow(easyTuning.read())
    val uiState: StateFlow<EasyTuningState> = _uiState.asStateFlow()

    init {
        scope.launch { easyTuning.changes().collect { _uiState.value = it } }
        // A meal button ends by the clock, and a bolus from the Insulin dialog starts one. No setting
        // changes then, so nothing above tells the card. The first read is at once: the user can come
        // to the card directly after the bolus.
        if (easyTuning.changesWithTime) scope.launch {
            while (isActive) {
                easyTuning.refresh()
                _uiState.value = easyTuning.read()
                delay(REFRESH_MILLIS)
            }
        }
    }

    fun onStep(slider: AutoIsfEasySlider, step: Int) {
        easyTuning.set(slider, step)
        _uiState.value = easyTuning.read()
    }

    fun onReset() {
        easyTuning.reset()
        _uiState.value = easyTuning.read()
    }

    fun onEndMeal() {
        easyTuning.endMeal()
        _uiState.value = easyTuning.read()
    }

    private companion object {

        const val REFRESH_MILLIS = 30_000L
    }
}
