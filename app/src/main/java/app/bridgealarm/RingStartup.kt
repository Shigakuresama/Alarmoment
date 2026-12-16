package app.bridgealarm

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp

// A worker can deliver a ringing row between a failed read and a tap on Close.
// Both Back and Close must check the latest state. Neither action acknowledges an alarm.
internal val ViewData.ringWindowMayClose: Boolean
    get() = ringing.isEmpty() && (ready || error.isNotBlank())

@Composable
internal fun RingStartup(failed: Boolean, retry: () -> Unit, close: () -> Unit) {
    Box(
        Modifier.fillMaxSize().background(Ink).safeDrawingPadding().padding(22.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.widthIn(max = 440.dp).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            if (failed) {
                Panel {
                    Badge(Icons.Outlined.Alarm, warm = true)
                    Text(
                        tr("Couldn’t open the alarm", "No se pudo abrir la alarma"),
                        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = type.titleLarge,
                    )
                    Hint(
                        tr(
                            "Try loading it again. Closing this screen won’t stop an alarm.",
                            "Vuelve a intentarlo. Cerrar esta pantalla no detiene la alarma.",
                        ),
                    )
                    Button(retry, Modifier.fillMaxWidth()) { Text(tr("Try again", "Reintentar")) }
                    OutlinedButton(close, Modifier.fillMaxWidth()) { Text(tr("Close", "Cerrar")) }
                }
            } else {
                CircularProgressIndicator(color = Color.White)
                Text(tr("Opening alarm…", "Abriendo la alarma…"), color = Color.White)
            }
        }
    }
}
