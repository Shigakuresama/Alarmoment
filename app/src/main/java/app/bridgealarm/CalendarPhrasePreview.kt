package app.bridgealarm

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

internal fun PhraseStyle.lockScreenNotice() =
    when (this) {
        PhraseStyle.EVENT_TITLE ->
            tr(
                "Type the title of each event. Anyone who sees your lock screen can read it.",
                "Escribe el título de cada evento. Quien vea tu pantalla bloqueada podrá leerlo.",
            )
        PhraseStyle.CALENDAR_NAME ->
            tr(
                "Type the calendar name for every event. It will appear on your lock screen.",
                "Escribe el nombre del calendario en cada reto. Se verá en la pantalla bloqueada.",
            )
        PhraseStyle.CALENDAR ->
            tr(
                "The calendar name suggests a phrase. Event titles stay hidden.",
                "El nombre del calendario inspira la frase. Los títulos de eventos quedan ocultos.",
            )
        PhraseStyle.PRIVATE ->
            tr(
                "A neutral phrase keeps the calendar and event names off your lock screen.",
                "Una frase neutra oculta los nombres del calendario y de los eventos en el bloqueo.",
            )
        PhraseStyle.CUSTOM ->
            tr(
                "Your phrase will appear on your lock screen.",
                "Tu frase se verá en la pantalla bloqueada.",
            )
        PhraseStyle.SMART ->
            tr(
                "The phone uses the event title to suggest a phrase.",
                "El teléfono usa el título del evento para sugerir una frase.",
            )
    }

@Composable
internal fun CalendarPhrasePreview(
    source: Source,
    name: String,
    eventTitle: String?,
    practice: (String) -> Unit,
) {
    val style = source.phraseStyle
    Hint(style.lockScreenNotice())
    val event = style == PhraseStyle.EVENT_TITLE
    if (event && eventTitle == null) {
        Hint(
            tr(
                "The first matching event will appear here.",
                "Aquí verás el primer evento seleccionado.",
            ),
        )
        return
    }
    val text = CalendarPhrases.text(source, name, eventTitle = eventTitle)
    if (
        style.showsLiteralText &&
            TitleWords.literal(if (event) eventTitle.orEmpty() else name) == null
    )
        Hint(protectedPhraseNotice())
    Surface(shape = Shell, color = colors.secondaryContainer) {
        Column(
            Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 15.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                if (event) tr("Next event", "Próximo evento") else tr("Your phrase", "Tu frase"),
                style = type.labelMedium,
            )
            Text(text, color = colors.onSecondaryContainer, style = type.titleMedium)
            PlainButton({ practice(text) }) {
                Text(tr("Try this phrase", "Probar esta frase"))
            }
        }
    }
}

private fun protectedPhraseNotice() =
    tr(
        "A neutral phrase replaces text that looks like a link, contact detail or access code, or cannot be typed.",
        "Usamos una frase neutra si el texto parece un enlace, un dato de contacto o un código de acceso, o si no se puede escribir.",
    )

/** Existing calendars used topic phrases. A user must opt in before revealing real titles. */
@Composable
internal fun UseEventTitles(engine: Engine, source: Source, title: String) {
    var confirm by rememberSaveable(source.id) { mutableStateOf(false) }
    val button = tr("Use event titles", "Usar títulos de eventos")
    PlainButton({ confirm = true }) { Text(button) }
    if (!confirm) return
    val updated = source.copy(phraseStyle = PhraseStyle.EVENT_TITLE)
    AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(tr("Use titles for this calendar?", "¿Usar títulos en este calendario?")) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(updated.phraseStyle.lockScreenNotice())
                if (TitleWords.literal(title) == null) Text(protectedPhraseNotice())
                Text(
                    CalendarPhrases.text(updated, "", eventTitle = title),
                    style = type.titleMedium,
                )
            }
        },
        confirmButton = {
            PlainButton({
                confirm = false
                engine.connect(updated, expected = source)
            }) {
                Text(tr("Use for this calendar", "Usar en este calendario"))
            }
        },
        dismissButton = {
            PlainButton({ confirm = false }) { Text(tr("Cancel", "Cancelar")) }
        },
    )
}
