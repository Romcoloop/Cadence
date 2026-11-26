package app.aaps.plugins.aps.openAPSAutoISF.mealDose

import androidx.compose.runtime.Immutable
import app.aaps.core.interfaces.InterfacesStrings
import app.aaps.core.interfaces.resources.TextResolver
import app.aaps.core.interfaces.rx.bus.RxBus
import app.aaps.plugins.aps.ApsStrings
import app.aaps.plugins.aps.events.EventOpenAPSUpdateGui
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** One meal on the card: its dose, what is known about it, and a suggestion if there is one. */
@Immutable
data class MealRowUi(
    val type: MealType,
    val title: String,
    /** The dose with its unit, or "no dose". */
    val dose: String,
    val notes: List<String> = emptyList(),
    val suggestion: MealSuggestion? = null,
    /** The change of the suggestion: 2.00 U → 2.20 U. */
    val change: String = "",
    val reason: String = "",
    /** The dose before the last "Apply", for the button that puts it back. Null: no such button. */
    val undoTo: Double? = null,
    val undoLabel: String = ""
)

/** What the open confirmation is about. */
sealed interface MealConfirm {

    data class Eat(val type: MealType, val size: MealSize) : MealConfirm
    data class Apply(val suggestion: MealSuggestion) : MealConfirm
    data class Undo(val type: MealType) : MealConfirm
}

@Immutable
data class MealDoseUiState(
    /** False hides the card: the switch in the settings is off. */
    val enabled: Boolean = false,
    val type: MealType = MealType.Lunch,
    val size: MealSize = MealSize.Usual,
    /** What "Eating" would give for the chosen meal and size. */
    val doseLine: String = "",
    /** Set while a confirmed dose waits. Then the card shows this text and a cancel button. */
    val waiting: String? = null,
    val rows: List<MealRowUi> = emptyList(),
    val confirm: MealConfirm? = null,
    val confirmText: String = "",
    val message: String? = null,
    /** An action runs. The buttons are off meanwhile, so nothing is started twice. */
    val busy: Boolean = false
)

