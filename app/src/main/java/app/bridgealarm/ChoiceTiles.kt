package app.bridgealarm

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*

/**
 * How many equal cells share a line. A short last line must still be more than half full, so one
 * option never sits alone under the others. Only an odd list in pairs lets its last one span.
 */
internal fun segmentColumns(count: Int, width: Float, widest: Float, gap: Float): Int =
    (count downTo 2).firstOrNull { n ->
        val rest = count % n
        n * widest + (n - 1) * gap <= width &&
            (rest == 0 || rest > n / 2 || (n == 2 && count > 3))
    } ?: 1

/**
 * One choice out of a few. Short words share a single track. Longer ones ask for [tiles], and so do
 * options with their own picture in [art]. Both keep every option in view and grow with the
 * person's text size.
 */
@Composable
internal fun <T> Choices(
    values: List<T>,
    current: T,
    label: (T) -> String,
    modifier: Modifier = Modifier,
    art: ((T) -> Artwork)? = null,
    enabled: Boolean = true,
    tiles: Boolean = art != null,
    onPick: (T) -> Unit,
) {
    if (!tiles)
        EqualCells(
            4.dp,
            wrapWords = false,
            modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(colors.surfaceVariant)
                .padding(4.dp)
                .selectableGroup(),
        ) {
            for (value in values) Segment(label(value), value == current, enabled) { onPick(value) }
        }
    else
        EqualCells(8.dp, wrapWords = true, modifier.fillMaxWidth().selectableGroup()) {
            for (value in values)
                ChoiceTile(
                    label(value),
                    value == current,
                    enabled,
                    { onPick(value) },
                    art?.let { { Illustration(it(value), Modifier.size(38.dp)) } },
                )
        }
}

@Composable
private fun Segment(label: String, active: Boolean, enabled: Boolean, choose: () -> Unit) {
    val fill by
        animateColorAsState(
            if (active) colors.primary else Color.Transparent,
            label = "Selected segment",
        )
    Box(
        Modifier.clip(RoundedCornerShape(14.dp))
            .background(fill)
            .selectable(active, enabled, Role.RadioButton, onClick = choose)
            .heightIn(min = 48.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color =
                (if (active) colors.onPrimary else colors.onSurfaceVariant).copy(
                    alpha = if (enabled) 1f else .5f,
                ),
            style = type.labelLarge,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            textAlign = TextAlign.Center,
        )
    }
}

/** A name, under its picture when it has one. The selected one is outlined. */
@Composable
internal fun ChoiceTile(
    label: String,
    active: Boolean,
    enabled: Boolean = true,
    choose: () -> Unit,
    picture: (@Composable () -> Unit)? = null,
) {
    val shape = RoundedCornerShape(16.dp)
    val fill by
        animateColorAsState(
            if (active) colors.secondaryContainer else colors.surfaceContainer,
            label = "Selected tile",
        )
    Column(
        Modifier.clip(shape)
            .background(fill)
            .then(if (active) Modifier.border(1.5.dp, colors.primary, shape) else Modifier)
            .selectable(active, enabled, Role.RadioButton, onClick = choose)
            .heightIn(min = if (picture == null) 52.dp else 76.dp)
            .padding(horizontal = 6.dp, vertical = 9.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically),
    ) {
        picture?.invoke()
        WholeWords(
            label,
            color =
                (if (active) colors.onSecondaryContainer else colors.onSurface).copy(
                    alpha = if (enabled) 1f else .5f,
                ),
            style = type.labelLarge,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            textAlign = TextAlign.Center,
        )
    }
}

/** A picture beside its name, for lists whose names may take two lines. */
@Composable
internal fun ChoiceCell(
    label: String,
    active: Boolean,
    enabled: Boolean = true,
    choose: () -> Unit,
    picture: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    val fill by
        animateColorAsState(
            if (active) colors.secondaryContainer else colors.surfaceContainer,
            label = "Selected cell",
        )
    Row(
        Modifier.clip(shape)
            .background(fill)
            .then(if (active) Modifier.border(1.5.dp, colors.primary, shape) else Modifier)
            .selectable(active, enabled, Role.RadioButton, onClick = choose)
            .heightIn(min = 52.dp)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        picture()
        WholeWords(
            label,
            Modifier.weight(1f),
            color = if (active) colors.onSecondaryContainer else colors.onSurface,
            style = type.labelLarge,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
        )
    }
}

