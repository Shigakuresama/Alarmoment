package app.bridgealarm

import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime

enum class PhraseStyle {
    EVENT_TITLE,
    CALENDAR_NAME,
    CALENDAR,
    PRIVATE,
    SMART,
    CUSTOM;

    val showsLiteralText
        get() = this == EVENT_TITLE || this == CALENDAR_NAME

    fun label() =
        when (this) {
            EVENT_TITLE -> tr("Event title", "Título del evento")
            CALENDAR_NAME -> tr("Calendar name", "Nombre del calendario")
            CALENDAR -> tr("By topic", "Por tema")
            PRIVATE -> tr("Private", "Privada")
            SMART -> tr("Smart text · Premium", "Texto inteligente · Premium")
            CUSTOM -> tr("My own", "Personal")
        }
}

internal val Task.canAskForText
    get() = this == Task.PHRASE || this == Task.RANDOM

// Only explicitly selected literal modes may copy visible text into a lock-screen challenge.
// CALENDAR is the original topic-based setting on existing phones.
object CalendarPhrases {
    private val separator = Regex("[^a-z]+")
    private val safeName = Regex("[A-Za-zÀ-ÖØ-öø-ÿ ]{2,22}")

    private val visitCalendars =
        setOf(
            "doctor",
            "doctors",
            "dental",
            "dentist",
            "medical",
            "hospital",
            "clinic",
            "medico",
            "medicos",
            "medica",
            "clinica",
            "dentista",
            "salud",
            "citas",
            "appointments",
            "appointment",
            "cita",
            "consulta",
            "consultas",
            "healthcare",
            "health",
        )

    fun forAppointments(name: String): Boolean {
        if ('@' in name || "://" in name) return false
        val words = TitleWords.fold(name).split(separator)
        return words.any { it in visitCalendars } || Appointments.isMedical(words)
    }

    internal fun neutral(spanish: Boolean) =
        if (spanish) "Estoy listo para hoy" else "I am ready for today"

    internal fun suggest(
        title: String,
        spanish: Boolean,
        appointmentCalendar: Boolean,
        model: TitleGenerator?,
    ): String? =
        runCatching { model?.generate(title, spanish, appointmentCalendar) }
            .getOrNull()
            ?.takeIf { validText(it, 60) }
            ?: if (Appointments.isMedical(TitleWords.clean(title).map(TitleWords::fold)))
                Appointments.text(spanish)
            else null

    fun text(
        source: Source,
        calendarName: String,
        spanish: Boolean = BridgeLanguage.spanish,
        eventTitle: String? = null,
    ): String {
        fun local(en: String, es: String) = if (spanish) es else en
        val generic = neutral(spanish)
        when (source.phraseStyle) {
            PhraseStyle.EVENT_TITLE -> return eventTitle?.let(TitleWords::literal) ?: generic
            PhraseStyle.CALENDAR_NAME -> return TitleWords.literal(calendarName) ?: generic
            PhraseStyle.CUSTOM -> return TypedPhrase.custom(source.customPhrase) ?: generic
            PhraseStyle.PRIVATE,
            PhraseStyle.SMART -> return generic
            PhraseStyle.CALENDAR -> Unit
        }
        val clean = calendarName.trim().replace(Regex("\\s+"), " ")
        if (clean.isBlank() || '@' in clean || "://" in clean) return generic
        val words = TitleWords.fold(clean).split(separator).toSet()
        fun has(vararg tags: String) = tags.any { it in words }
        return when {
            forAppointments(clean) -> local("Time for my appointment", "Es hora de mi cita")
            has(
                "alarm",
                "alarms",
                "alarma",
                "alarmas",
                "despertar",
                "morning",
                "wake",
                "sleep",
                "bedtime",
                "reto",
            ) -> local("Time to start my day", "Mi día empieza ahora")
            has("work", "office", "trabajo", "oficina", "meetings", "reuniones", "business") ->
                local("I am ready for work", "Todo listo para trabajar")
            has(
                "gym",
                "run",
                "running",
                "sport",
                "sports",
                "fitness",
                "training",
                "exercise",
                "workout",
                "yoga",
                "gimnasio",
                "deporte",
                "entrenamiento",
                "ejercicio",
            ) -> local("Time to get moving", "Es hora de moverme")
            has(
                "college",
                "school",
                "classes",
                "study",
                "studies",
                "university",
                "clases",
                "escuela",
                "estudio",
                "estudios",
                "universidad",
            ) -> local("I am ready to learn", "Es hora de aprender")
            has(
                "travel",
                "trips",
                "trip",
                "flight",
                "flights",
                "viaje",
                "viajes",
                "vuelo",
                "vuelos",
            ) -> local("Time to get going", "Es hora de salir")
            has("family", "kids", "familia", "hijos", "home", "casa") ->
                local("Time for my family", "Tiempo para mi familia")
            has("payment", "payments", "bills", "budget", "pagos", "facturas") ->
                local("Time to check my budget", "Voy a revisar mis cuentas")
            has("birthday", "birthdays", "cumpleanos", "fiesta", "fiestas") ->
                local("Time to celebrate", "Es hora de celebrar")
            has("personal", "private", "principal", "calendar", "calendario", "main") -> generic
            safeName.matches(clean) ->
                local("Check my $clean calendar", "Revisar mi calendario $clean")
            else -> generic
        }
    }
}

fun CalendarChoice.suggestedMode() = if (primary) Mode.PREFIX else Mode.TIMED

