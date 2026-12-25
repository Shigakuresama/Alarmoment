package app.bridgealarm

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.edit

/** Only the acknowledgement for each guide is persisted. Search stays in this screen. */
internal data class Lesson(
    val id: String,
    val title: String,
    val art: Artwork,
    val steps: List<String>,
) {
    val key
        get() = "guide.v1.$id"

    fun acknowledge(a: MainActivity) = a.engine().prefs.edit { putBoolean(key, true) }

    fun matches(query: String) =
        query.isEmpty() ||
            query in TitleWords.fold(title) ||
            steps.any { query in TitleWords.fold(it) }
}

internal fun manualLesson() =
    Lesson(
        "manual",
        tr("Create an alarm", "Crear una alarma"),
        Artwork.CLOCK,
        listOf(
            tr(
                "Tap the time to change it. Choose a date for a single alarm, or pick the days it should repeat.",
                "Toca la hora para cambiarla. Elige una fecha para una sola alarma o los días en que se repetirá.",
            ),
            tr(
                "Give it a name, choose a challenge and check when it will ring. Tap Save when you’re ready.",
                "Ponle un nombre, elige un reto y comprueba cuándo sonará. Toca Guardar para terminar.",
            ),
        ),
    )

internal fun agendaLesson() =
    Lesson(
        "agenda",
        "Agenda",
        Artwork.CALENDAR,
        listOf(
            tr(
                "Check upcoming calendar alarms in time order. Tap one to see the event and adjust its alarm.",
                "Revisa las alarmas de calendario en orden. Toca una para ver el evento y ajustar su alarma.",
            ),
            tr(
                "Use Manage calendars to hide a calendar. Its alarms stay in Alarms and keep ringing.",
                "Usa Ver calendarios para ocultar uno. Sus alarmas quedan en Alarmas y siguen sonando.",
            ),
        ),
    )

internal fun eventsLesson() =
    Lesson(
        "events",
        tr("Alarms by event", "Alarmas por evento"),
        Artwork.CALENDAR,
        listOf(
            tr(
                "Each upcoming event shows its alarms underneath. A repeating event appears once, at its next date.",
                "Cada evento muestra sus alarmas debajo. Un evento que se repite aparece una vez, en su próxima fecha.",
            ),
            tr(
                "Tap an event to adjust its alarm. Every alarm is also listed in Alarms.",
                "Toca un evento para ajustar su alarma. Todas las alarmas siguen en Alarmas.",
            ),
        ),
    )

internal fun Task.lesson() =
    Lesson(
        "practice.$name",
        label(),
        art,
        listOf(
            description(),
            when (this) {
                Task.PHRASE ->
                    tr(
                        "Each letter turns green when it is right and red when it is wrong. Include accents and spaces.",
                        "Cada letra se pone verde si aciertas y roja si te equivocas. Incluye las tildes y los espacios.",
                    )
                Task.CODE ->
                    tr(
                        "Copy the characters in order. Each one turns green when it is right and red when it is wrong.",
                        "Copia los caracteres en orden. Cada uno se pone verde si aciertas y rojo si te equivocas.",
                    )
                Task.MATH ->
                    tr(
                        "Enter the result. For example, for 12 ÷ 3 enter 4.",
                        "Escribe el resultado. Por ejemplo, para 12 ÷ 3 escribe 4.",
                    )
                Task.SIMPLE -> tr("Release early to keep ringing.", "Suelta antes para que siga sonando.")
                Task.MEMORY ->
                    tr(
                        "Turn over two cards. Matching animals in the same pose stay visible. Find all three pairs.",
                        "Voltea dos cartas. Si el animal y su pose coinciden, quedan a la vista. Encuentra las tres parejas.",
                    )
                Task.PHOTO ->
                    tr(
                        "Start the camera and take a picture of an object. You can always choose math instead.",
                        "Abre la cámara y fotografía un objeto. Siempre puedes cambiar a cálculo.",
                    )
                Task.QR ->
                    tr(
                        "Center a QR code and include all four corners. The camera checks it here. You can also use math.",
                        "Centra un código QR con las cuatro esquinas visibles. Se comprueba aquí. También puedes usar cálculo.",
                    )
                Task.RANDOM ->
                    tr(
                        "Practice again to try another round. Photo and QR are never chosen at random.",
                        "Vuelve a practicar para probar otra ronda. Foto y QR nunca se eligen al azar.",
                    )
                Task.COMBO ->
                    tr(
                        "When the code matches, enter the result of the calculation to finish.",
                        "Cuando coincida el código, escribe el resultado de la operación para terminar.",
                    )
            },
        ),
    )

