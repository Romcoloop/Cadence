package app.aaps.plugins.aps.openAPSAutoISF.basalCheck

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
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

/**
 * The "Basal check" card on the AutoISF plugin screen: a button that runs the check, and the hours of
 * the profile the last nights said something about, and why the other hours of the last days were not
 * used. Not shown while the switch in the settings is off.
 *
 * The card only shows. It has no button that changes the profile.
 */
@Composable
fun BasalCheckCard(
    state: BasalCheckUiState,
    onCheck: () -> Unit
) {
    if (!state.enabled) return

    // The card starts closed, as one row with the title: the check is looked at once in a while.
    val open = remember { mutableStateOf(false) }

    AapsCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(AapsSpacing.extraLarge),
            verticalArrangement = Arrangement.spacedBy(AapsSpacing.medium)
        ) {
            ExpandHeader(
                title = stringResource(ApsStrings.autoisf_basal_check),
                expanded = open.value,
                onToggle = { open.value = !open.value }
            )
            if (open.value) {
                Text(
                    text = stringResource(
                        ApsStrings.autoisf_basal_check_info,
                        BasalCheckRules.LOOK_BACK_DAYS,
                        BasalCheckRules.HOURS_AFTER_BOLUS,
                        BasalCheckRules.HOURS_AFTER_CARBS
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(AapsSpacing.medium),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = state.summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    Button(onClick = onCheck, enabled = !state.busy) {
                        Text(stringResource(ApsStrings.autoisf_basal_check_run))
                    }
                }

                state.rows.forEach { row ->
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    BasalCheckRow(row)
                }

                state.message?.let {
                    Text(text = it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                // Why hours were not used: it shows what keeps the check from saying more.
                if (state.skipped.isNotEmpty()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    state.skipped.forEach { line ->
                        Text(text = line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun BasalCheckRow(row: BasalRowUi) {
    Column(verticalArrangement = Arrangement.spacedBy(AapsSpacing.small)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = row.hour,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = row.rate,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        row.notes.forEach { note ->
            Text(text = note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (row.change.isNotEmpty()) {
            Text(text = row.change, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        }
    }
}
