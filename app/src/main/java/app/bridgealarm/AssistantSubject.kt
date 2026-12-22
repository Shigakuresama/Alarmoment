package app.bridgealarm

import java.text.Normalizer
import java.util.Locale

/**
 * What a request is about, without the command around it: "Remind me to take antibiotics at 8" and
 * "At 8 to take antibiotics" are both about "Take antibiotics". The words before the first time are
 * read first. After it, only a phrase with a clear start counts. "For …" and "called …" labels are
 * read before this.
 */
internal object AssistantSubject {
    // Lookarounds instead of \b, so accented words behave the same on the phone and in tests.
    private fun words(pattern: String) = """(?<![\p{L}\p{N}])(?:$pattern)(?![\p{L}\p{N}])"""

    private val firstTime =
        Regex(
            words(
                """at|a las?|para las?|sobre las?|dentro de|from|starting|desde|with|con|using|""" +
                    """every|each|cada|daily|on|today|tonight|tomorrow|hoy|esta noche|mañana|""" +
                    """weekdays?|weekends?|entre semana|noon|midnight|mediod[ií]a|medianoche|""" +
                    """half past|(?:a )?quarter (?:to|past)""",
            ) + """|(?<![\p{L}\p{N}])(?:in|en) (?=\d|an? |one |half |una? |media )|\d""",
            RegexOption.IGNORE_CASE,
        )

    private val command =
        Regex(
            """^(?:(?:""" +
                """please|can you|could you|hey|ok|okay|also|and|then|i want|i need|i have|""" +
                """i['’]ve got|i must|i should|i['’]d like|remind me|set|create|make|add|""" +
                """schedule|put|give me|want|need|an?|the|some|new|my|me|to|of|for|one|two|""" +
                """three|four|five|six|seven|eight|nine|ten|alarms?|reminders?|por favor|oye|""" +
                """pon(?:me)?|créame|crea(?:me)?|añade|agrega|programa|quiero|necesito|dame|""" +
                """recu[eé]rdame|acu[eé]rdame|av[ií]same|tengo que|debo|una?|unas|unos|el|la|""" +
                """los|las|mis?|que|de|para|y|dos|tres|cuatro|cinco|seis|siete|ocho|nueve|""" +
                """diez|alarmas?|recordatorios?""" +
                """)(?![\p{L}\p{N}])[\s,:;.\-–—]*)+""",
            RegexOption.IGNORE_CASE,
        )

    private val tail =
        Regex(
            """(?:[\s,:;.\-–—]+(?:alarms?|reminders?|alarmas?|recordatorios?|for|to|at|of|de|""" +
                """and|y|on|in the (?:morning|afternoon|evening)|in the|por la|de la|""" +
                """por la (?:tarde|noche)|de la (?:tarde|noche)))+$""",
            RegexOption.IGNORE_CASE,
        )

    // Days, times and editing commands. A label holding one of these is not a subject.
    private val reserved =
        Regex(
            words(
                """wake|waking|despi[eé]rta\p{L}*|lev[aá]nta\p{L}*|get up|change|move|cancel|""" +
                    """delete|remove|borra\p{L}*|elimina\p{L}*|cambia\p{L}*|mueve\p{L}*|instead|""" +
                    """actually|earlier|later|antes|despu[eé]s|same|next|pr[oó]xim\p{L}*|""" +
                    """siguiente|today|tonight|tomorrow|hoy|daily|every|each|cada|weekdays?|""" +
                    """weekends?|semana|monday|tuesday|wednesday|thursday|friday|saturday|""" +
                    """sunday|lunes|martes|mi[eé]rcoles|jueves|viernes|s[aá]bados?|domingos?|""" +
                    """january|february|march|april|may|june|july|august|september|october|""" +
                    """november|december|enero|febrero|marzo|abril|mayo|junio|julio|agosto|""" +
                    """septiembre|octubre|noviembre|diciembre|minutes?|hours?|mins?|minutos?|""" +
                    """horas?|alarms?|reminders?|alarmas?|recordatorios?|am|pm|o['’]clock|""" +
                    """go off|ring|sound|suena|sonar""",
            ),
            RegexOption.IGNORE_CASE,
        )

    // Fine inside a subject ("morning run"), but not a subject on their own.
    private val weak =
        setOf(
            "morning", "evening", "afternoon", "night", "noche", "tarde", "math", "code", "memory",
            "qr", "photo", "phrase", "combo", "random", "puzzle", "challenge", "matemáticas",
            "código", "memoria", "foto", "frase", "reto", "it", "that", "this", "no", "yes",
            "just", "now", "sure", "i", "we", "you", "noon", "midnight", "half", "quarter", "past",
            "por", "in", "the",
        )

    // What can introduce the subject once a time has been said.
    private val cue =
        Regex(
            words("""remind me (?:to|about|of)|so (?:that )?i (?:can|remember to)|to|about"""),
            RegexOption.IGNORE_CASE,
        )

