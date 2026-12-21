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
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*

private const val CHOICE_GAP = 8f

/**
 * Short labels can ask for [preferred] equal columns. The row collapses to the next even split
 * before large text or a narrow window would clip a word, and never leaves an orphan cell.
 */
internal fun choiceColumns(count: Int, width: Float, fontScale: Float, preferred: Int?): Int {
    val scale = fontScale.coerceAtLeast(1f)
    if (preferred != null)
        return (preferred downTo 2).firstOrNull { n ->
            count % n == 0 && width >= (n - 1) * CHOICE_GAP + n * (22f + 64f * scale)
        } ?: 1
    return when {
        count % 4 == 0 && width >= 610f * scale -> 4
        width >= 206f + 82f * scale -> 2
        else -> 1
    }
}

/** Centered text for a cell that needs no icon. */
@Composable
internal fun RowScope.ChoiceText(label: String) =
    Text(label, Modifier.weight(1f), style = type.labelLarge, textAlign = TextAlign.Center)

/** Equal cells keep the next tap in place when a user changes the selection. */
@Composable
internal fun <T> ChoiceRows(
    choices: List<T>,
    current: T,
    choose: (T) -> Unit,
    modifier: Modifier = Modifier,
    preferredColumns: Int? = null,
    enabled: Boolean = true,
    content: @Composable RowScope.(T, Boolean) -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxWidth().selectableGroup()) {
        val columns =
            choiceColumns(
                choices.size,
                maxWidth.value,
                LocalDensity.current.fontScale,
                preferredColumns,
            )
        val unavailable = tr("Unavailable", "No disponible")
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
                                if (active && enabled) colors.secondaryContainer
                                else colors.surfaceContainer,
                                label = "Choice background",
                            )
                        val shape = RoundedCornerShape(16.dp)
                        Row(
                            Modifier.weight(1f)
                                .fillMaxHeight()
                                .clip(shape)
                                .background(fill)
                                .then(
                                    if (active)
                                        Modifier.border(
                                            1.5.dp,
                                            if (enabled) colors.primary else colors.outlineVariant,
                                            shape,
                                        )
                                    else Modifier,
                                )
                                .selectable(active, enabled, Role.RadioButton) { choose(option) }
                                .then(
                                    if (enabled) Modifier
                                    else Modifier.semantics { stateDescription = unavailable },
                                )
                                .heightIn(min = 50.dp)
                                .padding(horizontal = 11.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CompositionLocalProvider(
                                LocalContentColor provides
                                    when {
                                        !enabled -> colors.onSurface.copy(alpha = .5f)
                                        active -> colors.onSecondaryContainer
                                        else -> colors.onSurface
                                    },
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
) = ViewTabs(listOf(first, second), if (showSecond) 1 else 0) { select(it == 1) }

/** Three or more views stack when large text would split a word across lines. */
@Composable
internal fun ViewTabs(titles: List<String>, current: Int, select: (Int) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stack = titles.size > 2 && maxWidth / LocalDensity.current.fontScale < 330.dp
        val shell =
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(colors.surfaceVariant)
                .padding(4.dp)
        @Composable
        fun cell(i: Int, title: String, modifier: Modifier) {
            val selected = i == current
            val bg by
                animateColorAsState(
                    if (selected) colors.surface else Color.Transparent,
                    tween(160),
                    label = "View",
                )
            Surface(
                onClick = { select(i) },
                modifier = modifier.semantics { this.selected = selected },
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
        if (stack)
            Column(shell, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                titles.forEachIndexed { i, title -> cell(i, title, Modifier.fillMaxWidth()) }
            }
        else
            Row(shell, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                titles.forEachIndexed { i, title -> cell(i, title, Modifier.weight(1f)) }
            }
    }
}
