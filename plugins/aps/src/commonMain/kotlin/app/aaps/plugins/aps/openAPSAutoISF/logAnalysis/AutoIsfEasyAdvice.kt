package app.aaps.plugins.aps.openAPSAutoISF.logAnalysis

import app.aaps.core.keys.IntKey
import app.aaps.plugins.aps.openAPSAutoISF.AutoIsfEasy

/** A slider of easy tuning, and the value of the loop that follows it most directly. */
enum class AutoIsfEasySlider(val key: IntKey, val param: AutoIsfParam) {

    /** "Rise" moves the weight for a fast rise of BG. */
    Rise(IntKey.ApsAutoIsfEasyRise, AutoIsfParam.BgAccelWeight),

    /** "Plateau" moves the weight for the height of BG. */
    Plateau(IntKey.ApsAutoIsfEasyPlateau, AutoIsfParam.HighBgWeight)
}

/** "Move this slider one step": what the log analysis suggests while easy tuning is on. */
data class AutoIsfEasyStep(
    val slider: AutoIsfEasySlider,
    /** The step of the slider when the analysis ran. */
    val from: Int,
    /** One step to the left (milder) or to the right (harder) of [from]. */
    val to: Int,
    val reason: AutoIsfSuggestionReason,
    /** How many events support the suggestion. */
    val events: Int,
    /** Out of how many events in total. */
    val ofEvents: Int
)

/**
 * Turns the suggestions of the analyzer into steps of the two sliders.
 *
 * With easy tuning on the loop takes its numbers from the table in [AutoIsfEasy], so a new value
 * for a setting would do nothing. What the user can move is a slider. A suggestion for the value
 * a slider stands for becomes "one step to the left" when the analyzer wants less of it, and "one
 * step to the right" when it wants more. It is always one step, however big the change the
 * analyzer had in mind.
 *
 * A suggestion for any other value gives nothing here. That is so for the fixed values, and also
 * for the limit `autoISF_max`, the upper SMB share and the size of one SMB. "Rise" moves these
 * three as well, but one step of it changes its weights at the same time, so the analysis does not
 * turn such a suggestion into a step.
 */
object AutoIsfEasyAdvice {

    fun steps(suggestions: List<AutoIsfSuggestion>, riseStep: Int, plateauStep: Int): List<AutoIsfEasyStep> =
        AutoIsfEasySlider.entries.mapNotNull { slider ->
            val suggestion = suggestions.firstOrNull { it.param == slider.param } ?: return@mapNotNull null
            val now = if (slider == AutoIsfEasySlider.Rise) riseStep else plateauStep
            val from = now.coerceIn(AutoIsfEasy.MIN_STEP, AutoIsfEasy.MAX_STEP)
            val to = when {
                suggestion.suggested < suggestion.current -> from - 1
                suggestion.suggested > suggestion.current -> from + 1
                else                                      -> return@mapNotNull null
            }
            // The slider is already at its end: there is no step left on that side.
            if (to < AutoIsfEasy.MIN_STEP || to > AutoIsfEasy.MAX_STEP) return@mapNotNull null
            AutoIsfEasyStep(slider, from, to, suggestion.reason, suggestion.events, suggestion.ofEvents)
        }
}
