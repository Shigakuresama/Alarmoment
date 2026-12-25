package app.bridgealarm

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Where a tip's button goes. Every target is an existing page or editor. */
internal enum class TipJump {
    CALENDARS,
    AGENDA,
    CHALLENGES,
    NEW_ALARM,
    ASSISTANT,
    ALARMS,
    SOUNDS,
    BUBBLES,
    GROUPS,
    SETUP;

    val label
        get() =
            when (this) {
                CALENDARS -> tr("Open Calendars", "Abrir Calendarios")
                AGENDA -> tr("Open Agenda", "Abrir Agenda")
                CHALLENGES -> Destination.CHALLENGES.label
                NEW_ALARM -> tr("New alarm", "Nueva alarma")
                ASSISTANT -> Destination.ASSISTANT.label
                ALARMS -> tr("Open Alarms", "Abrir Alarmas")
                SOUNDS -> Destination.SOUNDS.label
                BUBBLES -> tr("Open Bubbles", "Abrir Burbujas")
                GROUPS -> tr("Open Groups", "Abrir Grupos")
                SETUP -> Destination.SETUP.label
            }
}

internal data class Tip(
    val key: String,
    val title: String,
    val body: String,
    val art: Artwork = Artwork.SUN,
    val jump: TipJump? = null,
    val bullets: List<String> = emptyList(),
    /** A short phrase to try, shown as a callout. It adds to [body] and never repeats it. */
    val example: String? = null,
    /** A one- or two-word label above the title. */
    val badge: String? = null,
)

internal data class TipTopic(
    val key: String,
    val title: String,
    val art: Artwork,
    val tips: List<Tip>,
)

private val voiceBadge
    get() = tr("Voice", "Voz")

/**
 * Short, skimmable ideas. Each describes behavior the app already has; none promises an
 * integration with any assistant. Built on demand so the text follows the chosen language.
 */
