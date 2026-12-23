package app.bridgealarm

import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*

@Composable
internal fun ConnectCalendarEditor(
    a: MainActivity,
    me: String,
    data: ViewData,
    form: GroupForm,
    close: () -> Unit,
    review: (ReviewChange) -> Unit,
) {
    val g = checkNotNull(form.group)
    val replace = form.feed
    val available =
        data.sources.filter { s ->
            // Contact names stay on this phone.
            if (s.id == CONTACT_BIRTHDAYS) return@filter false
            val source = sharedSource(g.id, s.id)
            if (replace == null) g.feeds.none { it.source == source } else replace.source == source
        }
    var selected by rememberSaveable { mutableStateOf(available.firstOrNull()?.id) }
    val s = available.firstOrNull { it.id == selected }
    var sharedMinutes by
        rememberSaveable(s?.id, s?.leadSeconds) {
            mutableStateOf(s?.sharedMinutePreset())
        }
    val grant =
        remember(g.id, s, data.alarms, data.reports, sharedMinutes, replace?.id) {
            val minutes = sharedMinutes
            if (s == null || minutes == null) null
            else if (replace == null)
                CalendarGrant.create(
                    g.id,
                    s,
                    data.alarms,
                    sharedMinutes = minutes,
                    report = data.reports[s.id],
                )
            else
                CalendarGrant.create(
                    g.id,
                    s,
                    data.alarms,
                    replace.id,
                    minutes,
                    report = data.reports[s.id],
                )
        }
    val entries = grant?.preview(data, System.currentTimeMillis())
    val name = selected?.let { data.calendarLabels[it]?.full }.orEmpty()
    val previewTitle =
        if (replace != null) tr("Review shared rule", "Revisar regla compartida")
        else tr("Share a calendar", "Compartir calendario")
    val description =
        when {
            s == null -> ""
            s.mode == Mode.PREFIX -> s.mode.label() + " · " + s.prefixLabel()
            s.mode == Mode.SELECT ->
                tr(
                    "Only the selected events shown today",
                    "Solo los eventos elegidos que se muestran hoy",
                )
            else -> s.mode.label()
        }
    val offset =
        when (val minutes = sharedMinutes) {
            null -> tr("Choose a group time", "Elige la hora del grupo")
            0 -> tr("At event time", "Al empezar")
            else -> earlyLabel(minutes * 60)
        }
    FormSheet(
        previewTitle,
        tr("Review", "Revisar"),
        entries != null && entries.size <= 60,
        close,
        {
            if (grant != null && entries != null) {
                val prompt = buildString {
                    append("$name · $description\n$offset\n")
                    append(
                        if (entries.size == 1)
                            tr("1 alarm for ${g.people()}", "1 alarma para ${g.people()}")
                        else
                            tr(
                                "${entries.size} upcoming for ${g.people()}",
                                "${entries.size} próximas para ${g.people()}",
                            ),
                    )
                    for (entry in entries.take(6)) append(
                        "\n" +
                            a.bothTimes(
                                g,
                                me,
                                CalendarTiming.alertAt(
                                    entry.at,
                                    grant.lead * 60,
                                    System.currentTimeMillis(),
                                ),
                            ),
                    )
                    if (entries.size > 6) append("\n+${entries.size-6}")
                    if (grant.overlappingTimes(g, entries) > 0)
                        append(
                            "\n\n" +
                                tr(
                                    "Another shared calendar has matching times. If these are the same appointments, cancel to avoid two alarms.",
                                    "Otro calendario compartido tiene citas a la misma hora. Si son las mismas, cancela para evitar alarmas duplicadas.",
                                ),
                        )
                    append(
                        "\n\n" +
                            tr(
                                "This includes future matches. Your partner sees “Calendar reminder” and alert times, including your own alert time for a matching event. Titles, calendar accounts and phrases stay private. To stop sharing, disconnect this calendar in the group.",
                                "Incluye coincidencias futuras. Tu compañero verá «Aviso de calendario» y los horarios, incluida la hora de tu aviso personal si coincide la cita. Los títulos, cuentas de calendario y frases son privados. Para dejar de compartir, desconecta el calendario en el grupo.",
                            ),
                    )
                }
                review(
                    ReviewChange(
                        if (replace != null) tr("Replace shared rule?", "¿Reemplazar regla?")
                        else tr("Share these times?", "¿Compartir estas horas?"),
                        prompt,
                        grant.connect(g, entries, replace != null),
                        grant = grant,
                    ),
                )
            }
        },
    ) {
        if (available.isEmpty())
            Text(
                tr(
                    "Connect a personal calendar in Calendars first. A calendar already shared in this group cannot be added twice.",
                    "Primero conecta un calendario personal en Calendarios. El grupo no puede añadir el mismo calendario dos veces.",
                ),
            )
        else {
            for (choice in available) {
                val title =
                    data.calendarLabels[choice.id]?.full
                        ?: tr("Unavailable calendar", "Calendario no disponible")
                PickRow(title, selected == choice.id, choose = { selected = choice.id }) {
                    data.choices.find { it.id == choice.id }?.let {
                        CalendarMark(it, data.category(choice.id))
                    }
                }
            }
            if (s != null) {
                Text(description + " · " + offset, style = type.titleMedium)
                if (s.sharedMinutePreset() == null) {
                    Hint(
                        tr(
                            "Your phone keeps its own advance of ${advanceLabel(s.leadSeconds)}. Choose how many minutes early other members should hear the alarm.",
                            "Tu teléfono conserva el aviso de ${advanceLabel(s.leadSeconds)}. Elige con cuántos minutos de antelación sonará para los demás.",
                        ),
                    )
                    Choices(sharedLeadMinutes, sharedMinutes ?: -1, { "$it min" }) {
                        sharedMinutes = it
                    }
                }
                if (sharedMinutes == null) return@FormSheet
                if (data.alarms.any { it.source == s.id && it.active && it.missingSince > 0L })
                    Hint(
                        tr(
                            "Calendar data changed during sync. Keeping the last times until the phone confirms which events are gone.",
                            "Los datos cambiaron durante la sincronización. Se conservan las horas hasta confirmar qué citas faltan.",
                        ),
                    )
                else if (entries == null)
                    Hint(
                        tr(
                            "Check this calendar first. Its latest complete scan is unavailable.",
                            "Comprueba primero este calendario. Falta una lectura completa.",
                        ),
                    )
                else if (entries.size > 60) Hint(groupError("calendar_limit"))
                else {
                    Text(
                        if (entries.size == 1) tr("1 match", "1 coincidencia")
                        else tr("${entries.size} matches", "${entries.size} coincidencias"),
                        style = type.titleMedium,
                    )
                    entries.firstOrNull()?.let { item ->
                        Hint(
                            tr("Next", "Siguiente") +
                                " · " +
                                a.stamp(
                                    CalendarTiming.alertAt(
                                        item.at,
                                        checkNotNull(grant).lead * 60,
                                        System.currentTimeMillis(),
                                    ),
                                ),
                        )
                    }
                    Hint(g.people())
                }
                HorizontalDivider()
                Hint(
                    tr(
                        "Only this phone sends times. Matching personal alarms ring once. Sharing follows this rule even if you later change your personal settings.",
                        "Solo este teléfono envía las horas. Las alarmas personales que coincidan sonarán una vez. La regla compartida se mantiene aunque cambies tus ajustes personales.",
                    ),
                )
            }
        }
    }
}
