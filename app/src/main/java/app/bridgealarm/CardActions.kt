package app.bridgealarm

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/** One alarm action: a short label under its picture, and the full wording for TalkBack. */
internal class CardAction(
    val art: Artwork,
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
    Surface(
        onClick = action.run,
        modifier =
            modifier.semantics {
                contentDescription = action.description
                role = Role.Button
            },
        enabled = action.enabled,
        shape = RoundedCornerShape(16.dp),
        color =
            if (action.destructive) colors.errorContainer.copy(alpha = .4f)
            else colors.surfaceContainer,
        contentColor = if (action.destructive) colors.error else colors.onSurface,
    ) {
        Column(
            Modifier.alpha(if (action.enabled) 1f else .4f)
                .heightIn(min = 72.dp)
                .padding(horizontal = 2.dp, vertical = 7.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        ) {
            Illustration(action.art, Modifier.size(34.dp))
            Text(
                action.label,
                Modifier.clearAndSetSemantics {},
                style = type.labelMedium,
                textAlign = TextAlign.Center,
                maxLines = 2,
            )
        }
    }
}