internal fun tipTopics(): List<TipTopic> =
    listOf(
        TipTopic(
            "calendars",
            tr("Calendars and voice assistants", "Calendarios y asistentes de voz"),
            Artwork.CALENDAR,
            listOf(
                Tip(
                    "gemini",
                    tr("Unmissable alarms with Gemini", "Alarmas que no se te escapan, con Gemini"),
                    tr(
                        "First connect the calendar in Alarmoment: open the Calendars tab, tap your Google calendar and tap Connect calendar. Then tell Gemini: “Add ‘Alarmoment Pick up the cake’ tomorrow at 5 PM to my calendar.” Once the event reaches this phone, it rings as an alarm with that calendar’s challenge, so you can’t just swipe it away.",
                        "Primero conecta el calendario en Alarmoment: abre la pestaña Calendarios, toca tu calendario de Google y pulsa Conectar calendario. Luego dile a Gemini: «Añade “Alarmoment Recoger el pastel” mañana a las 5 de la tarde a mi calendario». Cuando la cita llegue a este teléfono, sonará como alarma con el reto de ese calendario, así que no podrás descartarla sin más.",
                    ),
                    jump = TipJump.CALENDARS,
                    art = Artwork.STARS,
                    badge = voiceBadge,
                ),
                Tip(
                    "prefixes",
                    tr("Title prefixes", "Prefijos del título"),
                    tr(
                        "With Prefix, only events whose title starts with one of these become alarms. Your primary calendar starts this way.",
                        "Con «Prefijo», solo se convierten en alarma las citas cuyo título empieza por uno de estos. Tu calendario principal empieza así.",
                    ),
                    bullets =
                        listOf(
                            tr(
                                "Alarmoment — “Alarmoment Pick up the cake” rings as an alarm.",
                                "Alarmoment — «Alarmoment Recoger el pastel» suena como alarma.",
                            ),
                            tr(
                                "Alarma Reto — works the same: “Alarma Reto Pick up the cake”.",
                                "Alarma Reto — funciona igual: «Alarma Reto Recoger el pastel».",
                            ),
                            tr(
                                "Your own prefix — set it in Edit rules → Prefix. It replaces the two above for that calendar.",
                                "Tu propio prefijo — ponlo en Editar reglas → Prefijo. Sustituye a los dos anteriores en ese calendario.",
                            ),
                            tr(
                                "Capital letters don’t matter. Put a space or colon after the prefix. The prefix only marks the alarm: the challenge and how early it rings come from the calendar’s rules.",
                                "Da igual si usas mayúsculas. Pon un espacio o dos puntos después del prefijo. El prefijo solo marca la alarma: el reto y la antelación salen de las reglas del calendario.",
                            ),
                        ),
                    art = Artwork.TAG,
                ),
                Tip(
                    "assistants",
                    tr("Any assistant works", "Sirve cualquier asistente"),
                    tr(
                        "“Hey Google” or any other assistant or app that adds events to a calendar synced on this phone works the same way. Alarmoment only reads the calendar; it doesn’t connect to the assistant.",
                        "«Hey Google» o cualquier otro asistente o app que añada citas a un calendario sincronizado en este teléfono funciona igual. Alarmoment solo lee el calendario; no se conecta con el asistente.",
                    ),
                    art = Artwork.ROBOT,
                    badge = voiceBadge,
                    example =
                        tr(
                            "“Hey Google, add ‘Alarmoment Call the dentist’ today at 6 PM to my calendar.”",
                            "«Hey Google, añade “Alarmoment Llamar al dentista” hoy a las 6 de la tarde a mi calendario».",
                        ),
                ),
                Tip(
                    "which-events",
                    tr("Other ways to choose events", "Otras formas de elegir citas"),
                    tr(
                        "With All timed, every event with a start time rings, no prefix needed. With Pick events, you turn on each one in View events. To include all-day events, turn on Ring all-day events and choose a time for that calendar.",
                        "Con «Con hora», suena cada cita que tenga hora, sin prefijo. Con «Elegir eventos», activas tú cada una en Ver eventos. Para incluir eventos de todo el día, activa «Sonar en eventos de todo el día» y elige una hora en ese calendario.",
                    ),
                    art = Artwork.EVENT,
                ),
                Tip(
                    "arrived",
                    tr("Check that it arrived", "Comprueba que llegó"),
                    tr(
                        "Google Calendar may take a moment to sync a new event to this phone. Look for it in Calendars → Agenda, or use Test a Gemini request in Settings → Tutorials.",
                        "Google Calendar puede tardar un poco en sincronizar una cita nueva con este teléfono. Búscala en Calendarios → Agenda o usa Probar con Gemini en Ajustes → Tutoriales.",
                    ),
                    jump = TipJump.AGENDA,
                    art = Artwork.SEARCH,
                ),
                Tip(
                    "calendar-rules",
                    tr("Ring early, with its own challenge", "Aviso previo y reto propio"),
                    tr(
                        "Open a connected calendar and tap Edit rules. Choose how many minutes before each event it rings and which challenge stops it.",
                        "Abre un calendario conectado y pulsa Editar reglas. Elige cuántos minutos antes de cada cita suena y qué reto la detiene.",
                    ),
                    art = Artwork.HOURGLASS,
                ),
            ),
        ),
        TipTopic(
            "alarms",
            tr("Alarms", "Alarmas"),
            Artwork.CLOCK,
            listOf(
                Tip(
                    "challenges",
                    tr("Pick a challenge that wakes you", "Elige un reto que te despierte"),
                    tr(
                        "Choose code, phrase, math, code + math, random, photo, QR or memory. Practice any of them in silence first.",
                        "Elige código, frase, cálculo, código + cálculo, aleatorio, foto, QR o memoria. Practica cualquiera antes en silencio.",
                    ),
                    jump = TipJump.CHALLENGES,
                    art = Artwork.PUZZLE,
                ),
                Tip(
                    "awake",
                    tr("“Still awake?” check", "Comprobación «¿Sigues despierto?»"),
                    tr(
                        "In an alarm, turn on Check I’m awake under the challenge. Five minutes after you stop it, a quiet notification asks Still awake? With no answer within a minute, the alarm rings again.",
                        "En una alarma, activa Comprobar que sigo despierto bajo el reto. Cinco minutos después de detenerla, una notificación silenciosa pregunta ¿Sigues despierto? Si no respondes en un minuto, la alarma vuelve a sonar.",
                    ),
                    art = Artwork.NAP,
                ),
                Tip(
                    "quick",
                    tr("Quick reminders", "Recordatorios rápidos"),
                    tr(
                        "Tap + and choose +15 min, +30 min or +1 h for a one-time alarm counting from now. Add a label if you like and tap Save.",
                        "Pulsa + y elige +15 min, +30 min o +1 h para una alarma de una vez, contando desde ahora. Ponle un nombre si quieres y pulsa Guardar.",
                    ),
                    jump = TipJump.NEW_ALARM,
                    art = Artwork.CLOCK,
                    example = "+15 min  ·  +30 min  ·  +1 h",
                ),
                Tip(
                    "batch",
                    tr("Several alarms in one sentence", "Varias alarmas en una frase"),
                    tr(
                        "In the Alarm assistant, type “Weekdays 6:00 with math, 6:15 with QR and 6:30 with memory”. Review the list, then create them; Undo removes the whole batch.",
                        "En el Asistente de alarmas, escribe «De lunes a viernes 6:00 con matemáticas, 6:15 con QR y 6:30 con memoria». Revisa la lista y créalas; Deshacer quita todo el grupo.",
                    ),
                    jump = TipJump.ASSISTANT,
                    art = Artwork.AI_PEN,
                ),
                Tip(
                    "ask",
                    tr("Ask the assistant", "Pregunta al asistente"),
                    tr(
                        "With AI suggestions on, ask “What alarms do I have tomorrow?” or “How do I skip an alarm just once?”. It can also draft a bubble reminder for you to review.",
                        "Con las sugerencias de IA, pregunta «¿Qué alarmas tengo mañana?» o «¿Cómo omito una alarma solo una vez?». También prepara el borrador de una burbuja para que lo revises.",
                    ),
                    jump = TipJump.ASSISTANT,
                    art = Artwork.STARS,
                    badge = "Premium",
                ),
                Tip(
                    "spotify",
                    tr("Wake up to Spotify", "Despierta con Spotify"),
                    tr(
                        "Edit an alarm, tap its sound, choose Spotify and paste the link of a song, playlist or podcast. With several links, a different one plays each time. If Spotify stays silent, your backup sound rings.",
                        "Edita una alarma, toca su sonido, elige Spotify y pega el enlace de una canción, playlist o podcast. Con varios enlaces, cada vez suena uno distinto. Si Spotify no suena, lo hace tu sonido de respaldo.",
                    ),
                    art = Artwork.HEADPHONES,
                    badge = tr("New", "Nuevo"),
                ),
                Tip(
                    "pause",
                    tr("Pause until a date", "Pausar hasta una fecha"),
                    tr(
                        "Going away? Open a repeating alarm’s options, choose Pause until… and pick a date up to 60 days ahead. It comes back on its own.",
                        "¿Te vas unos días? Abre las opciones de una alarma que se repite, elige Pausar hasta… y una fecha de hasta 60 días. Vuelve a sonar sola.",
                    ),
                    art = Artwork.PAUSE_UNTIL,
                    badge = tr("Up to 60 days", "Hasta 60 días"),
                ),
                Tip(
                    "duplicate",
                    tr("Duplicate an alarm", "Duplica una alarma"),
                    tr(
                        "Open a personal alarm’s options and tap Duplicate. The copy keeps its days, challenge and sound, so you only change the time. Nothing changes until you tap Save copy.",
                        "Abre las opciones de una alarma personal y pulsa Duplicar. La copia conserva los días, el reto y el sonido; solo cambias la hora. Nada cambia hasta que pulses Guardar copia.",
                    ),
                    art = Artwork.COPY,
                ),
                Tip(
                    "views",
                    tr("Your list, your way", "Tu lista, a tu manera"),
                    tr(
                        "On Alarms, switch between Cards and Compact, turn on Group by category, and sort by next ring time or by name.",
                        "En Alarmas, cambia entre Tarjetas y Compacta, activa Agrupar por categoría y ordena por próximo aviso o por nombre.",
                    ),
                    jump = TipJump.ALARMS,
                    art = Artwork.EVERYTHING,
                ),
                Tip(
                    "audio-output",
                    tr("Choose speaker or Bluetooth", "Elige altavoz o Bluetooth"),
                    tr(
                        "In Sound & snooze, choose whether alarms play on the phone speaker, on connected Bluetooth audio, or use System. If Bluetooth disconnects, the alarm switches back to the phone speaker so it never rings silently.",
                        "En Sonido y posponer, elige si las alarmas suenan por el altavoz del teléfono, por audio Bluetooth conectado o con Sistema. Si Bluetooth se desconecta, la alarma vuelve al altavoz para que nunca quede en silencio.",
                    ),
                    jump = TipJump.SOUNDS,
                    art = Artwork.HEADPHONES,
                    badge = tr("Fallback", "Respaldo"),
                ),
            ),
        ),
        TipTopic(
            "bubbles",
            tr("Bubble reminders", "Recordatorios flotantes"),
            Artwork.BUBBLES,
            listOf(
                Tip(
                    "bubble-styles",
                    tr("Gentle reminders on screen", "Avisos suaves en pantalla"),
                    tr(
                        "A bubble floats a short message over your screen, like “Drink water”, without ringing. Pick a style: High contrast, Soft pill, Minimal corner or Playful.",
                        "Una burbuja muestra un mensaje breve sobre la pantalla, como «Toma agua», sin sonar. Elige un estilo: Alto contraste, Píldora suave, Esquina mínima o Divertido.",
                    ),
                    jump = TipJump.BUBBLES,
                    art = Artwork.BUBBLES,
                    badge = tr("Silent", "Sin sonido"),
                    example = tr("“Stretch your back”", "«Estira la espalda»"),
                ),
                Tip(
                    "persistent",
                    tr("Keep it in sight", "Tenlo a la vista"),
                    tr(
                        "Turn on Persistent bubble and a small circle stays after the bubble floats by. Tap it to read the message, drag it anywhere, or close it.",
                        "Activa Burbuja persistente y queda un pequeño círculo después de que pase la burbuja. Tócalo para leer el mensaje, arrástralo a donde quieras o ciérralo.",
                    ),
                    art = Artwork.SHAPES,
                ),
                Tip(
                    "widget",
                    tr("Widget and Quick Settings", "Widget y Ajustes rápidos"),
                    tr(
                        "Add the Next alarm widget to your home screen to see your next alarm at a glance. Add the Bubble reminders tile to Quick Settings to pause or resume bubbles.",
                        "Añade el widget Próxima alarma a tu pantalla de inicio para ver tu próxima alarma de un vistazo. Añade el botón Burbujas a Ajustes rápidos para pausar o reanudar las burbujas.",
                    ),
                    art = Artwork.PHONE_THEME,
                ),
            ),
        ),
        TipTopic(
            "phone",
            tr("Friends and your phone", "Amigos y tu teléfono"),
            Artwork.PEOPLE,
            listOf(
                Tip(
                    "groups",
                    tr("Alarms with friends", "Alarmas con amigos"),
                    tr(
                        "In Groups, invite up to nine people to a shared alarm. Each person stops or snoozes it on their own phone. Groups need an account; personal alarms don’t.",
                        "En Grupos, invita hasta a nueve personas a una alarma compartida. Cada una la detiene o pospone en su teléfono. Los grupos necesitan una cuenta; las alarmas personales, no.",
                    ),
                    jump = TipJump.GROUPS,
                    art = Artwork.PEOPLE,
                    badge = tr("Account", "Cuenta"),
                ),
                Tip(
                    "full-screen",
                    tr("Alarms that fill the screen", "Alarmas a pantalla completa"),
                    tr(
                        "In Alarm setup, turn on Open over other apps so the challenge covers the app you’re using; Android asks you to allow Display over other apps. On a Samsung Galaxy, make sure that access is allowed and add Alarmoment to Never sleeping apps.",
                        "En Configurar alarmas, activa Abrir sobre otras apps para que el reto cubra la app que estés usando; Android te pide permitir Mostrar sobre otras apps. En un Samsung Galaxy, comprueba que ese permiso esté concedido y añade Alarmoment a Aplicaciones sin suspensión.",
                    ),
                    jump = TipJump.SETUP,
                    art = Artwork.SCENE,
                ),
                Tip(
                    "accountability",
                    tr("Strict accountability with a friend", "Compromiso estricto con un amigo"),
                    tr(
                        "Lock edits before an alarm rings, or start a strict friend check-in with configurable check-in intervals and response windows. Your friend can unlock you with their code at any time, and if they don’t reply during a check-in window the lock ends fairly. Bypassing a lock shows a 7-day accountability banner on Home.",
                        "Bloquea cambios antes de que suene una alarma o inicia un reto estricto con un amigo con intervalos y márgenes de respuesta configurables. Tu amigo puede desbloquearte con su código en cualquier momento y, si no responde en su ventana, el bloqueo se libera de forma justa. Evadir un bloqueo muestra un aviso de 7 días en Inicio.",
                    ),
                    jump = TipJump.GROUPS,
                    art = Artwork.HIGH_FIVE,
                    badge = tr("Strict", "Estricto"),
                ),
                Tip(
                    "private-profile",
                    tr("Private names, pictures and notes", "Nombres, fotos y notas privadas"),
                    tr(
                        "Give your connected account or a friend a local display name and picture without uploading photos to a server. You can also encrypt a private note or profile card on this phone and share it directly through your own messaging apps.",
                        "Pon un nombre e imagen local a tu cuenta conectada o a un amigo sin subir fotos al servidor. También puedes cifrar una nota o tarjeta de perfil en este teléfono y compartirla directamente por tus propias apps de mensajería.",
                    ),
                    jump = TipJump.GROUPS,
                    art = Artwork.PADLOCK,
                    badge = tr("On device", "En este teléfono"),
                ),
            ),
        ),
    )

