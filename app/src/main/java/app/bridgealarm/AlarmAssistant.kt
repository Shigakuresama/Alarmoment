package app.bridgealarm

import android.Manifest
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import java.time.ZonedDateTime

internal fun ViewData.nextAssistantEvent(hidden: Set<String>, now: Long): Long? {
    if (!calendarReady) return null
    val ids = choices.asSequence().map { it.id }.filter { it !in hidden }.toSet()
    return alarms
        .asSequence()
        .filter {
            it.active && !it.shared && !it.manual && it.source in ids && it.start > now
        }
        .minOfOrNull { it.start }
}

@Composable
internal fun AlarmAssistant(a: MainActivity, view: ViewData, review: (AlarmIdea) -> Unit) {
    var input by rememberSaveable { mutableStateOf("") }
    var message by rememberSaveable { mutableStateOf("") }
    var proposal by rememberSaveable { mutableStateOf<AlarmIdea?>(null) }
    var clarification by rememberSaveable { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val hidden = a.engine().prefs.getStringSet(HIDDEN_CALENDARS, emptySet()).orEmpty()
    val next =
        if (a.has(Manifest.permission.READ_CALENDAR)) view.nextAssistantEvent(hidden, a.wallTime)
        else null

    fun send(text: String) {
        if (text.isBlank()) return
        focus.clearFocus()
        val now = ZonedDateTime.now()
        val draft = AlarmInterpreter.parse(text, now, BridgeLanguage.spanish, proposal, next)
        message = text
        clarification = draft == null
        if (draft != null) proposal = draft
        input = if (draft == null && AlarmInterpreter.choices(text) == null) text else ""
    }

    Column(
        Modifier.fillMaxWidth().imePadding().animateContentSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (message.isEmpty()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Illustration(Artwork.NAP, Modifier.size(70.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        tr("When should I wake you?", "¿Cuándo te despierto?"),
                        style = type.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Hint(
                        tr(
                            "On this phone · English or Spanish",
                            "En este teléfono · Español o inglés",
                        ),
                    )
                }
            }
        } else
            Surface(
                Modifier.align(Alignment.End),
                color = colors.primary,
                shape = RoundedCornerShape(22.dp, 22.dp, 5.dp, 22.dp),
            ) {
                Text(message, Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
            }
        if (clarification)
            Panel {
                val choices = AlarmInterpreter.choices(message)
                if (choices != null) {
                    Text(
                        tr("Morning or evening?", "¿Antes o después del mediodía?"),
                        style = type.titleMedium,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedButton({ send(choices.first) }) { Text("AM") }
                        OutlinedButton({ send(choices.second) }) { Text("PM") }
                    }
                } else {
                    Text(
                        tr("I need one clear time.", "Necesito una hora concreta."),
                        style = type.titleMedium,
                    )
                    Hint(
                        tr(
                            "Try “Tomorrow at 7:30 am with memory”. Use one time and one challenge. No alarm was saved.",
                            "Prueba «Mañana a las 7:30 con memoria». Usa una hora y un reto. No se guardó ninguna alarma.",
                        ),
                    )
                }
            }
        if (!clarification) proposal?.let { AssistantPreview(a, it, view.alarms, review) }
        OutlinedTextField(
            value = input,
            onValueChange = { input = it.take(240) },
            modifier = Modifier.fillMaxWidth(),
            label = {
                Text(
                    if (proposal == null || clarification)
                        tr("Describe an alarm", "Describe una alarma")
                    else tr("Change my draft", "Cambiar mi borrador"),
                )
            },
            placeholder = { Text(tr("Tomorrow at 7 am", "Mañana a las 7:00")) },
            trailingIcon = {
                IconButton({ send(input) }, enabled = input.isNotBlank()) {
                    Icon(Icons.AutoMirrored.Outlined.Send, tr("Send request", "Enviar solicitud"))
                }
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { send(input) }),
        )
        val examples =
            if (proposal != null && !clarification)
                listOf(
                    tr("15 minutes earlier", "15 minutos antes"),
                    if (proposal?.leadSeconds == 0) tr("45 seconds early", "45 segundos antes")
                    else tr("On time", "Sin anticipación"),
                    tr("Use memory", "Usar memoria"),
                    tr("Use math", "Usar cálculo"),
                    tr("Use code + math", "Usar código y cálculo"),
                )
            else
                listOfNotNull(
                    tr(
                        "Weekdays at 7:15 am for work",
                        "De lunes a viernes a las 7:15 para trabajar",
                    ),
                    tr("In 20 minutes with math", "En 20 minutos con cálculo"),
                    tr(
                        "Tomorrow at half past eight with memory",
                        "Mañana a las ocho y media con memoria",
                    ),
                    if (next != null)
                        tr("15 min before my next event", "15 min antes de mi próximo evento")
                    else null,
                )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            examples.forEach { example -> SuggestionChip({ send(example) }, { Text(example) }) }
        }
        if (message.isNotEmpty())
            TextButton({
                proposal = null
                message = ""
                input = ""
                clarification = false
            }) {
                Text(tr("Start over", "Empezar de nuevo"))
            }
        Hint(
            tr(
                "This offline assistant recognizes common requests. It only creates drafts. Check the date, time and challenge before saving.",
                "Este asistente sin conexión reconoce peticiones comunes. Solo crea borradores. Revisa la fecha, la hora y el reto antes de guardar.",
            ),
        )
    }
}

/** The examples shown in the new-alarm editor must always produce a draft. */
internal val describeExample
    get() = tr("Weekdays at 7 am with memory", "De lunes a viernes a las 7 de la mañana con memoria")

/**
 * The assistant inside a new personal alarm. It only fills the editor below; nothing is saved
 * until the person taps Save. The full Alarm assistant (Alarms header or Settings) keeps the
 * whole conversation.
 */
@Composable
internal fun DescribeAlarm(a: MainActivity, view: ViewData, apply: (AlarmIdea) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    var input by rememberSaveable { mutableStateOf("") }
    var choices by rememberSaveable { mutableStateOf<Pair<String, String>?>(null) }
    var unclear by rememberSaveable { mutableStateOf(false) }
    var filled by rememberSaveable { mutableStateOf(false) }
    val focus = LocalFocusManager.current

    fun send(text: String) {
        if (text.isBlank()) return
        val hidden = a.engine().prefs.getStringSet(HIDDEN_CALENDARS, emptySet()).orEmpty()
        val next =
            if (a.has(Manifest.permission.READ_CALENDAR)) view.nextAssistantEvent(hidden, a.wallTime)
            else null
        val draft =
            AlarmInterpreter.parse(text, ZonedDateTime.now(), BridgeLanguage.spanish, null, next)
        choices = if (draft == null) AlarmInterpreter.choices(text) else null
        unclear = draft == null && choices == null
        filled = draft != null
        if (draft != null) {
            focus.clearFocus()
            input = ""
            open = false
            apply(draft)
        }
    }

    Surface(color = colors.secondaryContainer, shape = Shell) {
        Column(
            Modifier.fillMaxWidth().animateContentSize().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                Modifier.fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(role = Role.Button) { open = !open }
                    .semantics {
                        stateDescription =
                            if (open) tr("Expanded", "Desplegado") else tr("Collapsed", "Plegado")
                    },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(Icons.Outlined.AutoAwesome, null)
                Column(Modifier.weight(1f)) {
                    Text(
                        tr("Describe it", "Descríbela"),
                        style = type.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(describeExample, style = type.bodySmall)
                }
                Icon(if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null)
            }
            // Spoken feedback for each outcome: filled in, AM or PM, or not understood.
            if (filled && !open)
                Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                    Hint(
                        tr(
                            "Filled in from your words. Check the time, days and challenge before saving.",
                            "Rellenada con tus palabras. Revisa la hora, los días y el reto antes de guardar.",
                        ),
                    )
                }
            if (open) {
                OutlinedTextField(
                    value = input,
                    onValueChange = {
                        // Leave room for the AM or PM the choice buttons add (parser limit 240).
                        input = it.take(236)
                        unclear = false
                        choices = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(tr("Describe an alarm", "Describe una alarma")) },
                    placeholder = { Text(describeExample) },
                    trailingIcon = {
                        IconButton({ send(input) }, enabled = input.isNotBlank()) {
                            Icon(
                                Icons.AutoMirrored.Outlined.Send,
                                tr("Fill in the alarm", "Rellenar la alarma"),
                            )
                        }
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { send(input) }),
                )
                choices?.let { (morning, evening) ->
                    Text(
                        tr("Morning or evening?", "¿Antes o después del mediodía?"),
                        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = type.titleSmall,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedButton({ send(morning) }) { Text("AM") }
                        OutlinedButton({ send(evening) }) { Text("PM") }
                    }
                }
                if (unclear)
                    Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                        Hint(
                            tr(
                                "I need one clear time. Try “Tomorrow at 7:30 am with memory”. Nothing changed.",
                                "Necesito una hora concreta. Prueba «Mañana a las 7:30 con memoria». No cambió nada.",
                            ),
                        )
                    }
            }
        }
    }
}
