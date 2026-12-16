package app.bridgealarm

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*

@Composable
internal fun BrandHeader(a: MainActivity, tools: () -> Unit, add: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // Spanish actions and large accessibility text need their own line.
        val scale = LocalDensity.current.fontScale
        val separate = maxWidth.value / scale < 172f || maxWidth < 255.dp
        val stacked = maxWidth < 325.dp || maxWidth.value / scale < 310f
        Privacy(a) { label, show ->
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Image(
                        painterResource(R.drawable.alarmoment),
                        null,
                        Modifier.size(43.dp)
                            .background(Ink, RoundedCornerShape(15.dp))
                            .padding(4.dp),
                    )
                    Column(
                        Modifier.weight(1f)
                            .heightIn(min = 48.dp)
                            .then(
                                if (stacked) Modifier
                                else
                                    Modifier.clickable(
                                        role = Role.Button,
                                        onClickLabel = label,
                                        onClick = show,
                                    ),
                            ),
                        verticalArrangement = Arrangement.Center,
                    ) {
                        BasicText(
                            "Alarmoment",
                            Modifier.fillMaxWidth().semantics { heading() },
                            maxLines = 1,
                            softWrap = false,
                            autoSize = TextAutoSize.StepBased(12.sp, 27.sp, .5.sp),
                            style =
                                type.headlineLarge.copy(
                                    color = colors.onBackground,
                                    lineHeight = 1.13.em,
                                    letterSpacing = (-.046).em,
                                ),
                        )
                        if (!stacked) PrivacyLabel(label)
                    }
                    if (!stacked) ToolShortcut(tools)
                    FilledIconButton(add, Modifier.size(50.dp), shape = CircleShape) {
                        Icon(
                            Icons.Outlined.Add,
                            tr("Add alarm", "Añadir alarma"),
                            Modifier.size(29.dp),
                        )
                    }
                }
                if (separate) {
                    Surface(
                        show,
                        Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(17.dp),
                        color = colors.surface,
                    ) {
                        Box(
                            Modifier.heightIn(min = 48.dp).padding(6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            PrivacyLabel(label)
                        }
                    }
                    ToolShortcut(tools, Modifier.fillMaxWidth(), stacked = true)
                } else if (stacked) {
                    Row(
                        Modifier.height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(9.dp),
                    ) {
                        Surface(
                            show,
                            Modifier.weight(1.1f).fillMaxHeight(),
                            shape = RoundedCornerShape(17.dp),
                            color = colors.surface,
                        ) {
                            Box(
                                Modifier.heightIn(min = 48.dp)
                                    .padding(horizontal = 6.dp, vertical = 4.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                PrivacyLabel(
                                    label,
                                    showSymbol =
                                        this@BoxWithConstraints.maxWidth > 330.dp && scale < 1.45f,
                                )
                            }
                        }
                        ToolShortcut(tools, Modifier.weight(1f).fillMaxHeight(), stacked = true)
                    }
                }
            }
        }
    }
}

@Composable
private fun PrivacyLabel(label: String, showSymbol: Boolean = true) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showSymbol)
            Icon(Icons.Outlined.Shield, null, Modifier.size(15.dp), tint = colors.primary)
        Text(
            label,
            style = type.labelMedium,
            color = colors.primary,
            textAlign = if (showSymbol) TextAlign.Start else TextAlign.Center,
        )
    }
}

@Composable
private fun ToolShortcut(
    open: () -> Unit,
    modifier: Modifier = Modifier,
    stacked: Boolean = false,
) {
    Surface(open, modifier, shape = RoundedCornerShape(17.dp), color = colors.secondaryContainer) {
        Column(
            Modifier.widthIn(min = 54.dp)
                .heightIn(min = 50.dp)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (!stacked)
                Icon(Icons.Outlined.Widgets, null, Modifier.size(22.dp), tint = colors.primary)
            BasicText(
                Destination.TOOLS.label,
                maxLines = 1,
                softWrap = false,
                autoSize = TextAutoSize.StepBased(10.sp, if (stacked) 14.sp else 11.sp, .5.sp),
                style =
                    type.labelLarge.copy(
                        color = colors.onSecondaryContainer,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 1.28.em,
                    ),
            )
        }
    }
}