/** The Tips page under Settings → Help & legal. Read-only: it never changes a setting. */
internal fun LazyListScope.tipsPage(
    topic: MutableState<String?>,
    open: (Destination) -> Unit,
    newAlarm: () -> Unit,
    calendar: (CalendarView) -> Unit,
) {
    val topics = tipTopics()
    // A topic that no longer exists shows everything rather than an empty page.
    val chosen = topic.value?.takeIf { key -> topics.any { it.key == key } }
    item(key = "tips-intro") { TipsIntro(topics, chosen) { topic.value = it } }
    val go: (TipJump) -> Unit = { jump ->
        when (jump) {
            TipJump.CALENDARS -> calendar(CalendarView.CATEGORIES)
            TipJump.AGENDA -> calendar(CalendarView.AGENDA)
            TipJump.CHALLENGES -> open(Destination.CHALLENGES)
            TipJump.NEW_ALARM -> newAlarm()
            TipJump.ASSISTANT -> open(Destination.ASSISTANT)
            TipJump.ALARMS -> open(Destination.ALARMS)
            TipJump.SOUNDS -> open(Destination.SOUNDS)
            TipJump.BUBBLES -> open(Destination.BUBBLES)
            TipJump.GROUPS -> open(Destination.GROUPS)
            TipJump.SETUP -> open(Destination.SETUP)
        }
    }
    for (shown in topics.filter { chosen == null || it.key == chosen }) {
        item(key = "tips-topic-" + shown.key) { TopicHeader(shown) }
        items(shown.tips, key = { "tip-" + it.key }) { tip -> TipCard(tip, go) }
    }
}

