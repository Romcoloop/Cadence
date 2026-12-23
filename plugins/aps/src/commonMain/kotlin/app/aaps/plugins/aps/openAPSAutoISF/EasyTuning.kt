package app.aaps.plugins.aps.openAPSAutoISF

import androidx.compose.runtime.Immutable
import app.aaps.core.keys.BooleanKey
import app.aaps.core.keys.IntKey
import app.aaps.core.keys.interfaces.Preferences
import app.aaps.plugins.aps.openAPSAutoISF.logAnalysis.AutoIsfEasySlider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** What the sliders of easy tuning say now. */
@Immutable
data class EasyTuningState(
    /** Easy tuning is on. With it off the loop does not read the sliders. */
    val on: Boolean = false,
    /** Step of the slider "Rise", from [AutoIsfEasy.MIN_STEP] to [AutoIsfEasy.MAX_STEP]. */
    val rise: Int = 0,
    /** Step of the slider "Plateau", from [AutoIsfEasy.MIN_STEP] to [AutoIsfEasy.MAX_STEP]. */
    val plateau: Int = 0
)

/**
 * The two sliders of easy tuning for the card on the AutoISF screen. It reads and writes the same
 * settings as the settings screen: the card is a shortcut, not a second copy of the values. The loop
 * takes the new step at its next run, see [AutoIsfValues].
 */
class EasyTuning(private val preferences: Preferences) {

    /**
     * The state as the loop sees it. In Simple mode of AAPS easy tuning is off whatever is stored, and
     * `preferences.get` already says so.
     */
    fun read(): EasyTuningState = EasyTuningState(
        on = preferences.get(BooleanKey.ApsAutoIsfEasyMode),
        rise = preferences.get(IntKey.ApsAutoIsfEasyRise).coerceIn(AutoIsfEasy.MIN_STEP, AutoIsfEasy.MAX_STEP),
        plateau = preferences.get(IntKey.ApsAutoIsfEasyPlateau).coerceIn(AutoIsfEasy.MIN_STEP, AutoIsfEasy.MAX_STEP)
    )

    /** Every change of the switch or of a slider, from here or from the settings screen. */
    fun changes(): Flow<EasyTuningState> = combine(
        preferences.observe(BooleanKey.ApsAutoIsfEasyMode),
        preferences.observe(IntKey.ApsAutoIsfEasyRise),
        preferences.observe(IntKey.ApsAutoIsfEasyPlateau)
    ) { _, _, _ -> read() }

    /** Puts [slider] on [step]. A step outside the table counts as the nearest end. */
    fun set(slider: AutoIsfEasySlider, step: Int) {
        preferences.put(slider.key, step.coerceIn(AutoIsfEasy.MIN_STEP, AutoIsfEasy.MAX_STEP))
    }

    /** Both sliders back to the middle. */
    fun reset() {
        AutoIsfEasySlider.entries.forEach { set(it, 0) }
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
    }

    fun onStep(slider: AutoIsfEasySlider, step: Int) {
        easyTuning.set(slider, step)
        _uiState.value = easyTuning.read()
    }

    fun onReset() {
        easyTuning.reset()
        _uiState.value = easyTuning.read()
    }
}
