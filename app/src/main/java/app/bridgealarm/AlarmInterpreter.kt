package app.bridgealarm

import java.text.Normalizer
import java.time.*
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/** A proposal is inert until reviewed by the normal alarm editor. No recognition service or key. */
data class AlarmIdea(
    val title: String,
    val clock: String,
    val days: Int,
    val task: Task,
    val explicitTask: Boolean,
    val scheduledDay: Long = 0,
    val fromEvent: Boolean = false,
) : java.io.Serializable

internal object AlarmInterpreter {
    private fun normalize(input: String) =
        Normalizer.normalize(input.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(Regex("""\p{Mn}+"""), "")

    private val relative =
        Regex("""\b(?:in|en|dentro de)\s+(\d{1,4})\s*(min(?:ute|uto)?s?|h(?:ours?|oras?|rs?)?)\b""")
    private val adjustment =
        Regex(
            """\b(\d{1,3})\s*(?:min(?:ute|uto)?s?)\s+(earlier|later|antes|despues|mas temprano|mas tarde)\b""",
        )
    private val beforeEvent =
        Regex(
            """\b(\d{1,3})\s*min(?:ute|uto)?s?\s+(?:before (?:my |the )?next (?:event|meeting|appointment)|antes de(?:l| mi) (?:proxim[oa]|siguiente) (?:evento|reunion|cita))\b""",
        )
    private val clockToken =
        Regex("""(?<![\d:])(\d{1,2})(?::(\d\d))?\s*(a\.?\s*m\.?|p\.?\s*m\.?)?(?![\d:])""")
    private val weekdays =
        listOf(
                "mondays?|lunes",
                "tuesdays?|martes",
                "wednesdays?|miercoles",
                "thursdays?|jueves",
                "fridays?|viernes",
                "saturdays?|sabados?",
                "sundays?|domingos?",
            )
            .map { Regex("""\b(?:$it)\b""") }
    private val taskWords =
        mapOf(
                Task.MEMORY to "memory|matching|cards?|memoria|cartas?|parejas?",
                Task.MATH to "maths?|arithmetic|calculation|calculo|cuentas?|matematicas?",
                Task.QR to "qr|barcode",
                Task.PHOTO to "photo|picture|camera|foto|camara|fotografia",
                Task.CODE to "code|codigo",
                Task.PHRASE to "phrase|frase",
                Task.RANDOM to "random|aleatorio|al azar",
            )
            .mapValues { Regex("""\b(?:${it.value})\b""") }

    private val months =
        listOf(
            "january|enero",
            "february|febrero",
            "march|marzo",
            "april|abril",
            "may|mayo",
            "june|junio",
            "july|julio",
            "august|agosto",
            "september|septiembre",
            "october|octubre",
            "november|noviembre",
            "december|diciembre",
        )
    private val month = months.joinToString("|")
    private val writtenDate =
        Regex(
            """\b(?:(\d{1,2})(?: de)? ($month)|($month) (\d{1,2})(?:st|nd|rd|th)?)(?:(?:,| de)? (20\d{2}))?\b""",
        )

    private fun parseDate(match: MatchResult, today: LocalDate): LocalDate? {
        val (first, m1, m2, last, year) = match.destructured
        val d = (first + last).toInt()
        val m = months.indexOfFirst { m1 + m2 in it.split('|') } + 1
        val date =
            runCatching { LocalDate.of(year.toIntOrNull() ?: today.year, m, d) }.getOrNull()
                ?: return null
        return if (date < today && year.isBlank()) date.plusYears(1) else date
    }

    /** A lone 8 needs context. 08:00, 20:00 and 8 in the morning are explicit. */
    fun choices(input: String): Pair<String, String>? {
        val text = normalize(input)
        if (
            text.length > 240 ||
                relative.containsMatchIn(text) ||
                adjustment.containsMatchIn(text) ||
                Regex(
                        """\b(tonight|morning|evening|afternoon|esta noche|de la tarde|de la noche|de la manana|por la manana)\b""",
                    )
                    .containsMatchIn(text)
        )
            return null
        val date = writtenDate.find(text)
        val candidate =
            clockToken
                .findAll(text)
                .filterNot { date != null && it.range.first in date.range }
                .singleOrNull() ?: return null
        val h = candidate.groupValues[1]
        if (
            candidate.groupValues[2].isNotEmpty() ||
                candidate.groupValues[3].isNotEmpty() ||
                h.startsWith('0') ||
                h.toInt() !in 1..12
        )
            return null
        val pos = text.indexOf(h, candidate.range.first)
        if (pos < 0 || !input.startsWith(h, pos)) return null
        fun set(period: String) = input.replaceRange(pos, pos + h.length, "$h $period")
        return set("am") to set("pm")
    }

    private fun clock(text: String): LocalTime? {
        val special = Regex("""\b(noon|midnight|mediodia|medianoche)\b""").find(text)
        val times = clockToken.findAll(text).toList()
        if (special != null) {
            if (times.isNotEmpty()) return null
            return if (special.value in listOf("noon", "mediodia")) LocalTime.NOON
            else LocalTime.MIDNIGHT
        }
        val match = times.singleOrNull() ?: return null
        var h = match.groupValues[1].toInt()
        val m = match.groupValues[2].toIntOrNull() ?: 0
        if (h > 23 || m > 59) return null
        val period = match.groupValues[3].firstOrNull()
        val pm =
            period == 'p' ||
                Regex(
                        """\b(afternoon|evening|tonight|de la tarde|de la noche|esta noche|por la tarde)\b""",
                    )
                    .containsMatchIn(text)
        val am =
            period == 'a' ||
                Regex("""\b(morning|de la manana|por la manana)\b""").containsMatchIn(text)
        if ((pm && am) || ((pm || am) && h !in 1..12)) return null
        if (pm || am) h = h % 12 + if (pm) 12 else 0
        return LocalTime.of(h, m)
    }

    private fun title(input: String): String? {
        val quoted = Regex("""["“«]([^"”»]{1,70})["”»]""").find(input)?.groupValues?.get(1)
        val byPurpose =
            Regex("""(?i)\b(?:for|para|called|named|llamada?|etiqueta)\s+(.+)""")
                .find(input)
                ?.groupValues
                ?.get(1)
        return (quoted
                ?: byPurpose
                    ?.split(
                        Regex(
                            """(?i)\s+(?:with|con|using|at|every|on|daily|tomorrow|each|weekdays?|weekends?|a las?|cada|mañana|los|el|de lunes|todos)\b""",
                        ),
                    )
                    ?.first())
            ?.trim(' ', '.', ',', '?', '!')
            ?.takeIf {
                validText(it, 70) && !it.first().isDigit() && !normalize(it).startsWith("the next ")
            }
    }

    private fun suggestion(text: String, time: LocalTime): Task =
        when {
            Regex(
                    """\b(exam|study|school|class|work|meeting|reunion|colegio|clase|estudiar|examen|trabajo|escuela)\b""",
                )
                .containsMatchIn(text) -> Task.MATH
            Regex("""\b(sleep|bed|rest|dormir|descanso|siesta|meditate|meditar)\b""")
                .containsMatchIn(text) -> Task.PHRASE
            Regex("""\b(gym|run|walk|train|workout|correr|ejercicio|gimnasio|entrenar|caminar)\b""")
                .containsMatchIn(text) -> Task.MEMORY
            time.hour in 4..9 -> Task.MEMORY
            time.hour >= 20 -> Task.PHRASE
            else -> Task.CODE
        }

    fun parse(
        input: String,
        now: ZonedDateTime,
        spanish: Boolean,
        previous: AlarmIdea? = null,
        nextEvent: Long? = null,
    ): AlarmIdea? {
        val raw = input.trim()
        if (!validText(raw, 240)) return null
        if (choices(raw) != null) return null
        val normalized = normalize(raw).replace(Regex("""\s+"""), " ")
        val dates = writtenDate.findAll(normalized).toList()
        if (dates.size > 1) return null
        val date = dates.singleOrNull()?.let { parseDate(it, now.toLocalDate()) ?: return null }
        val text = normalized.replace(writtenDate, "")
        fun has(pattern: String) = Regex("""\b(?:$pattern)\b""").containsMatchIn(text)
        if (
            has(
                "cancel|delete|remove|desactiva|borra|elimina|cancelar|every other|except|excepto|monthly|mensual|never|nunca|don't|no quiero",
            )
        )
            return null
        val tasks =
            taskWords
                .filterValues { it.containsMatchIn(text) }
                .keys
                .let {
                    if (Task.QR in it) it - Task.CODE else it
                }
        if (tasks.size > 1) return null
        val chosen = tasks.singleOrNull()
        val role = if (date == null) title(raw) else null
        val today = now.toLocalDate()
        val event = beforeEvent.find(text)
        val shift = if (event == null) adjustment.find(text) else null
        val relativeTime = relative.find(text)
        val dateText = text.replace(Regex("""\b(?:de|por) la manana\b"""), "")
        val tomorrow = Regex("""\b(tomorrow|manana)\b""").containsMatchIn(dateText)
        val todayOnly = has("today|hoy|tonight|esta noche")
        val repeated =
            has(
                "every|each|cada|los|todos|todas|semanal|weekly|mondays|tuesdays|wednesdays|thursdays|fridays|saturdays|sundays",
            )
        val named = weekdays.indices.filter { weekdays[it].containsMatchIn(text) }
        val daily = has("daily|every day|everyday|each day|todos los dias|cada dia|diaria|diario")
        val workdays =
            has(
                "weekdays?|mon(?:day)? (?:to|through|-) fri(?:day)?|lunes a viernes|entre semana|dias laborables",
            )
        val weekend = has("weekends?|fin de semana|fines de semana|sabado y domingo")
        val range =
            named.size == 2 &&
                has("through|hasta|to|a") &&
                Regex(
                        """\b(?:monday|tuesday|wednesday|thursday|friday|saturday|sunday|lunes|martes|miercoles|jueves|viernes|sabado|domingo)\s+(?:to|through|hasta|a)\s+""",
                    )
                    .containsMatchIn(text)
        if (listOf(daily, workdays, weekend).count { it } > 1 || (todayOnly && tomorrow))
            return null
        var mask =
            when {
                daily -> 127
                workdays -> 31
                weekend -> 96
                range &&
                    named.size == 2 &&
                    dayPosition(text, named.first()) < dayPosition(text, named.last()) ->
                    (named.first()..named.last()).sumOf { 1 shl it }
                range -> return null
                named.size > 1 || (named.isNotEmpty() && repeated) -> named.sumOf { 1 shl it }
                else -> 0
            }
        if (date != null && (todayOnly || tomorrow || mask != 0 || named.isNotEmpty())) return null
        val dayChange = date != null || mask != 0 || named.isNotEmpty() || todayOnly || tomorrow
        if ((todayOnly || tomorrow) && (mask != 0 || named.isNotEmpty())) return null
        if (listOfNotNull(event, shift, relativeTime).size > 1) return null
        if (dayChange && (event != null || relativeTime != null || shift != null)) return null
        var day = 0L
        var editing = false
        val time =
            when {
                event != null -> {
                    if (
                        nextEvent == null ||
                            clockToken.containsMatchIn(text.replace(event.value, ""))
                    )
                        return null
                    val target =
                        Instant.ofEpochMilli(nextEvent)
                            .atZone(now.zone)
                            .minusMinutes(event.groupValues[1].toLong())
                    day = target.toLocalDate().toEpochDay()
                    target.toLocalTime().withSecond(0).withNano(0)
                }
                relativeTime != null -> {
                    if (clockToken.containsMatchIn(text.replace(relativeTime.value, "")))
                        return null
                    val minutes =
                        relativeTime.groupValues[1].toLong() *
                            if (relativeTime.groupValues[2].startsWith("h")) 60 else 1
                    if (minutes !in 1..10080) return null
                    val target = now.plusMinutes(minutes).plusSeconds(59).withSecond(0).withNano(0)
                    day = target.toLocalDate().toEpochDay()
                    target.toLocalTime()
                }
                shift != null -> {
                    if (
                        previous == null ||
                            clockToken.containsMatchIn(text.replace(shift.value, ""))
                    )
                        return null
                    val earlier = shift.groupValues[2] in listOf("earlier", "antes", "mas temprano")
                    val delta = shift.groupValues[1].toLong() * (if (earlier) -1 else 1)
                    val start =
                        if (previous.scheduledDay != 0L) LocalDate.ofEpochDay(previous.scheduledDay)
                        else
                            Instant.ofEpochMilli(
                                    nextForDays(
                                        previous.days,
                                        previous.clock,
                                        now.toInstant().toEpochMilli(),
                                        now.zone,
                                    ),
                                )
                                .atZone(now.zone)
                                .toLocalDate()
                    val target = start.atTime(LocalTime.parse(previous.clock)).plusMinutes(delta)
                    if (previous.days != 0 && target.toLocalDate() != start) return null
                    editing = true
                    mask = previous.days
                    if (mask == 0) day = target.toLocalDate().toEpochDay()
                    target.toLocalTime()
                }
                else -> {
                    val at = clock(text)
                    if (
                        at == null &&
                            (clockToken.containsMatchIn(text) ||
                                previous == null ||
                                (chosen == null && !dayChange && role == null))
                    )
                        return null
                    editing =
                        previous != null &&
                            (at == null ||
                                has("instead|make it|change|cambia|mejor|en vez|ponla|muevela"))
                    val t = at ?: LocalTime.parse(previous!!.clock)
                    when {
                        date != null -> day = date.toEpochDay()
                        todayOnly -> day = today.toEpochDay()
                        tomorrow ->
                            day =
                                today
                                    .plusDays(if (has("day after tomorrow|pasado manana")) 2 else 1)
                                    .toEpochDay()
                        mask == 0 && named.size == 1 -> {
                            val weekday = DayOfWeek.of(named.single() + 1)
                            var date = today.with(TemporalAdjusters.nextOrSame(weekday))
                            if (!date.atTime(t).atZone(now.zone).isAfter(now))
                                date = date.plusWeeks(1)
                            day = date.toEpochDay()
                        }
                        !dayChange && editing -> {
                            mask = previous!!.days
                            day = previous.scheduledDay
                        }
                    }
                    t
                }
            }
        if (day != 0L) {
            val date = LocalDate.ofEpochDay(day).atTime(time)
            if (
                now.zone.rules.getValidOffsets(date).isEmpty() ||
                    !date.atZone(now.zone).isAfter(now)
            )
                return null
        }
        val base = previous.takeIf { editing }
        val task = chosen ?: base?.task ?: suggestion(text, time)
        val label =
            role
                ?: base?.title
                ?: when {
                    event != null -> if (spanish) "Próximo evento" else "Next event"
                    has("wake|despiertame|levantame") -> if (spanish) "Despertar" else "Wake up"
                    else -> if (spanish) "Mi alarma" else "My alarm"
                }
        return AlarmIdea(
            label,
            time.toString(),
            mask,
            task,
            chosen != null || base?.explicitTask == true,
            day,
            event != null || base?.fromEvent == true,
        )
    }

    private fun dayPosition(text: String, day: Int) = weekdays[day].find(text)?.range?.first ?: -1
}
