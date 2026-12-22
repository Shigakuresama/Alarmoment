package app.bridgealarm

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

/** The app's name, help for this page and a new alarm. The privacy policy lives in Settings. */
@Composable
internal fun BrandHeader(a: MainActivity, open: (Destination) -> Unit, add: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // A tablet has room for the shortcuts beside the name.
        val wide = maxWidth.value / LocalDensity.current.fontScale >= 600f
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Image(
                    painterResource(R.drawable.alarmoment),
                    null,
                    Modifier.size(43.dp).background(Ink, RoundedCornerShape(15.dp)).padding(4.dp),
                )
                BasicText(
                    "Alarmoment",
                    Modifier.weight(1f).semantics { heading() },
                    maxLines = 1,
                    softWrap = false,
                    // Beside two buttons on a small phone, large text only fits below 12 sp.
                    autoSize = TextAutoSize.StepBased(8.sp, 27.sp, .5.sp),
                    style =
                        type.headlineLarge.copy(
                            color = colors.onBackground,
                            lineHeight = 1.13.em,
                            letterSpacing = (-.046).em,
                        ),
                )
                if (wide) Shortcuts(Modifier.width(330.dp), open)
                HelpButton(a, Destination.ALARMS)
                FilledIconButton(add, Modifier.size(50.dp), shape = CircleShape) {
                    Icon(
                        Icons.Outlined.Add,
                        tr("Add alarm", "Añadir alarma"),
                        Modifier.size(29.dp),
                    )
                }
            }
            if (!wide) Shortcuts(Modifier.fillMaxWidth(), open)
        }
    }
}

/** One tap to practice a challenge or describe an alarm. Settings keeps both pages too. */
@Composable
private fun Shortcuts(modifier: Modifier, open: (Destination) -> Unit) {
    EqualCells(9.dp, wrapWords = true, modifier) {
        Shortcut(
            Artwork.TROPHY,
            tr("Challenges", "Retos"),
            tr("Practice challenges", "Practicar retos"),
        ) {
            open(Destination.CHALLENGES)
        }
        Shortcut(
            Artwork.ROBOT,
            tr("Assistant", "Asistente"),
            tr("Alarm assistant", "Asistente de alarmas"),
        ) {
            open(Destination.ASSISTANT)
        }
    }
}

@Composable
private fun Shortcut(art: Artwork, label: String, description: String, open: () -> Unit) {
    Surface(
        open,
        Modifier.semantics {
            contentDescription = description
            role = Role.Button
        },
        shape = RoundedCornerShape(16.dp),
        color = colors.surface,
    ) {
        Row(
            Modifier.heightIn(min = 52.dp).padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Illustration(art, Modifier.size(34.dp))
            Text(
                label,
                Modifier.clearAndSetSemantics {},
                style = type.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

/** A page's name, with its help at the end of the line. */
@Composable
internal fun PageHeading(
    a: MainActivity,
    page: Destination,
    title: String = page.label,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.weight(1f)) { Heading(title) }
        HelpButton(a, page)
    }
}