    // Without a cue, only a clear task right after the time: "8 pm take meds".
    private val englishTask =
        Regex(
            """(?:\d|[ap]\.?m\.?)[\s,;]+((?:take|call|drink|feed|give|check|water|send|pay|""" +
                """pick up|bring|charge|clean|buy|text|email|stretch|study|read|walk)(?![\p{L}]).*)$""",
            RegexOption.IGNORE_CASE,
        )

    // The same in Spanish, where a task starts with its infinitive: "a las 20 tomar pastillas".
    private val spanishTask =
        Regex(
            """a las? \d{1,2}(?::\d{2})?(?:\s*(?:de la (?:mañana|tarde|noche)|y (?:media|cuarto)))?""" +
                """[\s,;]+(\p{L}{2,}(?:ar|er|ir)(?:me|te|se|lo|la|los|las)?(?![\p{L}]).*)$""",
            RegexOption.IGNORE_CASE,
        )

    // Where a subject said after a time ends.
    private val stop =
        Regex(
            """[;.!?]|,\s*(?=\d)|""" +
                words(
                    """with|con|using|every|each|cada|daily|tomorrow|today|tonight|mañana|hoy|""" +
                        """starting|from|desde|weekdays?|weekends?|entre semana|de lunes""",
                ) +
                """|(?<![\p{L}\p{N}])(?:(?:at|a las?) (?=\d)|(?:in|en) (?=\d|an? |una? )|""" +
                """on (?=(?:mon|tues|wednes|thurs|fri|satur|sun)day|the \d)|""" +
                """los (?=lunes|martes|mi[eé]rcoles|jueves|viernes|s[aá]bado|domingo))""",
            RegexOption.IGNORE_CASE,
        )

    // "Quarter to nine": the word after "to" is a time, not a task.
    private val numbers =
        setOf(
            "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven",
            "twelve", "noon", "midnight",
        )

    fun read(input: String): String? {
        val text = Normalizer.normalize(input, Normalizer.Form.NFC)
        val first = firstTime.find(text) ?: return null
        return subject(text.substring(0, first.range.first))
            ?: afterTime(text.substring(first.range.first))
    }

    private fun afterTime(rest: String): String? {
        val cued = cue.findAll(rest).map { rest.substring(it.range.last + 1) }
        val bare =
            sequenceOf(englishTask, spanishTask).mapNotNull { it.find(rest)?.groupValues?.get(1) }
        return (cued + bare).firstNotNullOfOrNull { said ->
            val start = said.trimStart()
            if (
                start.firstOrNull()?.isLetter() != true ||
                    start.substringBefore(' ').lowercase(Locale.ROOT) in numbers
            )
                null
            else subject(start.split(stop, limit = 2).first())
        }
    }

    private fun subject(said: String): String? {
        val subject =
            said.trim(' ', ',', ':', ';', '.', '-', '–', '—', '!', '?')
                .replace(command, "")
                .let { " $it" }
                .replace(tail, "")
                .trim(' ', ',', ':', ';', '.', '-', '–', '—', '!', '?')
        val parts = subject.lowercase(Locale.ROOT).split(' ').filter { it.isNotBlank() }
        if (
            parts.isEmpty() ||
                parts.size > 6 ||
                parts.all { it in weak } ||
                reserved.containsMatchIn(subject) ||
                !validText(subject, 50) ||
                subject.none { it.isLetter() }
        )
            return null
        return subject.replaceFirstChar { it.titlecase() }
    }

    // "Set 3 alarms for …": the 3 counts alarms. It is not a clock.
    private val count =
        Regex(
            // After a day or a start word the number is an hour: "from 8 medication reminders".
            """(?<![\d:.])(?<!(?<![\p{L}])(?:at|las|in|en|from|desde|around|before|after|by|until|till|""" +
                """hasta|day|days|daily|today|tonight|tomorrow|hoy|mañana|weekdays?|weekends?|""" +
                """mondays?|tuesdays?|wednesdays?|thursdays?|fridays?|saturdays?|sundays?|lunes|""" +
                """martes|mi[eé]rcoles|jueves|viernes|s[aá]bados?|domingos?) )(?:10|[2-9])(?=\s+(?:(?!(?:[ap]\.?m|o['’]?clock)""" +
                """(?![\p{L}]))\p{L}+\s+){0,2}(?:alarms|reminders|alarmas|recordatorios)""" +
                """(?![\p{L}]))""",
            RegexOption.IGNORE_CASE,
        )

    /** Blank out a count of alarms, keeping every other character where it was. */
    fun withoutCount(input: String): String {
        // A number inside a quoted name belongs to the name.
        val counts = count.findAll(AssistantClock.maskQuoted(input)).map { it.range }.toList()
        if (counts.isEmpty()) return input
        return String(CharArray(input.length) { i -> if (counts.any { i in it }) ' ' else input[i] })
    }
}
