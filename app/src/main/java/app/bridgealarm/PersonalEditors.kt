package app.bridgealarm

import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*

@Composable
fun ManualPhraseEditor(
    mode: ManualPhrase,
    fixed: String,
    answer: String?,
    choose: (ManualPhrase) -> Unit,
    typePhrase: (String) -> Unit,
    practice: (String) -> Unit,
    premium: Boolean = false,
    // The AI writes the phrases, so [aiPhrasing] shows them and not what this phone would ask.
    phrasing: Boolean = false,
    aiPhrasing: @Composable () -> Unit = {},
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PhraseOptions(
            ManualPhrase.entries,
            mode,
            { it.art(premium) },
            { it.label(premium) },
            { it.detail(premium) },
            { premium && it == ManualPhrase.SMART },
            choose,
        )
        if (mode == ManualPhrase.FIXED) {
            OutlinedTextField(
                fixed,
                { if (it.length <= 60 || it.length < fixed.length) typePhrase(it) },
                Modifier.fillMaxWidth().revealEditorInput(),
                singleLine = true,
                isError = !validText(fixed.trim(), 60),
                label = { Text(tr("Your exact phrase", "Tu frase exacta")) },
                supportingText = {
                    Text(
                        tr("Keep these words on every repeat", "Repetir siempre esta frase") +
                            " · " +
                            fixed.length +
                            "/60",
                    )
                },
            )
        }
        if (mode == ManualPhrase.SMART) {
            if (premium) aiPhrasing()
            else
                Hint(
                    tr(
                        "Suggested on this phone from the label. Rename it to get a new suggestion.",
                        "Sugerencia local basada en el nombre. Cámbialo para obtener otra.",
                    ),
                )
        }
        if (!phrasing) Surface(color = colors.secondaryContainer, shape = RoundedCornerShape(19.dp)) {
            Column(
                Modifier.fillMaxWidth().padding(15.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    tr("Lock screen preview", "Vista previa del bloqueo"),
                    style = type.labelMedium,
                )
                if (answer != null) {
                    Text(
                        answer,
                        style = type.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                    PlainButton({ practice(answer) }) {
                        Illustration(Artwork.PRACTICE, Modifier.size(26.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(tr("Practice phrase", "Practicar frase"))
                    }
                } else if (mode == ManualPhrase.FIXED)
                    Text(tr("Enter a visible phrase.", "Escribe una frase visible."))
                else LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
        Hint(
            if (mode == ManualPhrase.PRIVATE)
                tr("A neutral phrase hides the topic.", "Una frase neutra oculta el tema.")
            else
                tr(
                    "The answer is visible while the alarm rings.",
                    "La respuesta será visible al sonar la alarma.",
                ),
        )
    }
}

@Composable
fun PrefixEditor(value: String?, change: (String?) -> Unit) {
    var sample by rememberSaveable { mutableStateOf<String?>(null) }
    val key = value ?: PrefixRule.defaults.first()
    val good = PrefixRule.valid(value)
    val suggested = key.trim() + " " + tr("Morning run", "Salir a correr")
    val title = sample ?: suggested
    val hit = good && PrefixRule.matches(title, value)
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        OutlinedTextField(
            key,
            { if (it.length <= 40) change(it) },
            Modifier.fillMaxWidth(),
            label = { Text(tr("Event title prefix", "Prefijo del título")) },
            singleLine = true,
            isError = !good,
            supportingText = {
                Text(
                    when {
                        !good ->
                            tr(
                                "Enter a prefix or use defaults.",
                                "Escribe un prefijo o usa los predeterminados.",
                            )
                        value == null ->
                            tr(
                                "Accepts Alarmoment or Alarma Reto.",
                                "Acepta Alarmoment o Alarma Reto.",
                            )
                        else ->
                            tr(
                                "Write these words first in the title. Capital letters don’t matter.",
                                "Escribe estas palabras al principio del título. Las mayúsculas no importan.",
                            )
                    },
                )
            },
        )
        if (value != null)
            PlainButton({
                change(null)
                sample = null
            }) {
                Text(tr("Use defaults", "Usar predeterminados"))
            }
        if (good) {
            Hint(tr("Matches", "Coincide") + " · " + suggested)
            Hint(tr("Ignored", "Se ignora") + " · " + tr("Plan for ", "Plan para ") + key.trim())
        }
        OutlinedTextField(
            title,
            { sample = it.take(120) },
            Modifier.fillMaxWidth(),
            label = { Text(tr("Test an event title", "Probar un título")) },
            singleLine = true,
            trailingIcon = {
                if (sample != null)
                    IconButton({ sample = null }) {
                        val reset = tr("Reset example", "Restablecer ejemplo")
                        Illustration(
                            Artwork.UNDO,
                            Modifier.size(28.dp).semantics { contentDescription = reset },
                        )
                    }
            },
        )
        Text(
            if (hit) tr("Matches this prefix", "Coincide con el prefijo")
            else tr("Doesn’t match", "No coincide"),
            color = if (hit) colors.primary else colors.onSurfaceVariant,
            style = type.labelLarge,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}