private data class GuideAction(val lesson: Lesson, val open: () -> Unit)

@Composable
internal fun TutorialCatalog(
    a: MainActivity,
    navigate: (Destination) -> Unit,
    manual: () -> Unit,
    calendar: (CalendarView) -> Unit,
    practice: (Task) -> Unit,
) {
    val focus = LocalFocusManager.current
    var query by rememberSaveable { mutableStateOf("") }
    var playing by rememberSaveable { mutableStateOf<String?>(null) }
    val search = TitleWords.fold(query.trim())
    val tools = buildList {
        add(GuideAction(manualLesson(), manual))
        for (page in Destination.entries.filter { it.hasGuide }) {
            // Each Calendars lesson opens the view it teaches, whatever view was last shown.
            if (page == Destination.CALENDARS) {
                add(GuideAction(page.lesson()) { calendar(CalendarView.CATEGORIES) })
                add(GuideAction(agendaLesson()) { calendar(CalendarView.AGENDA) })
                add(GuideAction(eventsLesson()) { calendar(CalendarView.EVENTS) })
            } else add(GuideAction(page.lesson()) { navigate(page) })
        }
    }
    val challenges = Task.entries.map { task -> GuideAction(task.lesson()) { practice(task) } }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Hint(tr("Replay a guide, then try the feature.", "Repite una guía y prueba la función."))
        OutlinedTextField(
            query,
            {
                query = it.take(60)
                playing = null
            },
            Modifier.fillMaxWidth(),
            label = { Text(tr("Search tutorials", "Buscar tutoriales")) },
            leadingIcon = { Illustration(Artwork.SEARCH, Modifier.size(28.dp)) },
            trailingIcon = {
                if (query.isNotEmpty())
                    IconButton({
                        query = ""
                        playing = null
                    }) {
                        Icon(Icons.Outlined.Clear, tr("Clear search", "Borrar búsqueda"))
                    }
            },
            singleLine = true,
            shape = Shell,
        )
        var any = false
        for ((group, entries) in
            listOf(tr("Features", "Funciones") to tools, tr("Challenges", "Retos") to challenges)) {
            val results = entries.filter { it.lesson.matches(search) }
            if (results.isEmpty()) continue
            any = true
            Text(group, style = type.titleMedium, modifier = Modifier.padding(top = 8.dp))
            for ((lesson, open) in results) key(lesson.id) {
                val expanded = playing == lesson.id
                Surface(
                    {
                        focus.clearFocus()
                        playing = if (expanded) null else lesson.id
                    },
                    color = colors.surface,
                    shape = Shell,
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Illustration(lesson.art, Modifier.size(42.dp))
                        WholeWords(lesson.title, Modifier.weight(1f), style = type.titleMedium)
                        val replay = tr("Replay ", "Repetir ") + lesson.title
                        Illustration(
                            Artwork.PLAY,
                            Modifier.size(30.dp).semantics { contentDescription = replay },
                        )
                    }
                }
                if (expanded) {
                    GuideCard(a, lesson) { playing = null }
                    PlainButton(
                        {
                            lesson.acknowledge(a)
                            playing = null
                            open()
                        },
                        Modifier.align(Alignment.End),
                    ) {
                        Text(tr("Open ", "Abrir ") + lesson.title)
                    }
                }
            }
        }
        if (!any)
            Hint(
                tr(
                    "No matching guides. Try a shorter word.",
                    "No hay resultados. Prueba con una palabra más corta.",
                ),
            )
    }
}
