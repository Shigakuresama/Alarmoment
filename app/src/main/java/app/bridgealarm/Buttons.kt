package app.bridgealarm

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Round ends would cut off the outer letters once words wrap at a large text size. */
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

/** A quieter action, such as Cancel. It has no fill of its own. */
@Composable
internal fun PlainButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.textButtonColors(),
    contentPadding: PaddingValues = ButtonDefaults.TextButtonContentPadding,
    content: @Composable RowScope.() -> Unit,
) =
    TextButton(
        onClick,
        modifier,
        enabled,
        ButtonShape,
        colors,
        contentPadding = contentPadding,
        content = content,
    )

/** Opens more options under it. [detail] names them, so nobody has to open it to know they exist. */
@Composable
internal fun FoldButton(
    title: String,
    detail: String,
    art: Artwork,
    open: Boolean,
    toggle: () -> Unit,
) {
    val state = if (open) tr("Expanded", "Abierto") else tr("Collapsed", "Cerrado")
    // Large text needs the whole width, so it goes under the picture.
    val large = LocalDensity.current.fontScale > 1.3f
    SoftButton(
        toggle,
        Modifier.fillMaxWidth().semantics { stateDescription = state },
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Illustration(art, Modifier.size(42.dp))
                Column(Modifier.weight(1f)) {
                    WholeWords(title, style = type.titleMedium, fontWeight = FontWeight.Bold)
                    if (!large) Text(detail, style = type.bodyMedium)
                }
                Box(
                    Modifier.size(30.dp).background(colors.primary, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                        null,
                        tint = colors.onPrimary,
                    )
                }
            }
            if (large) WholeWords(detail, style = type.bodyMedium)
        }
    }
}
