package app.aaps.plugins.aps.openAPSAutoISF.mealDose

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import app.aaps.core.ui.CoreUiStrings
import app.aaps.core.ui.compose.AapsCard
import app.aaps.core.ui.compose.AapsSpacing
import app.aaps.core.ui.compose.dialogs.OkCancelDialog
import app.aaps.core.ui.compose.stringResource
import app.aaps.plugins.aps.ApsStrings
import app.aaps.plugins.aps.compose.ExpandHeader

/**
 * The "Meal dose" card on the AutoISF plugin screen: the "Eating" button, a dose that waits, and the
 * dose of each meal with its suggestion. Not shown while the switch in the settings is off.
 */
@Composable
fun MealDoseCard(
    state: MealDoseUiState,
    onType: (MealType) -> Unit,
    onSize: (MealSize) -> Unit,
    onDay: (MealDay) -> Unit,
    onEating: () -> Unit,
    onCancelWaiting: () -> Unit,
    onApplyClick: (MealRowUi) -> Unit,
    onUndoClick: (MealRowUi) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    if (!state.enabled) return

    // Closed, the card is what a meal needs: the choice of the meal and the button. The text about
    // how it works and the dose of each meal with its suggestion are under the arrow.
    val details = remember { mutableStateOf(false) }

    AapsCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(AapsSpacing.extraLarge),
            verticalArrangement = Arrangement.spacedBy(AapsSpacing.medium)
        ) {
            ExpandHeader(
                title = stringResource(ApsStrings.autoisf_meal_dose),
                expanded = details.value,
                onToggle = { details.value = !details.value }
            )

            val waiting = state.waiting
            if (waiting != null) {
                Text(
                    text = waiting,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                OutlinedButton(onClick = onCancelWaiting, enabled = !state.busy) {
                    Text(stringResource(ApsStrings.autoisf_meal_cancel))
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(AapsSpacing.medium)) {
                    MealType.entries.forEach { type ->
                        FilterChip(
                            selected = state.type == type,
                            onClick = { onType(type) },
                            enabled = !state.busy,
                            label = { Text(stringResource(type.title())) }
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(AapsSpacing.medium)) {
                    MealSize.entries.forEach { size ->
                        FilterChip(
                            selected = state.size == size,
                            onClick = { onSize(size) },
                            enabled = !state.busy,
                            label = { Text(stringResource(size.title())) }
                        )
                    }
                }
                // Work day or day off: marked as the phone found out, and the user can change it.
                if (state.showDays) {
                    Row(horizontalArrangement = Arrangement.spacedBy(AapsSpacing.medium)) {
                        DayChip(MealDay.Work, state, onDay)
                        DayChip(MealDay.Off, state, onDay)
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(AapsSpacing.medium),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = state.doseLine,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    Button(onClick = onEating, enabled = !state.busy) {
                        Text(stringResource(ApsStrings.autoisf_meal_eating))
                    }
                }
            }

            state.message?.let {
                Text(text = it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
            }

            if (details.value) {
                Text(
                    text = stringResource(ApsStrings.autoisf_meal_dose_info, MealDoseRules.WAIT_MINUTES),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                state.rows.forEach { row ->
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    MealRow(
                        row = row,
                        enabled = !state.busy,
                        onApplyClick = { onApplyClick(row) },
                        onUndoClick = { onUndoClick(row) }
                    )
                }
            } else if (state.rows.any { it.suggestion != null }) {
                // A new dose is suggested, and the row that says so is closed: tell the user.
                Text(
                    text = stringResource(ApsStrings.autoisf_meal_suggestion_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }

    state.confirm?.let {
        OkCancelDialog(
            title = stringResource(CoreUiStrings.confirmation),
            message = state.confirmText,
            onConfirm = onConfirm,
            onDismiss = onDismiss
        )
    }
}

@Composable
private fun DayChip(day: MealDay, state: MealDoseUiState, onDay: (MealDay) -> Unit) {
    val title = day.title() ?: return
    FilterChip(
        selected = state.day == day,
        onClick = { onDay(day) },
        enabled = !state.busy,
        label = { Text(stringResource(title)) }
    )
}

@Composable
private fun MealRow(row: MealRowUi, enabled: Boolean, onApplyClick: () -> Unit, onUndoClick: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(AapsSpacing.small)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = row.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = row.dose,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        row.notes.forEach { note ->
            Text(text = note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (row.suggestion != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = row.change,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                OutlinedButton(onClick = onApplyClick, enabled = enabled) {
                    Text(stringResource(ApsStrings.autoisf_log_apply))
                }
            }
            Text(text = row.reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (row.undoTo != null) {
            TextButton(onClick = onUndoClick, enabled = enabled) {
                Text(row.undoLabel)
            }
        }
    }
}
