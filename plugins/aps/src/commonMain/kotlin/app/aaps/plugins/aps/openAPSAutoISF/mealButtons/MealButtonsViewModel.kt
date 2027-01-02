package app.aaps.plugins.aps.openAPSAutoISF.mealButtons

import androidx.compose.runtime.Immutable
import app.aaps.plugins.aps.openAPSAutoISF.EasyTuning
import app.aaps.plugins.aps.openAPSAutoISF.logAnalysis.AutoIsfEasySlider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** One line on the card of the meal buttons: a QuickWizard button, or the Insulin dialog. */
@Immutable
data class MealButtonRow(
    val guid: String,
    /** The text on the button. Empty for the Insulin dialog: the card has the name of that. */
    val name: String,
    /** The kind of button: 0 wizard, 1 insulin, 2 carbs (`QuickWizardMode` of AAPS). */
    val mode: Int,
    val insulin: Double,
    val carbs: Int,
    /** The button sets steps. */
    val on: Boolean,
    val rise: Int,
    val plateau: Int,
    /** True for the Insulin dialog. The user types the dose there, so the line shows no dose. */
    val insulinDialog: Boolean = false
)

/** What the card of the meal buttons shows. */
@Immutable
data class MealButtonsState(
    /** Easy tuning is on. With it off the loop reads no steps, so a meal button does nothing. */
    val easyOn: Boolean = false,
    /** The steps of a button stay in force for this long after its use. */
    val minutes: Int = MealButtonRules.DEFAULT_MINUTES,
    /** The Insulin dialog, and then all QuickWizard buttons of AAPS in the order of AAPS. */
    val rows: List<MealButtonRow> = emptyList()
)

/**
 * The card of the meal buttons on the AutoISF screen. It shows the Insulin dialog and the
 * QuickWizard buttons of AAPS, and the two steps of easy tuning that each of them sets.
 */
class MealButtonsViewModel(
    private val mealButtons: MealButtons,
    private val easyTuning: EasyTuning,
    scope: CoroutineScope
) {

    private val _uiState = MutableStateFlow(read())
    val uiState: StateFlow<MealButtonsState> = _uiState.asStateFlow()

    init {
        // Emits after a change of the sliders, of the QuickWizard buttons and of the settings here.
        scope.launch { easyTuning.changes().collect { _uiState.value = read() } }
    }

    fun onMinutes(minutes: Int) {
        mealButtons.setMinutes(minutes)
        _uiState.value = read()
    }

    fun onSwitch(guid: String, on: Boolean) {
        val row = _uiState.value.rows.firstOrNull { it.guid == guid } ?: return
        mealButtons.setSteps(guid, MealSteps(on = on, rise = row.rise, plateau = row.plateau))
        _uiState.value = read()
    }

    fun onStep(guid: String, slider: AutoIsfEasySlider, step: Int) {
        val row = _uiState.value.rows.firstOrNull { it.guid == guid } ?: return
        val steps = when (slider) {
            AutoIsfEasySlider.Rise    -> MealSteps(on = row.on, rise = step, plateau = row.plateau)
            AutoIsfEasySlider.Plateau -> MealSteps(on = row.on, rise = row.rise, plateau = step)
        }
        mealButtons.setSteps(guid, steps)
        _uiState.value = read()
    }

    private fun read(): MealButtonsState {
        val easy = easyTuning.read()
        val settings = mealButtons.settings()
        return MealButtonsState(
            easyOn = easy.on,
            minutes = settings.minutes,
            rows = mealButtons.entries().map { entry ->
                val steps = settings.steps[entry.guid]
                MealButtonRow(
                    guid = entry.guid,
                    name = entry.name,
                    mode = entry.mode,
                    insulin = entry.insulin,
                    carbs = entry.carbs,
                    on = steps?.on == true,
                    // A button that never had steps starts with the steps of the sliders. So the
                    // switch alone changes nothing in the loop.
                    rise = steps?.rise ?: easy.rise,
                    plateau = steps?.plateau ?: easy.plateau,
                    insulinDialog = entry.insulinDialog
                )
            }
        )
    }
}
