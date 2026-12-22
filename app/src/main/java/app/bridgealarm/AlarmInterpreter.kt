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
    val leadSeconds: Int = 0,
    // An AI-written phrase to type, when there is one. The offline assistant leaves it empty.
    val phrase: String = "",
) : java.io.Serializable {
    internal fun ringAt(now: Long, zone: ZoneId = ZoneId.systemDefault()) =
        manualTiming(null, clock, days, now, zone, scheduledDay, leadSeconds).at
}

internal object AlarmInterpreter {
    private fun normalize(input: String) =
        Normalizer.normalize(input.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(Regex("""\p{Mn}+"""), "")

    private val relative = AssistantDuration.relative
    private val adjustment = AssistantDuration.adjustment
    private val beforeEvent = AssistantDuration.event
    private val namedTime = Regex("""\b(noon|midnight|mediodia|medianoche)\b""")
    private val clockToken =
        Regex(
            """(?<![\d:])(\d{1,2})(?::(\d\d))?\s*(a\.?\s*m\.?|p\.?\s*m\.?)?(?![\d:])""",
            RegexOption.IGNORE_CASE,
        )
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
    private val weekday = weekdays.joinToString("|", "(?:", ")") { it.pattern }
    private val dayRange = Regex("""$weekday\s*(?:to|through|hasta|a|[-–—])\s*$weekday""")
    private val taskWords =
        mapOf(
                Task.SIMPLE to "simple dismiss|apagado simple",
                Task.MEMORY to "memory|matching|cards?|memoria|cartas?|parejas?",
                Task.MATH to "maths?|arithmetic|calculation|calculo|cuentas?|matematicas?",
                Task.QR to "qr|barcode",
                Task.PHOTO to "photo|picture|camera|foto|camara|fotografia",
                Task.CODE to "code|codigo",
                Task.PHRASE to "phrase|frase",
                Task.RANDOM to "random|aleatorio|al azar",
                Task.COMBO to
                    """combo|combinado|code\s*(?:and|\+)\s*maths?|codigo\s*(?:y|\+)\s*calculo""",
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
        // "Every two hours from 7" holds an interval, not a time of day to ask about.
        if (input.length > 240 || AssistantSeries.mentions(input)) return null
        val wording = AssistantClock.expand(input) ?: return null
        val request = AssistantAdvance.read(wording.command) ?: return null
        val text = normalize(request.text)
        if (
            relative.containsMatchIn(text) ||
                adjustment.containsMatchIn(text) ||
                beforeEvent.containsMatchIn(text) ||
                Regex(
                        """\b(tonight|morning|evening|afternoon|at night|esta noche|de la tarde|de la noche|por la noche|de la manana|por la manana|por la tarde|de la madrugada)\b""",
                    )
                    .containsMatchIn(text)
        )
            return null
        val date = writtenDate.find(text)
        // Quoted labels and advances are masked in place. Match the clock in that original
        // coordinate space. Removing a combining accent can shorten the text before the hour.
        val candidate =
            clockToken
                .findAll(request.text)
                .filterNot { token ->
                    date != null &&
                        normalize(request.text.take(token.range.first)).length in date.range
                }
                .singleOrNull() ?: return null
        val h = candidate.groupValues[1]
        if (
            (!wording.spoken && candidate.groupValues[2].isNotEmpty()) ||
                candidate.groupValues[3].isNotEmpty() ||
                h.startsWith('0') ||
                h.toInt() !in 1..12
        )
            return null
        val end = candidate.range.first + candidate.value.trimEnd().length
        fun set(period: String) = wording.text.replaceRange(end, end, " $period")
        return set("am") to set("pm")
    }

    private fun clock(text: String, quarterToTwelve: Boolean): LocalTime? {
        val special = namedTime.find(text)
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
        // In “quarter to twelve pm” the suffix describes noon, not 11:45.
        // Phrases such as “in the morning” already describe the requested time.
        val suffix = match.groupValues[3].firstOrNull()
        val period =
            when {
                !quarterToTwelve -> suffix
                suffix == 'p' -> 'a'
                suffix == 'a' -> 'p'
                else -> null
            }
        val night = Regex("""\b(at night|de la noche|por la noche|esta noche|tonight)\b""").containsMatchIn(text)
        val pm =
            period == 'p' ||
                (night && h != 12) ||
                Regex("""\b(afternoon|evening|de la tarde|por la tarde)\b""").containsMatchIn(text)
        val am =
            period == 'a' ||
                (night && h == 12) ||
                Regex("""\b(morning|de la manana|por la manana|de la madrugada)\b""")
                    .containsMatchIn(text)
        if ((pm && am) || ((pm || am) && h !in 1..12)) return null
        if (pm || am) h = h % 12 + if (pm) 12 else 0
        return LocalTime.of(h, m)
    }

    private fun title(input: String, quoted: String?): String? {
        if (quoted != null) return quoted.trim().takeIf { validText(it, 70) }
        // In “for tomorrow at 7 for school”, the second “for” introduces the label.
        val purpose = Regex("""(?i)\b(?:for|para|called|named|llamada?|etiqueta)\s+""")
        val end =
            Regex(
                """(?i)\s+(?:with|con|using|at|every|on|daily|tomorrow|each|weekdays?|weekends?|a las?|cada|mañana|los|el|de lunes|todos|for|para)\b|\s*[,;:]\s*(?=\d{1,2}(?:[:.h]\d{2})?(?!\d))""",
            )
        val calendarWords =
            Regex(
                """^(?:the next|next|el (?:proximo|\d+)|la proxima|today|tonight|tomorrow|day after tomorrow|hoy|esta noche|manana|pasado manana|cada|every|weekdays?|weekends?|los|todos|at|las? \d+|a las?)\b""",
            )
        return purpose
            .findAll(input)
            .map { marker ->
                input
                    .substring(marker.range.last + 1)
                    .split(end, limit = 2)
                    .first()
                    .trim(' ', '.', ',', '?', '!')
            }
            .firstOrNull { label ->
                val simple = normalize(label)
                validText(label, 70) &&
                    !label.first().isDigit() &&
                    !calendarWords.containsMatchIn(simple) &&
                    !namedTime.containsMatchIn(simple) &&
                    !writtenDate.containsMatchIn(simple) &&
                    weekdays.none { it.matches(simple) }
            }
    }

    private fun suggestion(text: String, time: LocalTime): Task =
        when {
            Regex(
                    """\b(exam|study|school|class|work|meeting|reunion|colegio|clase|estudiar|examen|trabajo|trabajar|escuela)\b""",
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

    /** The challenge the assistant picks when the words name none. */
    fun usualTask(title: String, time: LocalTime) = suggestion(normalize(title), time)

    fun parse(
        input: String,
        now: ZonedDateTime,
        spanish: Boolean,
        previous: AlarmIdea? = null,
        nextEvent: Long? = null,
    ): AlarmIdea? {
        val raw = input.trim()
        if (!validText(raw, 240)) return null
        // "Every five h from 7" is several alarms or a question, never one alarm at 7.
        if (choices(raw) != null || AssistantSeries.mentions(raw)) return null
        val wording = AssistantClock.expand(raw) ?: return null
        val request = AssistantAdvance.read(wording.command) ?: return null
        val content = request.text.trim().replace(Regex("""\s+"""), " ")
        val normalized = normalize(content)
        val dates = writtenDate.findAll(normalized).toList()
        if (dates.size > 1) return null
        val date = dates.singleOrNull()?.let { parseDate(it, now.toLocalDate()) ?: return null }
        val text = normalized.replace(writtenDate, "")
        fun has(pattern: String) = Regex("""\b(?:$pattern)\b""").containsMatchIn(text)
        if (
            has(
                "cancel|delete|remove|desactiva|borra|elimina|cancelar|every other|except|excepto|monthly|mensual|never|nunca|don't|no quiero|or|o|without|sin|seconds?|segundos?",
            )
        )
            return null
        val tasks =
            taskWords
                .filterValues { it.containsMatchIn(text) }
                .keys
                .let {
                    when {
                        Task.COMBO in it -> it - Task.CODE - Task.MATH
                        Task.QR in it -> it - Task.CODE
                        else -> it
                    }
                }
        if (tasks.size > 1) return null
        val chosen = tasks.singleOrNull()
        val role =
            title(content, wording.title)
                ?: if (previous == null) AssistantSubject.read(content) else null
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
        val range = named.size == 2 && dayRange.containsMatchIn(text)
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
        val duration = event ?: shift ?: relativeTime
        if (duration == null && AssistantDuration.leftoverUnits.containsMatchIn(text)) return null
        if (duration != null && request.seconds != null) return null
        val minutes =
            if (duration != null) {
                if (dayChange) return null
                if (AssistantDuration.hasTrailingAmount(text.substring(duration.range.last + 1)))
                    return null
                if (event != null || shift != null) {
                    if (AssistantDuration.hasAmountPrefix(text.substring(0, duration.range.first)))
                        return null
                }
                val rest = text.removeRange(duration.range)
                if (
                    AssistantDuration.leftoverUnits.containsMatchIn(rest) ||
                        clockToken.containsMatchIn(rest) ||
                        namedTime.containsMatchIn(rest) ||
                        relative.containsMatchIn(rest) ||
                        adjustment.containsMatchIn(rest) ||
                        beforeEvent.containsMatchIn(rest)
                )
                    return null
                AssistantDuration.minutes(duration) ?: return null
            } else 0L
        var day = 0L
        // Once the input says “Change my draft”, a time alone edits that draft.
        val editing = previous != null && event == null && relativeTime == null
        val base = previous.takeIf { editing }
        val advance = request.seconds ?: base?.leadSeconds ?: 0
        val time =
            when {
                event != null -> {
                    if (nextEvent == null) return null
                    val target =
                        Instant.ofEpochMilli(nextEvent).atZone(now.zone).minusMinutes(minutes)
                    day = target.toLocalDate().toEpochDay()
                    target.toLocalTime().withSecond(0).withNano(0)
                }
                relativeTime != null -> {
                    val target = now.plusMinutes(minutes).plusSeconds(59).withSecond(0).withNano(0)
                    day = target.toLocalDate().toEpochDay()
                    target.toLocalTime()
                }
                shift != null -> {
                    if (previous == null) return null
                    val earlier =
                        shift.groups["direction"]?.value in
                            listOf("earlier", "antes", "mas temprano")
                    val delta = if (earlier) -minutes else minutes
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
                    mask = previous.days
                    if (mask == 0) day = target.toLocalDate().toEpochDay()
                    target.toLocalTime()
                }
                else -> {
                    val at = clock(text, wording.quarterToTwelve)
                    if (
                        at == null &&
                            (clockToken.containsMatchIn(text) ||
                                previous == null ||
                                (chosen == null &&
                                    !dayChange &&
                                    role == null &&
                                    request.seconds == null))
                    )
                        return null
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
                            mask = previous.days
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
                    !date.atZone(now.zone).minusSeconds(advance.toLong()).isAfter(now)
            )
                return null
        }
        val label =
            role
                ?: base?.title
                ?: when {
                    event != null -> if (spanish) "Próximo evento" else "Next event"
                    has("wake|despiertame|levantame") -> if (spanish) "Despertar" else "Wake up"
                    else -> if (spanish) "Mi alarma" else "My alarm"
                }
        val task =
            when {
                chosen != null -> chosen
                base == null -> suggestion(text, time)
                base.explicitTask -> base.task
                base.title != label || base.clock != time.toString() ->
                    suggestion(normalize(label), time)
                else -> base.task
            }
        return AlarmIdea(
            label,
            time.toString(),
            mask,
            task,
            chosen != null || base?.explicitTask == true,
            day,
            event != null || (!dayChange && base?.fromEvent == true),
            advance,
        )
    }

    private fun dayPosition(text: String, day: Int) = weekdays[day].find(text)?.range?.first ?: -1

    // Clues for a request that holds several alarms. They read one clause and never set a time.
    private val quotedLabel = Regex("""["“«][^"”»]{1,70}["”»]""")
    private const val hourWords =
        """(?:one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|""" +
            """una|dos|tres|cuatro|cinco|seis|siete|ocho|nueve|diez|once|doce)"""
    // "Half past eight" is a time on its own; a bare "eight" needs "at" or "a las".
    private val spokenHour =
        Regex(
            """\b(?:(?:at|a las?|para las?|sobre las?)\s+(?:half past\s+|(?:a )?quarter (?:to|past)\s+)?|half past\s+|(?:a )?quarter (?:to|past)\s+)""" +
                hourWords +
                """\b""",
        )
    private val duration =
        Regex(
            """\b(?:\d{1,4}|${AssistantDuration.quantity})\s*(?:${AssistantDuration.hourUnit}|${AssistantDuration.minuteUnit}|seconds?|segundos?|secs?|segs?)\b""",
        )
    private val periodWords =
        Regex(
            """(?:\d|\b$hourWords)\s*(?:a\.?\s*m\.?|p\.?\s*m\.?)(?![a-z])|\b(?:tonight|morning|evening|afternoon|at night|esta noche|de la tarde|de la noche|por la noche|de la manana|por la manana|por la tarde|de la madrugada)\b""",
        )
    private val dayWords =
        Regex(
            """\b(?:today|hoy|tonight|esta noche|tomorrow|manana|daily|every ?day|each day|diari[oa]|todos los dias|cada dia|weekdays?|weekends?|entre semana|dias laborables|fin(?:es)? de semana)\b""",
        )

    private fun clue(input: String) =
        normalize(
            quotedLabel.replace(AssistantSubject.withoutCount(input)) { " ".repeat(it.value.length) },
        )

    /** Whether one clause names a clock, a named time or an "in 20 minutes" delay. */
    fun mentionsTime(input: String): Boolean {
        val text = clue(input).replace(writtenDate, " ")
        if (
            relative.containsMatchIn(text) ||
                beforeEvent.containsMatchIn(text) ||
                namedTime.containsMatchIn(text)
        )
            return true
        if (spokenHour.containsMatchIn(text)) return true
        // "15 minutes early" or "20 minutes later" change a time; they are not one.
        val rest = text.replace(adjustment, " ").replace(duration, " ")
        return clockToken.containsMatchIn(rest)
    }

    /** Whether a clause sets its own date or repeat, for example "tomorrow" or "weekdays". */
    fun statesDays(input: String): Boolean {
        val text = clue(input).replace(Regex("""\b(?:de|por) la manana\b"""), " ")
        return writtenDate.containsMatchIn(text) ||
            weekdays.any { it.containsMatchIn(text) } ||
            dayWords.containsMatchIn(text)
    }

    /** Whether a clause says AM, PM or a part of the day. */
    fun statesPeriod(input: String) = periodWords.containsMatchIn(clue(input))

    /** "In 20 minutes" or "before my next event" already fix their own day. */
    fun countsFromNow(input: String): Boolean {
        val text = clue(input)
        return relative.containsMatchIn(text) || beforeEvent.containsMatchIn(text)
    }
}
