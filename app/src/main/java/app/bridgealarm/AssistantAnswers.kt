package app.bridgealarm

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import java.time.ZoneId

/** Rows the assistant lists before it points to Alarms. */
private const val LISTED = 8
private val notLetters = Regex("""[^\p{L}\p{N}]+""")

private fun words(text: String) =
    TitleWords.fold(text).split(notLetters).filter { it.length > 2 }.toSet()

/**
 * The saved alarms an answer is about, the next one first. With a [day], the ones still to ring on
 * it. Otherwise every alarm, and the paused ones at the end.
 */
internal fun List<Alarm>.saved(
    day: LocalDate?,
    now: Long,
    quiet: LocalMinuteWindow? = null,
    zone: ZoneId = ZoneId.systemDefault(),
): List<Alarm> {
    val coming = filterNot { it.awakeRecheck || it.soundTest }.comingUp()
    if (day == null)
        return coming.nextPerSeries() +
            filter { it.state == State.PAUSED }.sortedWith(compareBy(Alarm::fire, Alarm::id))
    val from = day.atStartOfDay(zone).toInstant().toEpochMilli()
    val span = from until day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    fun ring(row: Alarm) =
        if (row.fire in span) row.fire
        else row.nextRing(maxOf(from - 1, now), quiet, zone)?.takeIf { it in span }
    return coming
        .mapNotNull { row -> ring(row)?.let { it to row } }
        .sortedBy { it.first }
        .map { it.second }
}

/**
 * The first rows and, from further down, the ones the [request] names. "Delete my gym alarm" has to
 * show that alarm.
 */
internal fun List<Alarm>.listedFor(request: String): List<Alarm> {
    val asked = words(request)
    return filterIndexed { index, row -> index < LISTED || words(row.title).any { it in asked } }
        .take(2 * LISTED)
}

/** Saved alarms under the AI's note, with the same options as in Alarms. The AI never sees them. */
@Composable
internal fun SavedAlarms(
    a: MainActivity,
    view: ViewData,
    day: LocalDate?,
    request: String,
    open: (Destination) -> Unit,
    edit: (Alarm?) -> Unit,
) {
    if (!view.ready) return
    val quiet = a.engine().options.hourlyWindow()
    val all =
        remember(view.alarms, day, quiet, a.wallTime / 60_000L) {
            view.alarms.saved(day, a.wallTime, quiet)
        }
    val rows = remember(all, request) { all.listedFor(request) }
    val next = remember(view.alarms) { homeSchedule(view.alarms).next?.id }
    if (all.isEmpty())
        Hint(
            if (day == null) tr("You have no alarms yet.", "Aún no tienes alarmas.")
            else tr("Nothing rings that day.", "Ese día no suena nada."),
        )
    for (row in rows) key(row.id) {
        CompactAlarm(a, row, view, view.alarmSourceText(row), edit, null, row.id == next)
    }
    val more = all.size - rows.size
    if (more > 0) {
        Hint(tr("And $more more.", "Y $more más."))
        OpenPage(Destination.ALARMS, open)
    }
}

/** Saved reminders under the AI's note, each with its switch and buttons. */
@Composable
internal fun SavedBubbles(a: MainActivity) {
    val items by a.bubbles.reminders.collectAsStateWithLifecycle()
    if (items.isEmpty())
        Hint(
            tr(
                "You have no bubble reminders yet.",
                "Aún no tienes recordatorios flotantes.",
            ),
        )
    else ReminderCards(a, items)
}

/** The page where the person can do what the AI explained. */
@Composable
internal fun OpenPage(page: Destination, open: (Destination) -> Unit) {
    SoftButton({ open(page) }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Illustration(page.art, Modifier.size(26.dp))
        Spacer(Modifier.width(8.dp))
        WholeWords(tr("Open ", "Abrir ") + page.tabLabel, Modifier.weight(1f, fill = false))
    }
}

internal val BubbleDraftSaver =
    Saver<List<BubbleEntry>, String>(
        save = { BubbleCodec.write(it) },
        restore = { saved -> runCatching { BubbleCodec.read(saved) }.getOrDefault(emptyList()) },
    )

/**
 * Reminders the AI drafted. Each draft has the ID it will be saved under, so one that is already
 * saved is known by it. Nothing is saved before its own button is tapped.
 */
@Composable
internal fun BubbleDrafts(
    a: MainActivity,
    drafts: List<BubbleEntry>,
    alarmsToo: Boolean,
    open: (Destination) -> Unit,
) {
    val saved by a.bubbles.reminders.collectAsStateWithLifecycle()
    val outside by a.bubbles.outside.collectAsStateWithLifecycle()
    val shows = remember(a.tick, outside) { outside && BubbleAccess.ready(a) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var testing by rememberSaveable { mutableStateOf<String?>(null) }
    for (draft in drafts) key(draft.id) {
        val entry = saved.find { it.id == draft.id }
        val rule = entry?.rule ?: draft.rule
        Panel {
            Text(
                when {
                    entry == null -> tr("Draft · not saved", "Borrador · sin guardar")
                    entry.active -> tr("Saved · active", "Guardado · en uso")
                    else -> tr("Saved · paused", "Guardado · en pausa")
                },
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = type.labelLarge,
                color = colors.primary,
            )
            BubbleSwatch(rule)
            Hint(rule.cadence() + " · " + a.windowLabel(rule.from, rule.until))
            if (entry == null) {
                Action(tr("Save and enable", "Guardar y activar"), Artwork.BUBBLES) {
                    a.bubbles.update(draft.id, draft.rule.copy(enabled = true))
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    SoftButton({ editing = draft.id }) {
                        WholeWords(tr("Edit reminder", "Editar recordatorio"))
                    }
                    PlainButton({ testing = draft.id }, Modifier.heightIn(min = 48.dp)) {
                        WholeWords(tr("Test bubble", "Probar burbuja"))
                    }
                }
            } else {
                Hint(
                    when {
                        !BubbleAccess.supported ->
                            tr(
                                "It floats inside Alarmoment. Showing it over other apps needs Android 11 or later.",
                                "Flota dentro de Alarmoment. Para verlo sobre otras apps se necesita Android 11 o posterior.",
                            )
                        !shows ->
                            tr(
                                "One step left: allow it over your other apps in Bubbles.",
                                "Falta un paso: permite que se vea sobre tus otras apps en Burbujas.",
                            )
                        else ->
                            tr(
                                "Pause, change or delete it in Bubbles.",
                                "Puedes pausarlo, cambiarlo o eliminarlo en Burbujas.",
                            )
                    },
                )
                OpenPage(Destination.BUBBLES, open)
            }
        }
    }
    if (alarmsToo && drafts.any { draft -> saved.none { it.id == draft.id } })
        Hint(
            tr(
                "Save this reminder before the alarms. Creating them takes you to Alarms, and drafts don’t stay here.",
                "Guarda este recordatorio antes que las alarmas. Al crearlas pasas a Alarmas y los borradores no se quedan aquí.",
            ),
        )
    editing?.let { id ->
        val draft = drafts.find { it.id == id }
        if (draft != null) key(id) { BubbleEditor(a, id, draft.rule) { editing = null } }
    }
    testing?.let { id ->
        val draft = drafts.find { it.id == id }
        if (draft != null) BubblePreview(draft.rule) { testing = null }
    }
}
