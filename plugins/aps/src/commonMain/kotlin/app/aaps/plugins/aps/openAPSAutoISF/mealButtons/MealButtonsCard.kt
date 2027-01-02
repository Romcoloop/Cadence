package app.aaps.plugins.aps.openAPSAutoISF.mealButtons

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import app.aaps.core.interfaces.InterfacesStrings
import app.aaps.core.objects.wizard.QuickWizardMode
import app.aaps.core.ui.CoreUiStrings
import app.aaps.core.ui.compose.AapsCard
import app.aaps.core.ui.compose.AapsSpacing
import app.aaps.core.ui.compose.LabeledSwitch
import app.aaps.core.ui.compose.StepButtons
import app.aaps.core.ui.compose.stringResource
import app.aaps.plugins.aps.ApsStrings
import app.aaps.plugins.aps.compose.ExpandHeader
import app.aaps.plugins.aps.openAPSAutoISF.EasySliderRow
import app.aaps.plugins.aps.openAPSAutoISF.logAnalysis.AutoIsfEasySlider

/**
 * The "Meal buttons" card on the AutoISF plugin screen.
 *
 * It shows the Insulin dialog and each QuickWizard button of AAPS with a switch. A line that is
 * switched on has two sliders for the steps of "Rise" and "Plateau". The loop uses these steps
 * after a bolus that the user gives that way. One number for all lines says how long the steps
 * stay in force.
 *
 * The card is closed at first. The user sets it one time and then only uses the buttons.
 */
@Composable
fun MealButtonsCard(
    state: MealButtonsState,
    onMinutes: (Int) -> Unit,
    onSwitch: (String, Boolean) -> Unit,
    onStep: (String, AutoIsfEasySlider, Int) -> Unit
) {
    val open = remember { mutableStateOf(false) }

    AapsCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(AapsSpacing.extraLarge),
            verticalArrangement = Arrangement.spacedBy(AapsSpacing.medium)
        ) {
            ExpandHeader(
                title = stringResource(ApsStrings.autoisf_meal_title),
                expanded = open.value,
                onToggle = { open.value = !open.value }
            )
            if (open.value) {
                Text(
                    text = stringResource(ApsStrings.autoisf_meal_info),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (!state.easyOn) {
                    Text(
                        text = stringResource(ApsStrings.autoisf_meal_easy_off),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                MinutesRow(minutes = state.minutes, onMinutes = onMinutes)
                state.rows.forEach { row ->
                    key(row.guid) {
                        HorizontalDivider()
                        MealButtonItem(row = row, onSwitch = onSwitch, onStep = onStep)
                    }
                }
                if (state.rows.none { !it.insulinDialog }) {
                    HorizontalDivider()
                    Text(
                        text = stringResource(ApsStrings.autoisf_meal_none),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

/** The time the steps stay in force: the number, and a button for less and for more. */
@Composable
private fun MinutesRow(minutes: Int, onMinutes: (Int) -> Unit) {
    val label = stringResource(ApsStrings.autoisf_meal_minutes)
    val step = stringResource(CoreUiStrings.format_mins, MealButtonRules.STEP_MINUTES)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(AapsSpacing.medium),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = stringResource(CoreUiStrings.format_mins, minutes),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )
        StepButtons(
            decreaseDescription = stringResource(CoreUiStrings.a11y_min_button_description, label, step),
            increaseDescription = stringResource(CoreUiStrings.a11y_plus_button_description, label, step),
            canDecrease = minutes > MealButtonRules.MIN_MINUTES,
            canIncrease = minutes < MealButtonRules.MAX_MINUTES,
            onStep = { direction -> onMinutes(minutes + direction * MealButtonRules.STEP_MINUTES) }
        )
    }
}

/**
 * One line: the switch and the two sliders. A QuickWizard button shows its name with its insulin
 * or carbs. The Insulin dialog shows its name and a note, because the user types the dose there.
 */
@Composable
private fun MealButtonItem(
    row: MealButtonRow,
    onSwitch: (String, Boolean) -> Unit,
    onStep: (String, AutoIsfEasySlider, Int) -> Unit
) {
    LabeledSwitch(
        label = if (row.insulinDialog) stringResource(ApsStrings.autoisf_meal_insulin_dialog) else quickWizardLabel(row),
        checked = row.on,
        onCheckedChange = { onSwitch(row.guid, it) }
    )
    if (row.insulinDialog) {
        Text(
            text = stringResource(ApsStrings.autoisf_meal_insulin_dialog_info),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    if (row.on) {
        EasySliderRow(
            label = stringResource(ApsStrings.autoisf_easy_rise),
            info = null,
            step = row.rise,
            enabled = true,
            onChange = { onStep(row.guid, AutoIsfEasySlider.Rise, it) }
        )
        EasySliderRow(
            label = stringResource(ApsStrings.autoisf_easy_plateau),
            info = null,
            step = row.plateau,
            enabled = true,
            onChange = { onStep(row.guid, AutoIsfEasySlider.Plateau, it) }
        )
    }
}

/** The name of a QuickWizard button with its insulin or its carbs, for example "Lunch (3.00 U)". */
@Composable
private fun quickWizardLabel(row: MealButtonRow): String {
    val amount = when (QuickWizardMode.fromValue(row.mode)) {
        QuickWizardMode.INSULIN -> stringResource(InterfacesStrings.format_insulin_units, row.insulin)
        QuickWizardMode.CARBS,
        QuickWizardMode.WIZARD  -> stringResource(InterfacesStrings.format_carbs, row.carbs)
    }
    return stringResource(ApsStrings.autoisf_meal_button_label, row.name, amount)
}