class MealDoseViewModel(
    private val mealDose: MealDose,
    rxBus: RxBus,
    private val rh: TextResolver,
    private val scope: CoroutineScope
) {

    private val _uiState = MutableStateFlow(MealDoseUiState())
    val uiState: StateFlow<MealDoseUiState> = _uiState.asStateFlow()

    private var state = MealDoseState()

    /** True after the user picked a meal: the clock does not change the choice any more. */
    private var typePicked = false

    init {
        // A loop run may have given a waiting dose or closed a meal.
        rxBus.toFlow(EventOpenAPSUpdateGui::class)
            .onEach { reload() }
            .launchIn(scope)
        scope.launch { reload() }
    }

    fun onType(type: MealType) {
        typePicked = true
        _uiState.update { it.copy(type = type, doseLine = doseLine(type, it.size), message = null) }
    }

    fun onSize(size: MealSize) {
        _uiState.update { it.copy(size = size, doseLine = doseLine(it.type, size), message = null) }
    }

    /** Works out what the button would do and asks the user. Nothing is given here. */
    fun onEatingClick() = act {
        val type = _uiState.value.type
        val size = _uiState.value.size
        val preview = mealDose.preview(type, size)
        val meal = rh.gs(type.title())
        val refusal = preview.refusal
        if (refusal != null) {
            _uiState.update { it.copy(message = refusalText(refusal, preview.minutesSinceLastMeal)) }
            return@act
        }
        val holdSentence = preview.hold.sentence()
        val text = when {
            preview.units <= 0.0 -> rh.gs(ApsStrings.autoisf_meal_confirm_note, meal)

            holdSentence == null -> rh.gs(
                ApsStrings.autoisf_meal_confirm_now,
                insulin(preview.units),
                meal,
                preview.bgMgdl?.let { glucose(it) } ?: "?",
                insulin(preview.iob ?: 0.0)
            )

            else                 -> rh.gs(ApsStrings.autoisf_meal_confirm_wait, rh.gs(holdSentence), insulin(preview.units), meal, MealDoseRules.WAIT_MINUTES)
        }
        _uiState.update { it.copy(confirm = MealConfirm.Eat(type, size), confirmText = text, message = null) }
    }

    fun onCancelWaiting() = act {
        val cancelled = mealDose.cancelWaiting()
        reload()
        if (cancelled) _uiState.update { it.copy(message = rh.gs(ApsStrings.autoisf_meal_cancelled)) }
    }

    fun onApplyClick(row: MealRowUi) {
        val suggestion = row.suggestion ?: return
        val text = rh.gs(ApsStrings.autoisf_meal_apply_confirm, row.title, doseText(suggestion.current), doseText(suggestion.suggested))
        _uiState.update { it.copy(confirm = MealConfirm.Apply(suggestion), confirmText = text) }
    }

    fun onUndoClick(row: MealRowUi) {
        val undoTo = row.undoTo ?: return
        val now = state.meals.firstOrNull { it.type == row.type }?.dose ?: return
        val text = rh.gs(ApsStrings.autoisf_meal_apply_confirm, row.title, doseText(now), doseText(undoTo))
        _uiState.update { it.copy(confirm = MealConfirm.Undo(row.type), confirmText = text) }
    }

    fun onDismiss() {
        _uiState.update { it.copy(confirm = null) }
    }

    fun onConfirm() {
        val confirm = _uiState.value.confirm ?: return
        // An action still runs: keep the question open, so the answer is not lost.
        if (_uiState.value.busy) return
        _uiState.update { it.copy(confirm = null) }
        act {
            val message = when (confirm) {
                is MealConfirm.Eat   -> startText(mealDose.start(confirm.type, confirm.size), confirm.type)
                is MealConfirm.Apply -> savedText(mealDose.apply(confirm.suggestion))
                is MealConfirm.Undo  -> savedText(mealDose.undo(confirm.type))
            }
            reload()
            _uiState.update { it.copy(message = message) }
        }
    }

    /** Runs one action at a time. A second tap while the first still runs does nothing. */
    private fun act(action: suspend () -> Unit) {
        if (_uiState.value.busy) return
        _uiState.update { it.copy(busy = true) }
        scope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Show what is true now, whatever the action got done before it failed.
                reload()
                _uiState.update { it.copy(message = e.message ?: e.toString()) }
            } finally {
                _uiState.update { it.copy(busy = false) }
            }
        }
    }

    private suspend fun reload() {
        val loaded = try {
            mealDose.state()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Called from the event flow too, where nothing else would catch it.
            _uiState.update { it.copy(message = e.message ?: e.toString()) }
            return
        }
        state = loaded
        _uiState.update { ui ->
            val type = if (typePicked) ui.type else loaded.mealNow
            val waiting = loaded.waiting?.let {
                rh.gs(
                    ApsStrings.autoisf_meal_waiting,
                    insulin(it.units),
                    rh.gs(it.type.title()),
                    mealDose.dateUtil.timeString(it.until),
                    loaded.waitingHold.sentence()?.let { sentence -> rh.gs(sentence) } ?: ""
                )
            }
            ui.copy(
                enabled = loaded.enabled,
                type = type,
                doseLine = doseLine(type, ui.size),
                waiting = waiting,
                rows = loaded.meals.map { row(it) },
                message = loaded.failure?.let { rh.gs(ApsStrings.autoisf_meal_failed, it) } ?: ui.message
            )
        }
    }

    private fun row(info: MealDoseInfo): MealRowUi {
        val suggestion = info.learning.suggestion
        val notes = buildList {
            if (suggestion == null && info.learning.usable < MealDoseRules.MEALS_MIN)
                add(rh.gs(ApsStrings.autoisf_meal_meals_noted, info.learning.usable, MealDoseRules.MEALS_MIN))
            info.last?.let { lastMeal(it) }?.let { add(it) }
        }
        return MealRowUi(
            type = info.type,
            title = rh.gs(info.type.title()),
            dose = doseText(info.dose),
            notes = notes,
            suggestion = suggestion,
            change = suggestion?.let { rh.gs(ApsStrings.autoisf_log_change, doseText(it.current), doseText(it.suggested)) } ?: "",
            reason = suggestion?.let { reason(it) } ?: "",
            undoTo = info.undoTo,
            undoLabel = info.undoTo?.let { rh.gs(ApsStrings.autoisf_meal_undo, doseText(it)) } ?: ""
        )
    }

    /** One line about the newest finished meal. Null when it has no glucose readings to show. */
    private fun lastMeal(record: MealRecord): String? {
        val result = record.result ?: return null
        if (result.peakMgdl <= 0.0) return null
        val date = mealDose.dateUtil.dateStringShort(record.start)
        val notUsed = result.exclusion.reason()
        return if (notUsed == null) rh.gs(ApsStrings.autoisf_meal_last, date, glucose(result.peakMgdl), glucose(result.lowestMgdl), insulin(result.needUnits))
        else rh.gs(ApsStrings.autoisf_meal_last_not_used, date, glucose(result.peakMgdl), glucose(result.lowestMgdl), rh.gs(notUsed))
    }

    private fun reason(suggestion: MealSuggestion): String {
        val share = (MealDoseRules.UPFRONT_SHARE * 100).roundToInt()
        val need = insulin(suggestion.medianNeed)
        return when (suggestion.reason) {
            MealSuggestionReason.LowAfterMeal -> rh.gs(ApsStrings.autoisf_meal_reason_low, glucose(suggestion.lowMgdl), mealDose.dateUtil.dateStringShort(suggestion.lowAt))
            MealSuggestionReason.NeedIsHigher -> rh.gs(ApsStrings.autoisf_meal_reason_higher, suggestion.meals, need, share)
            MealSuggestionReason.NeedIsLower  -> rh.gs(ApsStrings.autoisf_meal_reason_lower, suggestion.meals, need, share)
            MealSuggestionReason.FirstDose    -> rh.gs(ApsStrings.autoisf_meal_reason_first, suggestion.meals, need)
        }
    }

    private fun startText(result: MealStart, type: MealType): String = when (result) {
        is MealStart.Given   -> rh.gs(ApsStrings.autoisf_meal_given, insulin(result.units))

        is MealStart.Waits   -> rh.gs(
            ApsStrings.autoisf_meal_waiting,
            insulin(result.units),
            rh.gs(type.title()),
            mealDose.dateUtil.timeString(result.until),
            result.hold.sentence()?.let { rh.gs(it) } ?: ""
        )

        MealStart.Noted      -> rh.gs(ApsStrings.autoisf_meal_noted)
        is MealStart.Refused -> refusalText(result.refusal, result.minutesSinceLastMeal)
        is MealStart.Failed  -> rh.gs(ApsStrings.autoisf_meal_failed, result.message)
    }

    private fun savedText(saved: Boolean): String =
        rh.gs(if (saved) ApsStrings.autoisf_meal_saved else ApsStrings.autoisf_meal_changed_meanwhile)

    private fun refusalText(refusal: MealRefusal, minutesSinceLastMeal: Int): String = when (refusal) {
        MealRefusal.Off       -> rh.gs(ApsStrings.autoisf_meal_refused_off)
        MealRefusal.DoseWaits -> rh.gs(ApsStrings.autoisf_meal_refused_waits)
        MealRefusal.TooSoon   -> rh.gs(ApsStrings.autoisf_meal_refused_too_soon, minutesSinceLastMeal, MealDoseRules.MINUTES_BETWEEN_MEALS)
    }

    private fun doseLine(type: MealType, size: MealSize): String {
        val dose = state.meals.firstOrNull { it.type == type }?.dose ?: 0.0
        val units = MealDoseRules.units(dose, size, state.maxBolus)
        val meal = rh.gs(type.title())
        return if (units > 0.0) rh.gs(ApsStrings.autoisf_meal_dose_line, meal, rh.gs(size.title()), insulin(units))
        else rh.gs(ApsStrings.autoisf_meal_no_dose_line, meal)
    }

    private fun doseText(units: Double): String = if (units > 0.0) insulin(units) else rh.gs(ApsStrings.autoisf_meal_no_dose)

    private fun insulin(units: Double): String = rh.gs(InterfacesStrings.format_insulin_units, units)

    private fun glucose(mgdl: Double): String = mealDose.profileUtil.fromMgdlToStringWithUnits(mgdl)
}
