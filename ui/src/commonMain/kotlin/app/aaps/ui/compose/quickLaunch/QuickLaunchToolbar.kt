package app.aaps.ui.compose.quickLaunch

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.aaps.core.interfaces.navigation.ElementType
import app.aaps.core.ui.CoreUiStrings
import app.aaps.core.ui.compose.AapsFloatingToolbar
import app.aaps.core.ui.compose.AapsTheme
import app.aaps.core.ui.compose.LimitFontScale
import app.aaps.core.ui.compose.icons.IcBolus
import app.aaps.core.ui.compose.icons.IcCarbs
import app.aaps.core.ui.compose.icons.IcTtActivity
import app.aaps.core.ui.compose.icons.IcTtEatingSoon
import app.aaps.core.ui.compose.icons.IcTtHypo
import app.aaps.core.ui.compose.navigation.color
import app.aaps.core.ui.compose.stringResource

@Immutable
data class ResolvedQuickLaunchItem(
    val action: QuickLaunchAction,
    val label: String,
    val icon: ImageVector,
    val enabled: Boolean = true,
    val description: String? = null,
    /**
     * Cadence: a short text for the tile, in the place of the icon. It is the amount of a QuickWizard
     * button. Null for every other action, and then the tile shows the icon.
     */
    val tileText: String? = null
)

/**
 * Floating pill-shaped toolbar for quick actions.
 * Displayed as an overlay at the bottom of the overview screen.
 * When items exceed available width, extra items go into an overflow dropdown menu.
 * Long-press any icon to see a tooltip with label and description.
 */
@Composable
fun QuickLaunchToolbar(
    items: List<ResolvedQuickLaunchItem>,
    onActionClick: (QuickLaunchAction) -> Unit,
    modifier: Modifier = Modifier
) {
    if (items.isEmpty()) return

    AapsFloatingToolbar(modifier = modifier.padding(horizontal = 16.dp)) {
        // The toolbar's padding is already taken off this width
        BoxWithConstraints(Modifier.height(48.dp)) {
            val itemSizePx = with(LocalDensity.current) { 48.dp.toPx() }
            val maxItems = (constraints.maxWidth / itemSizePx).toInt().coerceAtLeast(1)

            val needsOverflow = items.size > maxItems
            val visibleItems = if (needsOverflow) items.take((maxItems - 1).coerceAtLeast(0)) else items
            val overflowItems = if (needsOverflow) items.drop((maxItems - 1).coerceAtLeast(0)) else emptyList()

            Row(verticalAlignment = Alignment.CenterVertically) {
                visibleItems.forEach { item ->
                    ToolbarIconButton(item, onActionClick)
                }
                if (needsOverflow) {
                    OverflowMenuButton(overflowItems, onActionClick)
                }
            }
        }
    }
}

@Composable
internal fun resolveItemColor(item: ResolvedQuickLaunchItem): androidx.compose.ui.graphics.Color {
    val action = item.action
    if (action is QuickLaunchAction.QuickWizardAction) return when (item.icon) {
        IcBolus -> ElementType.INSULIN.color()
        IcCarbs -> ElementType.CARBS.color()
        else    -> ElementType.QUICK_WIZARD.color()
    }
    if (action is QuickLaunchAction.TempTargetPreset) {
        val colors = AapsTheme.generalColors
        return when (item.icon) {
            IcTtActivity   -> colors.ttActivity
            IcTtEatingSoon -> colors.ttEatingSoon
            IcTtHypo       -> colors.ttHypoglycemia
            else            -> colors.ttCustom
        }
    }
    return action.elementType?.color() ?: MaterialTheme.colorScheme.primary
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ToolbarIconButton(
    item: ResolvedQuickLaunchItem,
    onActionClick: (QuickLaunchAction) -> Unit
) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Below),
        tooltip = {
            PlainTooltip {
                if (item.description != null) {
                    Column {
                        Text(item.label, style = MaterialTheme.typography.labelMedium)
                        Text(item.description, style = MaterialTheme.typography.bodySmall)
                    }
                } else {
                    Text(item.label)
                }
            }
        },
        state = rememberTooltipState()
    ) {
        val tileText = item.tileText
        if (tileText != null) ToolbarTextTile(item, tileText, onActionClick)
        else IconButton(
            onClick = { onActionClick(item.action) },
            enabled = item.enabled,
            modifier = Modifier
                .size(48.dp)
        ) {
            Icon(
                imageVector = item.icon,
                contentDescription = item.label,
                tint = resolveItemColor(item),
                modifier = Modifier.size(24.dp)
            )
        }
    }
}

/**
 * Cadence: a tile with text in the place of the icon. It shows the amount of a QuickWizard button
 * in large digits, and the name of the button under the amount.
 *
 * All insulin buttons of the QuickWizard have the same icon. With icons only, the toolbar does not
 * show which button gives a small dose and which button gives a large dose.
 *
 * The tile has the size of an icon button, so the number of tiles that fit does not change. The
 * tile is not an `IconButton`, because an `IconButton` cuts its content to a circle. The ends of a
 * long name would be outside that circle.
 */
@Composable
private fun ToolbarTextTile(
    item: ResolvedQuickLaunchItem,
    amount: String,
    onActionClick: (QuickLaunchAction) -> Unit
) {
    val disabled = MaterialTheme.colorScheme.onSurface.copy(alpha = DISABLED_ALPHA)
    Column(
        modifier = Modifier
            .size(48.dp)
            .clip(MaterialTheme.shapes.small)
            .clickable(enabled = item.enabled, role = Role.Button) { onActionClick(item.action) }
            .padding(horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        // The tile does not grow with the system font. So the text must not grow out of the tile.
        LimitFontScale(TILE_MAX_FONT_SCALE) {
            Text(
                text = amount,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = if (item.enabled) resolveItemColor(item) else disabled,
                maxLines = 1
            )
            Text(
                text = item.label,
                style = MaterialTheme.typography.labelSmall,
                color = if (item.enabled) MaterialTheme.colorScheme.onSurface else disabled,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** The two lines of text are 40 sp high. With this font scale they are 46 dp high, and the tile is 48 dp. */
private const val TILE_MAX_FONT_SCALE = 1.15f

/** The alpha of Material 3 for content that is not enabled. */
private const val DISABLED_ALPHA = 0.38f

@Composable
private fun OverflowMenuButton(
    overflowItems: List<ResolvedQuickLaunchItem>,
    onActionClick: (QuickLaunchAction) -> Unit
) {
    var showMenu by remember { mutableStateOf(false) }

    Box {
        IconButton(
            onClick = { showMenu = true },
            modifier = Modifier.size(48.dp)
        ) {
            Icon(
                imageVector = Icons.Default.MoreVert,
                contentDescription = stringResource(CoreUiStrings.more_options),
                modifier = Modifier.size(24.dp)
            )
        }
        DropdownMenu(
            expanded = showMenu,
            onDismissRequest = { showMenu = false }
        ) {
            overflowItems.forEach { item ->
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(item.label)
                            if (item.description != null) {
                                Text(
                                    item.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                        }
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = null,
                            tint = resolveItemColor(item),
                            modifier = Modifier.size(24.dp)
                        )
                    },
                    enabled = item.enabled,
                    onClick = {
                        showMenu = false
                        onActionClick(item.action)
                    }
                )
            }
        }
    }
}
