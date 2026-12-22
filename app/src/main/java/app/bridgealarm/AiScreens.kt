package app.bridgealarm

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Flag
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

/** A new phrase for every ring, asked for without anyone tapping, so it has its own consent. */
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
                        "When you ask for a suggestion, your request, the alarm title or your calendar event titles and times go through Alarmoment’s service to Anthropic, the maker of Claude.",
                        "Cuando pides una sugerencia, tu petición, el nombre de la alarma o los títulos y horas de tus citas pasan por el servicio de Alarmoment a Anthropic, la empresa de Claude.",
                    ),
                )
                Text(
                    tr(
                        "Anthropic doesn’t train on them. Birthdays from contacts are never sent. Nothing is saved until you confirm it.",
                        "Anthropic no entrena con ellos. Los cumpleaños de tus contactos nunca se envían. No se guarda nada hasta que lo confirmes.",
                    ),
                )
            }
        },
        confirmButton = { TextButton(agree) { Text(tr("Turn on", "Activar")) } },
        dismissButton = { TextButton(close) { Text(tr("Not now", "Ahora no")) } },
    )
}

/** What the automatic phrases send, agreed to before the first one. */
@Composable
private fun AiRingsConsent(agree: () -> Unit, close: () -> Unit) {
    AlertDialog(
        onDismissRequest = close,
        title = { Text(tr("New AI phrase every ring?", "¿Una frase nueva de IA cada vez?")) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    tr(
                        "To have a phrase ready even offline, the titles of alarms and events with smart phrases go through Alarmoment’s service to Anthropic, the maker of Claude. This happens on its own, up to three days before they ring.",
                        "Para tener una frase lista incluso sin conexión, los títulos de las alarmas y citas con frases inteligentes pasan por el servicio de Alarmoment a Anthropic, la empresa de Claude. Se envían solos, hasta tres días antes de que suenen.",
                    ),
                )
                Text(
                    tr(
                        "Titles that seem to include a code or password aren’t sent. Links, long numbers and recognized medical specialties are left out. Groups, friends and birthdays from contacts are never sent. Anthropic doesn’t train on them.",
                        "Los títulos que parecen incluir un código o una contraseña no se envían. Se omiten los enlaces, los números largos y las especialidades médicas reconocidas. Nunca se envía nada de grupos, amigos ni cumpleaños de tus contactos. Anthropic no entrena con ellos.",
                    ),
                )
                Text(
                    tr(
                        "Turning it off deletes the phrases that are waiting.",
                        "Al desactivarlo se borran las frases que estaban listas.",
                    ),
                )
            }
        },
        confirmButton = { TextButton(agree) { Text(tr("Turn on", "Activar")) } },
        dismissButton = { TextButton(close) { Text(tr("Not now", "Ahora no")) } },
    )
}

/** Whether every ring gets a new AI phrase, kept current on screen. */
@Composable
internal fun newPhrases(a: MainActivity): Boolean {
    val engine = a.engine()
    val access by engine.access.collectAsStateWithLifecycle()
    val revision by engine.ringPhrases.revision.collectAsStateWithLifecycle()
    return remember(access, revision) { engine.newPhrases }
}

/** The AI phrases kept for [alarm], or null when its phrase is not the AI's. */
@Composable
internal fun aiPhrases(a: MainActivity, alarm: Alarm, rule: Source?): PhrasePool? {
    val on = newPhrases(a)
    val revision by a.engine().ringPhrases.revision.collectAsStateWithLifecycle()
    return remember(on, revision, alarm, rule) { a.engine().aiPhrases(alarm) }
}

/** What [alarm] asks a person to type the next time it rings, kept current on screen. */
@Composable
internal fun nextPhrase(a: MainActivity, alarm: Alarm): String {
    val on = newPhrases(a)
    val revision by a.engine().ringPhrases.revision.collectAsStateWithLifecycle()
    return remember(on, revision, alarm) { a.engine().phraseFor(alarm) }
}

