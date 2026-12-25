package app.bridgealarm

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties

/**
 * Every window in the app. The name is Material's on purpose: this one wins over the imported one,
 * so a new window can't miss it.
 *
 * Material puts the main button on top when two buttons don't fit side by side, but it swaps only
 * the buttons and not their heights. At a large text size a label with two lines then slid over the
 * other button or out of the window. [ButtonRows] measures the rows in the order they are drawn.
 */
@Composable
internal fun AlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: @Composable () -> Unit = {},
    icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    properties: DialogProperties = DialogProperties(),
) =
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = {
            ButtonRows {
                dismissButton()
                confirmButton()
            }
        },
        modifier = modifier,
        icon = icon,
        title = title,
        text = text,
        properties = properties,
    )

/** Buttons side by side at the end, or below each other with the last one on top. */
@Composable
private fun ButtonRows(content: @Composable () -> Unit) =
    Layout(content) { measurables, constraints ->
        val beside = 8.dp.roundToPx()
        val below = 12.dp.roundToPx()
        fun width(row: List<Placeable>) = row.sumOf { it.width } + beside * (row.size - 1)
        val rows = mutableListOf<List<Placeable>>()
        for (measurable in measurables) {
            val button = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
            val row = rows.lastOrNull().orEmpty() + button
            if (row.size > 1 && width(row) <= constraints.maxWidth) rows[rows.lastIndex] = row
            else rows += listOf(button)
        }
        rows.reverse()
        val heights = rows.map { row -> row.maxOf { it.height } }
        val all = rows.maxOfOrNull(::width) ?: 0
        layout(all, heights.sum() + below * (rows.size - 1).coerceAtLeast(0)) {
            var top = 0
            rows.forEachIndexed { index, row ->
                var start = all - width(row)
                for (button in row) {
                    button.placeRelative(start, top + (heights[index] - button.height) / 2)
                    start += button.width + beside
                }
                top += heights[index] + below
            }
        }
    }
