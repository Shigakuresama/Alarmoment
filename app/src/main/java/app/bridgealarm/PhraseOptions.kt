package app.bridgealarm

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** One row per phrase choice: its icon, its name and what you will have to type. */
@Composable
internal fun <T> PhraseOptions(
    values: List<T>,
    current: T,
    icon: (T) -> ImageVector,
    title: (T) -> String,
    detail: (T) -> String,
    pick: (T) -> Unit,
) {
    ChoiceRows(values, current, pick, preferredColumns = 1) { value, active ->
        Icon(icon(value), null)
        Column(Modifier.weight(1f)) {
            Text(title(value), style = type.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(detail(value), style = type.bodySmall)
        }
        Box(Modifier.size(18.dp)) { if (active) Icon(Icons.Outlined.Check, null) }
    }
}

internal val ManualPhrase.icon
    get() =
        when (this) {
            ManualPhrase.SMART -> Icons.Outlined.AutoAwesome
            ManualPhrase.FIXED -> Icons.Outlined.Edit
            ManualPhrase.PRIVATE -> Icons.Outlined.Lock
        }

internal fun ManualPhrase.detail() =
    when (this) {
        ManualPhrase.SMART -> tr("Suggested from the label", "Sugerida según el nombre")
        ManualPhrase.FIXED -> tr("Your own words", "Tus propias palabras")
        ManualPhrase.PRIVATE ->
            tr("Neutral words that hide the topic", "Palabras neutras que ocultan el tema")
    }

internal val PhraseStyle.icon
    get() =
        when (this) {
            PhraseStyle.EVENT_TITLE -> Icons.Outlined.Title
            PhraseStyle.CALENDAR_NAME -> Icons.Outlined.CalendarToday
            PhraseStyle.CALENDAR -> Icons.Outlined.Category
            PhraseStyle.PRIVATE -> Icons.Outlined.Lock
            PhraseStyle.SMART -> Icons.Outlined.AutoAwesome
            PhraseStyle.CUSTOM -> Icons.Outlined.Edit
        }

internal fun PhraseStyle.detail() =
    when (this) {
        PhraseStyle.EVENT_TITLE ->
            tr("Type each event’s title", "Escribe el título de cada evento")
        PhraseStyle.CALENDAR_NAME ->
            tr("Type the calendar’s name", "Escribe el nombre del calendario")
        PhraseStyle.CALENDAR ->
            tr("A phrase that fits the calendar", "Una frase según el calendario")
        PhraseStyle.PRIVATE -> tr("Neutral words, no topic", "Palabras neutras, sin tema")
        PhraseStyle.SMART -> tr("Suggested from the event title", "Sugerida según el título")
        PhraseStyle.CUSTOM -> tr("Words you choose", "Las palabras que elijas")
    }
