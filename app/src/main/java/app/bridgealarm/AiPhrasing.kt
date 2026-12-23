package app.bridgealarm

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** AI phrasing on Premium accounts: a new phrase for every ring, written from the alarm's title. */
internal fun aiPhrasingName() = tr("AI phrasing", "Frases con IA")

/** Made-up titles with the kind of phrase each tone gives them, for when there is no real one. */
internal data class PhraseSample(val title: String, val phrase: String)

internal fun phraseSamples(tone: AiTone, spanish: Boolean): List<PhraseSample> {
    val titles =
        if (spanish) listOf("Vuelo a Roma", "Regar las plantas", "Reunión del equipo")
        else listOf("Flight to Rome", "Water the plants", "Team meeting")
    val phrases =
        when (tone) {
            AiTone.GENTLE ->
                if (spanish)
                    listOf(
                        "Roma te espera, con calma hacia el vuelo",
                        "Las plantas agradecen un poco de agua",
                        "Notas a mano, la reunión del equipo es tuya",
                    )
                else
                    listOf(
                        "Rome is waiting, an easy walk to the flight",
                        "The plants are happy with a little water",
                        "Notes in hand, the team meeting is yours",
                    )
            AiTone.FUNNY ->
                if (spanish)
                    listOf(
                        "El avión a Roma no espera a mi peinado",
                        "Las plantas han puesto una queja por el agua",
                        "Prometo no cantar en la reunión del equipo",
                    )
                else
                    listOf(
                        "The plane to Rome will not wait for my hair",
                        "The plants filed a complaint about the water",
                        "I promise not to sing at the team meeting",
                    )
            AiTone.STRICT ->
                if (spanish)
                    listOf(
                        "Maleta cerrada, el vuelo a Roma es lo primero",
                        "Sin excusas, las plantas se riegan ahora",
                        "La reunión del equipo va primero, sin retrasos",
                    )
                else
                    listOf(
                        "Bags closed, the flight to Rome comes first",
                        "No excuses, the plants get their water now",
                        "The team meeting comes first, no delays",
                    )
        }
    return titles.zip(phrases, ::PhraseSample)
}

/** The titles a calendar rings for next. Without a fresh reading, those of its alarms. */
private fun nextTitles(rule: Source, impact: RuleImpact?, alarms: List<Alarm>): List<String> =
    impact?.times?.map { it.event.title }
        ?: alarms
            .filter { it.source == rule.id && it.active }
            .sortedBy { it.fire }
            .map { it.title }

/** The next event exactly as its calendar names it. */
internal fun nextTitle(rule: Source, impact: RuleImpact?, alarms: List<Alarm>): String? =
    nextTitles(rule, impact, alarms).firstOrNull()

/** A few different titles that are coming up, without the rule's prefix. */
internal fun exampleTitles(rule: Source, impact: RuleImpact?, alarms: List<Alarm>): List<String> =
    nextTitles(rule, impact, alarms)
        .map { rule.promptTitle(it).trim() }
        .filter { it.isNotEmpty() }
        .distinct()
        .take(3)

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

/** The AI's phrases for [title] in the chosen tone, the next one first. */
@Composable
private fun written(a: MainActivity, title: String): List<String> {
    val on = newPhrases(a)
    val revision by a.engine().ringPhrases.revision.collectAsStateWithLifecycle()
    return remember(on, revision, title) {
        if (!on) return@remember emptyList()
        val pool = a.engine().ringPhrases.pool(PhraseNeeds.key(title, BridgeLanguage.spanish))
        pool.next(a.aiTone)?.let { next -> pool.waiting.ifEmpty { listOf(next) } }.orEmpty()
    }
}

/** What this phone suggests for [title] by itself. Null until it has read it. */
@Composable
internal fun phonePhrase(a: MainActivity, title: String, appointments: Boolean = false): String? {
    val spanish = BridgeLanguage.spanish
    // A slow answer for the previous title must never be offered for practice.
    val phrase by
        key(title, spanish, appointments) {
            produceState<String?>(null) {
                if (title.isNotBlank())
                    value =
                        withContext(Dispatchers.Default) {
                            a.engine().smart.generate(title, spanish, appointments)
                                ?: tr("I am ready for today", "Estoy listo para hoy")
                        }
            }
        }
    return phrase
}

/** How the AI is doing with the titles on screen. */
internal class AiLook(val writing: Boolean, val issue: String, val again: () -> Unit)

/** Asks for the phrases of [titles] while they are on screen. Nothing is asked for an empty list. */
@Composable
internal fun lookAt(a: MainActivity, titles: List<Wanted>): AiLook {
    val phrases = a.engine().ringPhrases
    val on = newPhrases(a)
    val tone = aiTone(a)
    val place = remember { Any() }
    var tries by remember { mutableIntStateOf(0) }
    val writing by phrases.writing.collectAsStateWithLifecycle()
    val issue by phrases.issue.collectAsStateWithLifecycle()
    LaunchedEffect(on, tone, titles, tries) {
        if (on && titles.isNotEmpty()) phrases.look(place, titles) else phrases.leave(place)
    }
    DisposableEffect(place) { onDispose { phrases.leave(place) } }
    return AiLook(writing, issue) { tries++ }
}

