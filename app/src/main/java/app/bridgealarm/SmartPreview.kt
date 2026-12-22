package app.bridgealarm

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun SmartPreview(
    a: MainActivity,
    allowed: Boolean,
    appointment: String?,
    appointmentCalendar: Boolean,
    practice: (String) -> Unit,
) {
    val engine = a.engine()
    val sample =
        if (appointmentCalendar)
            tr("Eye exam with Dr. Rivera", "Examen de la vista con Dra. Rivera")
        else tr("Flight to Rome", "Vuelo a Roma")
    val spanish = BridgeLanguage.spanish
    var testing by rememberSaveable { mutableStateOf(false) }
    var example by rememberSaveable { mutableStateOf(sample) }
    val title = if (testing) example else appointment?.takeIf { allowed } ?: sample
    // A slow prediction for the previous title must never be offered for practice.
    val suggested by
        key(title, spanish, appointmentCalendar) {
            produceState<String?>(null) {
                if (title.isNotBlank())
                    value =
                        withContext(Dispatchers.Default) {
                            engine.smart.generate(title, spanish, appointmentCalendar)
                                ?: tr("I am ready for today", "Estoy listo para hoy")
                        }
            }
        }
    val prediction = waitingPhrase(a, title).takeIf { !testing && allowed } ?: suggested
    Hint(
        if (newPhrases(a))
            tr(
                "The AI writes a new phrase for every ring from the event title. Names and places may appear on the lock screen. Choose Private to hide them.",
                "La IA escribe una frase nueva cada vez con el título del evento. Pueden aparecer nombres y lugares en el bloqueo. Elige Privada para ocultarlos.",
            )
        else
            tr(
                "On-device AI uses the event title. Names, specialties and places may appear on the lock screen. Choose Private to hide them.",
                "La IA del teléfono usa el título del evento. Pueden aparecer nombres, especialidades y lugares en el bloqueo. Elige Privada para ocultarlos.",
            ),
    )
    Surface(shape = Shell, color = colors.secondaryContainer) {
        Column(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Outlined.AutoAwesome, null, Modifier.size(19.dp))
                Text(
                    if (!testing && allowed && appointment != null)
                        tr("Upcoming event", "Próximo evento")
                    else tr("Example", "Ejemplo"),
                    style = type.labelLarge,
                )
            }
            if (testing) {
                OutlinedTextField(
                    example,
                    { example = it.take(160) },
                    Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(tr("Sample title", "Título de prueba")) },
                )
            } else Text(title, style = type.bodyMedium)
            prediction?.let { phrase ->
                HorizontalDivider(color = colors.onSecondaryContainer.copy(alpha = .16f))
                Text(
                    tr("Phrase to type", "Frase para escribir"),
                    style = type.labelMedium,
                    color = colors.onSecondaryContainer.copy(alpha = .85f),
                )
                Text(
                    phrase,
                    style = type.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
                if (allowed)
                    TextButton({ practice(phrase) }) {
                        Text(tr("Try this phrase", "Probar esta frase"))
                    }
            }
            if (allowed)
                TextButton({ testing = !testing }) {
                    Text(
                        if (testing) tr("End test", "Terminar prueba")
                        else tr("Test another title", "Probar otro título"),
                    )
                }
        }
    }
    if (!allowed) {
        if (BuildConfig.PRO_PREVIEW) {
            Action(
                tr("Try Premium · no charge", "Probar Premium · sin coste"),
                Icons.Outlined.StarOutline,
            ) {
                engine.preview(true)
            }
        } else
            Hint(
                tr(
                    "Smart text is unavailable for this rule.",
                    "El texto inteligente no está disponible para esta regla.",
                ),
            )
    }
}
