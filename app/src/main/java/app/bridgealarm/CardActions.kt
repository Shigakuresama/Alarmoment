package app.bridgealarm

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/** One alarm action: a short label under its icon, and the full wording for TalkBack. */
internal class CardAction(
    val icon: ImageVector,
    val label: String,
    val description: String,
    val enabled: Boolean = true,
    val destructive: Boolean = false,
    val run: () -> Unit,
)

/** Equal tiles, four to a row. Large text or a narrow window makes it two. */
@Composable
internal fun CardActions(actions: List<CardAction>) {
    if (actions.isEmpty()) return
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (maxWidth.value / LocalDensity.current.fontScale >= 264f) 4 else 2
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (line in actions.chunked(columns)) {
                Row(
                    Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (action in line) ActionTile(action, Modifier.weight(1f).fillMaxHeight())
                    repeat(columns - line.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun ActionTile(action: CardAction, modifier: Modifier) {
    val ink =
        when {
            !action.enabled -> colors.onSurface.copy(alpha = .38f)
            action.destructive -> colors.error
            else -> colors.onSecondaryContainer
        }
    Surface(
        onClick = action.run,
        modifier =
            modifier.semantics {
                contentDescription = action.description
                role = Role.Button
            },
        enabled = action.enabled,
        shape = RoundedCornerShape(14.dp),
        color =
            if (action.destructive) colors.errorContainer.copy(alpha = .4f)
            else colors.secondaryContainer,
    ) {
        Column(
            Modifier.heightIn(min = 52.dp).padding(horizontal = 2.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
        ) {
            Icon(action.icon, null, Modifier.size(22.dp), tint = ink)
            Text(
                action.label,
                Modifier.clearAndSetSemantics {},
                color = ink,
                style = type.labelMedium,
                textAlign = TextAlign.Center,
                maxLines = 2,
            )
        }
    }
}
