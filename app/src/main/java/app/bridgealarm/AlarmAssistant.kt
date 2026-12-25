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
import java.time.LocalDate
import java.time.ZonedDateTime
import java.util.UUID
import org.json.JSONObject

internal fun ViewData.nextAssistantEvent(hidden: Set<String>, now: Long): Long? {
    if (!calendarReady) return null
    val ids = choices.asSequence().map { it.id }.filter { it !in hidden }.toSet()
    return alarms
        .asSequence()
        .filter {
            it.active &&
                !it.shared &&
                !it.manual &&
                it.source != CONTACT_BIRTHDAYS &&
                it.source in ids &&
                it.start > now
        }
        .minOfOrNull { it.start }
}

@Composable
internal fun AlarmAssistant(
    a: MainActivity,
    view: ViewData,
    open: (Destination) -> Unit,
    edit: (Alarm?) -> Unit,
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
    // Reminders the AI drafted. Each one is saved on its own, and then stays as a saved card.
    var bubbles by
        rememberSaveable(stateSaver = BubbleDraftSaver) { mutableStateOf(emptyList<BubbleEntry>()) }
    val savedBubbles by a.bubbles.reminders.collectAsStateWithLifecycle()
    val unsaved = bubbles.filter { draft -> savedBubbles.none { it.id == draft.id } }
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
    val premium = premiumAi(a)
    var aiOn by remember { mutableStateOf(a.aiOn) }
    val tone = aiTone(a)
    var consent by rememberSaveable { mutableStateOf(false) }
    val ai = premium && aiOn
    // The request in flight. It is saved, so an answer still lands after the screen is rebuilt.
    var asked by rememberSaveable { mutableLongStateOf(0L) }
    var askedKind by rememberSaveable { mutableStateOf("change") }
    var askedText by rememberSaveable { mutableStateOf("") }
    var askedDay by rememberSaveable { mutableLongStateOf(0L) }
    var askedLead by rememberSaveable { mutableStateOf<Int?>(null) }
    var earlierMessage by rememberSaveable { mutableStateOf("") }
    var earlierReportable by rememberSaveable { mutableStateOf("") }
    var aiNote by rememberSaveable { mutableStateOf("") }
    // What the note introduces: something saved on this phone, or the page to do it on.
    var listed by rememberSaveable { mutableStateOf<SavedList?>(null) }
    var listedDay by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    var openPage by rememberSaveable { mutableStateOf<Destination?>(null) }
    // The AI words on screen, for Report. Empty for drafts made on this phone.
    var reportable by rememberSaveable { mutableStateOf("") }
    var reportKind by rememberSaveable { mutableStateOf("alarm") }
    val focus = LocalFocusManager.current
    val hidden = a.engine().prefs.getStringSet(HIDDEN_CALENDARS, emptySet()).orEmpty()
    val next =
        if (a.has(Manifest.permission.READ_CALENDAR)) view.nextAssistantEvent(hidden, a.wallTime)
        else null

    fun clearAnswer() {
        aiNote = ""
        listed = null
        listedDay = null
        openPage = null
    }

    // A draft on screen can still be reported after a request that brought nothing new.
    fun keepReport() {
        if (proposal != null || batch != null || bubbles.isNotEmpty()) reportable = earlierReportable
    }

    fun sendOnPhone(text: String) {
        if (text.isBlank() || creating) return
        focus.clearFocus()
        clearAnswer()
        val now = ZonedDateTime.now()
        val usual = a.engine().defaultTask
        val before = proposal
        // Changing a draft keeps its AI phrase while it is still about the same thing.
        val draft =
            AlarmInterpreter.parse(text, now, BridgeLanguage.spanish, before, next, usual)?.let {
                if (it.title == before?.title) it.copy(phrase = before.phrase) else it
            }
        val ambiguous = draft == null && AlarmInterpreter.choices(text) != null
        val several =
            if (draft == null && !ambiguous && editing == null)
                AssistantBatch.read(text, now, BridgeLanguage.spanish, next, usual)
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

    // Drafts replace the ones on screen. An answer without any leaves them alone.
    fun show(reply: AiDrafts, kind: String) {
        val ideas = reply.ideas
        val answered = listOf(reply.list, reply.open).any { it != null }
        aiNote = reply.note.ifEmpty { if (reply.empty && !answered) aiIssue("") else "" }
        listed = reply.list
        listedDay = reply.day
        openPage = reply.open
        reportKind = kind
        val words =
            ideas.flatMap { listOf(it.title, it.phrase) } + reply.bubbles.map { it.text } + reply.note
        // The other drafts of the list are the AI's too.
        val others = if (editing != null) listOf(earlierReportable) else emptyList()
        reportable = (words + others).filter { it.isNotEmpty() }.joinToString("\n")
        clarification = false
        // When the AI asks for something, the words go back to be completed.
        val asks = reply.note.isEmpty() || '?' in reply.note
        input = if (reply.empty && !answered && asks) message else ""
        if (reply.empty) return
        val floating = reply.bubbles.map { BubbleEntry(UUID.randomUUID().toString(), it) }
        if (editing != null) {
            ideas.firstOrNull()?.let { proposal = it }
            bubbles = bubbles + floating
            return
        }
        bubbles = floating
        proposal = ideas.singleOrNull()
        batch = if (ideas.size > 1) AlarmBatch(ideas.map { BatchDraft(it) }) else null
        if (batch != null) clearProblem()
    }

    fun currentDrafts(fresh: Boolean) =
        when {
            fresh -> emptyList()
            editing != null -> listOfNotNull(proposal)
            else -> batch?.drafts?.map { it.idea } ?: listOfNotNull(proposal)
        }

    fun answered(answer: AiAnswer?) {
        asked = 0L
        if (answer == null) {
            // The app restarted before the answer came.
            message = earlierMessage
            keepReport()
            if (askedKind != "day") input = askedText
            return
        }
        val reply = answer.reply
        keepReport()
        when {
            askedKind == "day" -> {
                val date = LocalDate.ofEpochDay(askedDay)
                val idea = reply?.let { AiAssist.wake(it, date, a.engine().defaultTask) }
                if (idea == null) aiNote = aiIssue(answer.issue)
                else if (AiAssist.passed(idea, ZonedDateTime.now()))
                    aiNote =
                        tr(
                            "The suggested wake-up time has already passed.",
                            "La hora sugerida para despertar ya pasó.",
                        )
                else {
                    batch = null
                    editing = null
                    show(AiDrafts(listOf(idea), ""), "day")
                }
            }
            reply != null -> {
                val result =
                    AiAssist.drafts(
                        reply,
                        BridgeLanguage.spanish,
                        currentDrafts(askedKind == "new"),
                        askedLead,
                        a.engine().defaultTask,
                    )
                show(result, "alarm")
            }
            // This phone can't change a list, and reading the words afresh would replace it.
            askedKind == "change" && editing == null && (batch != null || unsaved.isNotEmpty()) -> {
                message = earlierMessage
                input = askedText
                aiNote = aiIssue(answer.issue)
            }
            else -> {
                if (askedKind == "new") {
                    bubbles = emptyList()
                    reportable = ""
                }
                sendOnPhone(askedText)
                aiNote =
                    aiIssue(answer.issue) +
                        if (clarification) ""
                        else " " + tr("Drafted on this phone.", "Borrador hecho en este teléfono.")
                // This phone reads requests for alarms. Asking for a time is no answer to a question.
                if ('?' in askedText && AlarmInterpreter.choices(askedText) == null)
                    clarification = false
            }
        }
    }

    val asking = awaitAi(a, asked, ::answered)

    fun ask(request: JSONObject, words: String, kind: String) {
        focus.clearFocus()
        earlierMessage = message
        earlierReportable = reportable
        message = words
        input = ""
        clearAnswer()
        reportable = ""
        clarification = false
        askedText = words
        askedKind = kind
        asked = a.groups().ask(request)
    }

    // The person moved on: a late answer to the earlier request is dropped.
    fun moveOn() {
        if (asked == 0L) return
        a.groups().forget(asked)
        asked = 0L
        message = earlierMessage
        keepReport()
        if (askedKind != "day") input = askedText
    }

    // [fresh] is a new request. Otherwise the drafts on screen go along, so words can change them.
    fun send(text: String, fresh: Boolean = false) {
        if (text.isBlank() || creating || asking) return
        if (!ai) return sendOnPhone(text)
        // The service has no early alerts, so this phone reads them and sends the other words.
        val advance = AssistantAdvance.read(text)?.takeIf { it.seconds != null }
        val words = advance?.text?.replace(Regex("""\s+"""), " ")?.trim() ?: text
        if (advance != null && words.none(Char::isLetterOrDigit)) {
            val list = batch
            val early = advance.seconds ?: 0
            if (list == null || editing != null) return sendOnPhone(text)
            focus.clearFocus()
            batch =
                list.copy(
                    drafts =
                        list.drafts.map { it.copy(idea = it.idea.copy(leadSeconds = early)) },
                )
            message = text
            input = ""
            clearAnswer()
            clarification = false
            clearProblem()
            return
        }
        val spanish = BridgeLanguage.spanish
        val now = ZonedDateTime.now()
        val events =
            if (a.has(Manifest.permission.READ_CALENDAR))
                AiAssist.events(view.alarms, view.sources, hidden, now)
            else emptyList()
        askedLead = advance?.seconds
        // An open draft of a list is changed on its own.
        val floating = if (fresh || editing != null) emptyList() else unsaved.map { it.rule }
        ask(
            AiAssist.draftRequest(words, spanish, tone, now, events, currentDrafts(fresh), floating),
            text,
            if (fresh) "new" else "change",
        )
    }

    val planDate = AiAssist.planDay(ZonedDateTime.now())
    val planEvents =
        if (ai && a.has(Manifest.permission.READ_CALENDAR))
            AiAssist.events(view.alarms, view.sources, hidden, ZonedDateTime.now(), planDate)
        else emptyList()
    val planLabel =
        if (planDate == LocalDate.now()) tr("Plan my wake-up today", "¿A qué hora me levanto hoy?")
        else tr("Plan my wake-up tomorrow", "¿A qué hora me levanto mañana?")

    fun planDay() {
        if (creating || asking || planEvents.isEmpty()) return
        val request =
            AiAssist.dayRequest(
                BridgeLanguage.spanish,
                tone,
                planDate,
                planEvents,
                ZonedDateTime.now(),
            )
        askedDay = planDate.toEpochDay()
        ask(request, planLabel, "day")
    }

    fun startOver() {
        if (creating) return
        moveOn()
        proposal = null
        batch = null
        editing = null
        bubbles = emptyList()
        clearProblem()
        message = ""
        input = ""
        clarification = false
        clearAnswer()
        reportable = ""
    }

    fun closeEdit(edited: AlarmIdea?) {
        val index = editing ?: return
        moveOn()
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
        clearAnswer()
        if (edited != null) clearProblem()
    }

    fun create() {
        val drafts = batch?.drafts.orEmpty()
        if (drafts.isEmpty() || creating) return
        moveOn()
        a.engine().manualBatch(drafts.map { it.idea })
    }

    // This screen leaves once a batch is created; drop its drafts if it is still shown.
    LaunchedEffect(progress?.result) {
        if (progress?.result is BatchSave.Created) {
            moveOn()
            proposal = null
            batch = null
            editing = null
            message = ""
            input = ""
            clarification = false
            clearAnswer()
            reportable = ""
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
                        if (ai) tr("How can I help?", "¿En qué te ayudo?")
                        else tr("When should I wake you?", "¿Cuándo te despierto?"),
                        style = type.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Hint(
                        if (ai) tr("With AI · English or Spanish", "Con IA · Español o inglés")
                        else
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
        if (premium && message.isEmpty() && batch == null && bubbles.isEmpty())
            AiSwitch(
                a,
                aiOn,
                change = { on ->
                    if (on) consent = true
                    else {
                        aiOn = false
                        a.aiOn = false
                    }
                },
            )
        if (consent)
            AiConsent(
                {
                    consent = false
                    aiOn = true
                    a.aiOn = true
                },
                { consent = false },
            )
        if (asking) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                Hint(tr("Asking the AI…", "Consultando a la IA…"))
            }
        }
        if (aiNote.isNotEmpty())
            Surface(color = colors.secondaryContainer, shape = RoundedCornerShape(19.dp)) {
                Row(
                    Modifier.fillMaxWidth().padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Illustration(Artwork.ROBOT, Modifier.size(32.dp))
                    Text(
                        aiNote,
                        Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            }
        when (listed) {
            SavedList.ALARMS -> SavedAlarms(a, view, listedDay, message, open, edit)
            SavedList.BUBBLES -> SavedBubbles(a)
            null -> openPage?.let { OpenPage(it, open) }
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
                        SoftButton({ send(choices.first) }) { Text("AM") }
                        SoftButton({ send(choices.second) }) { Text("PM") }
                    }
                } else if (AssistantSeries.mentions(message)) {
                    Text(
                        tr("Say when it starts and stops.", "Di cuándo empieza y termina."),
                        style = type.titleMedium,
                    )
                    Hint(
                        tr(
                            "For example “every 8 hours from 7 am” or “every 2 hours from 9 to 5”.",
                            "Por ejemplo «cada 8 horas desde las 7» o «cada 2 horas de 9 a 17».",
                        ),
                    )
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
        if (editing == null) BubbleDrafts(a, bubbles, proposal != null || batch != null, open)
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
                        change = { changed -> proposal = changed },
                    ) {
                        closeEdit(it)
                    }
                    SoftButton(
                        { closeEdit(null) },
                        Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text(tr("Cancel changes", "Cancelar cambios"))
                    }
                }
            list != null ->
                AssistantBatchReview(
                    a,
                    list,
                    creating,
                    problem,
                    change = { index, idea ->
                        batch =
                            list.copy(
                                drafts =
                                    list.drafts.mapIndexed { i, draft ->
                                        if (i == index) draft.copy(idea = idea) else draft
                                    },
                            )
                    },
                    edit = { index ->
                        moveOn()
                        clarification = false
                        editing = index
                        proposal = list.drafts[index].idea
                        message = ""
                        input = ""
                    },
                    remove = { index ->
                        moveOn()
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
                proposal?.let {
                    AssistantPreview(
                        a,
                        it,
                        view.alarms,
                        change = { changed -> proposal = changed },
                        review = review,
                    )
                }
        }
        if (reportable.isNotEmpty()) AiReport(a, reportKind, reportable)
        OutlinedTextField(
            value = input,
            onValueChange = { input = it.take(240) },
            modifier = Modifier.fillMaxWidth(),
            enabled = !creating && !asking,
            label = {
                val changes = proposal != null && (!clarification || editing != null)
                Text(
                    when {
                        changes || unsaved.isNotEmpty() ->
                            tr("Change my draft", "Cambiar mi borrador")
                        ai -> tr("Your request", "Tu solicitud")
                        else -> tr("Describe an alarm", "Describe una alarma")
                    },
                )
            },
            placeholder = { Text(tr("Tomorrow at 7 am", "Mañana a las 7:00")) },
            trailingIcon = {
                IconButton({ send(input) }, enabled = input.isNotBlank() && !creating && !asking) {
                    Icon(Icons.AutoMirrored.Outlined.Send, tr("Send request", "Enviar solicitud"))
                }
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { send(input) }),
        )
        val adjusting = proposal != null && !clarification
        val examples =
            if (adjusting)
                listOf(
                        tr("15 minutes earlier", "15 minutos antes"),
                        if (proposal?.leadSeconds == 0) tr("45 seconds early", "45 segundos antes")
                        else tr("On time", "Sin anticipación"),
                        tr("Use memory", "Usar memoria"),
                        tr("Use math", "Usar cálculo"),
                        tr("Use code + math", "Usar código y cálculo"),
                    )
                    .map { it to Artwork.PENCIL }
            else if (ai)
                listOf(
                    tr(
                        "Wake me for a 9 am exam tomorrow",
                        "Despiértame mañana para un examen a las 9",
                    ) to Artwork.CLOCK,
                    tr(
                        "Antibiotic every 8 hours from 7 am",
                        "Antibiótico cada 8 horas desde las 7 de la mañana",
                    ) to Artwork.CLOCK,
                    tr(
                        "A bubble to drink water every hour",
                        "Una burbuja para beber agua cada hora",
                    ) to Artwork.BUBBLES,
                    tr("What alarms do I have tomorrow?", "¿Qué alarmas tengo mañana?") to
                        Artwork.EVENT,
                    tr("How do I skip an alarm just once?", "¿Cómo omito una alarma solo una vez?") to
                        Artwork.QUESTION,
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
                    .map { it to Artwork.CLOCK }
        val idle = !creating && !asking
        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            if (!adjusting && planEvents.isNotEmpty())
                IdeaRow(planLabel, Artwork.ROBOT, idle, ::planDay)
            for ((example, art) in examples)
                // The one-tap changes are exact, so they stay on this phone.
                IdeaRow(example, art, idle) {
                    if (adjusting) sendOnPhone(example) else send(example, fresh = true)
                }
        }
        // While one draft of a list is open, Cancel changes is the way back; no button here
        // should silently discard the whole list.
        if ((message.isNotEmpty() || batch != null) && editing == null)
            PlainButton(::startOver, Modifier.heightIn(min = 48.dp), enabled = !creating) {
                Text(
                    if (batch != null || unsaved.isNotEmpty())
                        tr("Discard drafts", "Descartar borradores")
                    else tr("Start over", "Empezar de nuevo"),
                )
            }
        Hint(
            if (ai)
                tr(
                    "AI can be wrong, also when it answers a question. Everything stays a draft until you save it. Check the date, time and challenge.",
                    "La IA puede equivocarse, también al responder preguntas. Todo es borrador hasta que lo guardes. Revisa la fecha, la hora y el reto.",
                )
            else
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
        val usual = a.engine().defaultTask
        val single = AlarmInterpreter.parse(text, now, BridgeLanguage.spanish, null, next, usual)
        choices = if (single == null) AlarmInterpreter.choices(text) else null
        // This editor holds one alarm. A request for several fills the first and says so.
        val batch =
            if (single == null && choices == null)
                AssistantBatch.read(text, now, BridgeLanguage.spanish, next, usual)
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
                Illustration(Artwork.ROBOT, Modifier.size(42.dp))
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
                        SoftButton({ send(morning) }) { Text("AM") }
                        SoftButton({ send(evening) }) { Text("PM") }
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
