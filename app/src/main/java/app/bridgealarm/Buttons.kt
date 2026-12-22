package app.bridgealarm

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

private val ButtonShape = RoundedCornerShape(16.dp)

/** The main thing to do on a screen or in a dialog. */
@Composable
internal fun MainButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.buttonColors(),
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) =
    Button(
        onClick,
        modifier.heightIn(min = 48.dp),
        enabled,
        ButtonShape,
        colors,
        contentPadding = contentPadding,
        content = content,
    )

/** Another action. A soft fill instead of an outline, so it never looks like a choice to pick. */
@Composable
internal fun SoftButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.filledTonalButtonColors(),
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) = MainButton(onClick, modifier, enabled, colors, contentPadding, content)