fun Mode.label() =
    when (this) {
        Mode.TIMED -> tr("All timed", "Con hora")
        Mode.PREFIX -> tr("Prefix", "Prefijo")
        Mode.SELECT -> tr("Pick events", "Elegir eventos")
    }

internal fun Source.allDayLabel(context: android.content.Context): String {
    // Format a wall clock without letting today's DST transition shift the displayed time.
    val clock = android.text.format.DateFormat.getTimeFormat(context)
    clock.timeZone = java.util.TimeZone.getTimeZone("UTC")
    val time = clock.format(java.util.Date(allDayMinutes * 60_000L))
    val prep = spanishAt(allDayMinutes / 60, android.text.format.DateFormat.is24HourFormat(context))
    return tr("All-day at $time", "Todo el día $prep $time")
}

// Use the provider's date encoding to include today's entries even after UTC midnight.
internal fun calendarDayStart(now: Long, zone: ZoneId = ZoneId.systemDefault()): Long =
    Instant.ofEpochMilli(now)
        .atZone(zone)
        .toLocalDate()
        .atStartOfDay(ZoneOffset.UTC)
        .toInstant()
        .toEpochMilli()

// CalendarContract represents a date as UTC midnight. Only the date moves to the
// phone zone. Keep the original slot for matching, and apply leadSeconds as usual
// to this local start. ZonedDateTime shifts gaps forward and uses the earlier overlap.
internal fun Occurrence.forCalendarTime(minutes: Int, zone: ZoneId): Occurrence {
    if (!allDay) return this
    if (minutes !in 0..1439 || cancelled || declined || missing) return copy(excluded = true)
    val date = Instant.ofEpochMilli(start).atZone(ZoneOffset.UTC).toLocalDate()
    val time = LocalTime.of(minutes / 60, minutes % 60)
    return copy(
        start = ZonedDateTime.of(date, time, zone).toInstant().toEpochMilli(),
        excluded = false,
    )
}

data class CalendarScan(
    val events: List<Occurrence>,
    val seriesUnavailable: Boolean = false,
    val reduced: Boolean = false,
)

data class ReadCalendar(val source: Source, val calendar: CalendarChoice, val scan: CalendarScan) {
    val phrase = CalendarPhrases.text(source, calendar.name)
    private val appointmentCalendar = CalendarPhrases.forAppointments(calendar.name)

    fun phraseFor(
        item: Occurrence,
        old: Alarm?,
        selected: Boolean,
        model: TitleGenerator?,
    ): String {
        if (source.phraseStyle == PhraseStyle.EVENT_TITLE)
            return CalendarPhrases.text(source, calendar.name, eventTitle = item.title)
        if (source.phraseStyle != PhraseStyle.SMART) return phrase
        if (
            item.missing ||
                item.excluded ||
                old?.state == State.RINGING ||
                (!selected &&
                    (old?.state == State.SKIP && old.custom ||
                        !source.acceptsTitle(item.title) && old?.custom != true))
        )
            return phrase
        val task =
            if (old?.custom == true && old.source == source.id && !selected) old.task
            else source.task
        if (task != Task.PHRASE && task != Task.RANDOM) return phrase
        if (!selected && old?.state == State.DONE && old.start == item.start) return old.phrase
        return CalendarPhrases.suggest(
            source.promptTitle(item.title),
            BridgeLanguage.spanish,
            appointmentCalendar,
            model,
        )
            ?: old?.takeIf { it.title == item.title && it.source == source.id && it.active }?.phrase
            ?: phrase
    }
}

// Preview information is memory-only. A filtered primary-calendar appointment is never
// inserted into Room unless it qualifies, or the user explicitly asks for that one alarm.
data class CalendarReport(
    val upcoming: List<Occurrence> = emptyList(),
    val allDay: Int = 0,
    val declined: Int = 0,
    val seriesUnavailable: Boolean = false,
    val reduced: Boolean = false,
    val checkedAt: Long = 0,
    // Retain provider dates in memory so editing a rule can preview a different time.
    internal val allDayDates: List<Occurrence> = emptyList(),
) {
    internal fun withAllDayTime(minutes: Int, now: Long): CalendarReport {
        if (allDayDates.isEmpty()) return this
        val timed = upcoming.filterNot { it.allDay }
        val zone = ZoneId.systemDefault()
        if (minutes !in 0..1439) {
            val today = calendarDayStart(now, zone)
            return copy(upcoming = timed, allDay = allDayDates.count { it.start >= today })
        }
        val dates =
            allDayDates
                .map { it.forCalendarTime(minutes, zone) }
                .filter { it.start > now && !it.excluded }
        return copy(upcoming = (timed + dates).sortedBy { it.start }, allDay = 0)
    }

    companion object {
        fun from(scan: CalendarScan, now: Long, allDayMinutes: Int = -1): CalendarReport {
            val today = calendarDayStart(now)
            val live = scan.events.filterNot { it.missing || it.cancelled }
            return CalendarReport(
                    upcoming =
                        live
                            .filter { !it.allDay && !it.excluded && !it.declined && it.start > now }
                            .sortedBy { it.start },
                    declined =
                        live.count {
                            it.declined && (if (it.allDay) it.start >= today else it.start > now)
                        },
                    seriesUnavailable = scan.seriesUnavailable,
                    reduced = scan.reduced,
                    checkedAt = now,
                    allDayDates = live.filter { it.allDay && !it.declined },
                )
                .withAllDayTime(allDayMinutes, now)
        }
    }
}

data class EventKey(val event: String, val slot: Long)

fun Alarm.eventKey() = EventKey(event, slot)

fun Occurrence.eventKey() = EventKey(event, slot)
