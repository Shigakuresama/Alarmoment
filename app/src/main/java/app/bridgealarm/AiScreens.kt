package app.bridgealarm

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** Premium AI screens. Without a premium account none of them appear. */
private const val AI_ON = "aiOn"
private const val AI_TONE = "aiTone"
private const val AI_RINGS = "aiRings"

@Composable
internal fun premiumAi(a: MainActivity): Boolean {
    val access by a.engine().access.collectAsStateWithLifecycle()
    return access == Access.VERIFIED
}

internal var Engine.aiOn: Boolean
    get() = prefs.getBoolean(AI_ON, false)
    set(value) = prefs.edit { putBoolean(AI_ON, value) }

/** AI phrasing: asked for without anyone tapping, so it has its own consent. */
internal var Engine.aiRings: Boolean
    get() = prefs.getBoolean(AI_RINGS, false)
    set(value) {
        prefs.edit { putBoolean(AI_RINGS, value) }
        ringPhrases.settle(newPhrases)
    }

internal var Engine.aiTone: AiTone
    get() =
        AiTone.entries.firstOrNull { it.name == prefs.getString(AI_TONE, null) } ?: AiTone.GENTLE
    set(value) {
        prefs.edit { putString(AI_TONE, value.name) }
        ringPhrases.settle(newPhrases)
    }

internal var MainActivity.aiOn: Boolean
    get() = engine().aiOn
    set(value) {
        engine().aiOn = value
    }

internal var MainActivity.aiTone: AiTone
    get() = engine().aiTone
    set(value) {
        engine().aiTone = value
    }

internal fun AiTone.label() =
    when (this) {
        AiTone.GENTLE -> tr("Gentle", "Suave")
        AiTone.FUNNY -> tr("Funny", "Divertido")
        AiTone.STRICT -> tr("Strict", "Firme")
    }

internal val AiTone.art
    get() =
        when (this) {
            AiTone.GENTLE -> Artwork.GENTLE
            AiTone.FUNNY -> Artwork.FUNNY
            AiTone.STRICT -> Artwork.WHISTLE
        }

internal fun aiIssue(code: String) =
    when (code) {
        "offline" ->
            tr(
                "Couldn’t reach the AI service. Check your connection.",
                "No se pudo conectar con la IA. Revisa tu conexión.",
            )
        "ai_limit" ->
            tr(
                "You’ve used today’s AI suggestions. Try again tomorrow.",
                "Ya usaste las sugerencias de IA de hoy. Vuelve mañana.",
            )
        "ai_declined" -> tr("The AI declined this request.", "La IA no aceptó esta petición.")
        "premium",
        "session" ->
            tr(
                "AI needs your premium account. Sign in from Groups.",
                "La IA necesita tu cuenta premium. Inicia sesión en Grupos.",
            )
        else ->
            tr("AI suggestions aren’t available right now.", "La IA no está disponible ahora.")
    }

/** What leaves the phone, agreed to before the first request. */
@Composable
internal fun AiConsent(agree: () -> Unit, close: () -> Unit) {
    AlertDialog(
        onDismissRequest = close,
        title = { Text(tr("Turn on AI suggestions?", "¿Activar las sugerencias de IA?")) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    tr(
                        "When you ask for a suggestion or an answer, your request, the alarm title or your calendar event titles and times go through Alarmoment’s service to Anthropic, the maker of Claude.",
                        "Cuando pides una sugerencia o una respuesta, tu petición, el nombre de la alarma o los títulos y horas de tus citas pasan por el servicio de Alarmoment a Anthropic, la empresa de Claude.",
                    ),
                )
                Text(
                    tr(
                        "Titles that seem to include a code or password aren’t sent, nor are birthdays from contacts. Anthropic doesn’t train on what it receives. Nothing is saved until you confirm it.",
                        "No se envían los títulos que parecen incluir un código o una contraseña ni los cumpleaños de tus contactos. Anthropic no entrena con lo que recibe. No se guarda nada hasta que lo confirmes.",
                    ),
                )
            }
        },
        confirmButton = { PlainButton(agree) { Text(tr("Turn on", "Activar")) } },
        dismissButton = { PlainButton(close) { Text(tr("Not now", "Ahora no")) } },
    )
}

/** The writing tone, kept current on every screen that shows it. */
@Composable
internal fun aiTone(a: MainActivity): AiTone {
    val revision by a.engine().ringPhrases.revision.collectAsStateWithLifecycle()
    return remember(revision) { a.aiTone }
}

@Composable
internal fun TonePicker(a: MainActivity) =
    Choices(AiTone.entries, aiTone(a), { it.label() }, art = { it.art }) { a.aiTone = it }

@Composable
internal fun AiToggle(
    name: String,
    detail: String,
    art: Artwork,
    on: Boolean,
    change: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            .heightIn(min = 52.dp)
            .toggleable(on, role = Role.Switch, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Illustration(art, Modifier.size(40.dp))
        Column(Modifier.weight(1f)) {
            Text(name, style = type.titleMedium, fontWeight = FontWeight.SemiBold)
            Hint(detail)
        }
        Switch(on, null)
    }
}

