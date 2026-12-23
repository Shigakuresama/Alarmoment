package app.bridgealarm

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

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
    var testing by rememberSaveable { mutableStateOf(false) }
    var example by rememberSaveable { mutableStateOf(sample) }
    val title = if (testing) example else appointment?.takeIf { allowed } ?: sample
    val prediction = phonePhrase(a, title, appointmentCalendar)
    Hint(
        tr(
            "This phone suggests a phrase from the event title. Names, specialties and places may appear on the lock screen. Choose Private to hide them.",
            "El teléfono sugiere una frase según el título del evento. Pueden aparecer nombres, especialidades y lugares en el bloqueo. Elige Privada para ocultarlos.",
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
                Illustration(Artwork.TAG, Modifier.size(24.dp))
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
                    PlainButton({ practice(phrase) }) {
                        Text(tr("Try this phrase", "Probar esta frase"))
                    }
            }
            if (allowed)
                PlainButton({ testing = !testing }) {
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
                Artwork.CROWN,
            ) {
                engine.preview(true)
            }
        } else
            Hint(
                tr(
                    "These phrases aren’t available for this calendar.",
                    "Estas frases no están disponibles para este calendario.",
                ),
            )
    }
}
