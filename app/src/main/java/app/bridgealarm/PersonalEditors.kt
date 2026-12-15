package app.bridgealarm

import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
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
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Choices(ManualPhrase.entries, mode, { it.label() }, choose)
        if (mode == ManualPhrase.FIXED) {
            OutlinedTextField(
                fixed,
                { if (it.length <= 60 || it.length < fixed.length) typePhrase(it) },
                Modifier.fillMaxWidth(),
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
        if (mode == ManualPhrase.SMART)
            Hint(
                tr(
                    "Suggested on this phone from the label. Rename it to get a new suggestion.",
                    "Sugerencia local basada en el nombre. Cámbialo para obtener otra.",
                ),
            )
        Surface(color = colors.secondaryContainer, shape = RoundedCornerShape(19.dp)) {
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
                    TextButton({ practice(answer) }) {
                        Icon(Icons.Outlined.PlayArrow, null)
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
                                "Accepts Bridge Alarm or Alarma Reto.",
                                "Acepta Bridge Alarm o Alarma Reto.",
                            )
                        else ->
                            tr(
                                "Literal prefix · Case insensitive",
                                "Prefijo literal · Sin distinguir mayúsculas",
                            )
                    },
                )
            },
        )
        if (value != null)
            TextButton({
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
                        Icon(Icons.Outlined.Refresh, tr("Reset example", "Restablecer ejemplo"))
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

@Composable
fun ReviewCalendarRule(
    a: MainActivity,
    calendar: String,
    updated: Source,
    impact: RuleImpact?,
    filterChanged: Boolean,
    close: () -> Unit,
    apply: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = close,
        title = { Text(tr("Apply calendar rule?", "¿Aplicar regla del calendario?")) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(calendar, style = type.titleMedium)
                Text(
                    updated.mode.label() +
                        if (updated.mode == Mode.PREFIX) " · " + updated.prefixLabel() else "",
                )
                if (impact == null)
                    Hint(
                        tr(
                            "Close this review and refresh the calendar to check upcoming changes.",
                            "Cierra esta revisión y actualiza el calendario para ver los cambios.",
                        ),
                    )
                else {
                    Text(tr("${impact.total} upcoming alarms", "${impact.total} alarmas próximas"))
                    listOf(
                            tr("Add", "Añadir") to impact.additions,
                            tr("Remove", "Quitar") to impact.removals,
                        )
                        .forEach { (what, items) ->
                            Text("$what · ${items.size}", fontWeight = FontWeight.Bold)
                            items.take(8).forEach {
                                Hint(day(it.start) + " · " + a.time(it.start) + " · " + it.title)
                            }
                            if (items.size > 8) Hint("+${items.size-8} " + tr("more", "más"))
                        }
                }
                Hint(
                    tr(
                        "Personal alarms on this phone only. Original events stay in Google Calendar.",
                        "Solo alarmas personales del teléfono. Las citas siguen en Google Calendar.",
                    ),
                )
            }
        },
        confirmButton = {
            TextButton(apply, enabled = impact != null || !filterChanged) {
                Text(tr("Confirm rule", "Confirmar regla"))
            }
        },
        dismissButton = { TextButton(close) { Text(tr("Cancel", "Cancelar")) } },
    )
}