/** The assistant's AI switches and the writing tone they share. */
@Composable
internal fun AiSwitch(a: MainActivity, on: Boolean, change: (Boolean) -> Unit) {
    Panel {
        AiToggle(
            tr("AI suggestions", "Sugerencias de IA"),
            tr("Premium · by Claude", "Premium · con Claude"),
            Artwork.ROBOT,
            on,
            change,
        )
        AiPhrasingSwitch(a)
        if (on || newPhrases(a)) TonePicker(a)
    }
}

/** Sends the shown suggestion and a reason to the service, for review. */
@Composable
internal fun AiReport(a: MainActivity, kind: String, content: String) {
    var open by rememberSaveable(content) { mutableStateOf(false) }
    var result by rememberSaveable(content) { mutableStateOf("") }
    // A report that did not arrive can be sent again.
    var sent by rememberSaveable(content) { mutableStateOf(false) }
    if (!sent)
        PlainButton({ open = true }, Modifier.heightIn(min = 48.dp)) {
            Text(tr("Report suggestion", "Denunciar sugerencia"))
        }
    if (result.isNotEmpty())
        Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) { Hint(result) }
    if (!open) return
    fun send(reason: String) {
        open = false
        a.groups().suggest(AiAssist.reportRequest(kind, reason, content)) { reply, issue ->
            sent = reply != null
            result =
                if (reply != null) tr("Reported. Thank you.", "Denunciada. Gracias.")
                else aiIssue(issue)
        }
    }
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(tr("Report this suggestion?", "¿Denunciar esta sugerencia?")) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    tr(
                        "The suggested words and your reason are kept for 30 days.",
                        "Las palabras sugeridas y tu motivo se guardan 30 días.",
                    ),
                )
                for ((reason, label) in
                    listOf(
                        "offensive" to tr("Offensive", "Ofensiva"),
                        "wrong" to tr("Wrong", "Incorrecta"),
                        "other" to tr("Something else", "Otro motivo"),
                    )) SoftButton(
                    { send(reason) },
                    Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text(label)
                }
            }
        },
        confirmButton = {},
        dismissButton = { PlainButton({ open = false }) { Text(tr("Cancel", "Cancelar")) } },
    )
}

/**
 * Hands the screen the answer to request [id] once, even if the screen was rebuilt while it waited.
 * A null answer means the app restarted and there will be none. Returns whether it is still waiting.
 */
@Composable
internal fun awaitAi(a: MainActivity, id: Long, done: (AiAnswer?) -> Unit): Boolean {
    val answers by a.groups().answers.collectAsStateWithLifecycle()
    LaunchedEffect(answers, id) {
        if (id == 0L) return@LaunchedEffect
        val all = a.groups().answers.value
        if (id !in all) done(null)
        else
            all[id]?.let {
                a.groups().forget(id)
                done(it)
            }
    }
    return id != 0L && answers[id] == null
}

/** Ideas under a fixed phrase. One is used only when the person taps it. */
@Composable
internal fun AiPhrases(a: MainActivity, title: String, use: (String) -> Unit) {
    if (!premiumAi(a)) return
    val tone = aiTone(a)
    val spanish = BridgeLanguage.spanish
    // Another name or tone starts over: neither these ideas nor an answer on its way are for it.
    val about = "$tone $spanish ${title.trim()}"
    var options by rememberSaveable(about) { mutableStateOf(ArrayList<String>()) }
    var issue by rememberSaveable(about) { mutableStateOf("") }
    var asked by rememberSaveable(about) { mutableLongStateOf(0L) }
    var consent by rememberSaveable { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val asking =
        awaitAi(a, asked) { answer ->
            asked = 0L
            if (answer != null) {
                options = ArrayList(answer.reply?.let(AiAssist::phrases).orEmpty())
                if (options.isEmpty()) issue = aiIssue(answer.issue)
            }
        }

    fun ask() {
        focus.clearFocus()
        val request = AiAssist.phrasesRequest(title, spanish, tone)
        issue =
            if (request != null) ""
            else
                tr(
                    "This title stays on your phone, so the AI has no ideas for it.",
                    "Este título no sale del teléfono, así que la IA no tiene ideas para él.",
                )
        if (request != null) asked = a.groups().ask(request)
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TonePicker(a)
        SoftButton(
            { if (a.aiOn) ask() else consent = true },
            Modifier.fillMaxWidth().heightIn(min = 48.dp),
            enabled = title.isNotBlank() && !asking,
        ) {
            Illustration(Artwork.AI_PEN, Modifier.size(26.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                if (asking) tr("Writing…", "Escribiendo…")
                else tr("Ideas with AI", "Ideas con IA"),
            )
        }
        if (title.isBlank()) Hint(tr("Add a label first.", "Primero ponle un nombre."))
        for (phrase in options) IdeaRow(phrase, Artwork.NOTEBOOK) { use(phrase) }
        if (options.isNotEmpty()) AiReport(a, "phrase", options.joinToString("\n"))
        if (issue.isNotEmpty())
            Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) { Hint(issue) }
    }
    if (consent)
        AiConsent(
            {
                consent = false
                a.aiOn = true
                ask()
            },
            { consent = false },
        )
}
