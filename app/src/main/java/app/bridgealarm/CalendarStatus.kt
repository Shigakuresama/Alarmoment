package app.bridgealarm

// A failed read is different from an empty list. This value carries counts and
// switches only. It cannot include identifying strings, event contents or times.
enum class CalendarRead {
    DISABLED,
    UNAVAILABLE,
    PARTIAL,
    EMPTY,
    READY,
}

data class CalendarStatus(
    val read: CalendarRead,
    val deviceSync: Boolean?,
    val mode: Mode,
    val events: Int?,
    val allDay: Int?,
    val declined: Int?,
    val scheduled: Int,
    val rechecking: Int,
    val errors: Int,
) {
    val needsHelp
        get() = read != CalendarRead.READY || deviceSync == false || rechecking > 0 || errors > 0

    fun compact(version: String, android: String): String {
        val sync =
            when (deviceSync) {
                true -> tr("on", "activa")
                false -> tr("off", "desactivada")
                null -> tr("unknown", "sin datos")
            }
        val readable =
            when (read) {
                CalendarRead.READY -> tr("List available", "Lista disponible")
                CalendarRead.EMPTY -> tr("List empty", "Lista vacía")
                CalendarRead.PARTIAL -> tr("Partial list", "Lista parcial")
                CalendarRead.DISABLED ->
                    tr(
                        "Calendar sync off or unavailable",
                        "Calendario sin sincronización o no disponible",
                    )
                CalendarRead.UNAVAILABLE -> tr("Read failed", "Lectura fallida")
            }
        fun number(n: Int?) = n?.toString() ?: "—"
        return listOf(
                "Bridge Alarm $version · Android $android",
                tr("Phone auto-sync $sync", "Sincronización automática $sync"),
                "$readable · ${mode.label()}",
                tr(
                    "Timed ${number(events)} · scheduled $scheduled",
                    "Con hora ${number(events)} · programadas $scheduled",
                ),
                tr(
                    "Rechecking $rechecking · errors $errors",
                    "En revisión $rechecking · errores $errors",
                ),
                tr(
                    "All-day ${number(allDay)} · declined ${number(declined)}",
                    "Día completo ${number(allDay)} · rechazadas ${number(declined)}",
                ),
            )
            .joinToString("\n")
    }

    companion object {
        fun from(view: ViewData, calendar: CalendarChoice, source: Source): CalendarStatus {
            val alarms = view.alarms.filter { it.source == source.id }
            val report = if (calendar.sync) view.reports[source.id] else null
            val read =
                when {
                    !calendar.sync -> CalendarRead.DISABLED
                    report == null -> CalendarRead.UNAVAILABLE
                    report.seriesUnavailable || report.reduced -> CalendarRead.PARTIAL
                    report.upcoming.isEmpty() -> CalendarRead.EMPTY
                    else -> CalendarRead.READY
                }
            return CalendarStatus(
                read,
                view.automaticSync,
                source.mode,
                report?.upcoming?.size,
                report?.allDay,
                report?.declined,
                alarms.count { it.state == State.ARMED },
                alarms.count { it.active && it.missingSince > 0 },
                alarms.count { it.state == State.ERROR },
            )
        }
    }
}

// The example is generated locally for an explicitly connected calendar.
// It is never sent to an assistant by this application.
data class VoiceExample(val example: String, val note: String)

fun voiceExample(choices: List<CalendarChoice>, sources: List<Source>): VoiceExample {
    val linked = sources.associateBy { it.id }
    val connected = choices.filter { it.sync && it.id in linked }
    val calendar =
        connected.firstOrNull { linked.getValue(it.id).mode != Mode.SELECT }
            ?: connected.firstOrNull()
    val mode = calendar?.let { linked.getValue(it.id).mode }
    val prefix = calendar?.let { linked.getValue(it.id).prefix } ?: "Bridge Alarm"
    if (sources.isNotEmpty() && calendar == null)
        return VoiceExample(
            tr(
                "Check calendar sync on this phone first.",
                "Primero revisa la sincronización en este teléfono.",
            ),
            tr("Existing alarms stay on this phone.", "Se conservan las alarmas existentes."),
        )
    val name =
        calendar?.name?.trim()?.takeIf {
            it.isNotEmpty() && it.length <= 52 && '@' !in it && "://" !in it && !it.contains('\n')
        }
    val target =
        when {
            calendar == null -> tr("my Alarmas Reto calendar", "mi calendario Alarmas Reto")
            calendar.primary -> tr("my primary calendar", "mi calendario principal")
            name != null -> tr("my calendar “$name”", "mi calendario «$name»")
            else ->
                return VoiceExample(
                    tr(
                        "Tell Gemini the exact name of your Google calendar.",
                        "Indica a Gemini el nombre exacto de tu calendario de Google.",
                    ),
                    if (mode == Mode.PREFIX)
                        tr(
                            "Start the title with “$prefix”.",
                            "Empieza el título por «$prefix».",
                        )
                    else if (mode == Mode.SELECT)
                        tr("Pick the event in View events.", "Elige la cita en Ver eventos.")
                    else
                        tr(
                            "Wait for confirmation from this phone.",
                            "Espera la confirmación del teléfono.",
                        ),
                )
        }
    val title = (if (mode == Mode.PREFIX) "$prefix " else "") + tr("Wake up", "Despertar")
    return VoiceExample(
        tr(
            "In Google Calendar, create an event called “$title” on $target tomorrow at 7 AM.",
            "Crea en Google Calendar, en $target, un evento mañana a las siete de la mañana llamado «$title».",
        ),
        when (mode) {
            Mode.SELECT ->
                tr(
                    "Pick events is on. Once the event syncs, choose it in View events. For automatic alarms, use All timed or Prefix.",
                    "Has elegido la selección manual. Cuando llegue la cita, actívala en Ver eventos. Para automatizar, elige Con hora o Prefijo.",
                )
            Mode.PREFIX ->
                tr(
                    "Keep “$prefix” at the start of the title. Wait for the phone’s confirmation.",
                    "Mantén «$prefix» al principio del título. Espera la confirmación del teléfono.",
                )
            else ->
                tr(
                    "Check the calendar in Gemini’s reply. Wait for the phone’s alarm confirmation.",
                    "Revisa el calendario en la respuesta de Gemini. Espera la confirmación de la alarma en el teléfono.",
                )
        },
    )
}
