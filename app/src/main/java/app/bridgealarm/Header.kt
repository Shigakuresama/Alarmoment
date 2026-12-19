package app.bridgealarm

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*

@Composable
internal fun BrandHeader(a: MainActivity, open: (Destination) -> Unit, add: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // Spanish actions and large accessibility text need their own line. Two shortcut
        // buttons sit beside +, so narrow phones move them under the name.
        val scale = LocalDensity.current.fontScale
        val separate = maxWidth.value / scale < 172f || maxWidth < 255.dp
        val stacked = maxWidth < 350.dp || maxWidth.value / scale < 340f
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
                    if (!stacked) Shortcuts(open)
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
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                    ) {
                        Shortcuts(open)
                    }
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
                        Row(
                            Modifier.fillMaxHeight(),
                            horizontalArrangement = Arrangement.spacedBy(9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Shortcuts(open)
                        }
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

/** One tap to practice a challenge or describe an alarm. Settings keeps both pages too. */
@Composable
private fun Shortcuts(open: (Destination) -> Unit) {
    for ((page, description) in
        listOf(
            Destination.CHALLENGES to tr("Practice challenges", "Practicar retos"),
            Destination.ASSISTANT to tr("Alarm assistant", "Asistente de alarmas"),
        )) {
        FilledTonalIconButton({ open(page) }, Modifier.size(48.dp)) {
            Icon(page.icon, description, Modifier.size(24.dp), tint = colors.primary)
        }
    }
}