/** The AI phrase the next alarm called [title] asks for, or null while none is waiting. */
@Composable
internal fun waitingPhrase(a: MainActivity, title: String): String? {
    val on = newPhrases(a)
    val revision by a.engine().ringPhrases.revision.collectAsStateWithLifecycle()
    return remember(on, revision, title) {
        if (on) a.engine().ringPhrases.pool(PhraseNeeds.key(title, BridgeLanguage.spanish)).next
        else null
    }
}

/** Smart phrases from the AI, a new one for every ring. Shown to premium accounts only. */
@Composable
internal fun AiRingSwitch(a: MainActivity, tones: Boolean = true) {
    if (!premiumAi(a)) return
    val on = newPhrases(a)
    var consent by rememberSaveable { mutableStateOf(false) }
    AiToggle(
        tr("New AI phrase every ring", "Frase nueva de IA cada vez"),
        tr("Premium · written from the title", "Premium · escrita según el título"),
        on,
    ) {
        if (it) consent = true else a.engine().aiRings = false
    }
    if (on && tones) {
        var tone by remember { mutableStateOf(a.aiTone) }
        Choices(AiTone.entries, tone, { it.label() }, art = { it.art }) {
            tone = it
            a.aiTone = it
        }
    }
    if (consent)
        AiRingsConsent(
            {
                consent = false
                a.engine().aiRings = true
            },
            { consent = false },
        )
}

@Composable
private fun AiToggle(name: String, detail: String, on: Boolean, change: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(on, role = Role.Switch, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.Outlined.AutoAwesome, null, tint = colors.primary)
        Column(Modifier.weight(1f)) {
            Text(name, style = type.titleMedium, fontWeight = FontWeight.SemiBold)
            Hint(detail)
        }
        Switch(on, null)
    }
}

/** The assistant's AI switches and the writing tone they share. */
@Composable
internal fun AiSwitch(
    a: MainActivity,
    on: Boolean,
    tone: AiTone,
    change: (Boolean) -> Unit,
    pick: (AiTone) -> Unit,
) {
    Panel {
        AiToggle(
            tr("AI suggestions", "Sugerencias de IA"),
            tr("Premium · by Claude", "Premium · con Claude"),
            on,
            change,
        )
        AiRingSwitch(a, tones = false)
        if (on || newPhrases(a)) Choices(AiTone.entries, tone, { it.label() }, art = { it.art }, onPick = pick)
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
        TextButton({ open = true }, Modifier.heightIn(min = 48.dp)) {
            Icon(Icons.Outlined.Flag, null)
            Spacer(Modifier.width(8.dp))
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
        dismissButton = { TextButton({ open = false }) { Text(tr("Cancel", "Cancelar")) } },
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

/** "Write with AI" under a phrase challenge. A phrase is used only when the person taps it. */
@Composable
internal fun AiPhrases(a: MainActivity, title: String, use: (String) -> Unit) {
    if (!premiumAi(a)) return
    var options by rememberSaveable { mutableStateOf(ArrayList<String>()) }
    var issue by rememberSaveable { mutableStateOf("") }
    var consent by rememberSaveable { mutableStateOf(false) }
    var asked by rememberSaveable { mutableLongStateOf(0L) }
    var tone by remember { mutableStateOf(a.aiTone) }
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
        issue = ""
        asked = a.groups().ask(AiAssist.phrasesRequest(title, BridgeLanguage.spanish, tone))
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Choices(AiTone.entries, tone, { it.label() }, art = { it.art }) {
            tone = it
            a.aiTone = it
        }
        SoftButton(
            { if (a.aiOn) ask() else consent = true },
            Modifier.fillMaxWidth().heightIn(min = 48.dp),
            enabled = title.isNotBlank() && !asking,
        ) {
            Icon(Icons.Outlined.AutoAwesome, null)
            Spacer(Modifier.width(8.dp))
            Text(
                if (asking) tr("Writing…", "Escribiendo…")
                else tr("Write phrases with AI", "Escribir frases con IA"),
            )
        }
        if (title.isBlank()) Hint(tr("Add a label first.", "Primero ponle un nombre."))
        for (phrase in options) Surface(
            { use(phrase) },
            Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = colors.secondaryContainer,
        ) {
            Text(phrase, Modifier.padding(horizontal = 16.dp, vertical = 14.dp))
        }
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
