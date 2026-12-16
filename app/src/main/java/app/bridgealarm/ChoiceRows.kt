package app.bridgealarm

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

/** Equal cells keep the next tap in place when a user changes the selection. */
@Composable
internal fun <T> ChoiceRows(
    choices: List<T>,
    current: T,
    choose: (T) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.(T, Boolean) -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxWidth().selectableGroup()) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val columns =
            when {
                choices.size % 4 == 0 && maxWidth >= 610.dp * scale -> 4
                maxWidth >= 206.dp + 82.dp * scale -> 2
                else -> 1
            }
        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            for (line in choices.chunked(columns)) {
                Row(
                    Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (option in line) {
                        val active = current == option
                        val fill by
                            animateColorAsState(
                                if (active) colors.secondaryContainer else colors.surfaceContainer,
                                label = "Choice background",
                            )
                        val shape = RoundedCornerShape(16.dp)
                        Row(
                            Modifier.weight(1f)
                                .fillMaxHeight()
                                .clip(shape)
                                .background(fill)
                                .then(
                                    if (active) Modifier.border(1.5.dp, colors.primary, shape)
                                    else Modifier,
                                )
                                .selectable(active, role = Role.RadioButton) { choose(option) }
                                .heightIn(min = 50.dp)
                                .padding(horizontal = 11.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CompositionLocalProvider(
                                LocalContentColor provides
                                    if (active) colors.onSecondaryContainer else colors.onSurface,
                            ) {
                                content(option, active)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ViewTabs(
    first: String,
    second: String,
    showSecond: Boolean,
    select: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(colors.surfaceVariant)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        listOf(first, second).forEachIndexed { i, title ->
            val selected = (i == 1) == showSecond
            val bg by
                animateColorAsState(
                    if (selected) colors.surface else Color.Transparent,
                    tween(160),
                    label = "View",
                )
            Surface(
                onClick = { select(i == 1) },
                modifier = Modifier.weight(1f).semantics { this.selected = selected },
                color = Color.Transparent,
                shape = RoundedCornerShape(16.dp),
            ) {
                Box(
                    Modifier.drawBehind { drawRect(bg) }.heightIn(min = 48.dp).padding(6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        title,
                        color = if (selected) colors.primary else colors.onSurfaceVariant,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}
