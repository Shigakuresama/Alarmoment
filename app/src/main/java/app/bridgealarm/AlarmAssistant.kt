package app.bridgealarm

import android.Manifest
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.*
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
import java.time.DayOfWeek
import java.time.ZoneId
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

private fun AlarmIdea.reason() =
    when {
        explicitTask -> tr("Your choice", "Tu elección")
        task == Task.MEMORY ->
            tr(
                "A quick way to get moving without typing.",
                "Para activarte sin tener que escribir.",
            )
        task == Task.MATH ->
            tr(
                "A short calculation to focus before you start.",
                "Un cálculo corto para concentrarte antes de empezar.",
            )
        task == Task.PHRASE ->
            tr("A quieter pace for your routine.", "Un ritmo más tranquilo para tu rutina.")
        else ->
            tr(
                "A brief check that you’re paying attention.",
                "Un ejercicio breve para activar tu atención.",
            )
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
        proposal
            ?.takeUnless { clarification }
            ?.let { idea ->
                val at =
                    datedOrNext(
                        idea.days,
                        idea.clock,
                        idea.scheduledDay,
                        System.currentTimeMillis(),
                        ZoneId.systemDefault(),
                    )
                val repeat =
                    Pattern.entries.firstOrNull { it.days == idea.days }?.label()
                        ?: DayOfWeek.entries
                            .filter { (idea.days and it.bit()) != 0 }
                            .joinToString(" · ") { it.shortName() }
                Panel(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                    Text(
                        tr("Draft · not scheduled", "Borrador · sin programar"),
                        style = type.labelLarge,
                        color = colors.primary,
                    )
                    Text(idea.title, style = type.titleLarge)
                    Text(a.time(at), style = type.headlineLarge, fontWeight = FontWeight.Bold)
                    Text(day(at) + " · " + repeat, style = type.titleMedium)
                    if (idea.fromEvent)
                        Hint(
                            tr(
                                "Based on your next visible calendar alarm. This copy won’t follow event changes.",
                                "Basado en la próxima alarma visible de calendario. Esta copia no seguirá los cambios del evento.",
                            ),
                        )
                    HorizontalDivider()
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Illustration(idea.task.art, Modifier.size(58.dp))
                        Column(Modifier.weight(1f)) {
                            Text(idea.task.label(), style = type.titleMedium)
                            Hint(idea.reason())
                        }
                    }
                    Action(tr("Review alarm", "Revisar alarma"), Icons.Outlined.EditCalendar) {
                        review(idea)
                    }
                }
            }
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
                    tr("Use memory", "Usar memoria"),
                    tr("Use math", "Usar cálculo"),
                )
            else
                listOfNotNull(
                    tr(
                        "Weekdays at 7:15 am for school",
                        "De lunes a viernes a las 7:15 para la escuela",
                    ),
                    tr("In 20 minutes with math", "En 20 minutos con cálculo"),
                    tr("Tomorrow at 8:30 am with memory", "Mañana a las 8:30 con memoria"),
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
