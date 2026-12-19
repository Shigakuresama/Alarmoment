package app.bridgealarm

import android.Manifest
import androidx.activity.compose.BackHandler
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
internal fun AlarmAssistant(
    a: MainActivity,
    view: ViewData,
    review: (AlarmIdea) -> Unit,
) {
    var input by rememberSaveable { mutableStateOf("") }
    var message by rememberSaveable { mutableStateOf("") }
    var proposal by rememberSaveable { mutableStateOf<AlarmIdea?>(null) }
    var clarification by rememberSaveable { mutableStateOf(false) }
    // Several drafts from one request. Nothing is saved until "Create". Editing one of them
    // reuses the single-draft review and hands the result back to the list.
    var batch by rememberSaveable { mutableStateOf<AlarmBatch?>(null) }
    var editing by rememberSaveable { mutableStateOf<Int?>(null) }
    // The engine owns an in-flight save and its result, so recreation can't strand them.
    // A finished batch navigates from MainActivity, which also offers Undo.
    val progress by a.engine().batchSave.collectAsStateWithLifecycle()
    val creating = progress?.pending == true
    val problem =
        when (val result = progress?.result) {
            is BatchSave.NoRoom ->
                tr(
                    "Only ${result.room} more alarms fit on this phone (up to $MAX_PHONE_ALARMS). Nothing was created. Remove drafts or older alarms and try again.",
                    "Solo caben ${result.room} alarmas más en este teléfono (hasta $MAX_PHONE_ALARMS). No se creó ninguna. Quita borradores o alarmas antiguas y vuelve a intentarlo.",
                )
            BatchSave.Failed ->
                tr(
                    "Couldn’t create these alarms. Nothing was saved. Check that every time is still ahead and try again.",
                    "No se pudieron crear estas alarmas. No se guardó nada. Comprueba que todas las horas sigan por llegar y vuelve a intentarlo.",
                )
            else -> ""
        }
    fun clearProblem() = a.engine().clearBatchResult(onlyProblems = true)
    val focus = LocalFocusManager.current
    val hidden = a.engine().prefs.getStringSet(HIDDEN_CALENDARS, emptySet()).orEmpty()
    val next =
        if (a.has(Manifest.permission.READ_CALENDAR)) view.nextAssistantEvent(hidden, a.wallTime)
        else null

    fun send(text: String) {
        if (text.isBlank() || creating) return
        focus.clearFocus()
        val now = ZonedDateTime.now()
        val draft = AlarmInterpreter.parse(text, now, BridgeLanguage.spanish, proposal, next)
        val ambiguous = draft == null && AlarmInterpreter.choices(text) != null
        val several =
            if (draft == null && !ambiguous && editing == null)
                AssistantBatch.read(text, now, BridgeLanguage.spanish, next)
            else null
        message = text
        clarification = draft == null && several == null
        if (draft != null) {
            proposal = draft
            if (editing == null) batch = null
        }
        if (several != null) {
            batch = several
            proposal = null
            clearProblem()
        }
        input = if (clarification && !ambiguous) text else ""
    }

    fun startOver() {
        if (creating) return
        proposal = null
        batch = null
        editing = null
        clearProblem()
        message = ""
        input = ""
        clarification = false
    }

    fun closeEdit(edited: AlarmIdea?) {
        val index = editing ?: return
        val current = batch
        if (edited != null && current != null && index in current.drafts.indices)
            batch =
                current.copy(
                    drafts =
                        current.drafts.toMutableList().also { it[index] = BatchDraft(edited) },
                )
        editing = null
        proposal = null
        clarification = false
        message = ""
        input = ""
        if (edited != null) clearProblem()
    }

    fun create() {
        val drafts = batch?.drafts.orEmpty()
        if (drafts.isEmpty() || creating) return
        a.engine().manualBatch(drafts.map { it.idea })
    }

    // This screen leaves once a batch is created; drop its drafts if it is still shown.
    LaunchedEffect(progress?.result) {
        if (progress?.result is BatchSave.Created) {
            proposal = null
            batch = null
            editing = null
            message = ""
            input = ""
            clarification = false
        }
    }

    // While one draft of a list is open, Back returns to the list without its changes.
    BackHandler(editing != null) { closeEdit(null) }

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
                            "Try “Tomorrow at 7:30 am with memory”. Use one time and one challenge for each alarm. No alarm was saved.",
                            "Prueba «Mañana a las 7:30 con memoria». Usa una hora y un reto por alarma. No se guardó ninguna alarma.",
                        ),
                    )
                }
            }
        val list = batch
        // A list, or one draft opened from it, stays on screen beside a clarification so the
        // person can go back to it. A lone draft keeps its earlier behavior and hides.
        when {
            editing != null ->
                proposal?.let { idea ->
                    AssistantPreview(
                        a,
                        idea,
                        view.alarms,
                        tr("Done · back to the list", "Listo · volver a la lista"),
                    ) {
                        closeEdit(it)
                    }
                    OutlinedButton(
                        { closeEdit(null) },
                        Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text(tr("Cancel changes", "Descartar cambios"))
                    }
                }
            list != null ->
                AssistantBatchReview(
                    a,
                    list,
                    creating,
                    problem,
                    edit = { index ->
                        clarification = false
                        editing = index
                        proposal = list.drafts[index].idea
                        message = ""
                        input = ""
                    },
                    remove = { index ->
                        clarification = false
                        clearProblem()
                        batch =
                            list.copy(
                                drafts = list.drafts.filterIndexed { i, _ -> i != index },
                            )
                    },
                    create = ::create,
                )
            !clarification ->
                proposal?.let { AssistantPreview(a, it, view.alarms, review = review) }
        }
        OutlinedTextField(
            value = input,
            onValueChange = { input = it.take(240) },
            modifier = Modifier.fillMaxWidth(),
            enabled = !creating,
            label = {
                Text(
                    if (proposal == null || (clarification && editing == null))
                        tr("Describe an alarm", "Describe una alarma")
                    else tr("Change my draft", "Cambiar mi borrador"),
                )
            },
            placeholder = { Text(tr("Tomorrow at 7 am", "Mañana a las 7:00")) },
            trailingIcon = {
                IconButton({ send(input) }, enabled = input.isNotBlank() && !creating) {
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
                        "Weekdays 6:00 with math and 6:15 with memory",
                        "De lunes a viernes 6:00 con cálculo y 6:15 con memoria",
                    ),
                    tr(
                        "Tomorrow at half past eight with memory",
                        "Mañana a las ocho y media con memoria",
                    ),
                    if (next != null)
                        tr("15 min before my next event", "15 min antes de mi próximo evento")
                    else null,
                )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            examples.forEach { example ->
                SuggestionChip({ send(example) }, { Text(example) }, enabled = !creating)
            }
        }
        // While one draft of a list is open, Cancel changes is the way back; no button here
        // should silently discard the whole list.
        if ((message.isNotEmpty() || batch != null) && editing == null)
            TextButton(::startOver, Modifier.heightIn(min = 48.dp), enabled = !creating) {
                Text(
                    if (batch != null && editing == null)
                        tr("Discard drafts", "Descartar borradores")
                    else tr("Start over", "Empezar de nuevo"),
                )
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
    var more by rememberSaveable { mutableIntStateOf(0) }
    val focus = LocalFocusManager.current

    fun send(text: String) {
        if (text.isBlank()) return
        val hidden = a.engine().prefs.getStringSet(HIDDEN_CALENDARS, emptySet()).orEmpty()
        val next =
            if (a.has(Manifest.permission.READ_CALENDAR)) view.nextAssistantEvent(hidden, a.wallTime)
            else null
        val now = ZonedDateTime.now()
        val single = AlarmInterpreter.parse(text, now, BridgeLanguage.spanish, null, next)
        choices = if (single == null) AlarmInterpreter.choices(text) else null
        // This editor holds one alarm. A request for several fills the first and says so.
        val batch =
            if (single == null && choices == null)
                AssistantBatch.read(text, now, BridgeLanguage.spanish, next)
            else null
        val draft = single ?: batch?.drafts?.first()?.idea
        val total = batch?.let { it.drafts.size + it.unclear.size + it.leftOut.size } ?: 0
        more = if (total > 1) total else 0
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
            if (filled && !open && more > 1)
                Surface(color = colors.tertiaryContainer, shape = RoundedCornerShape(12.dp)) {
                    Text(
                        tr(
                            "Your words describe $more alarms. This one is the first. To create all of them at once, use the Alarm assistant button beside +.",
                            "Tu texto describe $more alarmas. Esta es la primera. Para crearlas todas a la vez, usa el botón Asistente de alarmas junto a +.",
                        ),
                        Modifier.fillMaxWidth().padding(12.dp),
                        color = colors.onTertiaryContainer,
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
