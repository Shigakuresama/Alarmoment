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

/** What Android listed, in numbers only. */
data class CalendarDiscovery(
    val listed: Int = 0,
    val syncOff: Int = 0,
    val ambiguous: Int = 0,
    val copies: Int = 0,
    val skipped: Int = 0,
    val google: Int = 0,
    val local: Int = 0,
    val other: Int = 0,
) {
    fun lines() =
        listOf(
            tr(
                "Calendars $listed · sync off $syncOff · unclear copies $ambiguous",
                "Calendarios $listed · sin sincronizar $syncOff · copias dudosas $ambiguous",
            ),
            tr(
                "Duplicate copies $copies · without identity $skipped",
                "Copias duplicadas $copies · sin identidad $skipped",
            ),
            tr(
                "Google $google · on device $local · other $other",
                "Google $google · del teléfono $local · otros $other",
            ),
        )

    companion object {
        fun from(view: ViewData): CalendarDiscovery {
            val all = view.choices
            return CalendarDiscovery(
                all.size,
                all.count { it.syncState == CalendarSyncState.SYNC_OFF },
                all.count { it.syncState == CalendarSyncState.AMBIGUOUS_COPIES },
                all.sumOf { it.duplicateCopies },
                view.skippedCalendars,
                all.count { it.accountTypeBucket == AccountTypeBucket.GOOGLE },
                all.count { it.accountTypeBucket == AccountTypeBucket.LOCAL },
                all.count { it.accountTypeBucket == AccountTypeBucket.OTHER },
            )
        }
    }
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
    val discovery: CalendarDiscovery = CalendarDiscovery(),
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
        val lines =
            listOf(
                "Alarmoment $version · Android $android",
                tr("Phone auto-sync $sync", "Sincronización automática $sync"),
                "$readable · ${mode.label()}",
                tr(
                    "Events ${number(events)} · scheduled $scheduled",
                    "Citas ${number(events)} · programadas $scheduled",
                ),
                tr(
                    "Rechecking $rechecking · errors $errors",
                    "En revisión $rechecking · errores $errors",
                ),
                tr(
                    "Skipped all-day ${number(allDay)} · declined ${number(declined)}",
                    "Omitidas de día completo ${number(allDay)} · rechazadas ${number(declined)}",
                ),
            )
        return (lines + discovery.lines()).joinToString("\n")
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
                CalendarDiscovery.from(view),
            )
        }
    }
}

// The example is generated locally for an explicitly connected calendar.
// It is never sent to an assistant by this application.
data class VoiceExample(val example: String, val note: String)

fun voiceExample(
    choices: List<CalendarChoice>,
    sources: List<Source>,
    selectedId: String? = null,
): VoiceExample {
    val linked = sources.associateBy { it.id }
    val connected = choices.filter { it.sync && it.id in linked }
    val calendar =
        if (selectedId == null) connected.singleOrNull() else connected.find { it.id == selectedId }
    if (calendar == null)
        return VoiceExample(
            when {
                sources.isEmpty() ->
                    tr("Connect a calendar first.", "Primero conecta un calendario.")
                connected.isEmpty() || selectedId != null ->
                    tr(
                        "Check calendar sync on this phone first.",
                        "Primero revisa la sincronización en este teléfono.",
                    )
                else ->
                    tr(
                        "Choose a calendar for your example.",
                        "Elige un calendario para tu ejemplo.",
                    )
            },
            tr(
                "Only a connected calendar can confirm an event.",
                "La cita debe aparecer en un calendario conectado.",
            ),
        )
    val source = linked.getValue(calendar.id)
    val mode = source.mode
    val prefix = source.prefix ?: "Alarmoment"
    val name =
        calendar.name.trim().takeIf {
            it.isNotEmpty() && it.length <= 52 && '@' !in it && "://" !in it && !it.contains('\n')
        }
    val target =
        when {
            name != null -> tr("my calendar “$name”", "mi calendario «$name»")
            calendar.primary -> tr("my primary calendar", "mi calendario principal")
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
            "In Google Calendar, create an event called “$title” on $target tomorrow at 8 AM.",
            "Crea en Google Calendar, en $target, un evento mañana a las ocho de la mañana llamado «$title».",
        ),
        when (mode) {
            Mode.SELECT ->
                tr(
                    "Pick events is on. Select the event below and add its alarm. Nothing rings automatically.",
                    "Selección manual activa. Elige la cita abajo y añade su alarma. No sonará automáticamente.",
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