/** A rounded tonal tile behind one illustration, shared with the opening tip. */
@Composable
internal fun ArtTile(art: Artwork, size: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier.size(size).background(colors.secondaryContainer, RoundedCornerShape(size * .3f)),
        contentAlignment = Alignment.Center,
    ) {
        Illustration(art, Modifier.size(size * .78f))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TipsIntro(topics: List<TipTopic>, chosen: String?, choose: (String?) -> Unit) {
    val compact = LocalDensity.current.fontScale > 1.35f
    Panel {
        if (!compact)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                ArtTile(Artwork.SUN, 64.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        tr("Get more from Alarmoment", "Saca más partido a Alarmoment"),
                        style = type.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Hint(
                        tr(
                            "Short ideas, each with a button that takes you straight there.",
                            "Ideas breves, cada una con un botón que te lleva directo.",
                        ),
                    )
                }
            }
        // Not a lazy row: the page keeps a single scrollable list, and every topic stays in view.
        EqualCells(8.dp, wrapWords = true, Modifier.fillMaxWidth().selectableGroup()) {
            ChoiceCell(tr("All", "Todas"), chosen == null, choose = { choose(null) }) {
                Illustration(Artwork.EVERYTHING, Modifier.size(28.dp))
            }
            for (topic in topics)
                ChoiceCell(topic.title, chosen == topic.key, choose = { choose(topic.key) }) {
                    Illustration(topic.art, Modifier.size(28.dp))
                }
        }
    }
}

