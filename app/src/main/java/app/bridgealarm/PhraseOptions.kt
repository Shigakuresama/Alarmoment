package app.bridgealarm

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** One row per phrase choice: its picture, its name and what you will have to type. */
@Composable
internal fun <T> PhraseOptions(
    values: List<T>,
    current: T,
    art: (T) -> Artwork,
    title: (T) -> String,
    detail: (T) -> String,
    premium: (T) -> Boolean,
    pick: (T) -> Unit,
) {
    val stopTyping = stopTyping()
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        for (value in values)
            PickRow(
                title(value),
                value == current,
                detail(value),
                badge = if (premium(value)) ({ CompactPremiumBadge() }) else null,
                choose = {
                    stopTyping()
                    pick(value)
                },
            ) {
                Illustration(art(value), Modifier.size(36.dp))
            }
    }
}

// With [ai] a phrase written from the title is the AI's. Without it, this phone suggests one.

internal fun ManualPhrase.label(ai: Boolean) =
    when (this) {
        ManualPhrase.SMART -> if (ai) aiPhrasingName() else tr("From the name", "Según el nombre")
        ManualPhrase.FIXED -> tr("Fixed phrase", "Frase fija")
        ManualPhrase.PRIVATE -> tr("Private", "Privada")
    }

internal fun ManualPhrase.art(ai: Boolean) =
    when (this) {
        ManualPhrase.SMART -> if (ai) Artwork.AI_PEN else Artwork.TAG
        ManualPhrase.FIXED -> Artwork.NOTEBOOK
        ManualPhrase.PRIVATE -> Artwork.PADLOCK
    }

internal fun ManualPhrase.detail(ai: Boolean) =
    when (this) {
        ManualPhrase.SMART ->
            if (ai) tr("A new one every ring, from its name", "Una nueva cada vez, según su nombre")
            else tr("Suggested by this phone", "La sugiere este teléfono")
        ManualPhrase.FIXED -> tr("Your own words", "Tus propias palabras")
        ManualPhrase.PRIVATE ->
            tr("Neutral words that hide the topic", "Palabras neutras que ocultan el tema")
    }

internal fun PhraseStyle.label(ai: Boolean) =
    when (this) {
        PhraseStyle.EVENT_TITLE -> tr("Event title", "Título del evento")
        PhraseStyle.CALENDAR_NAME -> tr("Calendar name", "Nombre del calendario")
        PhraseStyle.CALENDAR -> tr("By topic", "Por tema")
        PhraseStyle.PRIVATE -> tr("Private", "Privada")
        PhraseStyle.SMART -> if (ai) aiPhrasingName() else tr("From the title", "Según el título")
        PhraseStyle.CUSTOM -> tr("My own", "Personal")
    }

internal fun PhraseStyle.art(ai: Boolean) =
    when (this) {
        PhraseStyle.EVENT_TITLE -> Artwork.TICKET
        PhraseStyle.CALENDAR_NAME -> Artwork.NAME_TAG
        PhraseStyle.CALENDAR -> Artwork.SHAPES
        PhraseStyle.PRIVATE -> Artwork.PADLOCK
        PhraseStyle.SMART -> if (ai) Artwork.AI_PEN else Artwork.TAG
        PhraseStyle.CUSTOM -> Artwork.NOTEBOOK
    }

internal fun PhraseStyle.detail(ai: Boolean) =
    when (this) {
        PhraseStyle.EVENT_TITLE ->
            tr("Type each event’s title", "Escribe el título de cada evento")
        PhraseStyle.CALENDAR_NAME ->
            tr("Type the calendar’s name", "Escribe el nombre del calendario")
        PhraseStyle.CALENDAR ->
            tr("A phrase that fits the calendar", "Una frase según el calendario")
        PhraseStyle.PRIVATE -> tr("Neutral words, no topic", "Palabras neutras, sin tema")
        PhraseStyle.SMART ->
            if (ai) tr("A new one every ring, from its event", "Una nueva cada vez, según el evento")
            else tr("Suggested by this phone", "La sugiere este teléfono")
        PhraseStyle.CUSTOM -> tr("Words you choose", "Las palabras que elijas")
    }

/** The AI's phrases first where they can be used. Everything else keeps its place. */
internal fun phraseStyles(ai: Boolean, offered: (PhraseStyle) -> Boolean): List<PhraseStyle> =
    PhraseStyle.entries.filter(offered).sortedByDescending { ai && it == PhraseStyle.SMART }

internal val PhraseStyle.premium
    get() = this == PhraseStyle.SMART || this == PhraseStyle.CUSTOM
