package app.bridgealarm

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

internal fun LazyListScope.toolMenu(a: MainActivity, open: (Destination) -> Unit) {
    item(key = "create") {
        BoxWithConstraints {
            if (maxWidth < 293.dp || LocalDensity.current.fontScale > 1.32f) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    CreateTile(Destination.ASSISTANT, Modifier.fillMaxWidth(), true, open)
                    CreateTile(Destination.BUBBLES, Modifier.fillMaxWidth(), true, open)
                }
            } else {
                Row(
                    Modifier.height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CreateTile(
                        Destination.ASSISTANT,
                        Modifier.weight(1f).fillMaxHeight(),
                        false,
                        open,
                    )
                    CreateTile(
                        Destination.BUBBLES,
                        Modifier.weight(1f).fillMaxHeight(),
                        false,
                        open,
                    )
                }
            }
        }
    }
    item(key = "when-it-rings") { Section(tr("When it rings", "Al sonar la alarma")) }
    item(key = "ringing-tools") {
        ToolList {
            Setting(
                Destination.CHALLENGES,
                tr(
                    "Choose a challenge or practice quietly",
                    "Elige un reto o practica en silencio",
                ),
                open,
            )
            Setting(
                Destination.FACE,
                tr(
                    "Background and full-screen preview",
                    "Fondo y vista previa a pantalla completa",
                ),
                open,
            )
            Setting(
                Destination.SOUNDS,
                tr("Volume, vibration and snooze", "Volumen, vibración y repetición"),
                open,
            )
        }
    }
    item(key = "tools-help") { Section(tr("Setup & help", "Configuración y ayuda")) }
    item(key = "phone-tools") {
        ToolList {
            Setting(
                Destination.SETUP,
                tr("Permissions and alarm test", "Permisos y prueba de sonido"),
                open,
            )
            Setting(
                Destination.BACKUP,
                tr("Encrypted backup for adults", "Copia cifrada para adultos"),
                open,
            )
            Setting(Destination.GUIDES, tr("Replay any quick guide", "Repite cualquier guía"), open)
        }
    }
    item(key = "tools-language") { LanguageSetting(a) }
}

@Composable
private fun ToolList(content: @Composable ColumnScope.() -> Unit) {
    Surface(color = colors.surface, shape = Shell) {
        Column(Modifier.fillMaxWidth(), content = content)
    }
}

@Composable
private fun CreateTile(
    page: Destination,
    modifier: Modifier,
    horizontal: Boolean,
    open: (Destination) -> Unit,
) {
    val assistant = page == Destination.ASSISTANT
    val dark = colors.background.luminance() < .5f
    val gradient =
        when {
            assistant -> listOf(Color(0xFF42388C), Color(0xFF262652))
            dark -> listOf(Color(0xFF573044), Color(0xFF392438))
            else -> listOf(Color(0xFFFFE9D6), Color(0xFFFFD7C8))
        }
    val ink = if (assistant || dark) Color.White else Color(0xFF502339)
    val caption =
        if (assistant) tr("Plan in your own words", "Escribe lo que necesitas")
        else tr("Repeat a short note", "Repite una nota breve")
    Surface({ open(page) }, modifier, shape = RoundedCornerShape(26.dp), contentColor = ink) {
        Box(Modifier.background(Brush.linearGradient(gradient))) {
            val badge: @Composable () -> Unit = {
                Illustration(page.art, Modifier.size(if (horizontal) 48.dp else 57.dp))
            }
            val arrow: @Composable () -> Unit = {
                Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.size(22.dp))
            }
            val text: @Composable () -> Unit = {
                Text(page.label, style = type.titleMedium)
                Text(caption, style = type.bodySmall, color = ink.copy(alpha = .83f))
            }
            if (horizontal) {
                Row(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    badge()
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        text()
                    }
                    arrow()
                }
            } else {
                Column(
                    Modifier.fillMaxWidth()
                        .padding(start = 17.dp, end = 15.dp, top = 11.dp, bottom = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        badge()
                        arrow()
                    }
                    text()
                }
            }
        }
    }
}