@Composable
private fun TopicHeader(topic: TipTopic) {
    Row(
        Modifier.fillMaxWidth().padding(top = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Illustration(topic.art, Modifier.size(44.dp))
        WholeWords(
            topic.title,
            Modifier.weight(1f).semantics { heading() },
            style = type.titleLarge,
            fontWeight = FontWeight.SemiBold,
        )
        val count = topic.tips.size
        Pill(
            "$count",
            colors.surfaceVariant,
            colors.onSurfaceVariant,
            Modifier.clearAndSetSemantics {
                contentDescription = tr("$count tips", "$count consejos")
            },
        )
    }
}

@Composable
private fun Pill(text: String, background: Color, content: Color, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier.background(background, CircleShape).padding(horizontal = 10.dp, vertical = 3.dp),
        color = content,
        style = type.labelMedium,
    )
}

@Composable
private fun TipCard(tip: Tip, go: (TipJump) -> Unit) {
    Panel {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Illustration(tip.art, Modifier.size(46.dp))
            // The badge sits above the title so a long title keeps its whole width at large text.
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                tip.badge?.let { Pill(it, colors.tertiaryContainer, colors.onTertiaryContainer) }
                WholeWords(
                    tip.title,
                    Modifier.semantics { heading() },
                    style = type.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        Text(tip.body, style = type.bodyMedium)
        tip.example?.let { Callout(it) }
        if (tip.bullets.isNotEmpty())
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (line in tip.bullets) Bullet(line)
            }
        tip.jump?.let { jump ->
            SoftButton({ go(jump) }, Modifier.heightIn(min = 48.dp)) {
                Text(jump.label)
                Spacer(Modifier.width(8.dp))
                Icon(
                    Icons.AutoMirrored.Outlined.ArrowForward,
                    null,
                    Modifier.size(ButtonDefaults.IconSize),
                )
            }
        }
    }
}