/** One option on its own line, for names that can be long, such as a calendar's. */
@Composable
internal fun PickRow(
    title: String,
    active: Boolean,
    detail: String? = null,
    enabled: Boolean = true,
    badge: (@Composable () -> Unit)? = null,
    choose: () -> Unit,
    picture: @Composable () -> Unit = {},
) {
    val shape = RoundedCornerShape(16.dp)
    val fill by
        animateColorAsState(
            if (active) colors.secondaryContainer else colors.surfaceContainer,
            label = "Selected row",
        )
    val ink = if (active) colors.onSecondaryContainer else colors.onSurface
    Row(
        Modifier.fillMaxWidth()
            .clip(shape)
            .background(fill)
            .then(if (active) Modifier.border(1.5.dp, colors.primary, shape) else Modifier)
            .selectable(active, enabled, Role.RadioButton, onClick = choose)
            .heightIn(min = 56.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        picture()
        Column(Modifier.weight(1f)) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                WholeWords(
                    title,
                    color = ink,
                    style = type.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                badge?.invoke()
            }
            if (!detail.isNullOrBlank())
                Text(detail, color = ink.copy(alpha = .78f), style = type.bodySmall)
        }
        Box(Modifier.size(24.dp)) { if (active) Illustration(Artwork.DONE, Modifier.size(24.dp)) }
    }
}

/** A setting inside a dialog that is on or off by itself. */
@Composable
internal fun SwitchCell(label: String, on: Boolean, art: Artwork, change: (Boolean) -> Unit) {
    val fill by
        animateColorAsState(
            if (on) colors.secondaryContainer else colors.surfaceContainer,
            label = "Switch cell",
        )
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(fill)
            .toggleable(on, role = Role.Switch, onValueChange = change)
            .heightIn(min = 56.dp)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Illustration(art, Modifier.size(32.dp))
        WholeWords(
            label,
            Modifier.weight(1f),
            color = if (on) colors.onSecondaryContainer else colors.onSurface,
            style = type.labelLarge,
        )
        Switch(on, null)
    }
}

/** Something to tap instead of typing it. */
@Composable
internal fun IdeaRow(
    text: String,
    art: Artwork,
    enabled: Boolean = true,
    tap: () -> Unit,
) {
    Surface(
        onClick = tap,
        modifier = Modifier.fillMaxWidth(),
        enabled = enabled,
        shape = RoundedCornerShape(16.dp),
        color = colors.surfaceContainer,
        contentColor = colors.onSurface,
    ) {
        Row(
            Modifier.alpha(if (enabled) 1f else .5f)
                .heightIn(min = 48.dp)
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Illustration(art, Modifier.size(26.dp))
            Text(text, Modifier.weight(1f), style = type.bodyMedium)
        }
    }
}

/**
 * Lines of equal cells. The longest label decides how many fit, and a short last line shares the
 * full width. With [wrapWords] a label may use several lines, but never a broken word.
 */
@Composable
internal fun EqualCells(
    gap: Dp,
    wrapWords: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Layout(content, modifier) { cells, limits ->
        val space = gap.roundToPx()
        val widest =
            cells.maxOfOrNull {
                if (wrapWords) it.minIntrinsicWidth(Constraints.Infinity)
                else it.maxIntrinsicWidth(Constraints.Infinity)
            } ?: 0
        val width =
            if (limits.hasBoundedWidth) limits.maxWidth
            else widest * cells.size + space * (cells.size - 1).coerceAtLeast(0)
        val columns =
            segmentColumns(cells.size, width.toFloat(), widest.toFloat(), space.toFloat())
        val lines =
            cells.chunked(columns).map { line ->
                val cell = ((width - space * (line.size - 1)) / line.size).coerceAtLeast(0)
                val height = line.maxOf { it.minIntrinsicHeight(cell) }
                line.map { it.measure(Constraints.fixed(cell, height)) }
            }
        val height =
            lines.sumOf { it.first().height } + space * (lines.size - 1).coerceAtLeast(0)
        layout(width, height) {
            var y = 0
            for (line in lines) {
                line.forEachIndexed { index, cell -> cell.placeRelative(index * (cell.width + space), y) }
                y += line.first().height + space
            }
        }
    }
}
