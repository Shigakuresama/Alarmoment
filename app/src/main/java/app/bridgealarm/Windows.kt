package app.bridgealarm

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy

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

/**
 * A window with a text field. Its buttons stay above the keyboard.
 *
 * The window takes the whole height from the start, and only the card inside it moves. A window as
 * tall as its card has to grow by the part that the keyboard covers, which puts more of it behind
 * the keyboard, and so on. Android could stop halfway, with the buttons still covered.
 *
 * It is as wide as Android makes such windows, or up to [maxWidth] for what needs more room.
 */
@Composable
internal fun TypingDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable () -> Unit = {},
    title: @Composable () -> Unit,
    text: @Composable () -> Unit,
    maxWidth: Dp? = null,
    securePolicy: SecureFlagPolicy = SecureFlagPolicy.Inherit,
) {
    val close by rememberUpdatedState(onDismissRequest)
    val width =
        if (maxWidth == null) Modifier
        else Modifier.padding(horizontal = 16.dp).widthIn(max = maxWidth).fillMaxWidth()
    AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = confirmButton,
        modifier =
            Modifier.fillMaxHeight()
                // Android only closes a window for a tap outside it, and this is inside.
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        do {
                            val finger = awaitPointerEvent().changes.find { it.id == down.id }
                            if (finger == null || finger.isConsumed) return@awaitEachGesture
                            // A swipe is meant to scroll the card, also one that comes back.
                            val moved = (finger.position - down.position).getDistance()
                            if (moved >= viewConfiguration.touchSlop) return@awaitEachGesture
                        } while (finger.pressed)
                        close()
                    }
                }
                .safeDrawingPadding()
                .wrapContentHeight()
                .then(width)
                // Otherwise a tap on plain text in the card counts as one beside it.
                .pointerInput(Unit) { detectTapGestures {} },
        dismissButton = dismissButton,
        title = {
            // This window reaches the clock, which stands on the dimmed page.
            MatchSystemBars(darkIcons = false)
            title()
        },
        text = text,
        properties =
            DialogProperties(
                securePolicy = securePolicy,
                usePlatformDefaultWidth = maxWidth == null,
                decorFitsSystemWindows = false,
            ),
    )
}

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
