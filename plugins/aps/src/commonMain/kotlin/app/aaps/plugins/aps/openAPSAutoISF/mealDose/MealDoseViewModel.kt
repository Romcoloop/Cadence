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

/** One dose on the card: what is known about it, and a suggestion if there is one. */
@Immutable
data class MealRowUi(
    val type: MealType,
    /** [MealDay.Every] when days are not kept apart for this meal. */
    val day: MealDay,
    /** The meal, with its kind of day when days are kept apart: "Lunch, Day off". */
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

    /** [day] is the kind of day the confirmation showed, null when days are not kept apart for this meal. */
    data class Eat(val type: MealType, val size: MealSize, val day: MealDay?) : MealConfirm
    data class Apply(val suggestion: MealSuggestion) : MealConfirm
    data class Undo(val type: MealType, val day: MealDay) : MealConfirm
}

@Immutable
data class MealDoseUiState(
    /** False hides the card: the switch in the settings is off. */
    val enabled: Boolean = false,
    val type: MealType = MealType.Lunch,
    val size: MealSize = MealSize.Usual,
    /** True when the chosen meal has a dose for work days and one for days off. Then the card asks for the day. */
    val showDays: Boolean = false,
    /** The kind of day for the chosen meal. [MealDay.Every] while [showDays] is false. */
    val day: MealDay = MealDay.Every,
    /** What "Eating" would give for the chosen meal, day and size. */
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

    /** The kind of day the user picked for the next meal. Null: take what the phone found out. */
    private var pickedDay: MealDay? = null

    init {
        // A loop run may have given a waiting dose or closed a meal.
        rxBus.toFlow(EventOpenAPSUpdateGui::class)
            .onEach { reload() }
            .launchIn(scope)
        scope.launch { reload() }
    }

    fun onType(type: MealType) {
        typePicked = true
        _uiState.update { choice(it, type, it.size).copy(message = null) }
    }

    fun onSize(size: MealSize) {
        _uiState.update { choice(it, it.type, size).copy(message = null) }
    }

    /** The user says what kind of day it is. This comes before what the phone found out, for the next meal only. */
    fun onDay(day: MealDay) {
        pickedDay = day
        _uiState.update { choice(it, it.type, it.size).copy(message = null) }
    }

    /** Works out what the button would do and asks the user. Nothing is given here. */
    fun onEatingClick() = act {
        val type = _uiState.value.type
        val size = _uiState.value.size
        val preview = mealDose.preview(type, size, _uiState.value.day.takeIf { _uiState.value.showDays })
        val meal = mealName(type, preview.day)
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
        // The day the confirmation names is the day the meal is started with.
        val day = preview.day.takeIf { it != MealDay.Every }
        _uiState.update { it.copy(confirm = MealConfirm.Eat(type, size, day), confirmText = text, message = null) }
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
        val now = state.meals.firstOrNull { it.type == row.type && it.day == row.day }?.dose ?: return
        val text = rh.gs(ApsStrings.autoisf_meal_apply_confirm, row.title, doseText(now), doseText(undoTo))
        _uiState.update { it.copy(confirm = MealConfirm.Undo(row.type, row.day), confirmText = text) }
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
                is MealConfirm.Eat   -> {
                    val result = mealDose.start(confirm.type, confirm.size, confirm.day)
                    // The pick was for this meal. The next one starts from what the phone finds out.
                    if (result !is MealStart.Refused && result !is MealStart.Failed) pickedDay = null
                    startText(result, confirm.type)
                }

                is MealConfirm.Apply -> savedText(mealDose.apply(confirm.suggestion))
                is MealConfirm.Undo  -> savedText(mealDose.undo(confirm.type, confirm.day))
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
            val waiting = loaded.waiting?.let {
                rh.gs(
                    ApsStrings.autoisf_meal_waiting,
                    insulin(it.units),
                    rh.gs(it.type.title()),
                    mealDose.dateUtil.timeString(it.until),
                    loaded.waitingHold.sentence()?.let { sentence -> rh.gs(sentence) } ?: ""
                )
            }
            choice(ui, if (typePicked) ui.type else loaded.mealNow, ui.size).copy(
                enabled = loaded.enabled,
                waiting = waiting,
                rows = loaded.meals.map { row(it) },
                message = loaded.failure?.let { rh.gs(ApsStrings.autoisf_meal_failed, it) } ?: ui.message
            )
        }
    }

    /** The meal, size and kind of day the card shows as chosen, with the dose "Eating" would give for them. */
    private fun choice(ui: MealDoseUiState, type: MealType, size: MealSize): MealDoseUiState {
        val showDays = state.splitDays && type.splitsDays
        val day = if (showDays) pickedDay ?: state.dayNow else MealDay.Every
        return ui.copy(type = type, size = size, showDays = showDays, day = day, doseLine = doseLine(type, size, day))
    }

    private fun row(info: MealDoseInfo): MealRowUi {
        val suggestion = info.learning.suggestion
        val notes = buildList {
            if (suggestion == null && info.learning.usable < MealDoseRules.MEALS_MIN)
                add(rh.gs(ApsStrings.autoisf_meal_meals_noted, info.learning.usable, MealDoseRules.MEALS_MIN))
            info.last?.let { lastMeal(it) }?.let { add(it) }
            info.rise?.let { add(typicalRise(it)) }
        }
        return MealRowUi(
            type = info.type,
            day = info.day,
            title = mealName(info.type, info.day),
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

    /** One line about how glucose usually goes up after this meal. */
    private fun typicalRise(rise: MealRise): String {
        val minutes = rise.minutes
        return if (minutes == null) rh.gs(ApsStrings.autoisf_meal_rise, glucose(rise.riseMgdl), rise.meals)
        else rh.gs(ApsStrings.autoisf_meal_rise_with_time, glucose(rise.riseMgdl), minutes, rise.meals)
    }

    private fun reason(suggestion: MealSuggestion): String {
        val share = (suggestion.share * 100).roundToInt()
        val need = insulin(suggestion.medianNeed)
        val rise = suggestion.rise
        return when (suggestion.reason) {
            MealSuggestionReason.LowAfterMeal -> rh.gs(ApsStrings.autoisf_meal_reason_low, glucose(suggestion.lowMgdl), mealDose.dateUtil.dateStringShort(suggestion.lowAt))
            MealSuggestionReason.NeedIsHigher -> rh.gs(ApsStrings.autoisf_meal_reason_higher, suggestion.meals, need, share)
            MealSuggestionReason.NeedIsLower  -> rh.gs(ApsStrings.autoisf_meal_reason_lower, suggestion.meals, need, share)
            MealSuggestionReason.FirstDose    -> rh.gs(ApsStrings.autoisf_meal_reason_first, suggestion.meals, need)

            // The rules give these two reasons only together with the rise. Without it the plain reason is still true.
            MealSuggestionReason.RiseIsHigh   ->
                if (rise == null) rh.gs(ApsStrings.autoisf_meal_reason_higher, suggestion.meals, need, share)
                else rh.gs(
                    ApsStrings.autoisf_meal_reason_rise_high,
                    rise.meals, glucose(rise.riseMgdl), rise.minutes ?: 0, glucose(MealDoseRules.RISE_SAFE_LOWEST_MGDL), share, need
                )

            MealSuggestionReason.RiseIsLow    ->
                if (rise == null) rh.gs(ApsStrings.autoisf_meal_reason_lower, suggestion.meals, need, share)
                else rh.gs(ApsStrings.autoisf_meal_reason_rise_low, rise.meals, glucose(rise.riseMgdl), share, need)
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

    private fun doseLine(type: MealType, size: MealSize, day: MealDay): String {
        val dose = state.meals.firstOrNull { it.type == type && it.day == day }?.dose ?: 0.0
        val units = MealDoseRules.units(dose, size, state.maxBolus)
        val meal = mealName(type, day)
        return if (units > 0.0) rh.gs(ApsStrings.autoisf_meal_dose_line, meal, rh.gs(size.title()), insulin(units))
        else rh.gs(ApsStrings.autoisf_meal_no_dose_line, meal)
    }

    /** The meal as the user reads it, with its kind of day when days are kept apart: "Lunch, Day off". */
    private fun mealName(type: MealType, day: MealDay): String {
        val meal = rh.gs(type.title())
        val dayTitle = day.title() ?: return meal
        return rh.gs(ApsStrings.autoisf_meal_with_day, meal, rh.gs(dayTitle))
    }

    private fun doseText(units: Double): String = if (units > 0.0) insulin(units) else rh.gs(ApsStrings.autoisf_meal_no_dose)

    private fun insulin(units: Double): String = rh.gs(InterfacesStrings.format_insulin_units, units)

    private fun glucose(mgdl: Double): String = mealDose.profileUtil.fromMgdlToStringWithUnits(mgdl)
}
