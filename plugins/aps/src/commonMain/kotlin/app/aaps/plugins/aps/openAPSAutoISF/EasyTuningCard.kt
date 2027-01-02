package app.aaps.plugins.aps.openAPSAutoISF

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import app.aaps.core.ui.compose.AapsCard
import app.aaps.core.ui.compose.AapsSpacing
import app.aaps.core.ui.compose.stringResource
import app.aaps.plugins.aps.ApsStrings
import app.aaps.plugins.aps.compose.ExpandHeader
import app.aaps.plugins.aps.openAPSAutoISF.logAnalysis.AutoIsfEasySlider
import kotlin.math.roundToInt

/**
 * The "Easy tuning" card on the AutoISF plugin screen: the two sliders, so that they are one tap away
 * from the QuickLaunch toolbar of the main screen (put the AutoISF plugin there).
 *
 * The card is open at first, because moving the sliders is what it is for. Closed, the title still
 * says where the sliders stand. It reads and writes the same settings as the settings screen.
 *
 * While a meal button is in force, the title and a note say so: the loop then uses the steps of
 * that button. The sliders still show their own steps. A move of a slider ends the meal button.
 *
 * @param onEndMeal Ends the meal button in force.
 * @param formatTime Gives a time of day for the note, for example "13:45".
 */
@Composable
fun EasyTuningCard(
    state: EasyTuningState,
    onStep: (AutoIsfEasySlider, Int) -> Unit,
    onReset: () -> Unit,
    onEndMeal: () -> Unit,
    formatTime: (Long) -> String
) {
    val open = remember { mutableStateOf(true) }
    val meal = state.meal
    val title = when {
        !state.on    -> stringResource(ApsStrings.autoisf_easy_title_off)
        meal != null -> stringResource(
            ApsStrings.autoisf_easy_title_meal,
            // The Insulin dialog has no name of its own in the data. The screen gives it one.
            if (meal.insulinDialog) stringResource(ApsStrings.autoisf_meal_insulin_dialog) else meal.name,
            AutoIsfEasy.stepText(meal.rise),
            AutoIsfEasy.stepText(meal.plateau)
        )
        else         -> stringResource(ApsStrings.autoisf_easy_title_steps, AutoIsfEasy.stepText(state.rise), AutoIsfEasy.stepText(state.plateau))
    }

    AapsCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(AapsSpacing.extraLarge),
            verticalArrangement = Arrangement.spacedBy(AapsSpacing.medium)
        ) {
            ExpandHeader(
                title = title,
                expanded = open.value,
                onToggle = { open.value = !open.value }
            )
            if (open.value) {
                if (!state.on) {
                    Text(
                        text = stringResource(ApsStrings.autoisf_easy_off_info),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                if (meal != null) {
                    Text(
                        text = stringResource(ApsStrings.autoisf_easy_meal_info, formatTime(meal.until)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        OutlinedButton(onClick = onEndMeal) {
                            Text(stringResource(ApsStrings.autoisf_easy_meal_end))
                        }
                    }
                }
                EasySliderRow(
                    label = stringResource(ApsStrings.autoisf_easy_rise),
                    info = stringResource(ApsStrings.autoisf_easy_rise_info),
                    step = state.rise,
                    enabled = state.on,
                    onChange = { onStep(AutoIsfEasySlider.Rise, it) }
                )
                EasySliderRow(
                    label = stringResource(ApsStrings.autoisf_easy_plateau),
                    info = stringResource(ApsStrings.autoisf_easy_plateau_info),
                    step = state.plateau,
                    enabled = state.on,
                    onChange = { onStep(AutoIsfEasySlider.Plateau, it) }
                )
                Text(
                    text = stringResource(ApsStrings.autoisf_easy_info),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    OutlinedButton(
                        onClick = onReset,
                        enabled = state.on && (state.rise != 0 || state.plateau != 0)
                    ) {
                        Text(stringResource(ApsStrings.autoisf_easy_reset))
                    }
                }
            }
        }
    }
}

/**
 * One slider with nine steps. While the finger is on it only the number on the screen follows; the
 * setting is written when the finger is lifted, so a drag across five steps is one change and not five.
 *
 * The card of the meal buttons uses the same slider for the steps of a button. It gives no [info],
 * and then the row is short: the label, the step and the slider.
 */
@Composable
internal fun EasySliderRow(
    label: String,
    info: String?,
    step: Int,
    enabled: Boolean,
    onChange: (Int) -> Unit
) {
    // Starts again from the stored step whenever it changes, also from the settings screen.
    val drag = remember(step) { mutableStateOf(step.toFloat()) }
    val shown = drag.value.roundToInt()

    Column(verticalArrangement = Arrangement.spacedBy(AapsSpacing.small)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = AutoIsfEasy.stepText(shown),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
        }
        if (info != null) {
            Text(text = info, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Slider(
            value = drag.value,
            onValueChange = { drag.value = it },
            onValueChangeFinished = {
                val chosen = drag.value.roundToInt()
                drag.value = chosen.toFloat()
                if (chosen != step) onChange(chosen)
            },
            valueRange = AutoIsfEasy.MIN_STEP.toFloat()..AutoIsfEasy.MAX_STEP.toFloat(),
            // Seven marks between the two ends: nine steps.
            steps = AutoIsfEasy.MAX_STEP - AutoIsfEasy.MIN_STEP - 1,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth()
        )
        if (info != null) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    text = stringResource(ApsStrings.autoisf_easy_milder),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = stringResource(ApsStrings.autoisf_easy_harder),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