/** A phrase to try, set apart by a tinted strip with an accent bar on its leading edge. */
@Composable
private fun Callout(text: String) {
    Row(
        Modifier.fillMaxWidth()
            .height(IntrinsicSize.Min)
            .clip(RoundedCornerShape(12.dp))
            // surfaceContainerHigh is almost white in the light theme, on a white card.
            .background(colors.surfaceVariant),
    ) {
        Box(Modifier.width(4.dp).fillMaxHeight().background(colors.primary))
        Text(
            text,
            Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            style = type.bodyMedium,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun Bullet(text: String) {
    val style = type.bodyMedium
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        // Centered on the first line at any text size.
        Box(
            Modifier.height(with(LocalDensity.current) { style.lineHeight.toDp() }),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(6.dp).background(colors.primary, CircleShape))
        }
        Text(text, Modifier.weight(1f), style = style)
    }
}

/** A small card on the Calendars tab that links to the voice-assistant tip. */
@Composable
internal fun CalendarTipLink(openTips: () -> Unit) {
    Surface(
        openTips,
        Modifier.fillMaxWidth().heightIn(min = 48.dp),
        shape = RoundedCornerShape(20.dp),
        color = colors.surface,
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Illustration(Artwork.SUN, Modifier.size(38.dp))
            Text(
                tr(
                    "Tip: create alarms by voice with Gemini",
                    "Consejo: crea alarmas por voz con Gemini",
                ),
                Modifier.weight(1f),
                color = colors.primary,
                style = type.labelLarge,
            )
            Icon(
                Icons.AutoMirrored.Outlined.ArrowForward,
                null,
                Modifier.size(18.dp),
                tint = colors.primary,
            )
        }
    }
}