/** Why [wanted] has no AI phrase: it may never leave the phone, or there is none for now. */
internal fun ownPhraseNote(wanted: Wanted): String =
    if (PhraseNeeds.topic(wanted.title, wanted.calendar, BridgeLanguage.spanish) == null)
        tr(
            "This title stays on your phone, so the phone suggests the phrase.",
            "Este título no sale del teléfono, así que la frase la sugiere el teléfono.",
        )
    else
        tr(
            "The AI has none ready, so the phone suggests this one.",
            "La IA no tiene ninguna lista, así que el teléfono sugiere esta.",
        )

/** What leaves the phone, agreed to before the first phrase. */
@Composable
private fun AiPhrasingConsent(agree: () -> Unit, close: () -> Unit) {
    AlertDialog(
        onDismissRequest = close,
        icon = { Illustration(Artwork.AI_PEN, Modifier.size(52.dp)) },
        title = { Text(tr("Turn on AI phrasing?", "¿Activar las frases con IA?")) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    tr(
                        "The titles of alarms and events that use AI phrasing go through Alarmoment’s service to Anthropic, the maker of Claude. They are sent on their own up to three days before they ring, so a phrase is ready even offline, and when you open their details or examples.",
                        "Los títulos de las alarmas y eventos que usan frases con IA pasan por el servicio de Alarmoment a Anthropic, la empresa de Claude. Se envían solos hasta tres días antes de que suenen, para tener una frase lista incluso sin conexión, y cuando abres sus detalles o ejemplos.",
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
        confirmButton = { PlainButton(agree) { Text(tr("Turn on", "Activar")) } },
        dismissButton = { PlainButton(close) { Text(tr("Not now", "Ahora no")) } },
    )
}

/** What to call when someone picks AI phrasing. The first time it asks before going on. */
@Composable
internal fun pickAiPhrasing(a: MainActivity, picked: () -> Unit = {}): () -> Unit {
    val on = newPhrases(a)
    var consent by rememberSaveable { mutableStateOf(false) }
    if (consent)
        AiPhrasingConsent(
            {
                consent = false
                a.engine().aiRings = true
                picked()
            },
            { consent = false },
        )
    return { if (on) picked() else consent = true }
}

/** AI phrasing for every alarm and calendar that uses it. Shown to Premium accounts only. */
@Composable
internal fun AiPhrasingSwitch(a: MainActivity) {
    if (!premiumAi(a)) return
    val turnOn = pickAiPhrasing(a)
    AiToggle(
        aiPhrasingName(),
        tr("Premium · a new phrase every ring", "Premium · una frase nueva cada vez"),
        Artwork.AI_PEN,
        newPhrases(a),
    ) {
        if (it) turnOn() else a.engine().aiRings = false
    }
}

/** AI phrasing chosen for a calendar: the tone, and a phrase for each of its next events. */
@Composable
internal fun CalendarAiPhrasing(
    a: MainActivity,
    titles: List<Wanted>,
    appointments: Boolean,
    turnOn: () -> Unit,
    practice: (String) -> Unit,
) =
    AiPhrasing(a, turnOn) { on ->
        val look = lookAt(a, titles)
        if (!on || titles.isEmpty()) {
            if (on)
                Hint(
                    tr(
                        "No events are coming up here. With other titles:",
                        "No hay eventos próximos aquí. Con otros títulos:",
                    ),
                )
            Samples(a, practice)
            return@AiPhrasing
        }
        val shown = titles.map { it to written(a, it.title).firstOrNull() }
        for ((wanted, ready) in shown) {
            val own = phonePhrase(a, wanted.title, appointments)
            when {
                ready != null -> PhraseRow(ready, wanted.title) { practice(ready) }
                look.writing || own == null -> WritingRow(wanted.title)
                else -> PhraseRow(own, wanted.title, ownPhraseNote(wanted)) { practice(own) }
            }
        }
        Afterwards(a, look, shown.mapNotNull { it.second })
    }

/**
 * AI phrasing chosen for a personal alarm: the tone, and a few phrases for its [title]. A name that
 * is still being typed is sent only if the person asks. One [known] from the saved alarm is not new.
 */
@Composable
internal fun AlarmAiPhrasing(
    a: MainActivity,
    title: String,
    opening: String?,
    known: Boolean,
    turnOn: () -> Unit,
    practice: (String) -> Unit,
) =
    AiPhrasing(a, turnOn) { on ->
        val name = title.trim()
        val wanted = Wanted(name)
        var asked by rememberSaveable { mutableStateOf("") }
        val asks = name.isNotEmpty() && (known || asked == name)
        val look = lookAt(a, if (asks) listOf(wanted) else emptyList())
        val shown = (listOfNotNull(opening) + written(a, name)).distinct().take(3)
        val own = phonePhrase(a, name)
        val stopTyping = stopTyping()
        val ask = {
            stopTyping()
            asked = name
        }
        when {
            !on || name.isEmpty() -> Samples(a, practice)
            shown.isNotEmpty() -> for (phrase in shown) PhraseRow(phrase) { practice(phrase) }
            asks && (look.writing || own == null) -> WritingRow()
            asks && own != null -> PhraseRow(own, note = ownPhraseNote(wanted)) { practice(own) }
            else -> {
                SoftButton(ask, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Illustration(Artwork.AI_PEN, Modifier.size(26.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(tr("Write examples", "Escribir ejemplos"))
                }
                Hint(
                    tr(
                        "Sends this name to the AI. Saving the alarm does too.",
                        "Envía este nombre a la IA. Guardar la alarma también lo hace.",
                    ),
                )
            }
        }
        if (on && (asks || shown.isNotEmpty())) Afterwards(a, look, shown)
    }

@Composable
private fun AiPhrasing(
    a: MainActivity,
    turnOn: () -> Unit,
    examples: @Composable ColumnScope.(Boolean) -> Unit,
) {
    val on = newPhrases(a)
    val stopTyping = stopTyping()
    val ask = {
        stopTyping()
        turnOn()
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (on)
            Hint(
                tr(
                    "A new phrase every time it rings. Names and places from the title may show on the lock screen; Private hides them.",
                    "Una frase nueva cada vez que suena. En el bloqueo pueden verse nombres y lugares del título; Privada los oculta.",
                ),
            )
        else {
            Hint(
                tr(
                    "AI phrasing is off. Until you turn it on, this phone suggests the phrases.",
                    "Las frases con IA están desactivadas. Hasta que las actives, el teléfono sugiere las frases.",
                ),
            )
            SoftButton(ask, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Illustration(Artwork.AI_PEN, Modifier.size(26.dp))
                Spacer(Modifier.width(8.dp))
                Text(tr("Turn on AI phrasing", "Activar las frases con IA"))
            }
        }
        TonePicker(a)
        Text(
            tr("Examples", "Ejemplos"),
            style = type.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        examples(on)
    }
}

@Composable
private fun Samples(a: MainActivity, practice: (String) -> Unit) {
    for (sample in phraseSamples(aiTone(a), BridgeLanguage.spanish))
        PhraseRow(sample.phrase, sample.title) { practice(sample.phrase) }
}

/** What went wrong and how to report what was written. */
@Composable
private fun Afterwards(a: MainActivity, look: AiLook, shown: List<String>) {
    if (look.issue.isNotEmpty())
        Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
            Hint(aiIssue(look.issue))
            PlainButton(look.again) { Text(tr("Try again", "Volver a intentar")) }
        }
    if (shown.isNotEmpty()) AiReport(a, "phrase", shown.joinToString("\n"))
}

/** A phrase to practice, under the title it is about. */
@Composable
internal fun PhraseRow(
    phrase: String,
    title: String = "",
    note: String = "",
    art: Artwork = Artwork.PRACTICE,
    tap: () -> Unit,
) =
    PhraseSurface(title, tap, { Illustration(art, Modifier.size(28.dp)) }) {
        Text(phrase, style = type.titleSmall, fontWeight = FontWeight.SemiBold)
        if (note.isNotEmpty())
            Text(note, style = type.bodySmall, color = colors.onSurfaceVariant)
    }

@Composable
private fun WritingRow(title: String = "") =
    PhraseSurface(title, null, { AiStars(Modifier.size(28.dp)) }) {
        Text(tr("Writing…", "Escribiendo…"), style = type.titleSmall)
    }

@Composable
private fun PhraseSurface(
    title: String,
    tap: (() -> Unit)?,
    picture: @Composable () -> Unit,
    words: @Composable ColumnScope.() -> Unit,
) {
    val practice = tr("Practice", "Practicar")
    val stopTyping = stopTyping()
    Surface(
        onClick = {
            stopTyping()
            tap?.invoke()
        },
        modifier = Modifier.fillMaxWidth().semantics { if (tap != null) onClick(practice, null) },
        enabled = tap != null,
        shape = RoundedCornerShape(16.dp),
        color = colors.surfaceContainer,
        contentColor = colors.onSurface,
    ) {
        Row(
            Modifier.heightIn(min = 52.dp).padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (title.isNotEmpty())
                    Text(title, style = type.labelMedium, color = colors.onSurfaceVariant)
                words()
            }
            picture()
        }
    }
}
