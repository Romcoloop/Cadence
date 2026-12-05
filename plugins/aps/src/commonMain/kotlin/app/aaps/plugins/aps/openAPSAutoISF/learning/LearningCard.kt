package app.aaps.plugins.aps.openAPSAutoISF.learning

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
 * The "Learning" card on the AutoISF plugin screen: what the learning did in the newest loop run, how
 * the model did on the past, and in which parts of the week it may change dosing. Not shown while both
 * switches in the settings are off.
 *
 * The card only shows. The learning is switched on and off in the settings.
 */
@Composable
fun LearningCard(state: LearningUiState) {
    if (!state.enabled) return

    // The card starts closed, as one row with the title: the learning works without being looked at.
    val open = remember { mutableStateOf(false) }

    AapsCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(AapsSpacing.extraLarge),
            verticalArrangement = Arrangement.spacedBy(AapsSpacing.medium)
        ) {
            ExpandHeader(
                title = stringResource(ApsStrings.autoisf_learning),
                expanded = open.value,
                onToggle = { open.value = !open.value }
            )
            if (open.value) {
                Text(
                    text = stringResource(ApsStrings.autoisf_learning_info, LearningRules.KEEP_DAYS),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(text = state.status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(text = state.now, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)

                state.smb?.let { LearningSection(it) }
                state.basal?.let { LearningSection(it) }

                state.notes.forEach { note ->
                    Text(text = note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun LearningSection(section: LearningSectionUi) {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Text(
        text = section.title,
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurface
    )
    Text(text = section.info, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (section.off) {
        Text(
            text = stringResource(ApsStrings.autoisf_learning_section_off),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    Text(text = section.score, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    section.rows.forEach { row -> LearningPartRow(row) }
}

@Composable
private fun LearningPartRow(row: LearningPartUi) {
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
                text = row.value,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        row.notes.forEach { note ->
            Text(text = note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
